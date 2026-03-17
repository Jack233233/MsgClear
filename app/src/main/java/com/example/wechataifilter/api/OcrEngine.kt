package com.example.wechataifilter.api

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import com.example.wechataifilter.util.PreferenceManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.TextRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.coroutines.resume

/**
 * OCR 引擎接口
 * 支持多种 OCR 实现：ML Kit（本地）、百度 API、腾讯 API
 */
interface OcrEngine {
    suspend fun initialize(): Boolean
    suspend fun recognize(bitmap: Bitmap): List<OcrResult>
    fun release()

    data class OcrResult(
        val text: String,
        val confidence: Float,
        val boundingBox: Rect?,
        val isFromMe: Boolean = false
    )
}

/**
 * OCR 引擎工厂
 */
object OcrEngineFactory {

    enum class EngineType {
        ML_KIT,           // Google ML Kit（默认）
        BAIDU_API,        // 百度 OCR API
        TENCENT_API,      // 腾讯 OCR API
        ALI_API           // 阿里 OCR API
    }

    fun create(context: Context, type: EngineType): OcrEngine {
        return when (type) {
            EngineType.ML_KIT -> MlKitOcrEngine()
            EngineType.BAIDU_API -> BaiduOcrEngine(context)
            EngineType.TENCENT_API -> TencentOcrEngine(context)
            EngineType.ALI_API -> AliOcrEngine(context)
        }
    }

    fun createFromPreference(context: Context): OcrEngine {
        val prefs = PreferenceManager(context)
        val type = prefs.getOcrEngineType()
        return create(context, type)
    }
}

/**
 * ML Kit OCR 引擎（当前实现）
 */
class MlKitOcrEngine : OcrEngine {

    private var textRecognizer: TextRecognizer? = null

    override suspend fun initialize(): Boolean {
        textRecognizer = TextRecognition.getClient(
            ChineseTextRecognizerOptions.Builder().build()
        )
        return true
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrEngine.OcrResult> =
        suspendCancellableCoroutine { continuation ->
            val recognizer = textRecognizer ?: run {
                continuation.resume(emptyList()) {}
                return@suspendCancellableCoroutine
            }

            val image = InputImage.fromBitmap(bitmap, 0)

            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val results = visionText.textBlocks
                        .flatMap { it.lines }
                        .map { line ->
                            OcrEngine.OcrResult(
                                text = line.text,
                                confidence = line.confidence,
                                boundingBox = line.boundingBox
                            )
                        }
                    continuation.resume(results) {}
                }
                .addOnFailureListener { e ->
                    Log.e("MlKitOcr", "OCR failed", e)
                    continuation.resume(emptyList()) {}
                }
        }

    override fun release() {
        textRecognizer?.close()
        textRecognizer = null
    }
}

/**
 * 百度 OCR API 引擎
 * 高精度中文识别，需要 API Key
 */
class BaiduOcrEngine(private val context: Context) : OcrEngine {

    private val TAG = "BaiduOcr"
    private var accessToken: String? = null
    private val prefs = PreferenceManager(context)
    private val client = OkHttpClient()

    companion object {
        const val TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token"
        // 使用高精度版 OCR API（accurate_basic）
        const val ACCURATE_OCR_URL = "https://aip.baidubce.com/rest/2.0/ocr/v1/accurate_basic"
    }

    override suspend fun initialize(): Boolean {
        return refreshToken()
    }

