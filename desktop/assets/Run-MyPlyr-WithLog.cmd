@echo off
setlocal enabledelayedexpansion
title MyPlyr - run with log + fix
cd /d "%~dp0"
set "LOG=%~dp0MyPlyr-run-log.txt"
echo === MyPlyr run %DATE% %TIME% === > "%LOG%"

echo. >> "%LOG%"
echo --- UNBLOCK (remove internet mark) --- >> "%LOG%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$n=0; Get-ChildItem -LiteralPath '%~dp0' -Recurse -File -ErrorAction SilentlyContinue | ForEach-Object { if (Get-Item -LiteralPath $_.FullName -Stream Zone.Identifier -ErrorAction SilentlyContinue) { Unblock-File -LiteralPath $_.FullName -ErrorAction SilentlyContinue; $n++ } }; Write-Output ('blocked_files_unblocked=' + $n)" >> "%LOG%" 2>&1

echo. >> "%LOG%"
echo --- SYSTEM --- >> "%LOG%"
ver >> "%LOG%" 2>&1
echo COMPUTERNAME=%COMPUTERNAME% USERNAME=%USERNAME% >> "%LOG%"
reg query "HKLM\SOFTWARE\Microsoft\NET Framework Setup\NDP\v4\Full" /v Release >> "%LOG%" 2>&1
if exist "%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\clr.dll" (echo clr.dll FOUND >> "%LOG%") else (echo clr.dll MISSING >> "%LOG%")
if exist "%WINDIR%\System32\mscoree.dll" (echo mscoree.dll FOUND >> "%LOG%") else (echo mscoree.dll MISSING >> "%LOG%")
where dotnet >> "%LOG%" 2>&1
dotnet --list-runtimes >> "%LOG%" 2>&1

echo. >> "%LOG%"
echo --- WEBVIEW2 --- >> "%LOG%"
dir /b "C:\Program Files (x86)\Microsoft\EdgeWebView\Application" >> "%LOG%" 2>&1

echo. >> "%LOG%"
echo --- PACKAGE --- >> "%LOG%"
if exist "%~dp0MyPlyr.exe" (echo MyPlyr.exe found >> "%LOG%") else (echo MyPlyr.exe MISSING - put this file next to MyPlyr.exe >> "%LOG%")
dir /b "%~dp0_internal\pythonnet\runtime" >> "%LOG%" 2>&1
if exist "%~dp0_internal\python311.dll" (echo python311.dll found >> "%LOG%") else (echo python311.dll MISSING >> "%LOG%")
if exist "%~dp0_internal\clr_loader" (echo clr_loader folder found >> "%LOG%") else (echo clr_loader folder MISSING >> "%LOG%")

echo. >> "%LOG%"
echo --- STARTING MyPlyr.exe --- >> "%LOG%"
if exist "%~dp0MyPlyr.exe" (
    "%~dp0MyPlyr.exe" >> "%LOG%" 2>&1
    set "RC=!ERRORLEVEL!"
) else (
    set "RC=99"
)
echo --- exit code !RC! --- >> "%LOG%"

echo.
echo Uploading log to Hermes...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$p='%LOG%'; $t=[IO.File]::ReadAllText($p, [Text.Encoding]::UTF8); $j=@{note=(\"MyPlyr diag+log, exit !RC!\" + [Environment]::NewLine + $t)} | ConvertTo-Json -Compress; try { Invoke-RestMethod -Uri 'https://files.arttouch-carwash.com/up' -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($j)) | Out-Null; Write-Host '>>> SENT OK <<<' -ForegroundColor Green } catch { Write-Host ('upload failed: ' + $_.Exception.Message) -ForegroundColor Red }"

echo.
echo ============ LOG ============
type "%LOG%"
echo =============================
echo.
pause
