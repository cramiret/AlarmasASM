@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -Xmx1024m -jar reporte-incidencias.jar config\reporte.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo de salida: %RESULT%
echo Reportes HTML y JSON en una nueva subcarpeta de reportes.
pause
exit /b %RESULT%
