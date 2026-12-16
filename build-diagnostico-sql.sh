#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de JDK 9 o posterior}"
rm -rf target/diagnostico-sql/classes target/diagnostico-sql/paquete target/diagnostico-sql/test-classes
mkdir -p target/diagnostico-sql/classes target/diagnostico-sql/paquete target/diagnostico-sql/test-classes
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/diagnostico-sql/classes src/main/java/net/nextret/alarmas/asm/diagnostico/sql/*.java
cp src/main/resources/diagnostico-sql-esquema.json target/diagnostico-sql/classes/
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/diagnostico-sql/classes:lib/gson-2.13.2.jar' -d target/diagnostico-sql/test-classes src/test/java/net/nextret/alarmas/asm/diagnostico/sql/*.java
"$JAVA_HOME/bin/java" -cp 'target/diagnostico-sql/test-classes:target/diagnostico-sql/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.diagnostico.sql.DiagnosticoSqlTests
cp -R target/diagnostico-sql/classes/. target/diagnostico-sql/paquete/
(cd target/diagnostico-sql/paquete && "$JAVA_HOME/bin/jar" xf ../../../lib/gson-2.13.2.jar)
rm -rf target/diagnostico-sql/paquete/META-INF/versions target/diagnostico-sql/paquete/META-INF/*.SF target/diagnostico-sql/paquete/META-INF/*.RSA target/diagnostico-sql/paquete/META-INF/*.DSA
mkdir -p target/diagnostico-sql/paquete/licenses
cp licenses/GSON-LICENSE.txt licenses/MSSQL-JDBC-LICENSE.txt target/diagnostico-sql/paquete/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: net.nextret.alarmas.asm.diagnostico.sql.DiagnosticoSqlApp\nClass-Path: lib/mssql-jdbc.jar\nImplementation-Version: diagnostico-0.1\n\n' > target/diagnostico-sql/MANIFEST.MF
"$JAVA_HOME/bin/jar" cfm target/diagnostico-sql/DiagnosticoSqlASM.jar target/diagnostico-sql/MANIFEST.MF -C target/diagnostico-sql/paquete .
"$JAVA_HOME/bin/java" -Djsse.enableCBCProtection=false -jar target/diagnostico-sql/DiagnosticoSqlASM.jar --version
