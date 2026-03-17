package com.example.wechataifilter.util

import android.content.Context
import android.content.SharedPreferences
import com.example.wechataifilter.api.OcrEngineFactory
import com.example.wechataifilter.model.AIConfig
import com.example.wechataifilter.model.AIProviderType
import com.example.wechataifilter.model.ValueLevel
import com.google.gson.Gson

class PreferenceManager(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val gson = Gson()

    companion object {
        private const val PREFS_NAME = "msgclear_prefs"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_AI_CONFIG = "ai_config"
        private const val KEY_CUSTOM_URL = "custom_url"
        private const val KEY_CUSTOM_MODEL = "custom_model"
        private const val KEY_MIN_VALUE_LEVEL = "min_value_level"
        private const val KEY_FLOATING_WINDOW = "floating_window"
        private const val KEY_NOTIFICATION_SOUND = "notification_sound"
        private const val KEY_EXTRACTION_MODE = "extraction_mode"

        // OCR 引擎配置
        private const val KEY_OCR_ENGINE = "ocr_engine"
        private const val KEY_BAIDU_API_KEY = "baidu_api_key"
        private const val KEY_BAIDU_SECRET_KEY = "baidu_secret_key"
        private const val KEY_TENCENT_SECRET_ID = "tencent_secret_id"
        private const val KEY_TENCENT_SECRET_KEY = "tencent_secret_key"
        private const val KEY_ALI_API_KEY = "ali_api_key"
    }

    // Extraction Mode: "accessibility" or "ocr"
    fun setExtractionMode(mode: String) {
        prefs.edit().putString(KEY_EXTRACTION_MODE, mode).apply()
    }

    fun getExtractionMode(): String {
        return prefs.getString(KEY_EXTRACTION_MODE, "accessibility") ?: "accessibility"
    }

    // AI Configuration
    fun saveAIConfig(config: AIConfig) {
        prefs.edit().putString(KEY_AI_CONFIG, gson.toJson(config)).apply()
    }

    fun getAIConfig(): AIConfig {
        val json = prefs.getString(KEY_AI_CONFIG, null)
        return if (json != null) {
            gson.fromJson(json, AIConfig::class.java)
        } else {
            AIConfig() // 默认配置
        }
    }

    fun saveApiKey(apiKey: String) {
        prefs.edit().putString(KEY_API_KEY, apiKey).apply()
    }

    fun getApiKey(): String {
        return prefs.getString(KEY_API_KEY, "") ?: ""
    }

    fun saveAIProvider(providerType: AIProviderType) {
        prefs.edit().putString(KEY_AI_PROVIDER, providerType.key).apply()
    }

    fun getAIProvider(): AIProviderType {
        val key = prefs.getString(KEY_AI_PROVIDER, AIProviderType.CLAUDE.key)
        return AIProviderType.values().find { it.key == key } ?: AIProviderType.CLAUDE
    }

    fun saveCustomUrl(url: String) {
        prefs.edit().putString(KEY_CUSTOM_URL, url).apply()
    }

    fun getCustomUrl(): String {
        return prefs.getString(KEY_CUSTOM_URL, "") ?: ""
    }

    fun saveCustomModel(model: String) {
        prefs.edit().putString(KEY_CUSTOM_MODEL, model).apply()
    }

    fun getCustomModel(): String {
        return prefs.getString(KEY_CUSTOM_MODEL, "") ?: ""
    }

    // Filter Settings
    fun setMinValueLevel(level: ValueLevel) {
        prefs.edit().putInt(KEY_MIN_VALUE_LEVEL, level.ordinal).apply()
    }

    fun getMinValueLevel(): ValueLevel {
        val ordinal = prefs.getInt(KEY_MIN_VALUE_LEVEL, ValueLevel.MEDIUM.ordinal)
        return ValueLevel.values().getOrElse(ordinal) { ValueLevel.MEDIUM }
    }

    // Feature Toggles
    fun setFloatingWindowEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FLOATING_WINDOW, enabled).apply()
    }

    fun isFloatingWindowEnabled(): Boolean {
        return prefs.getBoolean(KEY_FLOATING_WINDOW, true)
    }

    fun setNotificationSound(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATION_SOUND, enabled).apply()
    }

    fun isNotificationSoundEnabled(): Boolean {
        return prefs.getBoolean(KEY_NOTIFICATION_SOUND, false)
    }

    // OCR Engine Configuration
    fun setOcrEngineType(type: OcrEngineFactory.EngineType) {
        prefs.edit().putString(KEY_OCR_ENGINE, type.name).apply()
    }

    fun getOcrEngineType(): OcrEngineFactory.EngineType {
        val name = prefs.getString(KEY_OCR_ENGINE, OcrEngineFactory.EngineType.BAIDU_API.name)
        return try {
            OcrEngineFactory.EngineType.valueOf(name ?: "BAIDU_API")
        } catch (e: IllegalArgumentException) {
            OcrEngineFactory.EngineType.BAIDU_API
        }
    }

    // Baidu OCR API Keys
    fun setBaiduApiKey(key: String) {
        prefs.edit().putString(KEY_BAIDU_API_KEY, key).apply()
    }

    fun getBaiduApiKey(): String {
        return prefs.getString(KEY_BAIDU_API_KEY, "eZAR1KpMufxvxgfQv24wiC7P") ?: ""
    }

    fun setBaiduSecretKey(key: String) {
        prefs.edit().putString(KEY_BAIDU_SECRET_KEY, key).apply()
    }

    fun getBaiduSecretKey(): String {
        return prefs.getString(KEY_BAIDU_SECRET_KEY, "2xHO4iGiCsxIkmD2jyH83PAPhLhDAqu2") ?: ""
    }

    // Tencent OCR API Keys
    fun setTencentSecretId(id: String) {
        prefs.edit().putString(KEY_TENCENT_SECRET_ID, id).apply()
    }

    fun getTencentSecretId(): String {
        return prefs.getString(KEY_TENCENT_SECRET_ID, "") ?: ""
    }

    fun setTencentSecretKey(key: String) {
        prefs.edit().putString(KEY_TENCENT_SECRET_KEY, key).apply()
    }

    fun getTencentSecretKey(): String {
        return prefs.getString(KEY_TENCENT_SECRET_KEY, "") ?: ""
    }

    // Ali OCR API Key
    fun setAliApiKey(key: String) {
        prefs.edit().putString(KEY_ALI_API_KEY, key).apply()
    }

    fun getAliApiKey(): String {
        return prefs.getString(KEY_ALI_API_KEY, "") ?: ""
    }

    // Clear all preferences
    fun clear() {
        prefs.edit().clear().apply()
    }
}
