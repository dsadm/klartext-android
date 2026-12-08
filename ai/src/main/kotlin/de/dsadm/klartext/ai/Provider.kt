package de.dsadm.klartext.ai

import kotlinx.serialization.Serializable

/** Which wire format a provider speaks. */
enum class ApiFamily { CHAT_COMPLETIONS, ANTHROPIC_MESSAGES, GEMINI, ON_DEVICE }

/**
 * A language model provider the user connects with their own key. Defaults live here and
 * only here; base URL and model stay editable in the settings.
 */
@Serializable
enum class ProviderKind(
    /** Product name; the app shows its own localized label for [OPENAI_COMPATIBLE]. */
    val displayName: String,
    val apiFamily: ApiFamily,
    val defaultBaseUrl: String,
    val defaultModel: String,
    /** Local servers such as Ollama run without a key. */
    val requiresKey: Boolean = true,
) {
    OPENAI("OpenAI", ApiFamily.CHAT_COMPLETIONS, "https://api.openai.com/v1", "gpt-6-luna"),
    ANTHROPIC("Anthropic (Claude)", ApiFamily.ANTHROPIC_MESSAGES, "https://api.anthropic.com/v1", "claude-opus-5-5"),
    GEMINI("Google Gemini", ApiFamily.GEMINI, "https://generativelanguage.googleapis.com/v1beta", "gemini-3.5-flash-lite"),
    MISTRAL("Mistral", ApiFamily.CHAT_COMPLETIONS, "https://api.mistral.ai/v1", "mistral-small-latest"),
    OPENROUTER("OpenRouter", ApiFamily.CHAT_COMPLETIONS, "https://openrouter.ai/api/v1", "openai/gpt-6-luna"),
    /** Any OpenAI-compatible server: Ollama, LM Studio, a company proxy. */
    OPENAI_COMPATIBLE("OpenAI-compatible", ApiFamily.CHAT_COMPLETIONS, "http://localhost:11434/v1", "llama3.2", requiresKey = false),
    /** Gemma on the phone ([OnDeviceModel]); no address, no key, nothing leaves the device. */
    ON_DEVICE("Auf dem Gerät", ApiFamily.ON_DEVICE, "", "Gemma 3 4B", requiresKey = false),
}

/** Which provider, at which address, with which model. Not secret; the key lives in [ProviderKeyStore]. */
@Serializable
data class ProviderConfig(
    val kind: ProviderKind,
    val baseUrl: String = kind.defaultBaseUrl,
    val model: String = kind.defaultModel,
)
