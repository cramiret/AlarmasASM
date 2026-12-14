#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior para comprobar compatibilidad con Java 8}"
mkdir -p target/revision-exportacion/classes
sources=(
  src/main/java/net/nextret/alarmas/asm/configuracion/*.java
  src/main/java/net/nextret/alarmas/asm/dominio/*.java
  src/main/java/net/nextret/alarmas/asm/procesamiento/*.java
  src/main/java/net/nextret/alarmas/asm/notificaciones/webhook/*.java
  src/main/java/net/nextret/alarmas/asm/persistencia/archivos/*.java
  src/main/java/net/nextret/alarmas/asm/exportacion/sql/*.java
  src/test/java/net/nextret/alarmas/asm/exportacion/sql/*.java
)
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/revision-exportacion/classes "${sources[@]}"
"$JAVA_HOME/bin/java" -Xmx96m -cp 'target/revision-exportacion/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.exportacion.sql.MapeadorIncidenciaSqlTests
"$JAVA_HOME/bin/java" -Xmx96m -cp 'target/revision-exportacion/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.exportacion.sql.ExportadorScriptsSqlTests target/revision-exportacion/ejemplos
