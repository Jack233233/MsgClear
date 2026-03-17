package com.example.wechataifilter.api

import com.example.wechataifilter.model.*
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit

/**
 * 统一的AI API服务，支持多服务商
 */
class AIApiService {

    private val gson = Gson()
    private val client: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }
        OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 发送消息并获取AI分析结果
     */
    suspend fun analyzeMessage(
        config: AIConfig,
        message: WeChatMessage
    ): Result<MessageAnalysis> = withContext(Dispatchers.IO) {
        try {
            val provider = AIProvider.getProvider(config.providerType)
            val baseUrl = config.getEffectiveBaseUrl(provider)
            val model = config.getEffectiveModel(provider)

            val prompt = buildAnalysisPrompt(message)
            val requestBody = when (provider.requestFormat) {
                RequestFormat.ANTHROPIC -> buildAnthropicRequest(model, prompt)
                RequestFormat.OPENAI, RequestFormat.OPENAI_COMPATIBLE -> buildOpenAIRequest(model, prompt)
                RequestFormat.DASHSCOPE -> buildDashScopeRequest(model, prompt)
                RequestFormat.BAIDU -> buildBaiduRequest(prompt)
                else -> buildStandardRequest(model, prompt)
            }

            val url = buildUrl(provider, baseUrl)
            val request = buildRequest(provider, config.apiKey, url, requestBody)

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()
                ?: return@withContext Result.failure(Exception("Empty response"))

            if (!response.isSuccessful) {
                return@withContext Result.failure(Exception("API Error: ${response.code}"))
            }

            val analysis = parseResponse(provider, responseBody)
            Result.success(analysis)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun buildAnalysisPrompt(message: WeChatMessage): String {
        return """
            你是一个专业的微信消息分析助手。请分析以下聊天记录，理解对话上下文并判断价值。

            ## 消息来源
            ${if (message.isGroup && message.groupName != null) "群聊: ${message.groupName}" else "私聊: ${message.sender}"}

            ## 聊天记录（已按发信人标注）
            ${message.content}

            ## 分析要求
            1. 理解对话的完整上下文，区分"我"和"对方"的发言
            2. 判断对方的主要意图（询问、指令、分享、闲聊等）
            3. 评估是否需要回复，以及回复的紧急程度
            4. 考虑对话的语气和关系亲疏

            ## 输出格式
            请按以下JSON格式返回分析结果：
            {
                "valueLevel": "HIGH|MEDIUM|LOW",
                "summary": "一句话总结对话核心（包含双方主要观点）",
                "keyPoints": ["要点1", "要点2", "要点3"],
                "context": {
                    "myLastMessage": "我最后说了什么",
                    "theirMainPoint": "对方主要想表达什么",
                    "pendingQuestion": "对方是否有未回答的问题",
                    "relationship": "FORMAL|CASUAL|FRIENDLY|RESPECTFUL"
                },
                "replySuggestions": [
                    {
                        "content": "回复内容",
                        "tone": "FORMAL|FRIENDLY|CONCISE|DETAILED|HUMOROUS",
                        "description": "为什么这样回复",
                        "timing": "IMMEDIATE|WITHIN_HOUR|WHEN_FREE"
                    }
                ],
                "category": "WORK_TASK|MEETING|QUESTION|APPROVAL|INFO_SHARE|SOCIAL|GREETING|FOLLOW_UP|OTHER",
                "urgency": "URGENT|NORMAL|LOW",
                "sentiment": "POSITIVE|NEUTRAL|NEGATIVE|URGENT"
            }

            ## 判断标准

            ### 价值等级 (valueLevel)
            - HIGH: 对方明确提出需要回复的问题/请求、工作指令、紧急事项、 deadline相关
            - MEDIUM: 一般性工作沟通、信息分享、需要确认但不急
            - LOW: 纯闲聊、表情包、无实质内容的问候、已结束的话题

            ### 关系判断 (relationship)
            - FORMAL: 上级、客户、正式场合
            - CASUAL: 平级同事、熟人
            - FRIENDLY: 朋友、关系好的同事
            - RESPECTFUL: 长辈、重要人物

            ### 情绪判断 (sentiment)
            分析对方消息的整体情绪倾向

            请只返回JSON，不要有其他内容。
        """.trimIndent()
    }

    private fun buildAnthropicRequest(model: String, prompt: String): String {
        val json = JsonObject().apply {
            addProperty("model", model)
            addProperty("max_tokens", 2000)
            add("messages", gson.toJsonTree(listOf(
                mapOf("role" to "user", "content" to prompt)
            )))
        }
        return gson.toJson(json)
    }

    private fun buildOpenAIRequest(model: String, prompt: String): String {
        val json = JsonObject().apply {
            addProperty("model", model)
            addProperty("temperature", 0.7)
            addProperty("max_tokens", 2000)
            add("messages", gson.toJsonTree(listOf(
                mapOf("role" to "system", "content" to "你是一个微信消息分析助手"),
                mapOf("role" to "user", "content" to prompt)
            )))
        }
        return gson.toJson(json)
    }

    private fun buildDashScopeRequest(model: String, prompt: String): String {
        val json = JsonObject().apply {
            addProperty("model", model)
            add("input", gson.toJsonTree(mapOf(
                "messages" to listOf(
                    mapOf("role" to "system", "content" to "你是一个微信消息分析助手"),
                    mapOf("role" to "user", "content" to prompt)
                )
            )))
            add("parameters", gson.toJsonTree(mapOf(
                "result_format" to "message",
                "temperature" to 0.7,
                "max_tokens" to 2000
            )))
        }
        return gson.toJson(json)
    }

    private fun buildBaiduRequest(prompt: String): String {
        val json = JsonObject().apply {
            add("messages", gson.toJsonTree(listOf(
                mapOf("role" to "user", "content" to prompt)
            )))
            addProperty("temperature", 0.7)
            addProperty("max_output_tokens", 2000)
        }
        return gson.toJson(json)
    }

    private fun buildStandardRequest(model: String, prompt: String): String {
        return buildOpenAIRequest(model, prompt)
    }

    private fun buildUrl(provider: AIProvider, baseUrl: String): String {
        return when (provider.requestFormat) {
            RequestFormat.ANTHROPIC -> "${baseUrl}v1/messages"
            RequestFormat.OPENAI -> "${baseUrl}chat/completions"
            RequestFormat.DASHSCOPE -> "${baseUrl}services/aigc/text-generation/generation"
            RequestFormat.BAIDU -> baseUrl // 需要拼接access_token
            else -> "${baseUrl}chat/completions"
        }
    }

    private fun buildRequest(
        provider: AIProvider,
        apiKey: String,
        url: String,
        body: String
    ): Request {
        val requestBuilder = Request.Builder()
            .url(url)
            .post(body.toRequestBody("application/json".toMediaType()))

        // 添加认证头
        when (provider.requestFormat) {
            RequestFormat.ANTHROPIC -> {
                requestBuilder.addHeader("x-api-key", apiKey)
                requestBuilder.addHeader("anthropic-version", provider.versionHeaderValue)
            }
            else -> {
                requestBuilder.addHeader("Authorization", "Bearer $apiKey")
            }
        }

        // 添加自定义头
        provider.customHeaders.forEach { (key, value) ->
            requestBuilder.addHeader(key, value)
        }

        return requestBuilder.build()
    }

    private fun parseResponse(provider: AIProvider, responseBody: String): MessageAnalysis {
        return try {
            val json = gson.fromJson(responseBody, JsonObject::class.java)
            val content = extractContent(provider, json)
            val aiResult = gson.fromJson(extractJson(content), AIAnalysisResult::class.java)
            aiResult.toMessageAnalysis()
        } catch (e: Exception) {
            throw Exception("Failed to parse response: ${e.message}")
        }
    }

    private fun extractContent(provider: AIProvider, json: JsonObject): String {
        return when (provider.requestFormat) {
            RequestFormat.ANTHROPIC -> {
                json.getAsJsonArray("content")?.firstOrNull()
                    ?.asJsonObject?.get("text")?.asString ?: ""
            }
            RequestFormat.DASHSCOPE -> {
                json.getAsJsonObject("output")?.get("text")?.asString
                    ?: json.getAsJsonObject("output")?.getAsJsonArray("choices")
                        ?.firstOrNull()?.asJsonObject?.getAsJsonObject("message")
                        ?.get("content")?.asString ?: ""
            }
            else -> {
                // OpenAI compatible
                json.getAsJsonArray("choices")?.firstOrNull()
                    ?.asJsonObject?.getAsJsonObject("message")
                    ?.get("content")?.asString ?: ""
            }
        }
    }

    private fun extractJson(text: String): String {
        val codeBlockRegex = """```(?:json)?\s*([\s\S]*?)```""".toRegex()
        val match = codeBlockRegex.find(text)
        if (match != null) {
            return match.groupValues[1].trim()
        }
        val jsonStart = text.indexOf('{')
        val jsonEnd = text.lastIndexOf('}')
        if (jsonStart >= 0 && jsonEnd > jsonStart) {
            return text.substring(jsonStart, jsonEnd + 1)
        }
        return text.trim()
    }

    /**
     * 测试API连通性
     * @return Pair<Boolean, String> - 是否成功, 响应消息
     */
    suspend fun testConnection(config: AIConfig): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val provider = AIProvider.getProvider(config.providerType)
            val baseUrl = config.getEffectiveBaseUrl(provider)
            val model = config.getEffectiveModel(provider)

            // 简单的测试消息
            val testPrompt = "Hello, this is a connection test. Please respond with 'OK'."
            val requestBody = when (provider.requestFormat) {
                RequestFormat.ANTHROPIC -> buildAnthropicRequest(model, testPrompt)
                RequestFormat.OPENAI, RequestFormat.OPENAI_COMPATIBLE -> buildOpenAIRequest(model, testPrompt)
                RequestFormat.DASHSCOPE -> buildDashScopeRequest(model, testPrompt)
                RequestFormat.BAIDU -> buildBaiduRequest(testPrompt)
                else -> buildStandardRequest(model, testPrompt)
            }

            val url = buildUrl(provider, baseUrl)
            val request = buildRequest(provider, config.apiKey, url, requestBody)

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()

            if (response.isSuccessful) {
                // 尝试解析响应以验证格式正确
                val json = gson.fromJson(responseBody, JsonObject::class.java)
                val hasContent = when (provider.requestFormat) {
                    RequestFormat.ANTHROPIC -> json.has("content")
                    RequestFormat.DASHSCOPE -> json.has("output")
                    else -> json.has("choices")
                }

                if (hasContent) {
                    Pair(true, "连接成功! 服务商: ${provider.type.name}")
                } else {
                    Pair(false, "响应格式异常")
                }
            } else {
                val errorMsg = when (response.code) {
                    401 -> "API Key 无效"
                    403 -> "没有权限访问此API"
                    429 -> "请求过于频繁，请稍后再试"
                    500, 502, 503 -> "服务商服务器错误"
                    else -> "错误码: ${response.code}"
                }
                Pair(false, errorMsg)
            }
        } catch (e: Exception) {
            val errorMsg = when {
                e.message?.contains("UnknownHostException") == true -> "网络连接失败，请检查网络"
                e.message?.contains("SocketTimeoutException") == true -> "连接超时，请稍后重试"
                e.message?.contains("SSL") == true -> "SSL证书错误"
                else -> "连接失败: ${e.message}"
            }
            Pair(false, errorMsg)
        }
    }
}
