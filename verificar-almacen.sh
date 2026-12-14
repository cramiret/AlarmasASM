#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior; se comprueba compatibilidad con Java 8}"
mkdir -p target/revision-almacen/classes
sources=(
  src/main/java/net/nextret/alarmas/asm/configuracion/*.java
  src/main/java/net/nextret/alarmas/asm/dominio/*.java
  src/main/java/net/nextret/alarmas/asm/procesamiento/*.java
  src/main/java/net/nextret/alarmas/asm/conexiones/elastic/*.java
  src/main/java/net/nextret/alarmas/asm/notificaciones/webhook/*.java
  src/main/java/net/nextret/alarmas/asm/persistencia/archivos/*.java
  src/test/java/net/nextret/alarmas/asm/persistencia/archivos/*.java
)
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/revision-almacen/classes "${sources[@]}"
"$JAVA_HOME/bin/java" -Xmx96m -cp 'target/revision-almacen/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocalTests
