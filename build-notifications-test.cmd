@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME de JDK 8 para compilar.
  exit /b 1
)
if exist target\notifications-test rmdir /s /q target\notifications-test
mkdir target\notifications-test\classes
mkdir target\notifications-test\tests
mkdir target\notifications-test\fat\licenses
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "lib\*" -d target\notifications-test\classes src\main\java\asm\LocalCredentials.java src\main\java\asm\notifytest\*.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "target\notifications-test\classes;lib\*" -d target\notifications-test\tests src\test\java\asm\notifytest\*.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\keytool.exe" -genkeypair -alias localhost-test -keyalg RSA -keysize 2048 -validity 2 -dname CN=localhost -ext SAN=dns:localhost -ext BC=ca:true -storetype JKS -keystore target\notifications-test\localhost-test.jks -storepass test-local-only -keypass test-local-only -noprompt
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\keytool.exe" -exportcert -rfc -alias localhost-test -keystore target\notifications-test\localhost-test.jks -storepass test-local-only -file target\notifications-test\localhost-test.crt
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\notifications-test\tests;target\notifications-test\classes;lib\*" asm.notifytest.TransportTests target\notifications-test\localhost-test.jks target\notifications-test\localhost-test.crt
if errorlevel 1 exit /b 1
xcopy /e /i /q target\notifications-test\classes\asm target\notifications-test\fat\asm >nul
pushd target\notifications-test\fat
for %%D in (gson-2.13.2.jar jakarta.mail-2.0.1.jar jakarta.activation-2.0.1.jar) do (
  "%JAVA_HOME%\bin\jar.exe" xf ..\..\..\lib\%%D
  if errorlevel 1 (popd & exit /b 1)
)
popd
del /q target\notifications-test\fat\META-INF\*.SF target\notifications-test\fat\META-INF\*.RSA target\notifications-test\fat\META-INF\*.DSA 2>nul
copy /y licenses\GSON-LICENSE.txt target\notifications-test\fat\licenses\ >nul
copy /y licenses\JAKARTA-* target\notifications-test\fat\licenses\ >nul
(echo Manifest-Version: 1.0&echo Main-Class: asm.notifytest.NotifyTestApp&echo.) > target\notifications-test\manifest.mf
"%JAVA_HOME%\bin\jar.exe" cfm target\alarmas-asm-notificaciones.jar target\notifications-test\manifest.mf -C target\notifications-test\fat .
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\notifications-test\tests;target\alarmas-asm-notificaciones.jar" asm.notifytest.LauncherTests target\alarmas-asm-notificaciones.jar target\notifications-test\localhost-test.jks target\notifications-test\localhost-test.crt
exit /b %errorlevel%
