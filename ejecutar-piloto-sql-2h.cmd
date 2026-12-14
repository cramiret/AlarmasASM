@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -Xmx1024m -jar alarmas-asm-piloto.jar run config\piloto-sql.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo de salida: %RESULT%
echo Reporte HTML y JSON en ejecuciones-sql. No se borran tablas automaticamente.
pause
exit /b %RESULT%
