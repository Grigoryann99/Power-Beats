@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0build_android_native.ps1" -Architectures arm64-v8a
if errorlevel 1 exit /b 1
echo Rust ARM64 library built. Run the Android app to package and install it.
