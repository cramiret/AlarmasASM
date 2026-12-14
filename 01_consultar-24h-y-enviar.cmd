@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -Xmx1024m -jar alarmas-asm-elastic-mail.jar query-send config\elastic-mail.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo: %RESULT%. Reportes HTML y JSON en resultados-elastic-mail.
echo Este comando pregunta las horas a consultar, entre 1 y 100, y envia por incidencia DOWN.
echo Para reanudar el mismo reporte, usar 02; no se necesita repetir la consulta.
pause
exit /b %RESULT%
