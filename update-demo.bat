@echo off
setlocal
pushd "%~dp0" || exit /b 1
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\demo.ps1" -Action update
set "result=%errorlevel%"
popd
if not "%result%"=="0" pause
exit /b %result%