    private suspend fun refreshToken(): Boolean = withContext(Dispatchers.IO) {
        try {
            val apiKey = prefs.getBaiduApiKey()
            val secretKey = prefs.getBaiduSecretKey()

            if (apiKey.isBlank() || secretKey.isBlank()) {
                Log.e(TAG, "Baidu API Key not configured")
                return@withContext false
            }

            Log.d(TAG, "Refreshing access token...")

            val url = "$TOKEN_URL?grant_type=client_credentials&client_id=$apiKey&client_secret=$secretKey"
            val request = Request.Builder()
                .url(url)
                .post(RequestBody.create(null, "")) // POST with empty body
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.e(TAG, "Token request failed: ${response.code}")
                    return@withContext false
                }

                val json = JSONObject(response.body?.string() ?: "{}")
                accessToken = json.optString("access_token", null)
                val expiresIn = json.optInt("expires_in", 0)

                if (accessToken.isNullOrBlank()) {
                    Log.e(TAG, "No access_token in response: $json")
                    return@withContext false
                }

                Log.d(TAG, "Token obtained, expires in $expiresIn seconds")
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get token", e)
            false
        }
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrEngine.OcrResult> {
        if (accessToken == null && !refreshToken()) {
            Log.e(TAG, "Cannot recognize: no valid token")
            return emptyList()
        }

        return withContext(Dispatchers.IO) {
            try {
                // 1. Bitmap 转为 Base64
                val base64Image = bitmapToBase64(bitmap)
                Log.d(TAG, "Image base64 length: ${base64Image.length}")

                // 2. 构建请求
                val url = "$ACCURATE_OCR_URL?access_token=$accessToken"
                val mediaType = "application/x-www-form-urlencoded".toMediaType()
                val requestBody = "image=${URLEncoder.encode(base64Image, "UTF-8")}".toRequestBody(mediaType)

                val request = Request.Builder()
                    .url(url)
                    .post(requestBody)
                    .addHeader("Content-Type", "application/x-www-form-urlencoded")
                    .build()

                // 3. 发送请求
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.e(TAG, "OCR request failed: ${response.code}")
                        // Token 可能过期，尝试刷新一次
                        if (response.code == 401 || response.code == 403) {
                            accessToken = null
                            if (refreshToken()) {
                                return@withContext recognize(bitmap) // 递归重试一次
                            }
                        }
                        return@withContext emptyList()
                    }

                    val responseBody = response.body?.string() ?: "{}"
                    Log.d(TAG, "OCR response: ${responseBody.take(500)}...")

                    parseOcrResponse(responseBody)
                }
            } catch (e: Exception) {
                Log.e(TAG, "OCR recognition failed", e)
                emptyList()
            }
        }
    }

    /**
     * 解析百度 OCR 响应
     */
    private fun parseOcrResponse(jsonString: String): List<OcrEngine.OcrResult> {
        val results = mutableListOf<OcrEngine.OcrResult>()

        try {
            val json = JSONObject(jsonString)

            // 检查错误
            val errorCode = json.optString("error_code", "")
            if (errorCode.isNotBlank()) {
                val errorMsg = json.optString("error_msg", "Unknown error")
                Log.e(TAG, "Baidu OCR error: $errorCode - $errorMsg")
                return emptyList()
            }

            // 解析文字结果
            val wordsResult = json.optJSONArray("words_result") ?: return emptyList()

            for (i in 0 until wordsResult.length()) {
                val item = wordsResult.getJSONObject(i)
                val text = item.optString("words", "")
                val probability = item.optJSONObject("probability")
                val confidence = probability?.optDouble("average", 0.0)?.toFloat() ?: 0.9f

                // 解析位置信息
                val location = item.optJSONObject("location")
                val boundingBox = if (location != null) {
                    val left = location.optInt("left", 0)
                    val top = location.optInt("top", 0)
                    val width = location.optInt("width", 0)
                    val height = location.optInt("height", 0)
                    Rect(left, top, left + width, top + height)
                } else null

                if (text.isNotBlank()) {
                    results.add(OcrEngine.OcrResult(text, confidence, boundingBox))
                }
            }

            Log.d(TAG, "Parsed ${results.size} OCR results")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse OCR response", e)
        }

        return results
    }

    /**
     * Bitmap 转为 Base64 字符串
     */
    private fun bitmapToBase64(bitmap: Bitmap): String {
        val outputStream = java.io.ByteArrayOutputStream()
        // 压缩图片以减少传输大小（百度限制 4MB）
        var quality = 90
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, outputStream)

        // 如果还是太大，降低质量
        while (outputStream.size() > 3 * 1024 * 1024 && quality > 50) {
            outputStream.reset()
            quality -= 10
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, outputStream)
        }

        return android.util.Base64.encodeToString(outputStream.toByteArray(), android.util.Base64.NO_WRAP)
    }

    override fun release() {
        accessToken = null
    }
}

/**
 * 腾讯 OCR API 引擎
 */
class TencentOcrEngine(private val context: Context) : OcrEngine {

    private val TAG = "TencentOcr"
    private val prefs = PreferenceManager(context)

    companion object {
        const val OCR_URL = "https://ocr.tencentcloudapi.com"
    }

    override suspend fun initialize(): Boolean {
        val secretId = prefs.getTencentSecretId()
        val secretKey = prefs.getTencentSecretKey()

        if (secretId.isBlank() || secretKey.isBlank()) {
            Log.e(TAG, "Tencent API Key not configured")
            return false
        }

        return true
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrEngine.OcrResult> {
        // TODO: 实现腾讯 OCR API 调用
        return emptyList()
    }

    override fun release() {}
}

/**
 * 阿里 OCR API 引擎
 */
class AliOcrEngine(private val context: Context) : OcrEngine {

    private val TAG = "AliOcr"
    private val prefs = PreferenceManager(context)

    override suspend fun initialize(): Boolean {
        val apiKey = prefs.getAliApiKey()
        if (apiKey.isBlank()) {
            Log.e(TAG, "Ali API Key not configured")
            return false
        }
        return true
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrEngine.OcrResult> {
        // TODO: 实现阿里 OCR API 调用
        return emptyList()
    }

    override fun release() {}
}
