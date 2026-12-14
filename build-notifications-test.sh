#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior}"
rm -rf target/notifications-test
mkdir -p target/notifications-test/classes target/notifications-test/tests target/notifications-test/fat/licenses
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'lib/*' -d target/notifications-test/classes src/main/java/asm/LocalCredentials.java src/main/java/asm/notifytest/*.java
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/notifications-test/classes:lib/*' -d target/notifications-test/tests src/test/java/asm/notifytest/*.java
"$JAVA_HOME/bin/keytool" -genkeypair -alias localhost-test -keyalg RSA -keysize 2048 -validity 2 -dname CN=localhost -ext SAN=dns:localhost -ext BC=ca:true -storetype JKS -keystore target/notifications-test/localhost-test.jks -storepass test-local-only -keypass test-local-only -noprompt
"$JAVA_HOME/bin/keytool" -exportcert -rfc -alias localhost-test -keystore target/notifications-test/localhost-test.jks -storepass test-local-only -file target/notifications-test/localhost-test.crt
"$JAVA_HOME/bin/java" -cp 'target/notifications-test/tests:target/notifications-test/classes:lib/*' asm.notifytest.TransportTests target/notifications-test/localhost-test.jks target/notifications-test/localhost-test.crt
cp -R target/notifications-test/classes/asm target/notifications-test/fat/
for dep in gson-2.13.2.jar jakarta.mail-2.0.1.jar jakarta.activation-2.0.1.jar; do
  (cd target/notifications-test/fat && "$JAVA_HOME/bin/jar" xf "../../../lib/$dep")
done
rm -f target/notifications-test/fat/META-INF/MANIFEST.MF target/notifications-test/fat/META-INF/*.SF target/notifications-test/fat/META-INF/*.RSA target/notifications-test/fat/META-INF/*.DSA
cp licenses/GSON-LICENSE.txt licenses/JAKARTA-* target/notifications-test/fat/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: asm.notifytest.NotifyTestApp\n\n' > target/notifications-test/manifest.mf
"$JAVA_HOME/bin/jar" cfm target/alarmas-asm-notificaciones.jar target/notifications-test/manifest.mf -C target/notifications-test/fat .
"$JAVA_HOME/bin/java" -cp 'target/notifications-test/tests:target/alarmas-asm-notificaciones.jar' asm.notifytest.LauncherTests target/alarmas-asm-notificaciones.jar target/notifications-test/localhost-test.jks target/notifications-test/localhost-test.crt
