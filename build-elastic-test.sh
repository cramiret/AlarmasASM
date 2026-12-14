#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de un JDK 9 o posterior}"
mkdir -p target/elastic/classes target/elastic/tests
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/elastic/classes src/main/java/asm/ElasticConnectionTest.java src/main/java/asm/ElasticHttpProbe.java
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/elastic/classes:lib/gson-2.13.2.jar' -d target/elastic/tests src/test/java/asm/ElasticConnectionTestTests.java src/test/java/asm/ElasticHttpProbeTests.java
rm -f target/elastic/localhost-test.jks
"$JAVA_HOME/bin/keytool" -genkeypair -alias localhost-test -keyalg RSA -keysize 2048 -validity 2 -dname CN=localhost -ext SAN=dns:localhost -ext BC=ca:true -storetype JKS -keystore target/elastic/localhost-test.jks -storepass test-local-only -keypass test-local-only -noprompt
"$JAVA_HOME/bin/java" -cp 'target/elastic/tests:target/elastic/classes:lib/gson-2.13.2.jar' asm.ElasticConnectionTestTests target/elastic/localhost-test.jks
"$JAVA_HOME/bin/java" -cp 'target/elastic/tests:target/elastic/classes:lib/gson-2.13.2.jar' asm.ElasticHttpProbeTests
rm -rf target/elastic/fat
mkdir -p target/elastic/fat/licenses
cp -R target/elastic/classes/asm target/elastic/fat/
(cd target/elastic/fat && "$JAVA_HOME/bin/jar" xf ../../../lib/gson-2.13.2.jar)
cp licenses/GSON-LICENSE.txt target/elastic/fat/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: asm.ElasticConnectionTest\n\n' > target/elastic/manifest.mf
"$JAVA_HOME/bin/jar" cfm target/elastic-connection-test.jar target/elastic/manifest.mf -C target/elastic/fat .
