@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME apuntando a un JDK 8 para compilar.
  exit /b 1
)
if not exist target\elastic\classes mkdir target\elastic\classes
if not exist target\elastic\tests mkdir target\elastic\tests
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp lib\gson-2.13.2.jar -d target\elastic\classes src\main\java\asm\ElasticConnectionTest.java src\main\java\asm\ElasticHttpProbe.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "target\elastic\classes;lib\gson-2.13.2.jar" -d target\elastic\tests src\test\java\asm\ElasticConnectionTestTests.java src\test\java\asm\ElasticHttpProbeTests.java
if errorlevel 1 exit /b 1
if exist target\elastic\localhost-test.jks del target\elastic\localhost-test.jks
"%JAVA_HOME%\bin\keytool.exe" -genkeypair -alias localhost-test -keyalg RSA -keysize 2048 -validity 2 -dname CN=localhost -ext SAN=dns:localhost -ext BC=ca:true -storetype JKS -keystore target\elastic\localhost-test.jks -storepass test-local-only -keypass test-local-only -noprompt
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\elastic\tests;target\elastic\classes;lib\gson-2.13.2.jar" asm.ElasticConnectionTestTests target\elastic\localhost-test.jks
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\elastic\tests;target\elastic\classes;lib\gson-2.13.2.jar" asm.ElasticHttpProbeTests
if errorlevel 1 exit /b 1
if exist target\elastic\fat rmdir /s /q target\elastic\fat
mkdir target\elastic\fat\licenses
xcopy /e /i /q target\elastic\classes\asm target\elastic\fat\asm >nul
pushd target\elastic\fat
"%JAVA_HOME%\bin\jar.exe" xf ..\..\..\lib\gson-2.13.2.jar
if errorlevel 1 (popd & exit /b 1)
popd
copy /y licenses\GSON-LICENSE.txt target\elastic\fat\licenses\ >nul
(echo Manifest-Version: 1.0&echo Main-Class: asm.ElasticConnectionTest&echo.) > target\elastic\manifest.mf
"%JAVA_HOME%\bin\jar.exe" cfm target\elastic-connection-test.jar target\elastic\manifest.mf -C target\elastic\fat .
exit /b %errorlevel%
