// JNI bridge between de.dsadm.klartext.llm.LlamaBridge and llama.cpp.
// One Session per loaded model; Kotlin calls complete() from one thread at a time, cancel() from any.
//
// Every entry point checks its arguments and catches C++ exceptions: nothing may cross the JNI
// boundary, because std::terminate would take the keyboard process down with it.

#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <exception>
#include <memory>
#include <mutex>
#include <new>
#include <string>
#include <vector>

#include "ggml-backend.h"
#include "llama.h"

#define LOG_TAG "KlartextLlm"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// Indices into the stats array that complete() fills; mirrored in LlamaBridge.kt.
constexpr int STAT_PROMPT_TOKENS = 0;
constexpr int STAT_GENERATED_TOKENS = 1;
constexpr int STAT_FIRST_TOKEN_US = 2;
constexpr int STAT_TOTAL_US = 3;
constexpr int STAT_STOP = 4;
constexpr int STAT_CACHED_TOKENS = 5;
constexpr int STAT_COUNT = 6;

// Stop reasons; mirrored in Completion.StopReason.
constexpr int STOP_END = 0;
constexpr int STOP_MAX_TOKENS = 1;
constexpr int STOP_CANCELLED = 2;
constexpr int STOP_ERROR = 3;
constexpr int STOP_PROMPT_TOO_LONG = 4;

// Limits; mirrored in LlamaBridge.kt.
constexpr jint MAX_CONTEXT = 32768;
constexpr jint MAX_THREADS = 16;
constexpr jint MAX_TOKENS = 8192;

// Stands in for the user text while the chat template is applied, so the text can be tokenized on
// its own. Control characters cannot come from the keyboard and the template does not trim them.
constexpr char USER_MARK[] = "\x01\x02klartext-user\x02\x01";

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    llama_batch_ext *batch = nullptr;
    // Cancelling works by generation: complete() runs as `running`, cancel(g) marks every generation
    // up to g as cancelled. A cancel that arrives just before its call starts still counts, and one
    // that arrives late can never stop the next call.
    std::atomic<int64_t> running{0};
    std::atomic<int64_t> cancelledUpTo{0};
    // Prompt tokens whose keys and values are in the context's memory, from position 0. The next
    // prompt only processes what comes after the part it shares with these (the fixed instruction).
    std::vector<llama_token> cached;

    bool cancelled() const { return cancelledUpTo.load() >= running.load(); }

    ~Session() {
        if (batch != nullptr) llama_batch_ext_free(batch);
        if (ctx != nullptr) llama_free(ctx);
        if (model != nullptr) llama_model_free(model);
    }
};

std::once_flag backendOnce;
std::string cpuBackend;  // file name of the CPU backend module that was loaded; written once

void logToAndroid(ggml_log_level level, const char *text, void *) {
    if (level >= GGML_LOG_LEVEL_WARN) {
        __android_log_print(level >= GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, LOG_TAG, "%s", text);
    }
}

void throwJava(JNIEnv *env, const char *className, const char *message) {
    if (env->ExceptionCheck()) return;  // the first exception wins
    jclass cls = env->FindClass(className);
    if (cls == nullptr) return;  // FindClass left NoClassDefFoundError pending
    env->ThrowNew(cls, message);
    env->DeleteLocalRef(cls);
}

void throwIllegalArgument(JNIEnv *env, const char *message) {
    throwJava(env, "java/lang/IllegalArgumentException", message);
}

// Runs an entry point's body; a C++ exception is logged and [onError] decides what Java sees.
template <typename Body, typename OnError>
auto guarded(JNIEnv *env, Body &&body, OnError &&onError) -> decltype(body()) {
    try {
        return body();
    } catch (const std::bad_alloc &) {
        LOGE("Nicht genug Speicher im nativen Teil");
    } catch (const std::exception &e) {
        LOGE("Fehler im nativen Teil: %s", e.what());
    } catch (...) {
        LOGE("Unbekannter Fehler im nativen Teil");
    }
    try {
        return onError();
    } catch (...) {
        throwJava(env, "java/lang/IllegalStateException", "native error");
        return decltype(body()){};
    }
}

