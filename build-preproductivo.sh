#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior}"
rm -rf target/preproductivo
mkdir -p target/preproductivo/classes target/preproductivo/paquete
find src/main/java/net -name '*.java' > target/preproductivo/sources.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/preproductivo/classes @target/preproductivo/sources.txt
cp -R target/preproductivo/classes/net target/preproductivo/paquete/
(cd target/preproductivo/paquete && "$JAVA_HOME/bin/jar" xf ../../../lib/gson-2.13.2.jar)
rm -rf target/preproductivo/paquete/META-INF/versions target/preproductivo/paquete/META-INF/*.SF target/preproductivo/paquete/META-INF/*.RSA target/preproductivo/paquete/META-INF/*.DSA
mkdir -p target/preproductivo/paquete/licenses
cp licenses/GSON-LICENSE.txt target/preproductivo/paquete/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: net.nextret.alarmas.asm.ejecucion.AplicacionAlarmas\nImplementation-Version: 0.1\n\n' > target/preproductivo/MANIFEST.MF
"$JAVA_HOME/bin/jar" cfm target/preproductivo/AlarmasASM-v0.1.jar target/preproductivo/MANIFEST.MF -C target/preproductivo/paquete .
"$JAVA_HOME/bin/java" -jar target/preproductivo/AlarmasASM-v0.1.jar --version
