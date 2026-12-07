@echo off
setlocal
cd /d "%~dp0"
java -jar alarmas-asm.jar preview config\asm.properties muestras\02_MuestraSelenium_OK.json muestras\03_MuestraMASM_Error.json muestras\09_MuestraOnDemand.json
exit /b %errorlevel%
