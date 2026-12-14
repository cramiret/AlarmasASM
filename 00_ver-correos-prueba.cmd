@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -jar alarmas-asm-notificaciones.jar preview config\notificaciones.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo: %RESULT%. Vistas previas en resultados-notificaciones. No se envio correo.
pause
exit /b %RESULT%
