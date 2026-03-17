package com.example.wechataifilter.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import androidx.annotation.RequiresApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

/**
 * 无障碍截图帮助类
 * 直接移植 ScreenshotTile 的核心截图功能
 */
object AccessibilityScreenshotHelper {

    private const val TAG = "AccessibilityScreenshot"

    /**
     * 截图回调接口
     */
    interface ScreenshotCallback {
        fun onSuccess(bitmap: Bitmap)
        fun onFailure(errorCode: Int)
    }

    /**
     * 尝试使用无障碍服务截图（主入口方法）
     * 优先使用原生 API，失败后回退到全局操作
     *
     * @param useNative 是否使用原生 takeScreenshot API (Android 11+)
     * @param callback 回调
     * @return 是否成功触发截图
     */
    fun tryTakeScreenshot(
        useNative: Boolean = true,
        callback: ScreenshotCallback
    ): Boolean {
        val service = WeChatAccessibilityService.getInstance()
            ?: run {
                Log.e(TAG, "AccessibilityService not running")
                return false
            }

        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && useNative -> {
                Log.d(TAG, "Using native takeScreenshot API (Android 11+)")
                takeScreenshotNative(service, callback)
                true
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                Log.d(TAG, "Using global action screenshot (Android 9+)")
                takeScreenshotGlobalAction(service)
            }
            else -> {
                Log.w(TAG, "Android version too low for accessibility screenshot")
                false
            }
        }
    }

    /**
     * 使用原生 AccessibilityService.takeScreenshot() (Android 11+)
     * 这是能绕过 FLAG_SECURE 的核心方法
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun takeScreenshotNative(
        service: AccessibilityService,
        callback: ScreenshotCallback
    ) {
        Log.d(TAG, "Calling AccessibilityService.takeScreenshot()...")

        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            { r -> Thread(r).start() },  // 在后台线程执行回调
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    Log.d(TAG, "Screenshot captured successfully")

                    // 将 HardwareBuffer 转换为 Bitmap
                    val bitmap = Bitmap.wrapHardwareBuffer(
                        screenshot.hardwareBuffer,
                        screenshot.colorSpace
                    )?.copy(Bitmap.Config.ARGB_8888, false)

                    screenshot.hardwareBuffer.close()

                    if (bitmap != null) {
                        Log.d(TAG, "Bitmap created: ${bitmap.width}x${bitmap.height}")
                        Handler(Looper.getMainLooper()).post {
                            callback.onSuccess(bitmap)
                        }
                    } else {
                        Log.e(TAG, "Failed to wrap hardware buffer")
                        Handler(Looper.getMainLooper()).post {
                            callback.onFailure(-1)
                        }
                    }
                }

                override fun onFailure(errorCode: Int) {
                    Log.e(TAG, "Screenshot failed with error code: $errorCode")
                    Handler(Looper.getMainLooper()).post {
                        callback.onFailure(errorCode)
                    }
                }
            }
        )
    }

    /**
     * 使用 performGlobalAction 触发系统截图 (Android 9+)
     * 这会触发系统截图界面（类似电源键+音量下键）
     */
    private fun takeScreenshotGlobalAction(service: AccessibilityService): Boolean {
        Log.d(TAG, "Calling performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)...")
        return try {
            val result = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            Log.d(TAG, "Global action result: $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Global action failed", e)
            false
        }
    }

    /**
     * 协程版本的截图方法
     */
    @RequiresApi(Build.VERSION_CODES.R)
    suspend fun takeScreenshotAsync(): Result<Bitmap> = suspendCancellableCoroutine { continuation ->
        val service = WeChatAccessibilityService.getInstance()
        if (service == null) {
            continuation.resume(Result.failure(Exception("AccessibilityService not running")))
            return@suspendCancellableCoroutine
        }

        takeScreenshotNative(service, object : ScreenshotCallback {
            override fun onSuccess(bitmap: Bitmap) {
                continuation.resume(Result.success(bitmap)) {}
            }
            override fun onFailure(errorCode: Int) {
                continuation.resume(Result.failure(Exception("Screenshot failed: $errorCode"))) {}
            }
        })
    }

    /**
     * 消息数据类，包含文字和发信人信息
     */
    data class MessageInfo(
        val text: String,
        val isFromMe: Boolean = false,
        val confidence: Float = 1.0f
    )

    /**
     * 对 Bitmap 进行 OCR 识别，并判断发信人
     * 通过分析文字所在位置的气泡颜色来判断
     */
    suspend fun recognizeTextWithSender(bitmap: Bitmap): List<MessageInfo> {
        return try {
            val textRecognizer = TextRecognition.getClient(
                ChineseTextRecognizerOptions.Builder().build()
            )

            val image = InputImage.fromBitmap(bitmap, 0)

            suspendCancellableCoroutine { continuation ->
                textRecognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        val messages = mutableListOf<MessageInfo>()
                        val screenWidth = bitmap.width

                        visionText.textBlocks
                            .flatMap { it.lines }
                            .filter { it.text.length >= 2 && it.text.length <= 200 }
                            .forEach { line ->
                                val text = line.text
                                val boundingBox = line.boundingBox

                                // 判断发信人
                                val isFromMe = if (boundingBox != null) {
                                    analyzeSenderByPosition(bitmap, boundingBox, screenWidth)
                                } else {
                                    // 无法判断时，根据文字内容特征推断（如"你"通常是我说的）
                                    text.startsWith("我：") || text.startsWith("我 ")
                                }

                                messages.add(MessageInfo(text, isFromMe))
                                Log.d(TAG, "OCR: \"$text\" isFromMe=$isFromMe, box=$boundingBox")
                            }

                        continuation.resume(messages) {}
                    }
                    .addOnFailureListener { e ->
                        Log.e(TAG, "OCR failed", e)
                        continuation.resume(emptyList()) {}
                    }
            }
        } catch (e: Exception) {
            Log.e(TAG, "OCR exception", e)
            emptyList()
        }
    }

    /**
     * 分析发信人：根据文字位置和气泡颜色判断
     * 返回 true 表示"我"发送的（绿色气泡在右侧）
     */
    private fun analyzeSenderByPosition(bitmap: Bitmap, boundingBox: android.graphics.Rect, screenWidth: Int): Boolean {
        // 简单的位置启发式：右侧的文字更可能是"我"发的
        val centerX = (boundingBox.left + boundingBox.right) / 2
        val isOnRightSide = centerX > screenWidth * 0.5

        // 采样气泡背景色
        val bgColor = sampleBackgroundColor(bitmap, boundingBox)
        val isGreen = isGreenBubbleColor(bgColor)
        val isWhite = isWhiteBubbleColor(bgColor)

        Log.d(TAG, "Color analysis: centerX=$centerX, isRight=$isOnRightSide, " +
                "color=#${String.format("%06X", bgColor)}, isGreen=$isGreen, isWhite=$isWhite")

        // 如果检测到绿色，肯定是"我"发的
        if (isGreen) return true
        // 如果在右侧且不是白色（可能是绿色），也是我发的
        if (isOnRightSide && !isWhite) return true
        // 其他情况默认对方发的
        return false
    }

    /**
     * 采样文字后方区域的背景色
     */
    private fun sampleBackgroundColor(bitmap: Bitmap, boundingBox: android.graphics.Rect): Int {
        val centerX = (boundingBox.left + boundingBox.right) / 2
        val centerY = (boundingBox.top + boundingBox.bottom) / 2

        // 在文字中心稍微偏移的位置采样（避免采到文字本身）
        val samplePoints = listOf(
            Pair(centerX - 10, centerY),
            Pair(centerX + 10, centerY),
            Pair(centerX, centerY - 5),
            Pair(centerX, centerY + 5)
        )

        var r = 0
        var g = 0
        var b = 0
        var count = 0

        for ((x, y) in samplePoints) {
            if (x in 0 until bitmap.width && y in 0 until bitmap.height) {
                val pixel = bitmap.getPixel(x, y)
                r += android.graphics.Color.red(pixel)
                g += android.graphics.Color.green(pixel)
                b += android.graphics.Color.blue(pixel)
                count++
            }
        }

        return if (count > 0) {
            android.graphics.Color.rgb(r / count, g / count, b / count)
        } else {
            android.graphics.Color.WHITE
        }
    }

    /**
     * 判断是否为微信绿色气泡颜色
     * 微信绿色大致在 #95EC69 附近
     */
    private fun isGreenBubbleColor(color: Int): Boolean {
        val r = android.graphics.Color.red(color)
        val g = android.graphics.Color.green(color)
        val b = android.graphics.Color.blue(color)

        // 绿色分量明显大于红色和蓝色
        return g > 180 && g > r + 20 && g > b + 20 && r > 100 && r < 180
    }

    /**
     * 判断是否为白色/灰色气泡颜色
     */
    private fun isWhiteBubbleColor(color: Int): Boolean {
        val r = android.graphics.Color.red(color)
        val g = android.graphics.Color.green(color)
        val b = android.graphics.Color.blue(color)

        // 三色相近且都是高值（白色）或中值（灰色）
        val maxDiff = maxOf(r, g, b) - minOf(r, g, b)
        return maxDiff < 30 && r > 200  // 白色背景
    }

    /**
     * 简单的文字识别（兼容旧版，不带发信人信息）
     */
    suspend fun recognizeText(bitmap: Bitmap): List<String> {
        return recognizeTextWithSender(bitmap).map { it.text }
    }

    /**
     * 保存 Bitmap 到文件
     */
    fun saveBitmap(bitmap: Bitmap, filename: String, directory: File? = null): File? {
        return try {
            val dir = directory ?: File("/sdcard/MsgClear")
            dir.mkdirs()

            val file = File(dir, filename)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            Log.d(TAG, "Bitmap saved to: ${file.absolutePath}")
            file
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save bitmap", e)
            null
        }
    }

    /**
     * 检查是否支持无障碍截图
     */
    fun isSupported(): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                // Android 11+ 支持原生 takeScreenshot
                WeChatAccessibilityService.getInstance() != null
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                // Android 9+ 支持全局操作
                WeChatAccessibilityService.getInstance() != null
            }
            else -> false
        }
    }

    /**
     * 获取支持的截图方式描述
     */
    fun getSupportDescription(): String {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && WeChatAccessibilityService.getInstance() != null ->
                "原生无障碍截图 (Android 11+)"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && WeChatAccessibilityService.getInstance() != null ->
                "全局操作截图 (Android 9+)"
            else -> "不支持"
        }
    }
}
