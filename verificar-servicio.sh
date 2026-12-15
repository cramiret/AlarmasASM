#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior}"
mkdir -p target/revision-servicio/classes
find src/main/java/net src/test/java/net/nextret/alarmas/asm/ejecucion -name '*.java' > target/revision-servicio/sources.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/revision-servicio/classes @target/revision-servicio/sources.txt
"$JAVA_HOME/bin/java" -Xmx128m -cp 'target/revision-servicio/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.ejecucion.ServicioAlarmasTests
"$JAVA_HOME/bin/java" -cp 'target/revision-servicio/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.ejecucion.CredencialesPropertiesTests
