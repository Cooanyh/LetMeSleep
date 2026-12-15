package com.letmesleep.app.data.ai

data class AiProviderPreset(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val defaultModel: String,
    val isCustom: Boolean = false
)

object AiProviderPresets {
    val all: List<AiProviderPreset> = listOf(
        AiProviderPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-flash"),
        AiProviderPreset("qwen", "通义千问 (百炼)", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
        AiProviderPreset("siliconflow", "硅基流动 (SiliconFlow)", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-72B-Instruct"),
        AiProviderPreset("zhipu", "智谱清言 (GLM)", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
        AiProviderPreset("moonshot", "Kimi (Moonshot)", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
        AiProviderPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        AiProviderPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
        AiProviderPreset("custom", "自定义 (Custom)", "", "", isCustom = true)
    )

    fun matchByBaseUrl(baseUrl: String): AiProviderPreset {
        val norm = baseUrl.trim().trimEnd('/').lowercase()
        if (norm.isBlank()) return all.first()
        return all.firstOrNull { !it.isCustom && norm == it.baseUrl.lowercase() } ?: all.last()
    }
}
