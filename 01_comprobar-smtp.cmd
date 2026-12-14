@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -jar alarmas-asm-notificaciones.jar smtp-check config\notificaciones.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo: %RESULT%. Comprobacion TLS y autenticacion. No se transmitio DATA.
echo Reporte HTML y JSON en resultados-notificaciones.
pause
exit /b %RESULT%
