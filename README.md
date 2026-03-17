# 微信AI助手

自动筛选微信消息，使用AI智能分析消息价值并生成回复建议。

## 功能特点

- 🤖 **AI智能分析**：使用 Claude AI 分析消息重要性
- 🔔 **实时通知**：重要消息即时提醒
- 💬 **回复建议**：一键生成多种回复选项
- 🎯 **消息分级**：自动区分高/中/低价值消息
- 📱 **悬浮窗显示**：不离开微信即可查看分析结果

## 使用步骤

### 1. 准备工作

1. 获取 Claude API Key：
   - 访问 https://console.anthropic.com/
   - 注册账号并创建 API Key
   - 复制 API Key（格式：sk-ant-api03-...）

### 2. 安装应用

```bash
# 使用 Android Studio 打开项目
# 或使用命令行构建
./gradlew assembleDebug
```

### 3. 配置使用

1. 打开「微信AI助手」App
2. 点击「开启无障碍服务」
3. 在系统设置中找到「微信AI助手」并开启
4. 输入 Claude API Key，点击保存
5. 开启「显示悬浮窗」权限
6. 打开微信，开始自动过滤消息

## 权限说明

| 权限 | 用途 |
|------|------|
| 无障碍服务 | 监听微信消息通知和界面 |
| 悬浮窗 | 显示AI分析结果卡片 |
| 通知 | 重要消息提醒 |
| 网络 | 调用 Claude API |

## 消息分级标准

- 🔴 **重要 (HIGH)**：工作指令、紧急事项、重要通知
- 🟡 **中等 (MEDIUM)**：一般工作沟通、需要回复的消息
- 🟢 **低价值 (LOW)**：闲聊、表情包、无意义消息

## 技术架构

### 核心功能

- **截图**: 使用 Android 原生 `AccessibilityService.takeScreenshot()` API (Android 11+)
- **OCR**: **百度 OCR API** (默认，高精度) / ML Kit (备选，本地)
- **发送者识别**: 气泡颜色分析 (绿色 = 我，白色 = 对方) + 位置判断
- **滚动**: `GestureDescription.dispatchGesture()` 模拟手势滑动
- **AI 分析**: 支持 Claude、OpenAI、Moonshot、DeepSeek、阿里、百度等多服务商

### 项目结构

```
WeChatAIFilter/
├── service/
│   ├── FloatingWindowService.kt          # 悬浮窗服务 + 采集循环 + 手势滚动
│   ├── AccessibilityScreenshotHelper.kt  # 截图 + OCR + 发送者识别
│   └── WeChatAccessibilityService.kt     # 无障碍服务基类
├── api/
│   ├── OcrEngine.kt                      # OCR 引擎接口 + 百度/ML Kit 实现
│   ├── AIApiService.kt                   # AI 服务商统一接口
│   └── AIAnalyzer.kt                     # AI 分析逻辑
├── model/
│   ├── Message.kt                        # 数据模型
│   ├── AIProvider.kt                     # AI 服务商配置
│   └── AIRequest.kt                      # API 请求/响应模型
├── ui/
│   ├── MainActivity.kt                   # 主界面
│   └── MessageHistoryAdapter.kt          # 消息历史适配器
└── util/
    └── PreferenceManager.kt              # 本地存储 + OCR 配置
```

### OCR 配置

当前默认使用 **百度 OCR API** (高精度中文识别)：

| OCR 引擎 | 类型 | 准确率 | 免费额度 | 配置要求 |
|---------|------|--------|---------|---------|
| 百度 OCR API | 云端 | 高 | 5万次/月 | API Key + Secret Key |
| ML Kit | 本地 | 中 | 无限 | 无需配置 |

**默认百度 API Key** (已配置):
- API Key: `eZAR1KpMufxvxgfQv24wiC7P`
- Secret Key: `2xHO4iGiCsxIkmD2jyH83PAPhLhDAqu2`

如需切换 OCR 引擎，修改 `PreferenceManager.kt` 中的 `getOcrEngineType()` 默认值。

## 注意事项

1. **隐私安全**：API Key 仅保存在本地，不会上传
2. **后台保持**：需要在电池优化中允许应用后台运行
3. **系统要求**：需要 Android 11+ 系统版本
4. **网络消耗**：每条消息都会调用 API，产生一定费用

## 自定义配置

在 `AIAnalyzer.kt` 中可以修改：
- AI分析提示词
- 本地快速分析的关键词
- 回复建议的语气和风格

## 费用说明

| 服务 | 费用 | 免费额度 |
|------|------|---------|
| **Claude API** | 按 token 计费 | 新用户有试用额度 |
| **百度 OCR API** | 按次计费 | 5万次/月免费 |
| **ML Kit OCR** | 免费 | 无限 |

一般使用情况下，百度 OCR 的免费额度足够使用。Claude API 费用取决于使用频率。

## 故障排查

### 无法监听消息
- 检查无障碍服务是否已开启
- 确认微信通知权限已开启
- 在电池优化中白名单本应用

### API 调用失败
- 检查 API Key 是否正确
- 确认网络连接正常
- 查看 API 余额是否充足

### 悬浮窗不显示
- 检查悬浮窗权限是否已授予
- 重启应用

### 发送者识别不准确（对方/我判断错误）
- 微信气泡颜色可能因主题/深色模式不同
- 查看日志调试：`adb logcat -s AccessibilityScreenshot:D *:S`
- 如需调整阈值，修改 `AccessibilityScreenshotHelper.kt` 中的颜色检测参数

## License

MIT License
