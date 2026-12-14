@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME de JDK 8 para compilar.
  exit /b 1
)
if exist target\poll rmdir /s /q target\poll
mkdir target\poll\classes
mkdir target\poll\tests
mkdir target\poll\fat\licenses
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp lib\gson-2.13.2.jar -d target\poll\classes src\main\java\asm\ClientIndexCatalog.java src\main\java\asm\OfflineReader.java src\main\java\asm\BetaScope.java src\main\java\asm\ElasticConnectionTest.java src\main\java\asm\ElasticWindowReader.java src\main\java\asm\Notification.java src\main\java\asm\NotificationOutbox.java src\main\java\asm\SqlConnections.java src\main\java\asm\TechnologyDetails.java src\main\java\asm\ProcessResult.java src\main\java\asm\JdbcStore.java src\main\java\asm\PollSchema.java src\main\java\asm\PollSchedule.java src\main\java\asm\PollCycle.java src\main\java\asm\PollRunReport.java src\main\java\asm\PeriodicMasmApp.java src\main\java\net\nextret\alarmas\asm\conexiones\elastic\*.java src\main\java\net\nextret\alarmas\asm\dominio\Model.java src\main\java\net\nextret\alarmas\asm\procesamiento\Engine.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "target\poll\classes;lib\gson-2.13.2.jar" -d target\poll\tests src\test\java\asm\JdbcMemory.java src\test\java\asm\PollingTests.java src\test\java\asm\PollSchemaTests.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\poll\tests;target\poll\classes;lib\gson-2.13.2.jar" asm.PollingTests
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\poll\tests;target\poll\classes;lib\gson-2.13.2.jar" asm.PollSchemaTests
if errorlevel 1 exit /b 1
xcopy /e /i /q target\poll\classes\asm target\poll\fat\asm >nul
xcopy /e /i /q target\poll\classes\net target\poll\fat\net >nul
pushd target\poll\fat
"%JAVA_HOME%\bin\jar.exe" xf ..\..\..\lib\gson-2.13.2.jar
if errorlevel 1 (popd & exit /b 1)
popd
copy /y licenses\GSON-LICENSE.txt target\poll\fat\licenses\ >nul
(echo Manifest-Version: 1.0&echo Main-Class: asm.PeriodicMasmApp&echo Class-Path: lib/mssql-jdbc.jar&echo.) > target\poll\manifest.mf
"%JAVA_HOME%\bin\jar.exe" cfm target\alarmas-asm-piloto.jar target\poll\manifest.mf -C target\poll\fat .
exit /b %errorlevel%
