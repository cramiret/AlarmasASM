@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME apuntando a un JDK 8.
  exit /b 1
)
if exist target\v032 rmdir /s /q target\v032
mkdir target\v032\classes target\v032\test-classes target\v032\paquete
(for /r src\main\java\net %%f in (*.java) do @echo "%%f") > target\v032\sources.txt
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp lib\gson-2.13.2.jar -d target\v032\classes @target\v032\sources.txt
if errorlevel 1 exit /b 1
(for /r src\test\java\net\nextret\alarmas\asm\ejecucion\sql %%f in (*.java) do @echo "%%f") > target\v032\tests.txt
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "target\v032\classes;lib\gson-2.13.2.jar" -d target\v032\test-classes @target\v032\tests.txt
if errorlevel 1 exit /b 1
for %%t in (PruebasSqlV02 PruebasRepositorioSql PruebasContratoWebhook PruebasFiltrosV03 PruebasEvidenciasV03 PruebasContadoresV031 PruebasContratoV032) do (
 "%JAVA_HOME%\bin\java.exe" -Xmx256m -cp "target\v032\test-classes;target\v032\classes;lib\gson-2.13.2.jar" net.nextret.alarmas.asm.ejecucion.sql.%%t
 if errorlevel 1 exit /b 1
)
xcopy target\v032\classes\net target\v032\paquete\net\ /e /i /q >nul
if errorlevel 1 exit /b 1
del /q target\v032\paquete\net\nextret\alarmas\asm\exportacion\sql\ExportadorScriptsSql*.class
del /q target\v032\paquete\net\nextret\alarmas\asm\ejecucion\AplicacionAlarmas*.class target\v032\paquete\net\nextret\alarmas\asm\ejecucion\ServicioAlarmas*.class
copy /y src\main\resources\diagnostico-sql-esquema.json target\v032\paquete\ >nul
pushd target\v032\paquete
"%JAVA_HOME%\bin\jar.exe" xf ..\..\..\lib\gson-2.13.2.jar
if errorlevel 1 (popd & exit /b 1)
if exist META-INF\versions rmdir /s /q META-INF\versions
del /q META-INF\*.SF META-INF\*.RSA META-INF\*.DSA 2>nul
mkdir licenses
copy /y ..\..\..\licenses\GSON-LICENSE.txt licenses\ >nul
copy /y ..\..\..\licenses\MSSQL-JDBC-LICENSE.txt licenses\ >nul
popd
(echo Manifest-Version: 1.0&echo Main-Class: net.nextret.alarmas.asm.ejecucion.sql.AplicacionAlarmasSql&echo Class-Path: lib/mssql-jdbc.jar&echo Implementation-Version: 0.3.2&echo Implementation-Build: webhook-cliente-v032&echo.) > target\v032\MANIFEST.MF
"%JAVA_HOME%\bin\jar.exe" cfm target\v032\AlarmasASM-v0.3.2.jar target\v032\MANIFEST.MF -C target\v032\paquete .
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -Djsse.enableCBCProtection=false -jar target\v032\AlarmasASM-v0.3.2.jar --version
exit /b %errorlevel%
