@echo off
setlocal
cd /d "%~dp0"
java -jar alarmas-asm.jar dispatch config\asm.properties
exit /b %errorlevel%
