#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
JAVA_HOME="${JAVA_HOME:?Indicar JAVA_HOME de un JDK 9 o posterior para compilar con --release 8}"
rm -rf target/classes target/test-classes target/fat
mkdir -p target/classes target/test-classes
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'lib/*' -d target/classes src/main/java/net/nextret/alarmas/asm/conexiones/elastic/*.java src/main/java/net/nextret/alarmas/asm/dominio/Model.java src/main/java/net/nextret/alarmas/asm/procesamiento/Engine.java src/main/java/asm/*.java src/main/java/asm/notifytest/*.java
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/classes:lib/*' -d target/test-classes src/test/java/asm/*.java
"$JAVA_HOME/bin/java" -cp 'target/test-classes:target/classes:lib/*' asm.OfflineTests
"$JAVA_HOME/bin/java" -cp 'target/test-classes:target/classes:lib/*' asm.ClientIndexCatalogTests
"$JAVA_HOME/bin/java" -cp 'target/test-classes:target/classes:lib/*' asm.NotificationTests
"$JAVA_HOME/bin/java" -cp 'target/test-classes:target/classes:lib/*' asm.OutboxTests
mkdir -p target/fat
cp -R target/classes/asm target/classes/net target/fat/
for dep in gson-2.13.2.jar jakarta.mail-2.0.1.jar jakarta.activation-2.0.1.jar; do
  (cd target/fat && "$JAVA_HOME/bin/jar" xf "../../lib/$dep")
done
rm -f target/fat/META-INF/MANIFEST.MF target/fat/META-INF/*.SF target/fat/META-INF/*.RSA target/fat/META-INF/*.DSA
mkdir -p target/fat/licenses
cp licenses/* target/fat/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: asm.Main\nClass-Path: lib/mssql-jdbc.jar\n\n' > target/manifest.mf
"$JAVA_HOME/bin/jar" cfm target/alarmas-asm.jar target/manifest.mf -C target/fat .
