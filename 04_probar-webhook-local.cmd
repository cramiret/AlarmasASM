@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -jar alarmas-asm-notificaciones.jar webhook-send config\notificaciones.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo: %RESULT%. Se prueba el mismo evento dos veces; el segundo debe ser duplicado.
echo No se envio correo. Revisar resultados-notificaciones y resultados-webhook.
pause
exit /b %RESULT%
