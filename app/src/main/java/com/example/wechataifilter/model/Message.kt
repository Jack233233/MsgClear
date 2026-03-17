package com.example.wechataifilter.model

import java.util.UUID

data class WeChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: String,
    val content: String,
    val isGroup: Boolean = false,
    val groupName: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    var analysis: MessageAnalysis? = null
)

data class MessageAnalysis(
    val valueLevel: ValueLevel,
    val summary: String,
    val keyPoints: List<String>,
    val context: MessageContext? = null,
    val replySuggestions: List<ReplySuggestion>,
    val category: MessageCategory,
    val urgency: UrgencyLevel,
    val sentiment: Sentiment = Sentiment.NEUTRAL
)

enum class ValueLevel {
    HIGH,    // 重要：工作指令、紧急事项、重要通知
    MEDIUM,  // 中等：一般工作沟通、需要回复的消息
    LOW      // 低价值：闲聊、表情包、无意义消息
}

enum class MessageCategory {
    WORK_TASK,      // 工作任务
    MEETING,        // 会议相关
    QUESTION,       // 提问
    APPROVAL,       // 审批请求
    INFO_SHARE,     // 信息共享
    SOCIAL,         // 社交闲聊
    GREETING,       // 问候
    FOLLOW_UP,      // 跟进事项
    OTHER           // 其他
}

enum class UrgencyLevel {
    URGENT,     // 需立即处理
    NORMAL,     // 正常处理
    LOW         // 可延后
}

data class ReplyTiming(
    val value: String
) {
    companion object {
        const val IMMEDIATE = "IMMEDIATE"
        const val WITHIN_HOUR = "WITHIN_HOUR"
        const val WHEN_FREE = "WHEN_FREE"
    }
}

data class MessageContext(
    val myLastMessage: String?,
    val theirMainPoint: String?,
    val pendingQuestion: Boolean,
    val relationship: Relationship
)

data class ReplySuggestion(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val tone: ReplyTone,
    val description: String,
    val timing: String = ReplyTiming.WHEN_FREE  // IMMEDIATE, WITHIN_HOUR, WHEN_FREE
)

enum class ReplyTone {
    FORMAL,     // 正式
    FRIENDLY,   // 友好
    CONCISE,    // 简洁
    DETAILED,   // 详细
    HUMOROUS    // 幽默
}

enum class Relationship {
    FORMAL,     // 正式（上级、客户）
    CASUAL,     // 随意（平级同事、熟人）
    FRIENDLY,   // 友好（朋友）
    RESPECTFUL  // 尊敬（长辈、重要人物）
}

enum class Sentiment {
    POSITIVE,   // 积极
    NEUTRAL,    // 中性
    NEGATIVE,   // 消极
    URGENT      // 紧急
}

data class FilterConfig(
    val apiKey: String,
    val minValueLevel: ValueLevel = ValueLevel.MEDIUM,
    val autoFilterLowValue: Boolean = true,
    val enableFloatingWindow: Boolean = true,
    val notificationSound: Boolean = false,
    val keywords: List<String> = emptyList()
)
