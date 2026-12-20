@echo off
REM ===== MyPlyr Desktop v7 — إعادة بناء كاملة (PyInstaller + Inno Setup) =====
REM شغّله من مجلد المشروع: build.cmd
setlocal
set "RELEASE_DIST=dist_releases\7.21.0"
set "RELEASE_BUILD=build_releases\7.21.0"
cd /d "%~dp0"

echo [1/5] تجهيز بيئة البناء .venv-build (Python 3.11)
if not exist ".venv-build\Scripts\python.exe" (
  where uv >nul 2>&1
  if not errorlevel 1 (
    echo    استخدام uv لإنشاء بيئة Python 3.11 متوافقة مع pythonnet...
    uv venv .venv-build --python 3.11 --seed || goto :err
  ) else (
    echo    إنشاء بيئة افتراضية ببايثون النظام...
    python -m venv .venv-build || goto :err
  )
)

where uv >nul 2>&1
if not errorlevel 1 (
  uv pip install -p .venv-build -r requirements.txt || goto :err
) else (
  ".venv-build\Scripts\python.exe" -m ensurepip --upgrade >nul 2>&1
  ".venv-build\Scripts\python.exe" -m pip install -q -r requirements.txt || goto :err
)

echo [2/5] PyInstaller (مجلد واحد onedir) -> %RELEASE_DIST%\MyPlyr
".venv-build\Scripts\python.exe" -m PyInstaller --noconfirm --distpath "%RELEASE_DIST%" --workpath "%RELEASE_BUILD%" MyPlyr.spec || goto :err

echo [3/5] نسخ ffmpeg.exe والملفات المساعدة إلى %RELEASE_DIST%\MyPlyr\
if exist "ffmpeg.exe" (
  copy /y "ffmpeg.exe" "%RELEASE_DIST%\MyPlyr\ffmpeg.exe" >nul
) else if exist "dist_v7\MyPlyr\ffmpeg.exe" (
  copy /y "dist_v7\MyPlyr\ffmpeg.exe" "%RELEASE_DIST%\MyPlyr\ffmpeg.exe" >nul
) else if exist "C:\Program Files\MyPlyr\ffmpeg.exe" (
  copy /y "C:\Program Files\MyPlyr\ffmpeg.exe" "%RELEASE_DIST%\MyPlyr\ffmpeg.exe" >nul
) else if exist "%LOCALAPPDATA%\Microsoft\WinGet\Links\ffmpeg.exe" (
  copy /y "%LOCALAPPDATA%\Microsoft\WinGet\Links\ffmpeg.exe" "%RELEASE_DIST%\MyPlyr\ffmpeg.exe" >nul
) else (
  echo    تنبيه: ما لقيت ffmpeg.exe — حطّه يدوياً في %RELEASE_DIST%\MyPlyr\
)

if exist "signing\MyPlyr-Publisher.cer" (
  copy /y "signing\MyPlyr-Publisher.cer" "%RELEASE_DIST%\MyPlyr\MyPlyr-Publisher.cer" >nul
)
if exist "assets\README-اقرأني.txt" (
  copy /y "assets\README-اقرأني.txt" "%RELEASE_DIST%\MyPlyr\README-اقرأني.txt" >nul
)
if exist "assets\Run-MyPlyr-WithLog.cmd" (
  copy /y "assets\Run-MyPlyr-WithLog.cmd" "%RELEASE_DIST%\MyPlyr\Run-MyPlyr-WithLog.cmd" >nul
)
if exist "assets\icon.ico" (
  copy /y "assets\icon.ico" "%RELEASE_DIST%\MyPlyr\icon.ico" >nul
)

if not exist "%RELEASE_DIST%\MyPlyr\yt-dlp.exe" (
  if exist "%LOCALAPPDATA%\MyPlyrDesktop\yt-dlp.exe" (
    copy /y "%LOCALAPPDATA%\MyPlyrDesktop\yt-dlp.exe" "%RELEASE_DIST%\MyPlyr\yt-dlp.exe" >nul
  ) else (
    echo    Missing yt-dlp.exe: add the verified engine beside MyPlyr.exe before packaging.
    goto :err
  )
)

echo [4/5] التحقق من الملف التنفيذي %RELEASE_DIST%\MyPlyr\MyPlyr.exe
if not exist "%RELEASE_DIST%\MyPlyr\MyPlyr.exe" (
  echo    خطأ: لم يتم إنشاء %RELEASE_DIST%\MyPlyr\MyPlyr.exe
  goto :err
)
for %%I in ("%RELEASE_DIST%\MyPlyr\MyPlyr.exe") do (
  if %%~zI equ 0 (
    echo    خطأ: حجم %RELEASE_DIST%\MyPlyr\MyPlyr.exe فارغ (0 بايت)
    goto :err
  )
)

echo [5/5] بناء المثبّت بـInno Setup
set "ISCC=%LOCALAPPDATA%\Programs\Inno Setup 6\ISCC.exe"
if not exist "%ISCC%" set "ISCC=C:\Program Files (x86)\Inno Setup 6\ISCC.exe"
if not exist "%ISCC%" set "ISCC=C:\Program Files\Inno Setup 6\ISCC.exe"
if not exist "%ISCC%" (
  echo    تنبيه: ISCC غير موجود — نزّل Inno Setup 6 أو عدّل setup_v7.iss وابنِ يدوياً
  goto :done
)
"%ISCC%" /DDistSourceDir="%RELEASE_DIST%\MyPlyr" setup_v7.iss || goto :err

:done
echo.
echo تم. الناتج:
echo   %RELEASE_DIST%\MyPlyr\MyPlyr.exe          (النسخة المحمولة)
echo   installer_v7\MyPlyr_Setup_v7.21.0.exe (المثبّت الكامل)
goto :eof

:err
echo.
echo فشل البناء — راجع الرسائل فوق.
exit /b 1
