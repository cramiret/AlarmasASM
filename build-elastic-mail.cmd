@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME de JDK 8 para compilar.
  exit /b 1
)
if exist target\elastic-mail rmdir /s /q target\elastic-mail
mkdir target\elastic-mail\classes
mkdir target\elastic-mail\tests
mkdir target\elastic-mail\fat\licenses
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "lib\*" -d target\elastic-mail\classes src\main\java\asm\ClientIndexCatalog.java src\main\java\asm\OfflineReader.java src\main\java\asm\ElasticConnectionTest.java src\main\java\asm\IncidentReport.java src\main\java\asm\ElasticWindowReader.java src\main\java\asm\ElasticIncidentReport.java src\main\java\asm\BetaScope.java src\main\java\asm\LookbackHours.java src\main\java\asm\LocalCredentials.java src\main\java\asm\ElasticBetaMailSource.java src\main\java\asm\ElasticMail24App.java src\main\java\asm\notifytest\*.java src\main\java\net\nextret\alarmas\asm\conexiones\elastic\*.java src\main\java\net\nextret\alarmas\asm\dominio\Model.java src\main\java\net\nextret\alarmas\asm\procesamiento\Engine.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "target\elastic-mail\classes;lib\*" -d target\elastic-mail\tests src\test\java\asm\IncidentReportTests.java src\test\java\asm\ElasticReportTests.java src\test\java\asm\BetaReportTests.java src\test\java\asm\ElasticMailSourceTests.java src\test\java\asm\LocalCredentialsTests.java src\test\java\asm\notifytest\TransportTests.java src\test\java\asm\notifytest\BatchMailTests.java src\test\java\asm\notifytest\IntegratedMailTests.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\keytool.exe" -genkeypair -alias localhost-test -keyalg RSA -keysize 2048 -validity 2 -dname CN=localhost -ext SAN=dns:localhost -ext BC=ca:true -storetype JKS -keystore target\elastic-mail\localhost-test.jks -storepass test-local-only -keypass test-local-only -noprompt
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\keytool.exe" -exportcert -rfc -alias localhost-test -keystore target\elastic-mail\localhost-test.jks -storepass test-local-only -file target\elastic-mail\localhost-test.crt
if errorlevel 1 exit /b 1
for %%T in (asm.IncidentReportTests asm.BetaReportTests asm.ElasticMailSourceTests asm.LocalCredentialsTests asm.notifytest.BatchMailTests) do (
  "%JAVA_HOME%\bin\java.exe" -cp "target\elastic-mail\tests;target\elastic-mail\classes;lib\*" %%T
  if errorlevel 1 exit /b 1
)
xcopy /e /i /q target\elastic-mail\classes\asm target\elastic-mail\fat\asm >nul
xcopy /e /i /q target\elastic-mail\classes\net target\elastic-mail\fat\net >nul
pushd target\elastic-mail\fat
for %%D in (gson-2.13.2.jar jakarta.mail-2.0.1.jar jakarta.activation-2.0.1.jar) do (
  "%JAVA_HOME%\bin\jar.exe" xf ..\..\..\lib\%%D
  if errorlevel 1 (popd & exit /b 1)
)
popd
del /q target\elastic-mail\fat\META-INF\*.SF target\elastic-mail\fat\META-INF\*.RSA target\elastic-mail\fat\META-INF\*.DSA 2>nul
copy /y licenses\GSON-LICENSE.txt target\elastic-mail\fat\licenses\ >nul
copy /y licenses\JAKARTA-* target\elastic-mail\fat\licenses\ >nul
(echo Manifest-Version: 1.0&echo Main-Class: asm.ElasticMail24App&echo.) > target\elastic-mail\manifest.mf
"%JAVA_HOME%\bin\jar.exe" cfm target\alarmas-asm-elastic-mail.jar target\elastic-mail\manifest.mf -C target\elastic-mail\fat .
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\elastic-mail\tests;target\alarmas-asm-elastic-mail.jar" asm.notifytest.IntegratedMailTests target\alarmas-asm-elastic-mail.jar target\elastic-mail\localhost-test.jks target\elastic-mail\localhost-test.crt
exit /b %errorlevel%
