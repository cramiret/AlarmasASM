#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de un JDK 9 o posterior}"
rm -rf target/report
mkdir -p target/report/classes target/report/tests target/report/fat/asm target/report/fat/licenses
sources=()
for name in ClientIndexCatalog OfflineReader ElasticConnectionTest IncidentReport ElasticWindowReader ElasticIncidentReport TraceProcessor MasmTraceReport BetaScope; do sources+=("src/main/java/asm/$name.java"); done
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/report/classes "${sources[@]}" src/main/java/net/nextret/alarmas/asm/conexiones/elastic/*.java src/main/java/net/nextret/alarmas/asm/dominio/Model.java src/main/java/net/nextret/alarmas/asm/procesamiento/Engine.java
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/report/classes:lib/gson-2.13.2.jar' -d target/report/tests src/test/java/asm/IncidentReportTests.java src/test/java/asm/ElasticReportTests.java src/test/java/asm/MasmTraceTests.java src/test/java/asm/BetaReportTests.java
"$JAVA_HOME/bin/keytool" -genkeypair -alias localhost-test -keyalg RSA -keysize 2048 -validity 2 -dname CN=localhost -ext SAN=dns:localhost -ext BC=ca:true -storetype JKS -keystore target/report/localhost-test.jks -storepass test-local-only -keypass test-local-only -noprompt
"$JAVA_HOME/bin/java" -cp 'target/report/tests:target/report/classes:lib/gson-2.13.2.jar' asm.IncidentReportTests
"$JAVA_HOME/bin/java" -cp 'target/report/tests:target/report/classes:lib/gson-2.13.2.jar' asm.ElasticReportTests target/report/localhost-test.jks
"$JAVA_HOME/bin/java" -cp 'target/report/tests:target/report/classes:lib/gson-2.13.2.jar' asm.MasmTraceTests
"$JAVA_HOME/bin/java" -cp 'target/report/tests:target/report/classes:lib/gson-2.13.2.jar' asm.BetaReportTests
cp target/report/classes/asm/*.class target/report/fat/asm/
cp -R target/report/classes/net target/report/fat/
(cd target/report/fat && "$JAVA_HOME/bin/jar" xf ../../../lib/gson-2.13.2.jar)
cp licenses/GSON-LICENSE.txt target/report/fat/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: asm.ElasticIncidentReport\n\n' > target/report/manifest.mf
"$JAVA_HOME/bin/jar" cfm target/reporte-incidencias.jar target/report/manifest.mf -C target/report/fat .
printf 'Manifest-Version: 1.0\nMain-Class: asm.MasmTraceReport\n\n' > target/report/trace-manifest.mf
"$JAVA_HOME/bin/jar" cfm target/traza-masm.jar target/report/trace-manifest.mf -C target/report/fat .
