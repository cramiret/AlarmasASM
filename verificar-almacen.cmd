@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME apuntando a un JDK 8 para comprobar el almacenamiento.
  exit /b 1
)
if not exist target\revision-almacen\classes mkdir target\revision-almacen\classes
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp lib\gson-2.13.2.jar -d target\revision-almacen\classes src\main\java\net\nextret\alarmas\asm\configuracion\*.java src\main\java\net\nextret\alarmas\asm\dominio\*.java src\main\java\net\nextret\alarmas\asm\procesamiento\*.java src\main\java\net\nextret\alarmas\asm\conexiones\elastic\*.java src\main\java\net\nextret\alarmas\asm\notificaciones\webhook\*.java src\main\java\net\nextret\alarmas\asm\persistencia\archivos\*.java src\test\java\net\nextret\alarmas\asm\persistencia\archivos\*.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -Xmx96m -cp "target\revision-almacen\classes;lib\gson-2.13.2.jar" net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocalTests
exit /b %errorlevel%
