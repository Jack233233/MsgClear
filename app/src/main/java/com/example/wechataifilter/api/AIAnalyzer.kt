package com.example.wechataifilter.api

import com.example.wechataifilter.model.AIAnalysisResult
import com.example.wechataifilter.model.ClaudeRequest
import com.example.wechataifilter.model.MessageAnalysis
import com.example.wechataifilter.model.WeChatMessage
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AIAnalyzer(private val apiKey: String) {

    private val api = ClaudeApi.create()
    private val gson = Gson()

    private val analysisPrompt = """
        你是一个专业的微信消息分析助手。请分析以下来自老板或同事的消息，判断其价值并提供处理建议。

        请按以下JSON格式返回分析结果：
        {
            "valueLevel": "HIGH|MEDIUM|LOW",
            "summary": "一句话总结消息核心内容",
            "keyPoints": ["要点1", "要点2"],
            "replySuggestions": [
                {
                    "content": "回复内容",
                    "tone": "FORMAL|FRIENDLY|CONCISE|DETAILED",
                    "description": "为什么这样回复"
                }
            ],
            "category": "WORK_TASK|MEETING|QUESTION|APPROVAL|INFO_SHARE|SOCIAL|GREETING|OTHER",
            "urgency": "URGENT|NORMAL|LOW"
        }

        判断标准：
        - HIGH: 明确的工作指令、紧急事项、需要立即回复的重要消息
        - MEDIUM: 一般性工作沟通、需要回复但不太紧急
        - LOW: 闲聊、表情包、无实质内容的问候

        请只返回JSON，不要有其他内容。
    """.trimIndent()

    suspend fun analyzeMessage(message: WeChatMessage): Result<MessageAnalysis> = withContext(Dispatchers.IO) {
        try {
            val context = buildString {
                appendLine("发送者: ${message.sender}")
                if (message.isGroup && message.groupName != null) {
                    appendLine("群聊: ${message.groupName}")
                }
                appendLine("消息内容: ${message.content}")
            }

            val request = ClaudeRequest(
                messages = listOf(
                    ClaudeRequest.Message(
                        role = "system",
                        content = analysisPrompt
                    ),
                    ClaudeRequest.Message(
                        role = "user",
                        content = context
                    )
                )
            )

            val response = api.sendMessage(apiKey = apiKey, request = request)

            val textContent = response.content.firstOrNull { it.type == "text" }?.text
                ?: return@withContext Result.failure(Exception("No text content in response"))

            // 提取JSON部分
            val json = extractJson(textContent)
            val analysisResult = gson.fromJson(json, AIAnalysisResult::class.java)

            Result.success(analysisResult.toMessageAnalysis())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun extractJson(text: String): String {
        // 尝试提取JSON代码块
        val codeBlockRegex = """```(?:json)?\s*([\s\S]*?)```""".toRegex()
        val match = codeBlockRegex.find(text)
        if (match != null) {
            return match.groupValues[1].trim()
        }

        // 如果没有代码块，尝试找到JSON对象
        val jsonStart = text.indexOf('{')
        val jsonEnd = text.lastIndexOf('}')
        if (jsonStart >= 0 && jsonEnd > jsonStart) {
            return text.substring(jsonStart, jsonEnd + 1)
        }

        return text.trim()
    }

    // 本地快速分析（无需API，用于紧急或离线场景）
    fun quickAnalyze(message: WeChatMessage): MessageAnalysis {
        val content = message.content.lowercase()

        // 关键词匹配
        val urgentKeywords = listOf("紧急", "马上", "立刻", "今天", "现在", "赶紧", "必须")
        val taskKeywords = listOf("做", "完成", "处理", "准备", "整理", "发送", "提交", "报告")
        val questionKeywords = listOf("?", "？", "吗", "怎么样", "如何", "什么")
        val greetingKeywords = listOf("早", "好", "哈哈", "谢谢", "辛苦了")

        val hasUrgent = urgentKeywords.any { content.contains(it) }
        val hasTask = taskKeywords.any { content.contains(it) }
        val hasQuestion = questionKeywords.any { content.contains(it) }
        val isGreeting = greetingKeywords.all { content.contains(it) } && content.length < 20

        return when {
            isGreeting -> createQuickAnalysis(
                valueLevel = com.example.wechataifilter.model.ValueLevel.LOW,
                category = com.example.wechataifilter.model.MessageCategory.GREETING,
                urgency = com.example.wechataifilter.model.UrgencyLevel.LOW,
                summary = "问候消息",
                replies = listOf("早", "好的", "嗯嗯")
            )
            hasUrgent || hasTask -> createQuickAnalysis(
                valueLevel = com.example.wechataifilter.model.ValueLevel.HIGH,
                category = if (hasQuestion) com.example.wechataifilter.model.MessageCategory.QUESTION else com.example.wechataifilter.model.MessageCategory.WORK_TASK,
                urgency = if (hasUrgent) com.example.wechataifilter.model.UrgencyLevel.URGENT else com.example.wechataifilter.model.UrgencyLevel.NORMAL,
                summary = if (hasTask) "工作任务" else "工作沟通",
                replies = listOf("好的，我这就处理", "收到，马上完成", "明白")
            )
            hasQuestion -> createQuickAnalysis(
                valueLevel = com.example.wechataifilter.model.ValueLevel.MEDIUM,
                category = com.example.wechataifilter.model.MessageCategory.QUESTION,
                urgency = com.example.wechataifilter.model.UrgencyLevel.NORMAL,
                summary = "提问",
                replies = listOf("好的，我查一下", "稍等，我确认后回复您")
            )
            else -> createQuickAnalysis(
                valueLevel = com.example.wechataifilter.model.ValueLevel.MEDIUM,
                category = com.example.wechataifilter.model.MessageCategory.INFO_SHARE,
                urgency = com.example.wechataifilter.model.UrgencyLevel.LOW,
                summary = "信息分享",
                replies = listOf("收到", "好的", "谢谢")
            )
        }
    }

    private fun createQuickAnalysis(
        valueLevel: com.example.wechataifilter.model.ValueLevel,
        category: com.example.wechataifilter.model.MessageCategory,
        urgency: com.example.wechataifilter.model.UrgencyLevel,
        summary: String,
        replies: List<String>
    ): MessageAnalysis {
        return MessageAnalysis(
            valueLevel = valueLevel,
            summary = summary,
            keyPoints = emptyList(),
            replySuggestions = replies.map {
                com.example.wechataifilter.model.ReplySuggestion(
                    content = it,
                    tone = com.example.wechataifilter.model.ReplyTone.CONCISE,
                    description = "快速回复"
                )
            },
            category = category,
            urgency = urgency
        )
    }
}