bool toString(JNIEnv *env, jstring s, std::string &out) {
    if (s == nullptr) {
        throwIllegalArgument(env, "string must not be null");
        return false;
    }
    const char *chars = env->GetStringUTFChars(s, nullptr);
    if (chars == nullptr) return false;  // OutOfMemoryError is pending
    out.assign(chars);
    env->ReleaseStringUTFChars(s, chars);
    return true;
}

// Java strings arrive as modified UTF-8 from GetStringUTFChars, which encodes characters outside
// the BMP (emojis) as surrogate pairs. Taking the UTF-16 chars and encoding them ourselves keeps
// the text real UTF-8 for the tokenizer.
bool toUtf8(JNIEnv *env, jstring s, std::string &out) {
    if (s == nullptr) {
        throwIllegalArgument(env, "string must not be null");
        return false;
    }
    const jsize len = env->GetStringLength(s);
    const jchar *chars = env->GetStringChars(s, nullptr);
    if (chars == nullptr) return false;  // OutOfMemoryError is pending
    out.clear();
    try {
        out.reserve(static_cast<size_t>(len) * 2);
        for (jsize i = 0; i < len; ++i) {
            uint32_t cp = chars[i];
            if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len && chars[i + 1] >= 0xDC00 && chars[i + 1] <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (chars[i + 1] - 0xDC00);
                ++i;
            }
            if (cp < 0x80) {
                out += static_cast<char>(cp);
            } else if (cp < 0x800) {
                out += static_cast<char>(0xC0 | (cp >> 6));
                out += static_cast<char>(0x80 | (cp & 0x3F));
            } else if (cp < 0x10000) {
                out += static_cast<char>(0xE0 | (cp >> 12));
                out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
                out += static_cast<char>(0x80 | (cp & 0x3F));
            } else {
                out += static_cast<char>(0xF0 | (cp >> 18));
                out += static_cast<char>(0x80 | ((cp >> 12) & 0x3F));
                out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
                out += static_cast<char>(0x80 | (cp & 0x3F));
            }
        }
    } catch (...) {
        env->ReleaseStringChars(s, chars);
        throw;
    }
    env->ReleaseStringChars(s, chars);
    return true;
}

// The same whitespace trim the built-in chat templates apply to message contents.
std::string trim(const std::string &text) {
    const char *space = " \t\n\r\f\v";
    const size_t first = text.find_first_not_of(space);
    if (first == std::string::npos) return "";
    return text.substr(first, text.find_last_not_of(space) - first + 1);
}

bool applyTemplate(const llama_model *model, const std::string &system, const std::string &user, std::string &out) {
    const char *tmpl = llama_model_chat_template(model, nullptr);
    if (tmpl == nullptr) return false;
    const llama_chat_message messages[] = {{"system", system.c_str()}, {"user", user.c_str()}};
    std::vector<char> buf((system.size() + user.size()) * 2 + 256);
    int32_t n = llama_chat_apply_template(tmpl, messages, 2, true, buf.data(), static_cast<int32_t>(buf.size()));
    if (n > static_cast<int32_t>(buf.size())) {
        buf.resize(n);
        n = llama_chat_apply_template(tmpl, messages, 2, true, buf.data(), static_cast<int32_t>(buf.size()));
    }
    if (n < 0) return false;
    out.assign(buf.data(), n);
    return true;
}

