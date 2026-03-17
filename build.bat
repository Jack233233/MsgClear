@echo off
chcp 65001
cd /d "%~dp0"

echo ===== MsgClear APK 构建 =====
echo.

:: 使用 Gradle Wrapper 构建
gradlew.bat clean assembleDebug --stacktrace

if %ERRORLEVEL% == 0 (
    echo.
    echo ===== 构建成功 =====
    echo APK 位置: app\build\outputs\apk\debug\app-debug.apk
    echo.
    echo 安装命令: adb install -r app\build\outputs\apk\debug\app-debug.apk
) else (
    echo.
    echo ===== 构建失败 =====
)

pause
