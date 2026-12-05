@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0run-benchmark-cli.ps1" %*
exit /b %ERRORLEVEL%
