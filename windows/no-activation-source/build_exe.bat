@echo off
setlocal
set "PROJECT_DIR=%~dp0"
pushd "%PROJECT_DIR%"
set "VENV_DIR=.venv"

if not exist "%VENV_DIR%\Scripts\python.exe" (
  py -3.11 -m venv "%VENV_DIR%"
)

"%VENV_DIR%\Scripts\python.exe" -m pip install -r "requirements.txt"
if errorlevel 1 exit /b 1

"%VENV_DIR%\Scripts\python.exe" -m unittest -v "test_jump_algorithms.py"
if errorlevel 1 exit /b 1

"%VENV_DIR%\Scripts\pyinstaller.exe" --noconfirm --clean --onefile --windowed --name "WechatJumpAssistant-Windows-v1.1.0-r5-no-activation" --distpath "dist" --workpath "build" --specpath "." "wechat_jump_multi.py"

if errorlevel 1 exit /b 1
echo Built: %PROJECT_DIR%dist\WechatJumpAssistant-Windows-v1.1.0-r5-no-activation.exe
popd
endlocal
