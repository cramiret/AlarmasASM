@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -Xmx1024m -jar alarmas-asm-elastic-mail.jar resume-send config\elastic-mail.local.properties
set "RESULT=%ERRORLEVEL%"
echo.
echo Codigo: %RESULT%. Se utiliza el ultimo reporte guardado, sin consultar Elastic ni SQL.
echo Los correos ya aceptados se omiten; revisar los indeterminados antes de repetirlos.
pause
exit /b %RESULT%
