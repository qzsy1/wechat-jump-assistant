@echo off
setlocal
set "PROJECT_DIR=%~dp0"
set "MAPPED_DRIVE="

rem Use a temporary ASCII-only drive path when possible. This keeps Gradle
rem unit-test discovery reliable if this project is stored under a Chinese path.
for %%D in (W X Y Z) do (
  if not defined MAPPED_DRIVE if not exist "%%D:\" set "MAPPED_DRIVE=%%D"
)

if not defined MAPPED_DRIVE goto direct_build
subst %MAPPED_DRIVE%: "%PROJECT_DIR:~0,-1%"
if errorlevel 1 goto direct_build
call "%MAPPED_DRIVE%:\gradlew.bat" :app:testStableMasterDebugUnitTest :app:assembleStableMasterDebug --no-daemon
set "RESULT=%ERRORLEVEL%"
subst %MAPPED_DRIVE%: /d
if not "%RESULT%"=="0" exit /b %RESULT%
goto build_success

:direct_build
call "%PROJECT_DIR%gradlew.bat" :app:testStableMasterDebugUnitTest :app:assembleStableMasterDebug --no-daemon
if errorlevel 1 exit /b %ERRORLEVEL%

:build_success
echo.
echo APK: %PROJECT_DIR%app\build\outputs\apk\stableMaster\debug\app-stableMaster-debug.apk
endlocal
