@echo off
setlocal
cd /d "%~dp0"
if "%~1"=="" (
  echo Uso: ejecutar-sql.cmd archivo1.json [archivo2.json ...]
  echo Definir ASM_SQL_USER y ASM_SQL_PASSWORD en esta sesion, instalar el driver y habilitar sql.writeEnabled.
  exit /b 1
)
java -jar alarmas-asm.jar sql config\asm.properties %*
exit /b %errorlevel%
