@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -jar alarmas-asm-notificaciones.jar webhook-receive config\notificaciones.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Receptor terminado. Codigo: %RESULT%. Capturas en resultados-webhook.
pause
exit /b %RESULT%