// Appends the tokens of [text]. [parseSpecial] turns strings like "<end_of_turn>" into control
// tokens; that is right for the template, but never for what the user dictated.
bool tokenize(const llama_vocab *vocab, const std::string &text, bool addSpecial, bool parseSpecial, std::vector<llama_token> &out) {
    const auto len = static_cast<int32_t>(text.size());
    const int32_t probe = llama_tokenize(vocab, text.data(), len, nullptr, 0, addSpecial, parseSpecial);
    if (probe == 0) return true;
    if (probe > 0 || probe == INT32_MIN) return false;
    const size_t at = out.size();
    out.resize(at + static_cast<size_t>(-probe));
    if (llama_tokenize(vocab, text.data(), len, out.data() + at, -probe, addSpecial, parseSpecial) < 0) return false;
    return true;
}

// Template parts with special tokens, the dictated text as plain text.
bool promptTokens(const llama_model *model, const std::string &system, const std::string &user, std::vector<llama_token> &tokens) {
    std::string prompt;
    if (!applyTemplate(model, system, USER_MARK, prompt)) return false;
    const size_t mark = prompt.find(USER_MARK);
    if (mark == std::string::npos) return false;
    const llama_vocab *vocab = llama_model_get_vocab(model);
    return tokenize(vocab, prompt.substr(0, mark), true, true, tokens) &&
           tokenize(vocab, trim(user), false, false, tokens) &&
           tokenize(vocab, prompt.substr(mark + sizeof(USER_MARK) - 1), false, true, tokens);
}

Session *sessionOf(JNIEnv *env, jlong handle) {
    if (handle == 0) throwIllegalArgument(env, "no session");
    return reinterpret_cast<Session *>(handle);
}

int64_t nowUs() { return ggml_time_us(); }

