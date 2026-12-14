#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior}"
test_dir=$(mktemp -d)
trap 'rm -rf "$test_dir"' EXIT
"$JAVA_HOME/bin/keytool" -genkeypair -alias local -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=localhost' -ext 'SAN=dns:localhost,ip:127.0.0.1' -ext 'BC=ca:true' -storetype PKCS12 -keystore "$test_dir/local.p12" -storepass local-test-only -keypass local-test-only >/dev/null 2>&1
"$JAVA_HOME/bin/keytool" -exportcert -rfc -alias local -keystore "$test_dir/local.p12" -storepass local-test-only -file "$test_dir/local.crt" >/dev/null 2>&1
mkdir -p target/revision-servicio/classes
find src/main/java/net src/test/java/net/nextret/alarmas/asm/ejecucion -name '*.java' > target/revision-servicio/sources.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/revision-servicio/classes @target/revision-servicio/sources.txt
"$JAVA_HOME/bin/java" -cp 'target/revision-servicio/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.ejecucion.TransportesLocalesTests "$test_dir/local.p12" "$test_dir/local.crt"
