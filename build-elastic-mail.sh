#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior}"
rm -rf target/elastic-mail
mkdir -p target/elastic-mail/classes target/elastic-mail/tests target/elastic-mail/fat/licenses
sources=()
for name in ClientIndexCatalog OfflineReader ElasticConnectionTest IncidentReport ElasticWindowReader ElasticIncidentReport BetaScope LookbackHours LocalCredentials ElasticBetaMailSource ElasticMail24App; do sources+=("src/main/java/asm/$name.java"); done
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'lib/*' -d target/elastic-mail/classes "${sources[@]}" src/main/java/net/nextret/alarmas/asm/conexiones/elastic/*.java src/main/java/net/nextret/alarmas/asm/dominio/Model.java src/main/java/net/nextret/alarmas/asm/procesamiento/Engine.java src/main/java/asm/notifytest/*.java
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/elastic-mail/classes:lib/*' -d target/elastic-mail/tests src/test/java/asm/IncidentReportTests.java src/test/java/asm/ElasticReportTests.java src/test/java/asm/BetaReportTests.java src/test/java/asm/ElasticMailSourceTests.java src/test/java/asm/LocalCredentialsTests.java src/test/java/asm/notifytest/TransportTests.java src/test/java/asm/notifytest/BatchMailTests.java src/test/java/asm/notifytest/IntegratedMailTests.java
"$JAVA_HOME/bin/keytool" -genkeypair -alias localhost-test -keyalg RSA -keysize 2048 -validity 2 -dname CN=localhost -ext SAN=dns:localhost -ext BC=ca:true -storetype JKS -keystore target/elastic-mail/localhost-test.jks -storepass test-local-only -keypass test-local-only -noprompt
"$JAVA_HOME/bin/keytool" -exportcert -rfc -alias localhost-test -keystore target/elastic-mail/localhost-test.jks -storepass test-local-only -file target/elastic-mail/localhost-test.crt
for test in asm.IncidentReportTests asm.BetaReportTests asm.ElasticMailSourceTests asm.LocalCredentialsTests asm.notifytest.BatchMailTests; do
  "$JAVA_HOME/bin/java" -cp 'target/elastic-mail/tests:target/elastic-mail/classes:lib/*' "$test"
done
cp -R target/elastic-mail/classes/asm target/elastic-mail/classes/net target/elastic-mail/fat/
for dep in gson-2.13.2.jar jakarta.mail-2.0.1.jar jakarta.activation-2.0.1.jar; do (cd target/elastic-mail/fat && "$JAVA_HOME/bin/jar" xf "../../../lib/$dep"); done
rm -f target/elastic-mail/fat/META-INF/MANIFEST.MF target/elastic-mail/fat/META-INF/*.SF target/elastic-mail/fat/META-INF/*.RSA target/elastic-mail/fat/META-INF/*.DSA
cp licenses/GSON-LICENSE.txt licenses/JAKARTA-* target/elastic-mail/fat/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: asm.ElasticMail24App\n\n' > target/elastic-mail/manifest.mf
"$JAVA_HOME/bin/jar" cfm target/alarmas-asm-elastic-mail.jar target/elastic-mail/manifest.mf -C target/elastic-mail/fat .
"$JAVA_HOME/bin/java" -cp 'target/elastic-mail/tests:target/alarmas-asm-elastic-mail.jar' asm.notifytest.IntegratedMailTests target/alarmas-asm-elastic-mail.jar target/elastic-mail/localhost-test.jks target/elastic-mail/localhost-test.crt
