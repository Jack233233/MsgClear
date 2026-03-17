package com.example.wechataifilter.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import androidx.annotation.RequiresApi
import com.example.wechataifilter.api.OcrEngine
import com.example.wechataifilter.api.OcrEngineFactory
import com.example.wechataifilter.util.PreferenceManager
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
     * 支持多种 OCR 引擎（ML Kit、百度、腾讯等）
     *
     * @param context 用于获取 OCR 引擎配置
     * @param bitmap 要识别的图片
     */
    suspend fun recognizeTextWithSender(context: Context, bitmap: Bitmap): List<MessageInfo> {
        return try {
            val prefs = PreferenceManager(context)
            val engineType = prefs.getOcrEngineType()

            Log.d(TAG, "Using OCR engine: $engineType")

            // 创建并初始化 OCR 引擎
            val ocrEngine = OcrEngineFactory.create(context, engineType)

            if (!ocrEngine.initialize()) {
                Log.e(TAG, "Failed to initialize OCR engine: $engineType")
                // 回退到 ML Kit（使用无 Context 版本）
                return recognizeTextWithSender(bitmap)
            }

            // 使用选定的引擎进行识别
            val results = ocrEngine.recognize(bitmap)
            ocrEngine.release()

            val screenWidth = bitmap.width

            results
                .filter { it.text.length >= 2 && it.text.length <= 200 }
                .map { result ->
                    Log.d(TAG, "Processing result: text='${result.text}', box=${result.boundingBox}")

                    val isFromMe = if (result.boundingBox != null) {
                        analyzeSenderByPosition(bitmap, result.boundingBox, screenWidth)
                    } else {
                        Log.w(TAG, "No boundingBox for text: ${result.text}")
                        result.text.startsWith("我：") || result.text.startsWith("我 ")
                    }

                    MessageInfo(result.text, isFromMe, result.confidence)
                        .also { Log.d(TAG, "Final: \"${result.text}\" -> isFromMe=$isFromMe") }
                }

        } catch (e: Exception) {
            Log.e(TAG, "OCR exception", e)
            emptyList()
        }
    }

    /**
     * 兼容旧版（不带 Context），默认使用 ML Kit
     */
    suspend fun recognizeTextWithSender(bitmap: Bitmap): List<MessageInfo> {
        return try {
            val textRecognizer = com.google.mlkit.vision.text.TextRecognition.getClient(
                com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions.Builder().build()
            )

            val image = com.google.mlkit.vision.common.InputImage.fromBitmap(bitmap, 0)

            suspendCancellableCoroutine { continuation ->
                textRecognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        val messages = mutableListOf<MessageInfo>()
                        val screenWidth = bitmap.width

                        visionText.textBlocks
                            .flatMap { it.lines }
                            .filter { line -> line.text.length >= 2 && line.text.length <= 200 }
                            .forEach { line ->
                                val text = line.text
                                val boundingBox = line.boundingBox

                                val isFromMe = if (boundingBox != null) {
                                    analyzeSenderByPosition(bitmap, boundingBox, screenWidth)
                                } else {
                                    text.startsWith("我：") || text.startsWith("我 ")
                                }

                                messages.add(MessageInfo(text, isFromMe, line.confidence))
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

        Log.d(TAG, " analyzeSender: box=$boundingBox, screenWidth=$screenWidth, centerX=$centerX, isOnRightSide=$isOnRightSide")

        // 采样气泡背景色
        val bgColor = sampleBackgroundColor(bitmap, boundingBox)
        val isGreen = isGreenBubbleColor(bgColor)
        val isWhite = isWhiteBubbleColor(bgColor)

        Log.d(TAG, "Color analysis: color=#${String.format("%06X", bgColor)}, isGreen=$isGreen, isWhite=$isWhite")

        // 如果检测到绿色，肯定是"我"发的
        if (isGreen) {
            Log.d(TAG, "-> Detected GREEN bubble, isFromMe=true")
            return true
        }
        // 如果在右侧且不是白色（可能是绿色），也是我发的
        if (isOnRightSide && !isWhite) {
            Log.d(TAG, "-> On right side and not white, isFromMe=true")
            return true
        }
        // 其他情况默认对方发的
        Log.d(TAG, "-> Default to isFromMe=false")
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
     * 微信绿色大致在 #95EC69 附近，但可能有变化
     */
    private fun isGreenBubbleColor(color: Int): Boolean {
        val r = android.graphics.Color.red(color)
        val g = android.graphics.Color.green(color)
        val b = android.graphics.Color.blue(color)

        // 放宽条件：绿色明显占优即可
        // 微信绿色特征：G 明显大于 R 和 B，R 中等，B 较低
        val isGreenDominant = g > r + 15 && g > b + 30
        val hasModerateRed = r > 80 && r < 200  // 红色不能太高也不能太低
        val hasLowBlue = b < 150

        val result = isGreenDominant && hasModerateRed && hasLowBlue
        Log.v(TAG, "isGreenCheck: RGB($r,$g,$b) -> isGreenDominant=$isGreenDominant, hasModerateRed=$hasModerateRed, hasLowBlue=$hasLowBlue, result=$result")
        return result
    }

    /**
     * 判断是否为白色/灰色气泡颜色
     */
    private fun isWhiteBubbleColor(color: Int): Boolean {
        val r = android.graphics.Color.red(color)
        val g = android.graphics.Color.green(color)
        val b = android.graphics.Color.blue(color)

        // 放宽白色检测：三色相近即可，不一定是纯白
        val maxDiff = maxOf(r, g, b) - minOf(r, g, b)
        val isLight = r > 180 && g > 180 && b > 180  // 浅色背景

        val result = maxDiff < 40 && isLight
        Log.v(TAG, "isWhiteCheck: RGB($r,$g,$b) maxDiff=$maxDiff -> $result")
        return result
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
