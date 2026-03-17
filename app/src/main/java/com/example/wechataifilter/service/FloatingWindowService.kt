package com.example.wechataifilter.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.wechataifilter.R
import com.example.wechataifilter.model.WeChatMessage
import com.example.wechataifilter.ui.MainActivity
import com.example.wechataifilter.util.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class FloatingWindowService : Service() {

    companion object {
        const val TAG = "FloatingWindow"
        const val CHANNEL_ID = "floating_window_channel"
        const val NOTIFICATION_ID = 2001

        @Volatile
        private var instance: FloatingWindowService? = null

        @Volatile
        var isRunning = false
            private set

        fun start(context: Context) {
            Log.d(TAG, "Starting FloatingWindowService...")
            val intent = Intent(context, FloatingWindowService::class.java)
            context.startService(intent)
        }

        fun stop(context: Context) {
            instance?.let {
                val intent = Intent(context, FloatingWindowService::class.java)
                context.stopService(intent)
            }
        }

        fun getInstance(): FloatingWindowService? = instance
    }

    private var windowManager: WindowManager? = null
    private lateinit var preferenceManager: PreferenceManager
    private var floatIconView: View? = null
    private var floatIconParams: WindowManager.LayoutParams? = null
    private var statusTextView: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Collection state
    private var isCollecting = false
    private var collectedMessages = mutableListOf<MessageWithSender>()
    private var screenshotCount = 0
    private val maxScreenshots = 20

    // Track recent texts for similarity-based deduplication
    private val recentTexts = ArrayDeque<String>(10)
    private val maxRecentTexts = 10

    /**
     * 消息数据类，包含内容和发信人
     */
    data class MessageWithSender(
        val text: String,
        val isFromMe: Boolean
    )

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "FloatingWindowService onCreate")
        instance = this
        isRunning = true
        preferenceManager = PreferenceManager(this)

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification())

        try {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            createFloatingIcon()
        } catch (e: Exception) {
            Log.e(TAG, "Error in onCreate", e)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "悬浮窗服务",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "保持悬浮窗服务运行"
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
            .setContentTitle("MsgClear 悬浮窗运行中")
            .setContentText("点击悬浮窗开始识别消息")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand")
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createFloatingIcon() {
        Log.d(TAG, "Creating floating icon...")

        if (!Settings.canDrawOverlays(this)) {
            Log.e(TAG, "Cannot create floating icon: overlay permission not granted")
            stopSelf()
            return
        }

        try {
            floatIconView = LayoutInflater.from(this).inflate(R.layout.floating_icon, null)
            statusTextView = floatIconView?.findViewById(R.id.tvStatus)
            updateStatusText("点击开始\n截屏识别")

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = 40
                y = 300
            }
            floatIconParams = params

            setupDragListener()

            windowManager?.addView(floatIconView, params)
            Log.d(TAG, "Floating icon added successfully")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to create floating icon", e)
            stopSelf()
        }
    }

    private fun setupDragListener() {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var isDragging = false
        var hasMoved = false

        floatIconView?.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = floatIconParams?.x ?: 0
                    initialY = floatIconParams?.y ?: 0
                    touchX = event.rawX
                    touchY = event.rawY
                    isDragging = false
                    hasMoved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()

                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) {
                        isDragging = true
                        hasMoved = true
                    }

                    if (isDragging) {
                        floatIconParams?.x = initialX - dx
                        floatIconParams?.y = initialY + dy

                        try {
                            windowManager?.updateViewLayout(view, floatIconParams)
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to update view layout", e)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!hasMoved) {
                        Log.d(TAG, "Float icon clicked, isCollecting=$isCollecting")
                        if (isCollecting) {
                            stopCollecting()
                        } else {
                            startCollecting()
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun startCollecting() {
        Log.d(TAG, "=== 开始收集界面文字 ===")
        isCollecting = true
        collectedMessages.clear()
        screenshotCount = 0
        updateStatusText("识别中...\n点击停止")

        serviceScope.launch {
            performCollectionLoop()
        }
    }

    private fun stopCollecting() {
        Log.d(TAG, "=== 停止截屏收集 ===")
        isCollecting = false
        updateStatusText("处理中...")
        analyzeCollectedTexts()
    }

    private suspend fun performCollectionLoop() {
        Log.d(TAG, "Starting collection loop using AccessibilityScreenshotHelper")

        if (!AccessibilityScreenshotHelper.isSupported()) {
            Log.e(TAG, "Accessibility screenshot not supported")
            withContext(Dispatchers.Main) {
                updateStatusText("不支持截图")
                isCollecting = false
                handler.postDelayed({
                    updateStatusText("点击开始\n截屏识别")
                }, 2000)
            }
            return
        }

        Log.d(TAG, "Screenshot support: ${AccessibilityScreenshotHelper.getSupportDescription()}")

        while (isCollecting && screenshotCount < maxScreenshots) {
            screenshotCount++
            Log.d(TAG, "=== 第 $screenshotCount 次收集 ===")

            // Hide floating window before screenshot
            withContext(Dispatchers.Main) {
                floatIconView?.visibility = View.INVISIBLE
            }
            delay(200)

            // Take screenshot using accessibility service
            var messages: List<AccessibilityScreenshotHelper.MessageInfo> = emptyList()

            try {
                val result = AccessibilityScreenshotHelper.takeScreenshotAsync()
                result.fold(
                    onSuccess = { bitmap ->
                        Log.d(TAG, "Screenshot success: ${bitmap.width}x${bitmap.height}")
                        // OCR recognition with sender identification
                        messages = AccessibilityScreenshotHelper.recognizeTextWithSender(this@FloatingWindowService, bitmap)
                        Log.d(TAG, "OCR found ${messages.size} messages with sender info")
                        // Recycle bitmap to free memory immediately
                        bitmap.recycle()
                    },
                    onFailure = { error ->
                        Log.e(TAG, "Screenshot failed: ${error.message}")
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "Screenshot exception", e)
            }

            // Show floating window
            withContext(Dispatchers.Main) {
                floatIconView?.visibility = View.VISIBLE
            }

            // Add recognized messages with deduplication
            messages.forEach { messageInfo ->
                if (isValidMessage(messageInfo.text) && !isSimilarToRecent(messageInfo.text)) {
                    addMessageWithDeduplication(messageInfo)
                    Log.d(TAG, "Added message: \"${messageInfo.text}\" fromMe=${messageInfo.isFromMe}")
                } else {
                    Log.d(TAG, "Skipped duplicate/similar: \"${messageInfo.text}\"")
                }
            }

            updateStatusText("已识别 ${collectedMessages.size} 条\n点击停止")

            // Wait before scrolling
            delay(300)

            // Perform scroll if not last iteration
            if (isCollecting && screenshotCount < maxScreenshots) {
                val scrolled = performScrollDown()
                if (!scrolled) {
                    Log.w(TAG, "Scroll failed, stopping collection")
                    break
                }
                // Wait longer for content to settle after scroll
                delay(1200)
            }
        }

        if (isCollecting) {
            withContext(Dispatchers.Main) {
                stopCollecting()
            }
        }
    }

    private fun performScrollDown(): Boolean {
        val service = WeChatAccessibilityService.getInstance()
        if (service == null) {
            Log.e(TAG, "Cannot scroll: AccessibilityService not available")
            return false
        }

        return try {
            val displayMetrics = resources.displayMetrics
            val screenWidth = displayMetrics.widthPixels
            val screenHeight = displayMetrics.heightPixels

            // Create swipe gesture from bottom to top (scroll down)
            // Start from 60% of screen height, end at 40% of screen height (smaller distance)
            val startX = screenWidth / 2f
            val startY = screenHeight * 0.6f
            val endX = screenWidth / 2f
            val endY = screenHeight * 0.4f

            Log.d(TAG, "Performing swipe gesture: ($startX, $startY) -> ($endX, $endY)")

            val path = Path().apply {
                moveTo(startX, startY)
                lineTo(endX, endY)
            }

            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
                .build()

            val result = service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    Log.d(TAG, "Swipe gesture completed")
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.w(TAG, "Swipe gesture cancelled")
                }
            }, null)

            Log.d(TAG, "Dispatch gesture result: $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error performing scroll gesture", e)
            false
        }
    }

    private fun isValidMessage(text: String): Boolean {
        return text.length >= 2 &&
                text.length <= 500 &&
                !text.contains("微信") &&
                !text.contains("WeChat") &&
                !text.contains("QQ") &&
                !text.contains("返回") &&
                !text.contains("发送") &&
                !text.matches(Regex("^\\d{1,2}:\\d{2}$")) &&
                !text.matches(Regex("^\\d+$"))
    }

    private fun isSimilarToRecent(text: String): Boolean {
        val normalizedText = text.replace(Regex("\\s"), "")
        for (recent in recentTexts) {
            val normalizedRecent = recent.replace(Regex("\\s"), "")
            if (normalizedText == normalizedRecent) {
                return true
            }
            if (calculateSimilarity(normalizedText, normalizedRecent) > 0.7) {
                return true
            }
        }
        return false
    }

    private fun calculateSimilarity(s1: String, s2: String): Double {
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        val set1 = s1.toSet()
        val set2 = s2.toSet()
        val intersection = set1.intersect(set2).size.toDouble()
        val union = set1.union(set2).size.toDouble()
        return if (union == 0.0) 0.0 else intersection / union
    }

    private fun addMessageWithDeduplication(messageInfo: AccessibilityScreenshotHelper.MessageInfo) {
        if (messageInfo.text in collectedMessages.map { it.text }) return

        collectedMessages.add(MessageWithSender(messageInfo.text, messageInfo.isFromMe))
        recentTexts.addLast(messageInfo.text)
        if (recentTexts.size > maxRecentTexts) {
            recentTexts.removeFirst()
        }
    }

    private fun analyzeCollectedTexts() {
        if (collectedMessages.isEmpty()) {
            Log.w(TAG, "没有收集到任何消息")
            updateStatusText("未识别到文字")
            handler.postDelayed({
                updateStatusText("点击开始\n截屏识别")
            }, 2000)
            return
        }

        Log.d(TAG, "=== 分析 ${collectedMessages.size} 条消息 ===")

        // Build formatted content with sender info
        val formattedMessages = collectedMessages.mapIndexed { index, msg ->
            val sender = if (msg.isFromMe) "我" else "对方"
            "$sender: ${msg.text}"
        }

        val combinedContent = formattedMessages.joinToString("\n")
        val myCount = collectedMessages.count { it.isFromMe }
        val otherCount = collectedMessages.size - myCount

        val message = WeChatMessage(
            sender = "聊天汇总",
            content = "共识别到${collectedMessages.size}条消息（我: $myCount 条, 对方: $otherCount 条）:\n$combinedContent",
            isGroup = true
        )

        updateStatusText("AI分析中...")

        serviceScope.launch {
            try {
                val originalCallback = WeChatAccessibilityService.onAnalysisComplete
                WeChatAccessibilityService.onAnalysisComplete = { analyzedMessage ->
                    originalCallback?.invoke(analyzedMessage)
                    WeChatAccessibilityService.onAnalysisComplete = originalCallback

                    handler.post {
                        updateStatusText("分析完成")
                        handler.postDelayed({
                            updateStatusText("点击开始\n截屏识别")
                        }, 2000)
                    }
                }

                WeChatAccessibilityService.getInstance()?.processMessage(message)

            } catch (e: Exception) {
                Log.e(TAG, "Analysis failed", e)
                updateStatusText("分析失败")
                handler.postDelayed({
                    updateStatusText("点击开始\n截屏识别")
                }, 2000)
            }
        }
    }

    private fun updateStatusText(text: String) {
        handler.post {
            statusTextView?.text = text
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "FloatingWindowService onDestroy")
        instance = null
        isRunning = false
        isCollecting = false

        floatIconView?.let {
            try {
                windowManager?.removeView(it)
            } catch (e: Exception) {
                // Ignore
            }
        }
    }
}
