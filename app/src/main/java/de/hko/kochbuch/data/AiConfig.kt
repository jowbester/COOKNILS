package de.hko.kochbuch.data

/** Anbieter für die KI-Erkennung. */
enum class AiProvider(
    val id: String,
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val keyHint: String,
) {
    ANTHROPIC("anthropic", "Anthropic (Claude)", "https://api.anthropic.com/v1", "claude-sonnet-5-5", "console.anthropic.com"),
    OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "anthropic/claude-sonnet-5.5", "openrouter.ai/keys"),
    OPENAI_COMPATIBLE("openai", "OpenAI-kompatibel (eigene URL)", "https://api.openai.com/v1", "", "z. B. OpenAI, Mistral, Groq, Ollama"),
    ;

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: ANTHROPIC
    }
}

data class AiConfig(
    val provider: AiProvider,
    val apiKey: String,
    val model: String,
    val baseUrl: String,
) {
    val effectiveModel get() = model.ifBlank { provider.defaultModel }
    val effectiveBaseUrl get() = baseUrl.ifBlank { provider.defaultBaseUrl }.trimEnd('/')
}
