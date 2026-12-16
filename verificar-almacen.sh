#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior; se comprueba compatibilidad con Java 8}"
mkdir -p target/revision-almacen/classes
find src/main/java/net src/test/java/net/nextret/alarmas/asm/persistencia/archivos -name '*.java' > target/revision-almacen/sources.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/revision-almacen/classes @target/revision-almacen/sources.txt
"$JAVA_HOME/bin/java" -Xmx96m -cp 'target/revision-almacen/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.persistencia.archivos.AlmacenEstadoLocalTests