int runCompletion(Session *s, const std::string &system, const std::string &user, jint maxTokens, jfloat temperature,
                  jint seed, std::vector<jlong> &stats, std::string &output, int64_t start) {
    llama_memory_t memory = llama_get_memory(s->ctx);
    const llama_vocab *vocab = llama_model_get_vocab(s->model);

    std::vector<llama_token> tokens;
    if (!promptTokens(s->model, system, user, tokens)) return STOP_ERROR;
    const auto nPrompt = static_cast<int32_t>(tokens.size());
    stats[STAT_PROMPT_TOKENS] = nPrompt;
    const int32_t nCtx = static_cast<int32_t>(llama_n_ctx(s->ctx));
    if (nPrompt == 0) return STOP_ERROR;
    if (nPrompt >= nCtx) return STOP_PROMPT_TOO_LONG;
    const int32_t budget = std::min<int32_t>(maxTokens, nCtx - nPrompt);
    if (s->cancelled()) return STOP_CANCELLED;

    // Reuse the shared start of the previous prompt. At least the last token is processed again,
    // because its logits are needed for the first answer token.
    int32_t reuse = 0;
    const int32_t limit = std::min<int32_t>(static_cast<int32_t>(s->cached.size()), nPrompt - 1);
    while (reuse < limit && s->cached[reuse] == tokens[reuse]) ++reuse;
    if (reuse == 0 || !llama_memory_seq_rm(memory, 0, reuse, -1)) {
        llama_memory_clear(memory, true);
        reuse = 0;
    }
    s->cached.clear();  // only valid again once the whole prompt is processed
    stats[STAT_CACHED_TOKENS] = reuse;

    // Prompt in chunks of n_batch; logits only for the very last prompt token.
    const int32_t nBatch = static_cast<int32_t>(llama_n_batch(s->ctx));
    for (int32_t at = reuse; at < nPrompt; at += nBatch) {
        const int32_t n = std::min(nBatch, nPrompt - at);
        llama_batch_ext_clear(s->batch);
        for (int32_t i = 0; i < n; ++i) {
            const int32_t idx = llama_batch_ext_add_token(s->batch, 0, tokens[at + i]);
            const llama_pos pos = at + i;
            llama_batch_ext_set_pos(s->batch, idx, &pos);
        }
        if (at + n == nPrompt) llama_batch_ext_set_output_logits(s->batch, n - 1, true);
        const int32_t ret = llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch);
        if (ret != 0 || s->cancelled()) {
            llama_memory_clear(memory, true);  // partly processed; start clean next time
            return ret == 2 || s->cancelled() ? STOP_CANCELLED : STOP_ERROR;
        }
    }
    s->cached = tokens;
    // maxTokens 0 only prepares the memory for a later prompt with the same start.
    if (budget <= 0) return STOP_MAX_TOKENS;

    struct SamplerDeleter {
        void operator()(llama_sampler *p) const { llama_sampler_free(p); }
    };
    std::unique_ptr<llama_sampler, SamplerDeleter> sampler(llama_sampler_chain_init(llama_sampler_chain_default_params()));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(static_cast<uint32_t>(seed)));

    llama_pos pos = nPrompt;
    for (int32_t generated = 0; generated < budget; ++generated) {
        const llama_token token = llama_sampler_sample(sampler.get(), s->ctx, -1);
        if (generated == 0) stats[STAT_FIRST_TOKEN_US] = nowUs() - start;
        if (llama_vocab_is_eog(vocab, token)) return STOP_END;
        char piece[256];
        const int32_t n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) output.append(piece, std::min<int32_t>(n, sizeof(piece)));
        stats[STAT_GENERATED_TOKENS] = generated + 1;
        if (s->cancelled()) return STOP_CANCELLED;
        if (generated + 1 == budget) break;

        llama_batch_ext_clear(s->batch);
        const int32_t idx = llama_batch_ext_add_token(s->batch, 0, token);
        llama_batch_ext_set_pos(s->batch, idx, &pos);
        llama_batch_ext_set_output_logits(s->batch, idx, true);
        ++pos;
        const int32_t ret = llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch);
        if (ret == 2 || s->cancelled()) return STOP_CANCELLED;
        if (ret != 0) return STOP_ERROR;
    }
    return STOP_MAX_TOKENS;
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_nativeBackendInit(JNIEnv *env, jobject) {
    return guarded(env, [&]() -> jstring {
        // Once per process, also when the provider and the lab load their first model at the same time.
        std::call_once(backendOnce, [] {
            llama_log_set(logToAndroid, nullptr);
            // The CPU backend ships as one module per feature level. Libraries inside the APK are found
            // by file name, so try them from the most capable down; ggml refuses those the CPU cannot run.
            static const char *variants[] = {
                    "libggml-cpu-android_armv9.2_2.so",
                    "libggml-cpu-android_armv9.2_1.so",
                    "libggml-cpu-android_armv9.0_1.so",
                    "libggml-cpu-android_armv8.6_1.so",
                    "libggml-cpu-android_armv8.2_2.so",
                    "libggml-cpu-android_armv8.2_1.so",
                    "libggml-cpu-android_armv8.0_1.so",
                    "libggml-cpu.so",  // x86_64 (emulator): a single module
            };
            for (const char *variant : variants) {
                if (ggml_backend_load(variant) != nullptr) {
                    cpuBackend = variant;
                    LOGI("CPU-Backend: %s", variant);
                    break;
                }
            }
            llama_backend_init();
        });
        return env->NewStringUTF(cpuBackend.c_str());
    }, [&]() -> jstring { return env->NewStringUTF(""); });  // Kotlin reports "no backend"
}

