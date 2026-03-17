# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Current Status (Last Updated: 2026-03-17)

**Architecture**: Screenshot + OCR + AI Analysis system
- **Screenshot**: Uses `AccessibilityService.takeScreenshot()` (Android 11+, bypasses FLAG_SECURE)
- **OCR**: ML Kit Chinese text recognition
- **AI Analysis**: Multi-provider support (Claude, OpenAI, Moonshot, DeepSeek, Ali, Baidu)
- **Gesture Scroll**: Uses `GestureDescription` for auto-scrolling during collection

### Completed Features
- ✅ Floating window with drag support and modern UI
- ✅ Screenshot via AccessibilityService (Android 11+, bypasses FLAG_SECURE)
- ✅ ML Kit OCR for text recognition
- ✅ Auto-scroll with gesture simulation during collection
- ✅ AI API integration (Moonshot/Claude/OpenAI/DeepSeek/Ali/Baidu)
- ✅ Results display in MainActivity with message history
- ✅ Click to start/stop collection
- ✅ Multi-page message collection (up to 20 screens)
- ✅ Sender identification by bubble color (green = me, white = other)
- ✅ Message deduplication with Jaccard similarity

### Technical Approach

**Screenshot Method**:
- Uses `AccessibilityService.takeScreenshot()` API on Android 11+
- This is the same approach used by ScreenshotTile app
- Successfully bypasses WeChat's FLAG_SECURE protection
- HardwareBuffer → Bitmap conversion with ARGB_8888 format

**Auto-Scroll**:
- Uses `dispatchGesture()` with `GestureDescription` to simulate swipe gestures
- Swipes from 60% to 40% of screen height to scroll content up
- Works reliably on WeChat chat interface
- 300ms gesture duration with 1200ms settle time between scrolls

**OCR + Sender Detection**:
- ML Kit Chinese text recognition extracts text with bounding boxes
- Color sampling detects bubble color (green = me, white = other)
- Position analysis (right side = me) as fallback
- Deduplication prevents duplicate messages from overlapping screens

**Collection Flow**:
1. User clicks floating window to start
2. Hide floating window → Screenshot → OCR → Show window
3. Update status text with recognized count
4. Perform scroll gesture
5. Repeat until user clicks stop or max 20 screens reached
6. Send collected text to AI for analysis
7. Show results in MainActivity

## Quick Start

```bash
# Build and install
./gradlew.bat :app:assembleDebug --no-daemon && "/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" install -r app/build/outputs/apk/debug/app-debug.apk

# Launch app
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" shell am start -n com.example.wechataifilter/.ui.MainActivity

# Monitor logs
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" logcat -s FloatingWindow:D WeChatAccessibility:D *:S
```

## Build Commands

```bash
# Build debug APK
./gradlew.bat :app:assembleDebug --no-daemon

# Install to connected device
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" install -r app/build/outputs/apk/debug/app-debug.apk

# Build and install in one go
./gradlew.bat :app:assembleDebug --no-daemon && "/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" install -r app/build/outputs/apk/debug/app-debug.apk
```

## Log Monitoring Commands

```bash
# Monitor all relevant logs
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" logcat -s FloatingWindow:D WeChatAccessibility:D MainActivity:D *:S

# Monitor errors only
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" logcat -s FloatingWindow:E WeChatAccessibility:E *:S

# Get recent logs (last 50 lines)
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" logcat -d -s FloatingWindow:D *:S | tail -50

# Clear logcat buffer
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" logcat -c
```

## App Control Commands

```bash
# Launch app
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" shell am start -n com.example.wechataifilter/.ui.MainActivity

# Force stop app
"/c/Users/Jack/AppData/Local/Android/Sdk/platform-tools/adb.exe" shell am force-stop com.example.wechataifilter
```

## Architecture

### Core Components

1. **MainActivity** (`app/src/main/java/.../ui/MainActivity.kt`)
   - Main UI for API configuration and provider selection
   - Message history with RecyclerView
   - Test connection and settings

