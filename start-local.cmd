@echo off
setlocal
cd /d "%~dp0"
echo Starting BOC IT local demo...
python -X utf8 local\run.py %*
if errorlevel 1 (
  pause
  exit /b 1
)
if /i not "%~1"=="--no-browser" start "" http://127.0.0.1:8082/it/login
exit /b 0
