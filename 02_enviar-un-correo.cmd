@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -jar alarmas-asm-notificaciones.jar send-one config\notificaciones.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo: %RESULT%. Revisar reporte y bandeja antes de repetir este comando.
echo Esta prueba envia como maximo un correo por ejecucion, sin reintentos automaticos.
pause
exit /b %RESULT%
