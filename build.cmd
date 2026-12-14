@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (
  echo Definir JAVA_HOME apuntando a un JDK 8 antes de compilar.
  exit /b 1
)
if not exist target\classes mkdir target\classes
if not exist target\test-classes mkdir target\test-classes
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "lib\*" -d target\classes src\main\java\asm\*.java src\main\java\asm\notifytest\*.java src\main\java\net\nextret\alarmas\asm\conexiones\elastic\*.java src\main\java\net\nextret\alarmas\asm\dominio\Model.java src\main\java\net\nextret\alarmas\asm\procesamiento\Engine.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\javac.exe" -source 1.8 -target 1.8 -encoding UTF-8 -cp "target\classes;lib\*" -d target\test-classes src\test\java\asm\*.java
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\test-classes;target\classes;lib\*" asm.OfflineTests
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\test-classes;target\classes;lib\*" asm.ClientIndexCatalogTests
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\test-classes;target\classes;lib\*" asm.NotificationTests
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -cp "target\test-classes;target\classes;lib\*" asm.OutboxTests
if errorlevel 1 exit /b 1
if exist target\fat rmdir /s /q target\fat
mkdir target\fat
xcopy /e /i /q target\classes\asm target\fat\asm >nul
xcopy /e /i /q target\classes\net target\fat\net >nul
pushd target\fat
for %%D in (gson-2.13.2.jar jakarta.mail-2.0.1.jar jakarta.activation-2.0.1.jar) do (
  "%JAVA_HOME%\bin\jar.exe" xf ..\..\lib\%%D
  if errorlevel 1 (popd & exit /b 1)
)
if errorlevel 1 (popd & exit /b 1)
popd
del /q target\fat\META-INF\*.SF target\fat\META-INF\*.RSA target\fat\META-INF\*.DSA 2>nul
mkdir target\fat\licenses
copy /y licenses\* target\fat\licenses\ >nul
(echo Manifest-Version: 1.0&echo Main-Class: asm.Main&echo Class-Path: lib/mssql-jdbc.jar&echo.) > target\manifest.mf
"%JAVA_HOME%\bin\jar.exe" cfm target\alarmas-asm.jar target\manifest.mf -C target\fat .
exit /b %errorlevel%
