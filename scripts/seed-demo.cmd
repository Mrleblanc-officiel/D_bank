@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0seed-demo.ps1" %*
exit /b %ERRORLEVEL%