2. **FloatingWindowService** (`app/src/main/java/.../service/FloatingWindowService.kt`)
   - Foreground service with floating bubble UI
   - Collection loop: screenshot → OCR → scroll → repeat
   - Drag support with click detection
   - Start/stop toggle on click

3. **AccessibilityScreenshotHelper** (`app/src/main/java/.../service/AccessibilityScreenshotHelper.kt`)
   - Wrapper for `AccessibilityService.takeScreenshot()`
   - Coroutine-based async screenshot API
   - ML Kit OCR integration with sender identification

4. **WeChatAccessibilityService** (`app/src/main/java/.../service/WeChatAccessibilityService.kt`)
   - Accessibility service for screenshot and gestures
   - Notification message capture
   - AI analysis callback handling

### Data Flow

```
User clicks floating window
    ↓
FloatingWindowService.startCollecting()
    ↓
performCollectionLoop() [coroutine]
    ↓
Hide window → AccessibilityScreenshotHelper.takeScreenshotAsync()
    ↓
ML Kit OCR → Collect texts with sender info
    ↓
Show window → Update status
    ↓
performScrollDown() [gesture]
    ↓
Repeat or User clicks stop
    ↓
analyzeCollectedTexts() → AI analysis
    ↓
Show results in MainActivity
```

## Key Files

| File | Purpose |
|------|---------|
| `FloatingWindowService.kt` | Floating window, collection loop, gesture scroll |
| `AccessibilityScreenshotHelper.kt` | Screenshot via AccessibilityService, OCR, sender detection |
| `WeChatAccessibilityService.kt` | Accessibility service, AI callbacks |
| `MainActivity.kt` | Main UI, settings |
| `AIApiService.kt` | AI provider API clients |
| `floating_icon.xml` | Floating window UI layout |
| `float_icon_background.xml` | Floating window background drawable |

## Sender Identification

The app identifies who sent each message by analyzing bubble colors:

### Technical Approach

1. **OCR with Bounding Boxes**: ML Kit returns text with bounding box coordinates
2. **Color Sampling**: Sample background color behind text (avoiding text pixels)
3. **Green Detection**: Green channel > 180, G > R+20, G > B+20 → "我" (my message)
4. **Position Fallback**: Right-side text (>50% screen width) likely "我"

### Color Analysis Code

```kotlin
// Sample background color at multiple points
val samplePoints = listOf(
    Pair(centerX - 10, centerY),
    Pair(centerX + 10, centerY),
    ...
)

// Detect WeChat green bubble (#95EC69 range)
fun isGreenBubbleColor(color: Int): Boolean {
    return g > 180 && g > r + 20 && g > b + 20 && r > 100 && r < 180
}
```

### Message Format for AI

Collected messages are formatted with sender labels:
```
我: 你好，明天几点开会？
对方: 下午3点吧
对方: 记得带资料
```

## Dependencies

```kotlin
// ML Kit OCR
implementation("com.google.mlkit:text-recognition-chinese:16.0.0")

// Retrofit for API calls
implementation("com.squareup.retrofit2:retrofit:2.9.0")
implementation("com.squareup.retrofit2:converter-gson:2.9.0")

// Coroutines
implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
```

## Requirements

- Android 11+ for screenshot functionality (uses AccessibilityService.takeScreenshot)
- Accessibility Service permission (for screenshot and gestures)
- Overlay permission (for floating window)
- Internet permission (for AI API calls)

## Usage

1. Open app and configure AI provider + API Key
2. Enable Accessibility Service for MsgClear
3. Click "打开悬浮窗" to show floating bubble
4. Open WeChat chat screen
5. Click floating bubble to start collecting
6. App auto-screenshots, OCR, scrolls, and collects messages
7. Click floating bubble again to stop and analyze
8. View AI analysis results in app

## Testing Checklist

- [ ] Accessibility service enables successfully
- [ ] Floating window shows and is draggable
- [ ] Click starts collection (status shows "识别中...")
- [ ] Auto-scroll works during collection
- [ ] Click stops collection and triggers AI analysis
- [ ] Results display in MainActivity
- [ ] AI API connection test passes
