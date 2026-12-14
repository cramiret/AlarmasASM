@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -Xmx1024m -jar traza-masm.jar config\traza-masm.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo de salida: %RESULT%
echo HTML y JSON de registros y procesamiento en una subcarpeta de reportes-traza.
pause
exit /b %RESULT%
