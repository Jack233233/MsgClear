# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Current Status (Last Updated: 2026-03-18)

**Branch**: `feature/paddle-ocr`

**Architecture**: Screenshot + OCR + AI Analysis system
- **Screenshot**: `AccessibilityService.takeScreenshot()` (Android 11+, bypasses FLAG_SECURE)
- **OCR**: **百度 OCR API** (默认) / ML Kit (备选)
- **AI Analysis**: Multi-provider support (Claude, OpenAI, Moonshot, DeepSeek, Ali, Baidu)
- **Sender Detection**: Bubble color analysis (green = me, white = other) + position

### Completed Features
- ✅ Floating window with drag support
- ✅ Screenshot via AccessibilityService (bypasses FLAG_SECURE)
- ✅ **Multiple OCR engines**: 百度 OCR API / ML Kit / 腾讯 / 阿里 (configurable)
- ✅ **Sender identification**: Green bubble detection + right-side position
- ✅ Auto-scroll with gesture simulation
- ✅ AI API integration (Claude/OpenAI/Moonshot/DeepSeek/Ali/Baidu)
- ✅ Message deduplication with Jaccard similarity

### OCR Configuration

**Current Default**: 百度 OCR API (高精度中文识别)

| Engine | Type | Accuracy | Cost | Requirements |
|--------|------|----------|------|--------------|
| 百度 OCR API | Cloud | ⭐⭐⭐⭐⭐ | Free 50k/month | API Key + Secret Key |
| ML Kit | Local | ⭐⭐⭐ | Free | None |
| 腾讯 OCR | Cloud | ⭐⭐⭐⭐⭐ | Free 10k/month | SecretId + SecretKey |
| 阿里 OCR | Cloud | ⭐⭐⭐⭐⭐ | Free 5k/month | API Key |

**百度 OCR API Key** (configured):
- API Key: `eZAR1KpMufxvxgfQv24wiC7P`
- Secret Key: `2xHO4iGiCsxIkmD2jyH83PAPhLhDAqu2`

### Sender Identification

The app identifies message sender by analyzing bubble colors:

**Logic**:
1. **Green detection** (微信绿色 #95EC69 range): `g > r + 15 && g > b + 30` → "我"
2. **Position fallback**: Right side of screen (>50%) → likely "我"
3. **White detection**: Light color with low variance → "对方"

**Key Code**: `AccessibilityScreenshotHelper.analyzeSenderByPosition()`

### Build Commands

```bash
# Build debug APK
./gradlew.bat :app:assembleDebug --no-daemon

# Install to device
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Build and install
./gradlew.bat :app:assembleDebug --no-daemon && adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Log Monitoring

```bash
# Monitor OCR and sender detection
adb logcat -s AccessibilityScreenshot:D *:S

# Monitor floating window
adb logcat -s FloatingWindow:D *:S

# All relevant logs
adb logcat -s AccessibilityScreenshot:D FloatingWindow:D WeChatAccessibility:D *:S
```

### Key Files

| File | Purpose |
|------|---------|
| `AccessibilityScreenshotHelper.kt` | Screenshot + OCR + sender detection |
| `OcrEngine.kt` | OCR engine interface + 百度/ML Kit implementations |
| `FloatingWindowService.kt` | Collection loop + gesture scroll |
| `PreferenceManager.kt` | OCR engine selection + API keys |
| `WeChatAccessibilityService.kt` | Accessibility service base |

### Project Structure

```
app/src/main/java/com/example/wechataifilter/
├── api/
│   ├── OcrEngine.kt              # OCR engine interface + implementations
│   └── AIApiService.kt           # AI analysis APIs
├── service/
│   ├── AccessibilityScreenshotHelper.kt  # Screenshot + OCR + sender ID
│   ├── FloatingWindowService.kt          # Floating window + collection
│   └── WeChatAccessibilityService.kt     # Accessibility service
└── util/
    └── PreferenceManager.kt      # Settings + OCR config
```

### Requirements

- Android 11+ for screenshot
- Accessibility Service permission
- Overlay permission
- Internet permission (for OCR API and AI analysis)
- 百度 API Key (already configured)

### Testing Checklist

- [ ] Screenshot captures WeChat correctly
- [ ] 百度 OCR recognizes Chinese text accurately
- [ ] Sender identification works (green bubble = me)
- [ ] Auto-scroll works during collection
- [ ] AI analysis returns correct results
