package com.example.wechataifilter.model

import androidx.annotation.StringRes
import com.example.wechataifilter.R

/**
 * 支持的AI服务商类型
 */
enum class AIProviderType(val key: String) {
    CLAUDE("claude"),
    OPENAI("openai"),
    MOONSHOT("moonshot"),
    DEEPSEEK("deepseek"),
    ALI_QIANWEN("ali_qianwen"),
    BAIDU_WENXIN("baidu_wenxin"),
    CUSTOM("custom")
}

/**
 * AI服务商配置
 */
data class AIProvider(
    val type: AIProviderType,
    @StringRes val displayName: Int,
    val baseUrl: String,
    val defaultModel: String,
    val apiKeyPrefix: String = "",
    val apiKeyHint: String = "",
    val requiresVersionHeader: Boolean = false,
    val versionHeaderValue: String = "",
    val customHeaders: Map<String, String> = emptyMap(),
    val requestFormat: RequestFormat = RequestFormat.STANDARD
) {
    companion object {
        /**
         * 预定义的服务商配置模板
         */
        fun getProviders(): List<AIProvider> = listOf(
            // Claude (Anthropic)
            AIProvider(
                type = AIProviderType.CLAUDE,
                displayName = R.string.provider_claude,
                baseUrl = "https://api.anthropic.com/",
                defaultModel = "claude-3-5-sonnet-20241022",
                apiKeyPrefix = "sk-ant-api03-",
                apiKeyHint = "sk-ant-api03-...",
                requiresVersionHeader = true,
                versionHeaderValue = "2023-06-01",
                requestFormat = RequestFormat.ANTHROPIC
            ),

            // OpenAI (GPT)
            AIProvider(
                type = AIProviderType.OPENAI,
                displayName = R.string.provider_openai,
                baseUrl = "https://api.openai.com/v1/",
                defaultModel = "gpt-4o-mini",
                apiKeyPrefix = "sk-",
                apiKeyHint = "sk-...",
                requestFormat = RequestFormat.OPENAI
            ),

            // Moonshot (月之暗面)
            AIProvider(
                type = AIProviderType.MOONSHOT,
                displayName = R.string.provider_moonshot,
                baseUrl = "https://api.moonshot.cn/v1/",
                defaultModel = "moonshot-v1-8k",
                apiKeyPrefix = "sk-",
                apiKeyHint = "sk-...",
                requestFormat = RequestFormat.OPENAI_COMPATIBLE
            ),

            // DeepSeek
            AIProvider(
                type = AIProviderType.DEEPSEEK,
                displayName = R.string.provider_deepseek,
                baseUrl = "https://api.deepseek.com/v1/",
                defaultModel = "deepseek-chat",
                apiKeyPrefix = "sk-",
                apiKeyHint = "sk-...",
                requestFormat = RequestFormat.OPENAI_COMPATIBLE
            ),

            // 阿里云通义千问
            AIProvider(
                type = AIProviderType.ALI_QIANWEN,
                displayName = R.string.provider_ali,
                baseUrl = "https://dashscope.aliyuncs.com/api/v1/",
                defaultModel = "qwen-turbo",
                apiKeyPrefix = "sk-",
                apiKeyHint = "sk-...",
                customHeaders = mapOf("X-DashScope-SSE" to "disable"),
                requestFormat = RequestFormat.DASHSCOPE
            ),

            // 百度文心一言
            AIProvider(
                type = AIProviderType.BAIDU_WENXIN,
                displayName = R.string.provider_baidu,
                baseUrl = "https://aip.baidubce.com/rpc/2.0/ai_custom/v1/wenxinworkshop/chat/",
                defaultModel = "ernie-speed-128k",
                apiKeyHint = "在百度云控制台获取Access Token",
                requestFormat = RequestFormat.BAIDU
            ),

            // 自定义服务商
            AIProvider(
                type = AIProviderType.CUSTOM,
                displayName = R.string.provider_custom,
                baseUrl = "https://api.example.com/v1/",
                defaultModel = "model-name",
                apiKeyHint = "输入你的API Key",
                requestFormat = RequestFormat.OPENAI_COMPATIBLE
            )
        )

        fun getProvider(type: AIProviderType): AIProvider {
            return getProviders().find { it.type == type }
                ?: getProviders().first()
        }
    }
}

/**
 * 请求格式类型
 */
enum class RequestFormat {
    STANDARD,           // 标准格式
    ANTHROPIC,          // Claude API 格式
    OPENAI,             // OpenAI API 格式
    OPENAI_COMPATIBLE,  // OpenAI 兼容格式
    DASHSCOPE,          // 阿里云 DashScope
    BAIDU               // 百度 API 格式
}

/**
 * 用户AI配置
 */
data class AIConfig(
    val providerType: AIProviderType = AIProviderType.CLAUDE,
    val apiKey: String = "",
    val customBaseUrl: String = "",
    val customModel: String = "",
    val temperature: Float = 0.7f,
    val maxTokens: Int = 2000
) {
    fun getEffectiveBaseUrl(provider: AIProvider): String {
        return if (provider.type == AIProviderType.CUSTOM) customBaseUrl else provider.baseUrl
    }

    fun getEffectiveModel(provider: AIProvider): String {
        return if (provider.type == AIProviderType.CUSTOM && customModel.isNotBlank()) {
            customModel
        } else {
            provider.defaultModel
        }
    }
}
