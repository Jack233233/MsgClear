package com.example.wechataifilter.util

import android.content.Context
import android.content.SharedPreferences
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

    // Clear all preferences
    fun clear() {
        prefs.edit().clear().apply()
    }
}
