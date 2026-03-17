# MsgClear 开发状态记录

**最后更新**: 2026-03-17
**当前分支**: main
**状态**: 核心功能已实现并正常运行

---

## 📋 文档索引

| 文档 | 内容 |
|------|------|
| `CLAUDE.md` | 项目总体指南，构建命令，架构说明 |
| `memory/development-status.md` | 本文件，开发状态记录 |

---

## 已实现功能 ✅

### 1. 截图功能 ✅
**实现方式**: Android 原生 `AccessibilityService.takeScreenshot()` API

**关键代码**: `AccessibilityScreenshotHelper.kt`
```kotlin
@RequiresApi(Build.VERSION_CODES.R)
private fun takeScreenshotNative(service: AccessibilityService, callback: ScreenshotCallback) {
    service.takeScreenshot(
        Display.DEFAULT_DISPLAY,
        { r -> Thread(r).start() },
        object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                val bitmap = Bitmap.wrapHardwareBuffer(
                    screenshot.hardwareBuffer,
                    screenshot.colorSpace
                )?.copy(Bitmap.Config.ARGB_8888, false)
                // ...
            }
        }
    )
}
```

**特点**:
- 绕过 WeChat 的 FLAG_SECURE 保护
- Android 11+ 支持
- 直接返回 Bitmap，无需文件中转

### 2. 手势滚动 ✅
**实现方式**: `GestureDescription.dispatchGesture()`

**关键代码**: `FloatingWindowService.kt`
```kotlin
private fun performScrollDown(): Boolean {
    val path = Path().apply {
        moveTo(startX, startY)  // 屏幕中下方
        lineTo(endX, endY)      // 屏幕中上方
    }
    val gesture = GestureDescription.Builder()
        .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
        .build()
    return service.dispatchGesture(gesture, callback, null)
}
```

**参数**:
- 起始位置: 屏幕宽度 50%, 高度 60%
- 结束位置: 屏幕宽度 50%, 高度 40%
- 滑动时长: 300ms
- 滑动后等待: 1200ms (内容稳定时间)

### 3. OCR 文字识别 ✅
**实现方式**: ML Kit Chinese Text Recognition

**功能**:
- 中文文字识别
- 返回文字位置信息 (bounding box)
- 支持多行文字识别

### 4. 发送者识别 ✅
**实现方式**: 气泡颜色分析 + 位置判断

**逻辑**:
1. 采样文字后方背景色
2. 检测绿色气泡 (微信绿色 #95EC69 范围) → "我"
3. 检测白色/灰色气泡 → "对方"
4. 位置辅助判断 (右侧 → "我")

### 5. 消息去重 ✅
**实现方式**: 两级去重

- **精确匹配**: 完全相同的文字跳过
- **相似度匹配**: Jaccard 相似度 > 70% 视为重复

### 6. AI 分析 ✅
**支持服务商**:
- Claude (Anthropic)
- OpenAI
- Moonshot (月之暗面)
- DeepSeek
- Ali Qianwen (阿里千问)
- Baidu Wenxin (百度文心)
- Custom (自定义 OpenAI 兼容接口)

---

## 当前状态总结

| 功能 | 状态 | 说明 |
|------|------|------|
| 截图 | ✅ 正常 | AccessibilityService.takeScreenshot() |
| 滚动 | ✅ 正常 | GestureDescription.dispatchGesture() |
| OCR | ✅ 正常 | ML Kit Chinese OCR |
| 发送者识别 | ✅ 正常 | 颜色分析 + 位置判断 |
| 消息去重 | ✅ 正常 | Jaccard 相似度 |
| AI 分析 | ✅ 正常 | 多服务商支持 |
| 悬浮窗 | ✅ 正常 | 可拖动，点击触发 |

---

## 关键代码位置

```
app/src/main/java/com/example/wechataifilter/
├── service/
│   ├── FloatingWindowService.kt          # 悬浮窗 + 采集循环 + 手势滚动
│   ├── AccessibilityScreenshotHelper.kt  # 截图 + OCR + 发送者识别
│   ├── WeChatAccessibilityService.kt     # 无障碍服务基类
│   └── OcrCaptureService.kt              # (保留但未使用)
├── api/
│   └── AIApiService.kt                   # AI 服务商接口
├── model/
│   ├── Message.kt                        # 数据模型
│   └── AIProvider.kt                     # 服务商配置
└── ui/
    └── MainActivity.kt                   # 主界面
```

---

## 调试技巧

### 查看日志
```bash
# 所有相关日志
adb logcat -s FloatingWindow:D WeChatAccessibility:D *:S

# 仅错误
adb logcat -s FloatingWindow:E WeChatAccessibility:E *:S
```

### 关键日志标签
- `FloatingWindow`: 悬浮窗和采集流程
- `WeChatAccessibility`: 无障碍服务
- `AccessibilityScreenshot`: 截图和 OCR

---

## 依赖版本

```groovy
// build.gradle.kts (app)
implementation("com.google.mlkit:text-recognition-chinese:16.0.0")
implementation("com.squareup.retrofit2:retrofit:2.9.0")
implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
```

---

## 备注

- 需要 Android 11+ 系统版本
- 需要开启无障碍服务权限
- 微信无需特殊处理，正常聊天界面即可识别
