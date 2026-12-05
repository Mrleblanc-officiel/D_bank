@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0start-benchmark-studio.ps1" %*
exit /b %ERRORLEVEL%
