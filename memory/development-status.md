# MsgClear 开发状态记录

**最后更新**: 2026-03-18
**当前分支**: feature/paddle-ocr
**状态**: 百度 OCR 集成完成，发送者识别调优中

---

## 已实现功能 ✅

### 1. 截图功能 ✅
- **实现**: `AccessibilityService.takeScreenshot()` (Android 11+)
- **状态**: 正常运行，绕过 FLAG_SECURE

### 2. OCR 引擎 ✅
**当前默认**: 百度 OCR API (高精度版)

**支持的引擎**:
| 引擎 | 状态 | 说明 |
|------|------|------|
| 百度 OCR API | ✅ 已实现 | 默认引擎，高精度中文识别 |
| ML Kit | ✅ 已实现 | 本地引擎，无需联网 |
| 腾讯 OCR | 📝 框架 | API 接口预留 |
| 阿里 OCR | 📝 框架 | API 接口预留 |

**百度 OCR 配置**:
- API Key: `eZAR1KpMufxvxgfQv24wiC7P`
- Secret Key: `2xHO4iGiCsxIkmD2jyH83PAPhLhDAqu2`
- 免费额度: 5万次/月
- API 文档: https://cloud.baidu.com/doc/OCR/index.html

**关键代码**:
```kotlin
// OcrEngine.kt - 百度 OCR 实现
class BaiduOcrEngine(private val context: Context) : OcrEngine {
    override suspend fun recognize(bitmap: Bitmap): List<OcrResult> {
        // 1. 获取 Access Token
        // 2. Bitmap 转 Base64
        // 3. 调用百度 OCR API
        // 4. 解析返回结果
    }
}
```

### 3. 发送者识别 🔄
**实现**: 颜色分析 + 位置判断

**逻辑**:
```kotlin
// 绿色检测（我发送的消息）
fun isGreenBubbleColor(color: Int): Boolean {
    val isGreenDominant = g > r + 15 && g > b + 30
    val hasModerateRed = r > 80 && r < 200
    val hasLowBlue = b < 150
    return isGreenDominant && hasModerateRed && hasLowBlue
}

// 位置判断（右侧 = 我）
val isOnRightSide = centerX > screenWidth * 0.5
```

**调试日志**:
```bash
adb logcat -s AccessibilityScreenshot:D *:S
# 查看 Color analysis 和 isFromMe 判断结果
```

**状态**: 阈值已放宽，需要实际测试验证

### 4. 自动滚动 ✅
- **实现**: `GestureDescription.dispatchGesture()`
- **参数**: 从屏幕 60% 位置滑到 40% 位置
- **状态**: 正常运行

### 5. AI 分析 ✅
- 支持多服务商：Claude, OpenAI, Moonshot, DeepSeek, Ali, Baidu
- 统一接口：`AIApiService.kt`

---

## 当前问题 🔴

### 发送者识别不准确
**现象**: 对方/我的消息区分可能不准确

**可能原因**:
1. 微信气泡颜色范围变化（深色模式/浅色模式）
2. 采样点位置可能采到文字而非背景
3. 阈值设置需要针对实际截图调整

**调试方法**:
```bash
adb logcat | grep -E "(Color analysis|isFromMe|isGreen|isWhite)"
```

**解决方案**:
- 根据实际 RGB 值调整阈值
- 或增加更多采样点提高准确率
- 或添加用户手动校正功能

---

## 文件变更记录

### 新增文件
- `api/OcrEngine.kt` - OCR 引擎接口 + 百度/ML Kit 实现

### 修改文件
- `build.gradle.kts` - 添加 OkHttp 依赖
- `service/AccessibilityScreenshotHelper.kt` - 集成 OCR 引擎 + 发送者识别
- `service/FloatingWindowService.kt` - 传入 Context 给 OCR
- `util/PreferenceManager.kt` - 添加 OCR 引擎配置 + 百度 API Key

---

## 下一步计划

### 优先级1: 验证发送者识别
1. 测试微信聊天截图
2. 查看日志中的颜色值
3. 根据实际值调整阈值

### 优先级2: 添加 OCR 切换 UI
在 MainActivity 添加：
- OCR 引擎选择器（百度 / ML Kit）
- API Key 输入框（当前已硬编码）
- 测试 OCR 按钮

### 优先级3: 优化百度 OCR
- 实现 Token 缓存（避免每次请求都获取）
- 添加重试机制
- 处理网络错误

---

## 关键代码位置

```
app/src/main/java/com/example/wechataifilter/
├── api/OcrEngine.kt:110                    # 百度 OCR 实现
├── service/AccessibilityScreenshotHelper.kt:267   # 发送者识别
└── util/PreferenceManager.kt:140           # API Key 配置
```

---

## 测试命令

```bash
# 构建并安装
./gradlew.bat :app:assembleDebug --no-daemon && adb install -r app/build/outputs/apk/debug/app-debug.apk

# 查看 OCR 日志
adb logcat -s AccessibilityScreenshot:D *:S

# 查看所有日志
adb logcat -s AccessibilityScreenshot:D FloatingWindow:D *:S
```
