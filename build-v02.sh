#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de un JDK 9 o posterior para compilar con --release 8}"
rm -rf target/v02
mkdir -p target/v02/classes target/v02/test-classes target/v02/paquete
find src/main/java/net -name '*.java' > target/v02/sources.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/v02/classes @target/v02/sources.txt
find src/test/java/net/nextret/alarmas/asm/ejecucion/sql -name '*.java' > target/v02/tests.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/v02/classes:lib/gson-2.13.2.jar' -d target/v02/test-classes @target/v02/tests.txt
for prueba in PruebasSqlV02 PruebasRepositorioSql PruebasContratoWebhook; do
  "$JAVA_HOME/bin/java" -Xmx256m -cp 'target/v02/test-classes:target/v02/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.ejecucion.sql.$prueba
done
cp -R target/v02/classes/net target/v02/paquete/
# El ejecutable v0.2 no incorpora el exportador de ficheros .sql ni las entradas v0.1.
rm -f target/v02/paquete/net/nextret/alarmas/asm/exportacion/sql/ExportadorScriptsSql*.class
rm -f target/v02/paquete/net/nextret/alarmas/asm/ejecucion/AplicacionAlarmas*.class target/v02/paquete/net/nextret/alarmas/asm/ejecucion/ServicioAlarmas*.class
cp src/main/resources/diagnostico-sql-esquema.json target/v02/paquete/
(cd target/v02/paquete && "$JAVA_HOME/bin/jar" xf ../../../lib/gson-2.13.2.jar)
rm -rf target/v02/paquete/META-INF/versions
rm -f target/v02/paquete/META-INF/*.SF target/v02/paquete/META-INF/*.RSA target/v02/paquete/META-INF/*.DSA
mkdir -p target/v02/paquete/licenses
cp licenses/GSON-LICENSE.txt licenses/MSSQL-JDBC-LICENSE.txt target/v02/paquete/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: net.nextret.alarmas.asm.ejecucion.sql.AplicacionAlarmasSql\nClass-Path: lib/mssql-jdbc.jar\nImplementation-Version: 0.2\nImplementation-Build: webhook-20261217\n\n' > target/v02/MANIFEST.MF
"$JAVA_HOME/bin/jar" cfm target/v02/AlarmasASM-v0.2.jar target/v02/MANIFEST.MF -C target/v02/paquete .
"$JAVA_HOME/bin/java" -Djsse.enableCBCProtection=false -jar target/v02/AlarmasASM-v0.2.jar --version