extern "C" JNIEXPORT jlong JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint nCtx, jint nThreads) {
    if (nCtx <= 0 || nCtx > MAX_CONTEXT) {
        throwIllegalArgument(env, "context size out of range");
        return 0;
    }
    if (nThreads <= 0 || nThreads > MAX_THREADS) {
        throwIllegalArgument(env, "thread count out of range");
        return 0;
    }
    std::string path;
    if (!toString(env, jpath, path)) return 0;

    return guarded(env, [&]() -> jlong {
        if (cpuBackend.empty()) return 0;
        auto *session = new Session();
        llama_model_params modelParams = llama_model_default_params();
        modelParams.n_gpu_layers = 0;
        session->model = llama_model_load_from_file(path.c_str(), modelParams);
        if (session->model == nullptr) {
            LOGE("Modell nicht ladbar");
            delete session;
            return 0;
        }

        llama_context_params ctxParams = llama_context_default_params();
        ctxParams.n_ctx = static_cast<uint32_t>(nCtx);
        ctxParams.n_batch = 512;
        ctxParams.n_ubatch = 512;
        ctxParams.n_threads = nThreads;
        ctxParams.n_threads_batch = nThreads;
        // Gemma 3 uses sliding-window attention; only a full-size cache can be cut back to a shared
        // prefix (llama_memory_seq_rm). Costs some memory at 4096 tokens, saves most of the prompt time.
        ctxParams.swa_full = true;
        session->ctx = llama_init_from_model(session->model, ctxParams);
        session->batch = session->ctx != nullptr ? llama_batch_ext_init(session->ctx) : nullptr;
        if (session->ctx == nullptr || session->batch == nullptr) {
            LOGE("Kontext nicht anlegbar");
            delete session;
            return 0;
        }
        llama_set_abort_callback(session->ctx, [](void *data) { return static_cast<Session *>(data)->cancelled(); }, session);
        return reinterpret_cast<jlong>(session);
    }, []() -> jlong { return 0; });  // Kotlin reports "could not be loaded"
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_nativeComplete(
        JNIEnv *env, jobject, jlong handle, jlong generation, jstring jsystem, jstring juser,
        jint maxTokens, jfloat temperature, jint seed, jlongArray jstats) {
    Session *s = sessionOf(env, handle);
    if (s == nullptr) return nullptr;
    if (generation <= 0) {
        throwIllegalArgument(env, "generation must be positive");
        return nullptr;
    }
    if (maxTokens < 0 || maxTokens > MAX_TOKENS) {
        throwIllegalArgument(env, "maxTokens out of range");
        return nullptr;
    }
    if (jstats == nullptr || env->GetArrayLength(jstats) < STAT_COUNT) {
        throwIllegalArgument(env, "stats array too small");
        return nullptr;
    }

    const int64_t start = nowUs();
    std::vector<jlong> stats(STAT_COUNT, 0);
    std::string output;
    s->running.store(generation);

    const int stop = guarded(env, [&]() -> int {
        std::string system, user;
        if (!toUtf8(env, jsystem, system) || !toUtf8(env, juser, user)) return -1;  // Java exception pending
        return runCompletion(s, system, user, maxTokens, temperature, seed, stats, output, start);
    }, [&]() -> int {
        llama_memory_clear(llama_get_memory(s->ctx), true);  // unknown state; start clean next time
        s->cached.clear();
        return STOP_ERROR;
    });
    if (stop < 0 || env->ExceptionCheck()) return nullptr;

    stats[STAT_STOP] = stop;
    stats[STAT_TOTAL_US] = nowUs() - start;
    env->SetLongArrayRegion(jstats, 0, STAT_COUNT, stats.data());
    if (env->ExceptionCheck()) return nullptr;
    const auto size = static_cast<jsize>(output.size());
    jbyteArray bytes = env->NewByteArray(size);
    if (bytes == nullptr) return nullptr;  // OutOfMemoryError is pending
    env->SetByteArrayRegion(bytes, 0, size, reinterpret_cast<const jbyte *>(output.data()));
    if (env->ExceptionCheck()) return nullptr;
    return bytes;
}

extern "C" JNIEXPORT void JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_nativeCancel(JNIEnv *env, jobject, jlong handle, jlong generation) {
    Session *s = sessionOf(env, handle);
    if (s == nullptr) return;
    int64_t seen = s->cancelledUpTo.load();
    while (seen < generation && !s->cancelledUpTo.compare_exchange_weak(seen, generation)) {
    }
}

extern "C" JNIEXPORT void JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_nativeFree(JNIEnv *env, jobject, jlong handle) {
    Session *s = sessionOf(env, handle);
    if (s == nullptr) return;
    guarded(env, [&]() -> int { delete s; return 0; }, []() -> int { return 0; });
}
