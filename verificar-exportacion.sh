#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior para comprobar compatibilidad con Java 8}"
mkdir -p target/revision-exportacion/classes
find src/main/java/net src/test/java/net/nextret/alarmas/asm/exportacion/sql -name '*.java' > target/revision-exportacion/sources.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/revision-exportacion/classes @target/revision-exportacion/sources.txt
"$JAVA_HOME/bin/java" -Xmx96m -cp 'target/revision-exportacion/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.exportacion.sql.MapeadorIncidenciaSqlTests
"$JAVA_HOME/bin/java" -Xmx96m -cp 'target/revision-exportacion/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.exportacion.sql.ExportadorScriptsSqlTests target/revision-exportacion/ejemplos
