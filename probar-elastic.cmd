@echo off
setlocal
cd /d "%~dp0"
java -jar elastic-connection-test.jar config\elastic-test.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo de salida: %RESULT%
echo Informe: diagnosticos\elastic-report.json
pause
exit /b %RESULT%
