@echo off
setlocal
cd /d "%~dp0"
if not exist config\asm-v02.local.properties (
 copy config\asm-v02.properties config\asm-v02.local.properties >nul
 echo Se creo config\asm-v02.local.properties. Revisar endpoints y certificado antes de ejecutar.
 pause
 exit /b 1
)
set "JAVA_EXE=java"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -Djsse.enableCBCProtection=false -Dfile.encoding=UTF-8 -Xms64m -Xmx512m -jar AlarmasASM-v0.2.jar validar-sql config\asm-v02.local.properties
set "SALIDA=%errorlevel%"
echo.
echo Ejecucion finalizada con codigo %SALIDA%.
pause
exit /b %SALIDA%
