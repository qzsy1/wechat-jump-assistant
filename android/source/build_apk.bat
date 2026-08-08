@echo off
setlocal
set "WORKSPACE=%~dp0.."
subst W: "%WORKSPACE%"
if errorlevel 1 (
  echo Failed to create temporary W: drive mapping.
  exit /b 1
)
set "BUILD_ENV=W:\android_build_env"
set "JAVA_HOME=%BUILD_ENV%\jdk\jdk-21.0.11+10"
set "ANDROID_SDK_ROOT=%BUILD_ENV%\sdk"
call "%BUILD_ENV%\gradle\gradle-8.9\bin\gradle.bat" -p "W:\wechat_jump_android" :app:clean :app:testStableMasterDebugUnitTest :app:testWindowsExeDebugUnitTest :app:lintStableMasterDebug :app:lintWindowsExeDebug :app:assembleStableMasterDebug :app:assembleWindowsExeDebug --no-daemon
set "BUILD_RESULT=%ERRORLEVEL%"
subst W: /d
if not "%BUILD_RESULT%"=="0" exit /b %BUILD_RESULT%
echo.
echo Stable APK:  %~dp0app\build\outputs\apk\stableMaster\debug\app-stableMaster-debug.apk
echo Windows APK: %~dp0app\build\outputs\apk\windowsExe\debug\app-windowsExe-debug.apk
endlocal
