package com.example.wechataifilter.ui

import android.app.Activity
import android.content.ClipData
import android.util.Log
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.wechataifilter.R
import com.example.wechataifilter.api.AIApiService
import com.example.wechataifilter.databinding.ActivityMainBinding
import com.example.wechataifilter.model.*
import com.example.wechataifilter.service.FloatingWindowService
import com.example.wechataifilter.service.WeChatAccessibilityService
import com.example.wechataifilter.util.PreferenceManager
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var messageAdapter: MessageHistoryAdapter

    private val messages = mutableListOf<WeChatMessage>()
    private var currentProvider: AIProvider = AIProvider.getProvider(AIProviderType.CLAUDE)
    private val aiService = AIApiService()

    private var isFloatingWindowActive = false
    private var pendingOpenFloatingWindow = false

    // MediaProjection request for OCR mode
    private val MEDIA_PROJECTION_REQUEST_CODE = 1001

    private val providerChips by lazy {
        mapOf(
            AIProviderType.CLAUDE to binding.chipClaude,
            AIProviderType.OPENAI to binding.chipOpenAI,
            AIProviderType.MOONSHOT to binding.chipMoonshot,
            AIProviderType.DEEPSEEK to binding.chipDeepSeek,
            AIProviderType.ALI_QIANWEN to binding.chipAli,
            AIProviderType.BAIDU_WENXIN to binding.chipBaidu,
            AIProviderType.CUSTOM to binding.chipCustom
        )
    }

    // Overlay permission launcher
    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this) && pendingOpenFloatingWindow) {
            pendingOpenFloatingWindow = false
            openFloatingWindow()
        }
        updateFloatingWindowButtonState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferenceManager = PreferenceManager(this)

        setupProviderSelection()
        setupUI()
        setupRecyclerView()
        updateServiceStatus()
        setupFloatingWindowCallback()
    }

    private fun setupProviderSelection() {
        val config = preferenceManager.getAIConfig()
        currentProvider = AIProvider.getProvider(config.providerType)

        // Set Provider Chip selection
        providerChips.forEach { (type, chip) ->
            chip.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    currentProvider = AIProvider.getProvider(type)
                    updateProviderUI()
                }
            }
        }

        // Select saved provider
        providerChips[config.providerType]?.isChecked = true

        // Custom URL
        binding.etCustomUrl.setText(preferenceManager.getCustomUrl())

        // Model selection
        updateModelSpinner()
    }

    private fun updateProviderUI() {
        // Show/hide custom URL
        binding.layoutCustomUrl.visibility = if (currentProvider.type == AIProviderType.CUSTOM) {
            View.VISIBLE
        } else {
            View.GONE
        }

        // Update API Key hint
        binding.etApiKey.hint = currentProvider.apiKeyHint

        // Update Model selection
        updateModelSpinner()
    }

    private fun updateModelSpinner() {
        val models = when (currentProvider.type) {
            AIProviderType.CLAUDE -> listOf(
                "claude-3-5-sonnet-20241022",
                "claude-3-5-haiku-20241022",
                "claude-3-opus-20240229"
            )
            AIProviderType.OPENAI -> listOf(
                "gpt-4o-mini",
                "gpt-4o",
                "gpt-4-turbo",
                "gpt-3.5-turbo"
            )
            AIProviderType.MOONSHOT -> listOf(
                "moonshot-v1-8k",
                "moonshot-v1-32k",
                "moonshot-v1-128k"
            )
            AIProviderType.DEEPSEEK -> listOf(
                "deepseek-chat",
                "deepseek-coder",
                "deepseek-reasoner"
            )
            AIProviderType.ALI_QIANWEN -> listOf(
                "qwen-turbo",
                "qwen-plus",
                "qwen-max"
            )
            AIProviderType.BAIDU_WENXIN -> listOf(
                "ernie-speed-128k",
                "ernie-lite-8k",
                "ernie-tiny-8k"
            )
            AIProviderType.CUSTOM -> listOf("custom")
        }

        val adapter = ArrayAdapter(this, R.layout.item_dropdown, models)
        binding.spinnerModel.setAdapter(adapter)
        binding.spinnerModel.setText(currentProvider.defaultModel, false)
    }

    private fun setupUI() {
        // Service status card click
        binding.cardServiceStatus.setOnClickListener {
            openAccessibilitySettings()
        }

        binding.btnEnableService.setOnClickListener {
            openAccessibilitySettings()
        }

        // Load saved API Key
        binding.etApiKey.setText(preferenceManager.getApiKey())

        // Save configuration
        binding.btnSaveApiKey.setOnClickListener {
            saveAIConfig()
        }

        // Test connection
        binding.btnTestConnection.setOnClickListener {
            testAPIConnection()
        }

        // Floating window button click
        binding.btnOpenFloatingWindow.setOnClickListener {
            if (isFloatingWindowActive) {
                closeFloatingWindow()
            } else {
                openFloatingWindow()
            }
        }

        // Filter level selection
        val filterLevels = arrayOf("仅重要", "重要和中等", "全部显示")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, filterLevels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerFilterLevel.adapter = adapter
        binding.spinnerFilterLevel.setSelection(preferenceManager.getMinValueLevel().ordinal)
        binding.spinnerFilterLevel.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                preferenceManager.setMinValueLevel(ValueLevel.values()[position])
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        // Clear history button
        binding.btnClearHistory.setOnClickListener {
            showClearHistoryDialog()
        }

        // Help button
        binding.btnHelp.setOnClickListener {
            showHelpDialog()
        }

        // Test button
        binding.btnTest.setOnClickListener {
            runTest()
        }

        // Initialize Provider UI
        updateProviderUI()
        updateFloatingWindowButtonState()
    }

    private fun openFloatingWindow() {
        // Check overlay permission first
        if (!Settings.canDrawOverlays(this)) {
            pendingOpenFloatingWindow = true
            requestOverlayPermission()
            return
        }

        // Check API configuration
        val config = preferenceManager.getAIConfig()
        if (config.apiKey.isEmpty()) {
            Toast.makeText(this, "请先配置API Key", Toast.LENGTH_SHORT).show()
            return
        }

        pendingOpenFloatingWindow = false

        // Check extraction mode
        val useOcrMode = preferenceManager.getExtractionMode() == "ocr"

        if (useOcrMode) {
            // OCR mode: use MediaProjection
            val ocrService = com.example.wechataifilter.service.OcrCaptureService.getInstance()
            if (!ocrService.isInitialized()) {
                val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
                startActivityForResult(projectionManager.createScreenCaptureIntent(), MEDIA_PROJECTION_REQUEST_CODE)
            } else {
                startFloatingWindowService()
            }
            return
        }

        startFloatingWindowService()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == MEDIA_PROJECTION_REQUEST_CODE) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                Log.d("MainActivity", "MediaProjection permission granted, starting service with projection data")
                startFloatingWindowServiceWithProjection(resultCode, data)
            } else {
                Log.d("MainActivity", "MediaProjection permission denied")
                Toast.makeText(this, "需要屏幕录制权限才能使用OCR模式", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startFloatingWindowServiceWithProjection(resultCode: Int, data: Intent) {
        val intent = Intent(this, FloatingWindowService::class.java).apply {
            putExtra("media_projection_result_code", resultCode)
            putExtra("media_projection_data", data)
        }
        startService(intent)
        isFloatingWindowActive = true
        updateFloatingWindowButtonState()
        Toast.makeText(this, "悬浮窗已打开(OCR模式)", Toast.LENGTH_SHORT).show()
    }

    private fun startFloatingWindowService() {
        FloatingWindowService.start(this)
        isFloatingWindowActive = true
        updateFloatingWindowButtonState()
        Toast.makeText(this, "悬浮窗已打开，点击开始识别", Toast.LENGTH_SHORT).show()
    }

    private fun closeFloatingWindow() {
        FloatingWindowService.stop(this)
        isFloatingWindowActive = false
        updateFloatingWindowButtonState()
    }

    private fun updateFloatingWindowButtonState() {
        binding.btnOpenFloatingWindow.text = if (isFloatingWindowActive) "关闭悬浮窗" else "打开悬浮窗"
        binding.btnOpenFloatingWindow.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isFloatingWindowActive) R.color.value_high else R.color.colorPrimary
            )
        )
    }

    private fun setupFloatingWindowCallback() {
        // Set up callback for when floating window analysis completes
        com.example.wechataifilter.service.WeChatAccessibilityService.onAnalysisComplete = { message ->
            runOnUiThread {
                // Check if this is from floating window (chat summary)
                if (message.sender == "聊天汇总") {
                    // Add to message list
                    messages.add(0, message)
                    messageAdapter.notifyDataSetChanged()
                    updateEmptyState()

                    // Show success dialog
                    message.analysis?.let { analysis ->
                        AlertDialog.Builder(this)
                            .setTitle("✅ 分析完成")
                            .setMessage("""
                                识别到 ${message.content.lines().size - 1} 条消息

                                价值等级: ${analysis.valueLevel}
                                紧急程度: ${analysis.urgency}
                                分类: ${analysis.category}
                                摘要: ${analysis.summary}
                                回复建议: ${analysis.replySuggestions.size} 条
                            """.trimIndent())
                            .setPositiveButton("确定", null)
                            .show()
                    }
                }
            }
        }
    }

    private fun saveAIConfig() {
        val apiKey = binding.etApiKey.text.toString().trim()
        if (apiKey.isEmpty()) {
            Toast.makeText(this, "请输入API Key", Toast.LENGTH_SHORT).show()
            return
        }

        val customUrl = binding.etCustomUrl.text.toString().trim()
        val selectedModel = binding.spinnerModel.text.toString()

        val config = AIConfig(
            providerType = currentProvider.type,
            apiKey = apiKey,
            customBaseUrl = if (currentProvider.type == AIProviderType.CUSTOM) customUrl else "",
            customModel = selectedModel
        )

        preferenceManager.saveAIConfig(config)
        preferenceManager.saveApiKey(apiKey)

        if (currentProvider.type == AIProviderType.CUSTOM) {
            preferenceManager.saveCustomUrl(customUrl)
            preferenceManager.saveCustomModel(selectedModel)
        }

        Toast.makeText(this, "配置已保存", Toast.LENGTH_SHORT).show()
    }

    private fun testAPIConnection() {
        val apiKey = binding.etApiKey.text.toString().trim()
        if (apiKey.isEmpty()) {
            Toast.makeText(this, "请先输入 API Key", Toast.LENGTH_SHORT).show()
            return
        }

        val customUrl = binding.etCustomUrl.text.toString().trim()
        val selectedModel = binding.spinnerModel.text.toString()

        val config = AIConfig(
            providerType = currentProvider.type,
            apiKey = apiKey,
            customBaseUrl = if (currentProvider.type == AIProviderType.CUSTOM) customUrl else "",
            customModel = selectedModel
        )

        lifecycleScope.launch {
            binding.progressBar.visibility = View.VISIBLE
            binding.btnTestConnection.isEnabled = false

            try {
                val (success, message) = aiService.testConnection(config)

                AlertDialog.Builder(this@MainActivity)
                    .setTitle(if (success) "✅ 连接成功" else "❌ 连接失败")
                    .setMessage(message)
                    .setPositiveButton("确定", null)
                    .show()
            } catch (e: Exception) {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("❌ 连接失败")
                    .setMessage("测试时发生错误: ${e.message}")
                    .setPositiveButton("确定", null)
                    .show()
            } finally {
                binding.progressBar.visibility = View.GONE
                binding.btnTestConnection.isEnabled = true
            }
        }
    }

    private fun setupRecyclerView() {
        messageAdapter = MessageHistoryAdapter(
            messages = messages,
            onCopyClick = { message, reply ->
                copyToClipboard(reply)
            },
            onDismissClick = { message ->
                messages.remove(message)
                messageAdapter.notifyDataSetChanged()
                updateEmptyState()
            }
        )

        binding.recyclerViewHistory.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = messageAdapter
        }
    }

    private fun updateServiceStatus() {
        val isRunning = WeChatAccessibilityService.isRunning
        binding.tvServiceStatus.text = if (isRunning) "运行中" else "已停止"
        binding.tvServiceStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (isRunning) R.color.status_active else R.color.value_high
            )
        )
        binding.btnEnableService.text = if (isRunning) "重启" else "开启"

        // Update accessibility screenshot capability status
        updateAccessibilityScreenshotStatus()
    }

    private fun updateAccessibilityScreenshotStatus() {
        val nativeAvailable = WeChatAccessibilityService.isNativeScreenshotAvailable()
        val globalAvailable = WeChatAccessibilityService.isGlobalActionScreenshotAvailable()

        val statusText = when {
            nativeAvailable -> "原生截图可用 (Android 11+)"
            globalAvailable -> "全局截图可用 (Android 9+)"
            else -> "基础功能"
        }

        Log.d("MainActivity", "Accessibility Screenshot: $statusText")
        // If there's a corresponding TextView, update it here
        // binding.tvAccessibilityScreenshotStatus?.text = "截图支持: $statusText"
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        startActivity(intent)
        Toast.makeText(this, "请找到并开启 MsgClear", Toast.LENGTH_LONG).show()
    }

    private fun requestOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
        }
    }

    private fun showClearHistoryDialog() {
        AlertDialog.Builder(this)
            .setTitle("确认清空")
            .setMessage("确定要清空所有消息记录吗？")
            .setPositiveButton("清空") { _, _ ->
                messages.clear()
                messageAdapter.notifyDataSetChanged()
                updateEmptyState()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showHelpDialog() {
        AlertDialog.Builder(this)
            .setTitle("使用指南")
            .setMessage("""
                1. 点击"开启"启用无障碍服务
                2. 选择 AI 服务商并配置 API Key
                3. 点击"测试连接"验证配置
                4. 点击"打开悬浮窗"启动截屏识别
                5. 在微信聊天界面，点击悬浮窗开始识别
                6. 悬浮窗会自动截屏、识别文字、滚动，直到再次点击停止
                7. 识别结果会发送给AI分析并显示在消息记录中

                支持的服务商：
                • Claude (Anthropic) - 国外服务，质量高
                • OpenAI (GPT) - 国外服务，功能强大
                • Moonshot (Kimi) - 国内服务，支持长文本
                • DeepSeek - 国内服务，性价比高
                • 阿里云通义千问 - 国内服务
                • 百度文心一言 - 国内服务
            """.trimIndent())
            .setPositiveButton("确定", null)
            .show()
    }

    private fun runTest() {
        val config = preferenceManager.getAIConfig()
        if (config.apiKey.isEmpty()) {
            Toast.makeText(this, "请先配置 API Key", Toast.LENGTH_SHORT).show()
            return
        }

        // Show test dialog
        val editText = android.widget.EditText(this).apply {
            hint = "输入要测试的消息内容"
            setText("老板：明天下午3点开会，准备好项目进度报告")
            setPadding(40, 40, 40, 40)
            setTextColor(resources.getColor(R.color.textPrimary, null))
            setHintTextColor(resources.getColor(R.color.textTertiary, null))
        }

        AlertDialog.Builder(this)
            .setTitle("模拟消息测试")
            .setMessage("输入一条消息来测试 AI 分析功能")
            .setView(editText)
            .setPositiveButton("测试") { _, _ ->
                val content = editText.text.toString().trim()
                if (content.isNotEmpty()) {
                    performTestAnalysis(content)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun performTestAnalysis(content: String) {
        lifecycleScope.launch {
            binding.progressBar.visibility = View.VISIBLE

            val testMessage = WeChatMessage(
                sender = "测试发送者",
                content = content,
                isGroup = false
            )

            try {
                val result = aiService.analyzeMessage(preferenceManager.getAIConfig(), testMessage)

                result.fold(
                    onSuccess = { analysis ->
                        testMessage.analysis = analysis
                        messages.add(0, testMessage)
                        messageAdapter.notifyDataSetChanged()
                        updateEmptyState()

                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("✅ 分析成功")
                            .setMessage("""
                                价值等级: ${analysis.valueLevel}
                                紧急程度: ${analysis.urgency}
                                分类: ${analysis.category}
                                摘要: ${analysis.summary}
                                回复建议: ${analysis.replySuggestions.size} 条
                            """.trimIndent())
                            .setPositiveButton("确定", null)
                            .show()
                    },
                    onFailure = { error ->
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("❌ 分析失败")
                            .setMessage("错误: ${error.message}")
                            .setPositiveButton("确定", null)
                            .show()
                    }
                )
            } catch (e: Exception) {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("❌ 测试失败")
                    .setMessage("错误: ${e.message}")
                    .setPositiveButton("确定", null)
                    .show()
            } finally {
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("回复", text))
        Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
    }

    private fun updateEmptyState() {
        binding.tvEmpty.visibility = if (messages.isEmpty()) View.VISIBLE else View.GONE
        binding.recyclerViewHistory.visibility = if (messages.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
        isFloatingWindowActive = FloatingWindowService.isRunning
        updateFloatingWindowButtonState()
    }

    override fun onDestroy() {
        super.onDestroy()
        com.example.wechataifilter.service.WeChatAccessibilityService.onAnalysisComplete = null
    }
}
