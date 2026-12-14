@echo off
setlocal
cd /d "%~dp0"
if not exist "config\preproductivo.local.properties" (
  copy "config\preproductivo.properties" "config\preproductivo.local.properties" >nul
  echo Complete config\preproductivo.local.properties antes de ejecutar.
  pause
  exit /b 1
)
set "ASM_JAVA=java"
if defined JAVA_HOME set "ASM_JAVA=%JAVA_HOME%\bin\java.exe"
"%ASM_JAVA%" -Xms64m -Xmx512m -Dfile.encoding=UTF-8 -jar AlarmasASM-v0.1.jar credenciales config\preproductivo.local.properties
set "ASM_EXIT=%ERRORLEVEL%"
echo.
echo Fin de ejecucion. Codigo: %ASM_EXIT%
pause
exit /b %ASM_EXIT%
