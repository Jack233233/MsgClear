package com.example.wechataifilter.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import androidx.annotation.RequiresApi
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import com.example.wechataifilter.R
import com.example.wechataifilter.api.AIApiService
import com.example.wechataifilter.model.WeChatMessage
import com.example.wechataifilter.ui.MainActivity
import com.example.wechataifilter.util.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class WeChatAccessibilityService : AccessibilityService() {

    companion object {
        const val TAG = "WeChatAccessibility"
        const val CHANNEL_ID = "wechat_filter_channel"
        const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning = false
            private set

        // Callback for analysis completion
        var onAnalysisComplete: ((WeChatMessage) -> Unit)? = null

        @Volatile
        private var instance: WeChatAccessibilityService? = null

        @Volatile
        private var isCollectingMode = false

        fun getInstance(): WeChatAccessibilityService? = instance

        fun getCurrentRootNode(): AccessibilityNodeInfo? {
            return instance?.rootInActiveWindow
        }

        fun startCollectingMode() {
            isCollectingMode = true
            Log.e(TAG, "=== 进入消息收集模式 ===")
        }

        fun stopCollectingMode() {
            isCollectingMode = false
            Log.e(TAG, "=== 退出消息收集模式 ===")
        }

        fun analyzeMessage(message: WeChatMessage) {
            instance?.processMessage(message)
        }

        // Screenshot callback listener
        private var screenshotCallback: ScreenshotCallback? = null

        interface ScreenshotCallback {
            fun onSuccess(bitmap: Bitmap)
            fun onFailure(error: String)
        }

        fun setScreenshotCallback(callback: ScreenshotCallback?) {
            screenshotCallback = callback
        }

        /**
         * Check if native accessibility screenshot is available (Android 11+)
         */
        fun isNativeScreenshotAvailable(): Boolean {
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && instance != null
        }

        /**
         * Check if global action screenshot is available (Android 9+)
         */
        fun isGlobalActionScreenshotAvailable(): Boolean {
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && instance != null
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var preferenceManager: PreferenceManager
    private val aiService = AIApiService()

    private val handler = Handler(Looper.getMainLooper())
    private var lastMessage = ""
    private var lastMessageTime = 0L
    private val messageDebounceTime = 500L

    override fun onCreate() {
        super.onCreate()
        instance = this
        preferenceManager = PreferenceManager(this)
        createNotificationChannel()
        Log.e(TAG, "Service onCreate")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
        Log.e(TAG, "===== Accessibility Service Connected =====")
        Log.e(TAG, "Service configured with packageNames: ${serviceInfo.packageNames?.contentToString()}")

        startForeground(NOTIFICATION_ID, createNotification())

        serviceInfo = serviceInfo.apply {
            flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            notificationTimeout = 100
        }

        Log.e(TAG, "Service configured with packageNames: ${serviceInfo.packageNames?.contentToString()}")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val packageName = event.packageName?.toString() ?: "unknown"
        val eventType = event.eventType
        val className = event.className?.toString() ?: "unknown"

        // 只处理微信的事件
        if (packageName != "com.tencent.mm") {
            return
        }

        // 如果是收集模式，不处理常规事件
        if (isCollectingMode) {
            return
        }

        Log.e(TAG, "WECHAT Event: type=${getEventTypeName(eventType)}, class=$className")

        when (eventType) {
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                handleNotification(event)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (className.contains("Chat")) {
                    analyzeCurrentScreen(event.source)
                }
            }
        }
    }

    private fun getEventTypeName(eventType: Int): String {
        return when (eventType) {
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> "NOTIFICATION"
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "CONTENT_CHANGED"
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "STATE_CHANGED"
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "CLICKED"
            else -> "OTHER($eventType)"
        }
    }

    private fun handleNotification(event: AccessibilityEvent) {
        val parcelableData = event.parcelableData
        if (parcelableData is Notification) {
            val notification = parcelableData
            val ticker = notification.tickerText?.toString()

            Log.e(TAG, "Notification ticker: $ticker")

            if (ticker.isNullOrEmpty()) return

            parseNotificationContent(ticker)?.let { message ->
                Log.e(TAG, "Parsed message from notification: ${message.sender}: ${message.content}")
                processMessage(message)
            }
        }
    }

    private fun analyzeCurrentScreen(rootNode: AccessibilityNodeInfo?) {
        rootNode ?: return

        // 简化处理：从屏幕中提取所有可能的文本作为消息
        val texts = mutableListOf<String>()
        extractAllTexts(rootNode, texts, maxDepth = 8)

        if (texts.isNotEmpty()) {
            val latestContent = texts.last()
            if (isNewMessage(latestContent) && latestContent.length > 2) {
                val message = WeChatMessage(
                    sender = "微信消息",
                    content = latestContent,
                    isGroup = false
                )
                Log.e(TAG, "New message from screen: $latestContent")
                processMessage(message)
            }
        }
    }

    private fun extractAllTexts(node: AccessibilityNodeInfo, result: MutableList<String>, maxDepth: Int, currentDepth: Int = 0) {
        if (currentDepth > maxDepth) return

        val text = node.text?.toString()
        if (!text.isNullOrEmpty() &&
            text.length in 2..200 &&
            !text.contains("微信") &&
            !text.contains("WeChat") &&
            text !in result
        ) {
            result.add(text)
        }

        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child ->
                extractAllTexts(child, result, maxDepth, currentDepth + 1)
            }
        }
    }

    private fun isNewMessage(content: String): Boolean {
        val currentTime = System.currentTimeMillis()
        if (content == lastMessage && currentTime - lastMessageTime < messageDebounceTime * 3) {
            return false
        }
        lastMessage = content
        lastMessageTime = currentTime
        return true
    }

    private fun parseNotificationContent(ticker: String): WeChatMessage? {
        Log.e(TAG, "Parsing notification: $ticker")

        return when {
            ticker.contains(": ") -> {
                val parts = ticker.split(": ", limit = 2)
                if (parts.size == 2) {
                    val senderPart = parts[0]
                    val content = parts[1]

                    if (senderPart.contains("微信") || senderPart.contains("WeChat")) {
                        return null
                    }

                    val isGroup = senderPart.contains("(") && senderPart.contains(")")
                    val sender = if (isGroup) {
                        senderPart.substringAfterLast(": ").trim()
                    } else {
                        senderPart
                    }

                    WeChatMessage(
                        sender = sender,
                        content = content,
                        isGroup = isGroup
                    )
                } else null
            }
            else -> null
        }
    }

    fun processMessage(message: WeChatMessage) {
        Log.e(TAG, "===== Processing message =====")
        Log.e(TAG, "From: ${message.sender}")
        Log.e(TAG, "Content: ${message.content.take(100)}...")
        Log.e(TAG, "IsGroup: ${message.isGroup}")

        val config = preferenceManager.getAIConfig()
        if (config.apiKey.isEmpty()) {
            Log.e(TAG, "API Key not set, skipping AI analysis")
            return
        }

        serviceScope.launch {
            try {
                Log.e(TAG, "Sending to AI for analysis...")
                val result = aiService.analyzeMessage(config, message)

                result.fold(
                    onSuccess = { analysis ->
                        Log.e(TAG, "AI analysis successful: ${analysis.summary}")
                        message.analysis = analysis
                        withContext(Dispatchers.Main) {
                            showMessageToUser(message)
                        }
                    },
                    onFailure = { error ->
                        Log.e(TAG, "AI analysis failed: ${error.message}")
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "AI analysis exception", e)
            }
        }
    }

    private fun showMessageToUser(message: WeChatMessage) {
        val analysis = message.analysis ?: return

        Log.e(TAG, "Showing message to user: ${analysis.summary}")

        // 触发回调（用于FloatingWindowService收集模式）
        onAnalysisComplete?.invoke(message)

        // 过滤低价值消息
        val minLevel = preferenceManager.getMinValueLevel()
        if (shouldFilter(analysis.valueLevel, minLevel)) {
            Log.e(TAG, "Filtered low value message from ${message.sender}")
            return
        }

        // 发送通知
        sendImportantNotification(message)
    }

    private fun shouldFilter(level: com.example.wechataifilter.model.ValueLevel, minLevel: com.example.wechataifilter.model.ValueLevel): Boolean {
        return when (minLevel) {
            com.example.wechataifilter.model.ValueLevel.HIGH -> level != com.example.wechataifilter.model.ValueLevel.HIGH
            com.example.wechataifilter.model.ValueLevel.MEDIUM -> level == com.example.wechataifilter.model.ValueLevel.LOW
            com.example.wechataifilter.model.ValueLevel.LOW -> false
        }
    }

    private fun sendImportantNotification(message: WeChatMessage) {
        val analysis = message.analysis ?: return

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("message_id", message.id)
        }

        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("${message.sender} - ${analysis.summary}")
            .setContentText(message.content.take(50))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(message.id.hashCode(), notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "微信消息过滤",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "显示AI分析后的重要微信消息"
            }

            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MsgClear 运行中")
            .setContentText("点击悬浮窗可收集并分析消息")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onInterrupt() {
        Log.e(TAG, "Accessibility Service Interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        instance = null
        screenshotCallback = null
        FloatingWindowService.stop(this)
        Log.e(TAG, "===== Accessibility Service Destroyed =====")
    }

    // ============================================
    // Native Accessibility Screenshot Methods
    // Based on ScreenshotTile implementation
    // ============================================

    /**
     * Take screenshot using AccessibilityService.takeScreenshot() (Android 11+)
     * This bypasses FLAG_SECURE on most devices
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun takeScreenshotNative(callback: ScreenshotCallback) {
        Log.d(TAG, "Taking screenshot using native AccessibilityService API")

        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                { r -> Thread(r).start() },
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val bitmap = Bitmap.wrapHardwareBuffer(
                            screenshot.hardwareBuffer,
                            screenshot.colorSpace
                        )?.copy(Bitmap.Config.ARGB_8888, false)
                        screenshot.hardwareBuffer.close()

                        if (bitmap != null) {
                            Log.d(TAG, "Screenshot success: ${bitmap.width}x${bitmap.height}")
                            Handler(Looper.getMainLooper()).post {
                                callback.onSuccess(bitmap)
                            }
                        } else {
                            Log.e(TAG, "Bitmap is null after screenshot")
                            Handler(Looper.getMainLooper()).post {
                                callback.onFailure("Failed to wrap hardware buffer")
                            }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        val errorMsg = "Screenshot failed with error code: $errorCode"
                        Log.e(TAG, errorMsg)
                        Handler(Looper.getMainLooper()).post {
                            callback.onFailure(errorMsg)
                        }
                    }
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Exception taking screenshot", e)
            callback.onFailure("Exception: ${e.message}")
        }
    }

    /**
     * Take screenshot using performGlobalAction (Android 9+)
     * This triggers the system screenshot (like Power + Volume Down)
     * May bypass FLAG_SECURE on some devices
     */
    fun takeScreenshotGlobalAction(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return false
        }
        Log.d(TAG, "Taking screenshot using GLOBAL_ACTION_TAKE_SCREENSHOT")
        return try {
            val result = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            Log.d(TAG, "Global action result: $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Failed to perform global action", e)
            false
        }
    }

    /**
     * Suspend version of takeScreenshotNative for coroutines
     */
    @RequiresApi(Build.VERSION_CODES.R)
    suspend fun takeScreenshotNativeAsync(): Result<Bitmap> = suspendCancellableCoroutine { continuation ->
        takeScreenshotNative(object : ScreenshotCallback {
            override fun onSuccess(bitmap: Bitmap) {
                continuation.resume(Result.success(bitmap))
            }
            override fun onFailure(error: String) {
                continuation.resume(Result.failure(Exception(error)))
            }
        })
    }
}
