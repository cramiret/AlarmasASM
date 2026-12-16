@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME apuntando a un JDK 8 para comprobar el almacenamiento.
  exit /b 1
)
if not exist target\revision-almacen\classes mkdir target\revision-almacen\classes
(for /r src\main\java\net %%f in (*.java) do @echo "%%f") > target\revision-almacen\sources.txt
(for /r src\test\java\net\nextret\alarmas\asm\persistencia\archivos %%f in (*.java) do @echo "%%f") >> target\revision-almacen\sources.txt
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp lib\gson-2.13.2.jar -d target\revision-almacen\classes @target\revision-almacen\sources.txt
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -Xmx96m -cp "target\revision-almacen\classes;lib\gson-2.13.2.jar" net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocalTests
exit /b %errorlevel%
