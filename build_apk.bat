@echo off
chcp 65001

echo ===== MsgClear 构建脚本 =====

:: 查找 Android SDK
if exist "C:\Users\%USERNAME%\AppData\Local\Android\Sdk" (
    set ANDROID_SDK=C:\Users\%USERNAME%\AppData\Local\Android\Sdk
) else if exist "D:\Android\Sdk" (
    set ANDROID_SDK=D:\Android\Sdk
) else (
    echo 错误: 找不到 Android SDK
    echo 请设置 ANDROID_SDK 环境变量
    pause
    exit /b 1
)

echo Android SDK: %ANDROID_SDK%

:: 设置环境变量
set PATH=%ANDROID_SDK%\cmdline-tools\latest\bin;%ANDROID_SDK%\platform-tools;%PATH%

:: 检查设备连接
echo.
echo 检查设备连接...
adb devices

:: 使用 Gradle 构建
echo.
echo 开始构建 APK...
gradlew.bat clean installDebug

if %ERRORLEVEL% == 0 (
    echo.
    echo ===== 构建成功 =====
    echo 应用已安装到设备
    echo.
    echo 查看日志命令:
    echo adb logcat -s WeChatAccessibility:E FloatingWindow:E
) else (
    echo.
    echo ===== 构建失败 =====
    pause
)
