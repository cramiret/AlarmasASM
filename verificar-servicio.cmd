@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (echo Indicar JAVA_HOME de JDK 9 o posterior & exit /b 1)
if not exist target\revision-servicio\classes mkdir target\revision-servicio\classes
(for /r src\main\java\net %%f in (*.java) do @echo "%%f") > target\revision-servicio\sources.txt
(for /r src\test\java\net\nextret\alarmas\asm\ejecucion %%f in (*.java) do @echo "%%f") >> target\revision-servicio\sources.txt
"%JAVA_HOME%\bin\javac.exe" --release 8 -encoding UTF-8 -cp lib\gson-2.13.2.jar -d target\revision-servicio\classes @target\revision-servicio\sources.txt
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -Xmx128m -cp "target\revision-servicio\classes;lib\gson-2.13.2.jar" net.nextret.alarmas.asm.ejecucion.ServicioAlarmasTests
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\revision-servicio\classes;lib\gson-2.13.2.jar" net.nextret.alarmas.asm.ejecucion.CredencialesPropertiesTests
