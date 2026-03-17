package com.example.wechataifilter.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * OCR 截图服务 - 使用 MediaProjection 截图 + ML Kit OCR 识别
 */
class OcrCaptureService private constructor() {

    companion object {
        private const val TAG = "OcrCapture"
        private const val REQUEST_CODE_MEDIA_PROJECTION = 1001

        @Volatile
        private var instance: OcrCaptureService? = null

        fun getInstance(): OcrCaptureService {
            return instance ?: synchronized(this) {
                instance ?: OcrCaptureService().also { instance = it }
            }
        }

        fun requestPermission(activity: Activity) {
            val projectionManager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            activity.startActivityForResult(
                projectionManager.createScreenCaptureIntent(),
                REQUEST_CODE_MEDIA_PROJECTION
            )
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private val textRecognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())

    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0

    fun init(projection: MediaProjection, width: Int, height: Int, density: Int) {
        mediaProjection = projection
        screenWidth = width
        screenHeight = height
        screenDensity = density

        // Android 10+ requires registering a callback before creating VirtualDisplay
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.d(TAG, "MediaProjection stopped")
            }
        }, handler)

        Log.d(TAG, "OcrCaptureService initialized: ${width}x${height}, density=$density")
    }

    fun isInitialized(): Boolean = mediaProjection != null

    /**
     * 截取屏幕并执行 OCR 识别
     */
    suspend fun captureAndRecognize(): Result<List<String>> = withContext(Dispatchers.IO) {
        captureWithMediaProjection()
    }

    /**
     * 使用 MediaProjection 截图（受 FLAG_SECURE 限制）
     */
    private suspend fun captureWithMediaProjection(): Result<List<String>> {
        return try {
            val projection = mediaProjection
                ?: return Result.failure(Exception("MediaProjection not initialized"))

            // Create ImageReader
            val newImageReader = ImageReader.newInstance(
                screenWidth, screenHeight,
                PixelFormat.RGBA_8888, 2
            )
            imageReader = newImageReader

            // Create VirtualDisplay
            val newVirtualDisplay = projection.createVirtualDisplay(
                "OcrCapture",
                screenWidth, screenHeight, screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                newImageReader.surface, null, handler
            )
            virtualDisplay = newVirtualDisplay

            // Wait for a frame
            kotlinx.coroutines.delay(100)

            // Get image
            val image = newImageReader.acquireLatestImage()
                ?: return Result.failure(Exception("Failed to capture image"))

            // Convert to Bitmap
            val bitmap = imageToBitmap(image)
            image.close()

            // Save screenshot for debugging
            saveBitmapToFile(bitmap, "media_projection.png")

            // OCR
            val texts = recognizeText(bitmap)

            // Cleanup
            newVirtualDisplay.release()
            newImageReader.close()

            Result.success(texts)
        } catch (e: Exception) {
            Log.e(TAG, "MediaProjection capture failed", e)
            Result.failure(e)
        }
    }

    /**
     * 连续截图识别（用于滚动场景）
     */
    suspend fun captureMultipleScreens(maxScreens: Int = 20, onProgress: (Int, List<String>) -> Unit): List<String> {
        val allTexts = mutableListOf<String>()
        val uniqueTexts = mutableSetOf<String>()

        repeat(maxScreens) { index ->
            val result = captureAndRecognize()

            result.onSuccess { texts ->
                val newTexts = texts.filter { it !in uniqueTexts && isValidMessage(it) }
                uniqueTexts.addAll(newTexts)
                allTexts.addAll(newTexts)
                onProgress(index + 1, newTexts)
            }.onFailure { error ->
                Log.e(TAG, "Screen ${index + 1} capture failed: ${error.message}")
            }

            // Wait (caller handles scrolling)
            kotlinx.coroutines.delay(800)
        }

        return allTexts
    }

    private fun imageToBitmap(image: android.media.Image): Bitmap {
        val planes = image.planes
        val buffer = planes[0].buffer
        val pixelStride = planes[0].pixelStride
        val rowStride = planes[0].rowStride
        val rowPadding = rowStride - pixelStride * screenWidth

        val bitmap = Bitmap.createBitmap(
            screenWidth + rowPadding / pixelStride,
            screenHeight,
            Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)

        // Crop to actual screen size
        return if (rowPadding > 0) {
            Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
        } else {
            bitmap
        }
    }

    /**
     * Save Bitmap to file for debugging
     */
    private fun saveBitmapToFile(bitmap: Bitmap, filename: String) {
        try {
            val context = getApplicationContext()
            val dir = java.io.File(context.getExternalFilesDir(null), "MsgClear")
            if (!dir.exists()) {
                val created = dir.mkdirs()
                Log.d(TAG, "Directory created: $created, path: ${dir.absolutePath}")
            }
            val file = java.io.File(dir, filename)
            java.io.FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            Log.d(TAG, "Screenshot saved to: ${file.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save screenshot", e)
        }
    }

    /**
     * Get application context
     */
    private fun getApplicationContext(): Context {
        return try {
            val activityThread = Class.forName("android.app.ActivityThread")
            val currentApp = activityThread.getMethod("currentApplication").invoke(null)
            currentApp as Context
        } catch (e: Exception) {
            throw IllegalStateException("Failed to get application context", e)
        }
    }

    private suspend fun recognizeText(bitmap: Bitmap): List<String> =
        suspendCancellableCoroutine { continuation ->
            val image = InputImage.fromBitmap(bitmap, 0)

            textRecognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val texts = visionText.textBlocks
                        .flatMap { it.lines }
                        .map { it.text }
                        .filter { isValidMessage(it) }
                    continuation.resume(texts)
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Text recognition failed", e)
                    continuation.resume(emptyList())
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

    fun release() {
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        Log.d(TAG, "OcrCaptureService released")
    }
}
