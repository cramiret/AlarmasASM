#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior}"
rm -rf target/poll
mkdir -p target/poll/classes target/poll/tests target/poll/fat/asm target/poll/fat/licenses
sources=()
for name in ClientIndexCatalog OfflineReader BetaScope ElasticConnectionTest ElasticWindowReader Notification NotificationOutbox SqlConnections TechnologyDetails ProcessResult JdbcStore PollSchema PollSchedule PollCycle PollRunReport PeriodicMasmApp; do sources+=("src/main/java/asm/$name.java"); done
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/poll/classes "${sources[@]}" src/main/java/net/nextret/alarmas/asm/conexiones/elastic/*.java src/main/java/net/nextret/alarmas/asm/dominio/Model.java src/main/java/net/nextret/alarmas/asm/procesamiento/Engine.java
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/poll/classes:lib/gson-2.13.2.jar' -d target/poll/tests src/test/java/asm/JdbcMemory.java src/test/java/asm/PollingTests.java src/test/java/asm/PollSchemaTests.java
"$JAVA_HOME/bin/java" -cp 'target/poll/tests:target/poll/classes:lib/gson-2.13.2.jar' asm.PollingTests
"$JAVA_HOME/bin/java" -cp 'target/poll/tests:target/poll/classes:lib/gson-2.13.2.jar' asm.PollSchemaTests
cp target/poll/classes/asm/*.class target/poll/fat/asm/
cp -R target/poll/classes/net target/poll/fat/
(cd target/poll/fat && "$JAVA_HOME/bin/jar" xf ../../../lib/gson-2.13.2.jar)
cp licenses/GSON-LICENSE.txt target/poll/fat/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: asm.PeriodicMasmApp\nClass-Path: lib/mssql-jdbc.jar\n\n' > target/poll/manifest.mf
"$JAVA_HOME/bin/jar" cfm target/alarmas-asm-piloto.jar target/poll/manifest.mf -C target/poll/fat .
