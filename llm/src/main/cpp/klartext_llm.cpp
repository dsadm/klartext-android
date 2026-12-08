// JNI bridge between de.dsadm.klartext.llm.LlamaBridge and llama.cpp.
// One Session per loaded model; Kotlin calls into it from one thread at a time.

#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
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

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    llama_batch_ext *batch = nullptr;
    std::atomic<bool> cancel{false};
    // Prompt tokens whose keys and values are in the context's memory, from position 0. The next
    // prompt only processes what comes after the part it shares with these (the fixed instruction).
    std::vector<llama_token> cached;
};

std::string cpuBackend;  // file name of the CPU backend module that was loaded

void logToAndroid(ggml_log_level level, const char *text, void *) {
    if (level >= GGML_LOG_LEVEL_WARN) {
        __android_log_print(level >= GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, LOG_TAG, "%s", text);
    }
}

std::string toString(JNIEnv *env, jstring s) {
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

// Java strings arrive as modified UTF-8 from GetStringUTFChars, which encodes characters outside
// the BMP (emojis) as surrogate pairs. Taking the UTF-16 chars and encoding them ourselves keeps
// the text real UTF-8 for the tokenizer.
std::string toUtf8(JNIEnv *env, jstring s) {
    const jsize len = env->GetStringLength(s);
    const jchar *chars = env->GetStringChars(s, nullptr);
    std::string out;
    out.reserve(len * 2);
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
    env->ReleaseStringChars(s, chars);
    return out;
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

int64_t nowUs() { return ggml_time_us(); }

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_backendInit(JNIEnv *env, jobject) {
    llama_log_set(logToAndroid, nullptr);
    // The CPU backend ships as one module per feature level. Libraries inside the APK are found by
    // file name, so try them from the most capable down; ggml refuses those the CPU cannot run.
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
    if (cpuBackend.empty()) {
        for (const char *variant : variants) {
            if (ggml_backend_load(variant) != nullptr) {
                cpuBackend = variant;
                LOGI("CPU-Backend: %s", variant);
                break;
            }
        }
        llama_backend_init();
    }
    return env->NewStringUTF(cpuBackend.c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_load(JNIEnv *env, jobject, jstring jpath, jint nCtx, jint nThreads) {
    if (cpuBackend.empty()) return 0;
    const std::string path = toString(env, jpath);

    llama_model_params modelParams = llama_model_default_params();
    modelParams.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file(path.c_str(), modelParams);
    if (model == nullptr) {
        LOGE("Modell nicht ladbar: %s", path.c_str());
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
    llama_context *ctx = llama_init_from_model(model, ctxParams);
    if (ctx == nullptr) {
        LOGE("Kontext nicht anlegbar");
        llama_model_free(model);
        return 0;
    }

    auto *session = new Session();
    session->model = model;
    session->ctx = ctx;
    session->batch = llama_batch_ext_init(ctx);
    llama_set_abort_callback(ctx, [](void *data) { return static_cast<Session *>(data)->cancel.load(); }, session);
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_complete(
        JNIEnv *env, jobject, jlong handle, jstring jsystem, jstring juser,
        jint maxTokens, jfloat temperature, jint seed, jlongArray jstats) {
    auto *s = reinterpret_cast<Session *>(handle);
    std::vector<jlong> stats(STAT_COUNT, 0);
    std::string output;
    const int64_t start = nowUs();
    auto finish = [&](int stop) -> jbyteArray {
        stats[STAT_STOP] = stop;
        stats[STAT_TOTAL_US] = nowUs() - start;
        env->SetLongArrayRegion(jstats, 0, STAT_COUNT, stats.data());
        jbyteArray bytes = env->NewByteArray(static_cast<jsize>(output.size()));
        env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(output.size()), reinterpret_cast<const jbyte *>(output.data()));
        return bytes;
    };

    s->cancel.store(false);
    llama_memory_t memory = llama_get_memory(s->ctx);
    const llama_vocab *vocab = llama_model_get_vocab(s->model);

    std::string prompt;
    if (!applyTemplate(s->model, toUtf8(env, jsystem), toUtf8(env, juser), prompt)) return finish(STOP_ERROR);

    const int32_t nPrompt = -llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), nullptr, 0, true, true);
    std::vector<llama_token> tokens(nPrompt);
    if (llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), tokens.data(), nPrompt, true, true) < 0) {
        return finish(STOP_ERROR);
    }
    stats[STAT_PROMPT_TOKENS] = nPrompt;
    const int32_t nCtx = static_cast<int32_t>(llama_n_ctx(s->ctx));
    if (nPrompt >= nCtx) return finish(STOP_PROMPT_TOO_LONG);
    const int32_t budget = std::min<int32_t>(maxTokens, nCtx - nPrompt);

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
        if (ret != 0 || s->cancel.load()) {
            llama_memory_clear(memory, true);  // partly processed; start clean next time
            return finish(ret == 2 || s->cancel.load() ? STOP_CANCELLED : STOP_ERROR);
        }
    }
    s->cached = tokens;
    // maxTokens 0 only prepares the memory for a later prompt with the same start.
    if (budget <= 0) return finish(STOP_MAX_TOKENS);

    llama_sampler_chain_params chainParams = llama_sampler_chain_default_params();
    llama_sampler *sampler = llama_sampler_chain_init(chainParams);
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(static_cast<uint32_t>(seed)));

    int stop = STOP_MAX_TOKENS;
    llama_pos pos = nPrompt;
    for (int32_t generated = 0; generated < budget; ++generated) {
        const llama_token token = llama_sampler_sample(sampler, s->ctx, -1);
        if (generated == 0) stats[STAT_FIRST_TOKEN_US] = nowUs() - start;
        if (llama_vocab_is_eog(vocab, token)) {
            stop = STOP_END;
            break;
        }
        char piece[256];
        const int32_t n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) output.append(piece, n);
        stats[STAT_GENERATED_TOKENS] = generated + 1;
        if (s->cancel.load()) {
            stop = STOP_CANCELLED;
            break;
        }
        if (generated + 1 == budget) break;

        llama_batch_ext_clear(s->batch);
        const int32_t idx = llama_batch_ext_add_token(s->batch, 0, token);
        llama_batch_ext_set_pos(s->batch, idx, &pos);
        llama_batch_ext_set_output_logits(s->batch, idx, true);
        ++pos;
        const int32_t ret = llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch);
        if (ret == 2 || s->cancel.load()) {
            stop = STOP_CANCELLED;
            break;
        }
        if (ret != 0) {
            stop = STOP_ERROR;
            break;
        }
    }
    llama_sampler_free(sampler);
    return finish(stop);
}

extern "C" JNIEXPORT void JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_cancel(JNIEnv *, jobject, jlong handle) {
    reinterpret_cast<Session *>(handle)->cancel.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_de_dsadm_klartext_llm_LlamaBridge_free(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    llama_batch_ext_free(s->batch);
    llama_free(s->ctx);
    llama_model_free(s->model);
    delete s;
}
