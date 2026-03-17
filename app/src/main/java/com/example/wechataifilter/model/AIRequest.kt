package com.example.wechataifilter.model

data class ClaudeRequest(
    val model: String = "claude-3-5-sonnet-20241022",
    val max_tokens: Int = 1024,
    val messages: List<Message>
) {
    data class Message(
        val role: String,
        val content: String
    )
}

data class ClaudeResponse(
    val id: String,
    val type: String,
    val role: String,
    val content: List<Content>,
    val model: String,
    val usage: Usage
) {
    data class Content(
        val type: String,
        val text: String
    )
    data class Usage(
        val input_tokens: Int,
        val output_tokens: Int
    )
}

// AI分析返回的结构化数据
data class AIAnalysisResult(
    val valueLevel: String,
    val summary: String,
    val keyPoints: List<String>,
    val context: AIContext? = null,
    val replySuggestions: List<AIReplySuggestion>,
    val category: String,
    val urgency: String,
    val sentiment: String? = null
) {
    data class AIContext(
        val myLastMessage: String?,
        val theirMainPoint: String?,
        val pendingQuestion: Boolean?,
        val relationship: String?
    )

    data class AIReplySuggestion(
        val content: String,
        val tone: String,
        val description: String,
        val timing: String? = null
    )

    fun toMessageAnalysis(): MessageAnalysis {
        return MessageAnalysis(
            valueLevel = ValueLevel.valueOf(valueLevel.uppercase()),
            summary = summary,
            keyPoints = keyPoints,
            context = context?.let {
                MessageContext(
                    myLastMessage = it.myLastMessage,
                    theirMainPoint = it.theirMainPoint,
                    pendingQuestion = it.pendingQuestion ?: false,
                    relationship = it.relationship?.let { r -> Relationship.valueOf(r.uppercase()) } ?: Relationship.CASUAL
                )
            },
            replySuggestions = replySuggestions.map {
                ReplySuggestion(
                    content = it.content,
                    tone = ReplyTone.valueOf(it.tone.uppercase()),
                    description = it.description,
                    timing = it.timing ?: ReplyTiming.WHEN_FREE
                )
            },
            category = MessageCategory.valueOf(category.uppercase()),
            urgency = UrgencyLevel.valueOf(urgency.uppercase()),
            sentiment = sentiment?.let { Sentiment.valueOf(it.uppercase()) } ?: Sentiment.NEUTRAL
        )
    }
}
