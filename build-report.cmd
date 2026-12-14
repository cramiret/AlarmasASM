@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME de JDK 8 para compilar.
  exit /b 1
)
if exist target\report rmdir /s /q target\report
mkdir target\report\classes
mkdir target\report\tests
mkdir target\report\fat\licenses
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp lib\gson-2.13.2.jar -d target\report\classes src\main\java\asm\ClientIndexCatalog.java src\main\java\asm\OfflineReader.java src\main\java\asm\ElasticConnectionTest.java src\main\java\asm\IncidentReport.java src\main\java\asm\ElasticWindowReader.java src\main\java\asm\ElasticIncidentReport.java src\main\java\asm\TraceProcessor.java src\main\java\asm\MasmTraceReport.java src\main\java\asm\BetaScope.java src\main\java\net\nextret\alarmas\asm\conexiones\elastic\*.java src\main\java\net\nextret\alarmas\asm\dominio\Model.java src\main\java\net\nextret\alarmas\asm\procesamiento\Engine.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "target\report\classes;lib\gson-2.13.2.jar" -d target\report\tests src\test\java\asm\IncidentReportTests.java src\test\java\asm\ElasticReportTests.java src\test\java\asm\MasmTraceTests.java src\test\java\asm\BetaReportTests.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\keytool.exe" -genkeypair -alias localhost-test -keyalg RSA -keysize 2048 -validity 2 -dname CN=localhost -ext SAN=dns:localhost -ext BC=ca:true -storetype JKS -keystore target\report\localhost-test.jks -storepass test-local-only -keypass test-local-only -noprompt
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\report\tests;target\report\classes;lib\gson-2.13.2.jar" asm.IncidentReportTests
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\report\tests;target\report\classes;lib\gson-2.13.2.jar" asm.ElasticReportTests target\report\localhost-test.jks
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\report\tests;target\report\classes;lib\gson-2.13.2.jar" asm.MasmTraceTests
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\report\tests;target\report\classes;lib\gson-2.13.2.jar" asm.BetaReportTests
if errorlevel 1 exit /b 1
xcopy /e /i /q target\report\classes\asm target\report\fat\asm >nul
xcopy /e /i /q target\report\classes\net target\report\fat\net >nul
pushd target\report\fat
"%JAVA_HOME%\bin\jar.exe" xf ..\..\..\lib\gson-2.13.2.jar
if errorlevel 1 (popd & exit /b 1)
popd
copy /y licenses\GSON-LICENSE.txt target\report\fat\licenses\ >nul
(echo Manifest-Version: 1.0&echo Main-Class: asm.ElasticIncidentReport&echo.) > target\report\manifest.mf
"%JAVA_HOME%\bin\jar.exe" cfm target\reporte-incidencias.jar target\report\manifest.mf -C target\report\fat .
if errorlevel 1 exit /b 1
(echo Manifest-Version: 1.0&echo Main-Class: asm.MasmTraceReport&echo.) > target\report\trace-manifest.mf
"%JAVA_HOME%\bin\jar.exe" cfm target\traza-masm.jar target\report\trace-manifest.mf -C target\report\fat .
exit /b %errorlevel%
