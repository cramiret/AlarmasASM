@echo off
setlocal
cd /d "%~dp0"
echo Prueba HTTP sin credenciales. No valida usuario, password ni permisos.
java -cp elastic-connection-test.jar asm.ElasticHttpProbe config\elastic-test.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo de salida: %RESULT%
echo Informe: diagnosticos\elastic-http-report.json
pause
exit /b %RESULT%
