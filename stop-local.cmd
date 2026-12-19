@echo off
setlocal
cd /d "%~dp0"
python -X utf8 local\run.py --stop
if errorlevel 1 (
  pause
  exit /b 1
)
exit /b 0
