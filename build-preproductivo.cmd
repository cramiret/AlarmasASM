@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME (echo Indicar JAVA_HOME de JDK 9 o posterior & exit /b 1)
if exist target\preproductivo rmdir /s /q target\preproductivo
mkdir target\preproductivo\classes
mkdir target\preproductivo\paquete
(for /r src\main\java\net %%f in (*.java) do @echo "%%f") > target\preproductivo\sources.txt
"%JAVA_HOME%\bin\javac.exe" --release 8 -encoding UTF-8 -cp lib\gson-2.13.2.jar -d target\preproductivo\classes @target\preproductivo\sources.txt
if errorlevel 1 exit /b 1
xcopy /e /i /q target\preproductivo\classes\net target\preproductivo\paquete\net >nul
pushd target\preproductivo\paquete
"%JAVA_HOME%\bin\jar.exe" xf ..\..\..\lib\gson-2.13.2.jar
if exist META-INF\versions rmdir /s /q META-INF\versions
if exist META-INF\*.SF del META-INF\*.SF
if exist META-INF\*.RSA del META-INF\*.RSA
if exist META-INF\*.DSA del META-INF\*.DSA
popd
if not exist target\preproductivo\paquete\licenses mkdir target\preproductivo\paquete\licenses
copy licenses\GSON-LICENSE.txt target\preproductivo\paquete\licenses\ >nul
(echo Manifest-Version: 1.0& echo Main-Class: net.nextret.alarmas.asm.ejecucion.AplicacionAlarmas& echo Implementation-Version: 0.1& echo.) > target\preproductivo\MANIFEST.MF
"%JAVA_HOME%\bin\jar.exe" cfm target\preproductivo\AlarmasASM-v0.1.jar target\preproductivo\MANIFEST.MF -C target\preproductivo\paquete .
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\java.exe" -jar target\preproductivo\AlarmasASM-v0.1.jar --version
