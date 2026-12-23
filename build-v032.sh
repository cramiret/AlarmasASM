#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de un JDK 9 o posterior para compilar con --release 8}"
rm -rf target/v032
mkdir -p target/v032/classes target/v032/test-classes target/v032/paquete
find src/main/java/net -name '*.java' > target/v032/sources.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/v032/classes @target/v032/sources.txt
find src/test/java/net/nextret/alarmas/asm/ejecucion/sql -name '*.java' > target/v032/tests.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/v032/classes:lib/gson-2.13.2.jar' -d target/v032/test-classes @target/v032/tests.txt
for prueba in PruebasSqlV02 PruebasRepositorioSql PruebasContratoWebhook PruebasFiltrosV03 PruebasEvidenciasV03 PruebasContadoresV031 PruebasContratoV032; do
  "$JAVA_HOME/bin/java" -Xmx256m -cp 'target/v032/test-classes:target/v032/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.ejecucion.sql.$prueba
done
cp -R target/v032/classes/net target/v032/paquete/
# El ejecutable v0.3.2 no incorpora el exportador de ficheros .sql ni las entradas v0.1.
rm -f target/v032/paquete/net/nextret/alarmas/asm/exportacion/sql/ExportadorScriptsSql*.class
rm -f target/v032/paquete/net/nextret/alarmas/asm/ejecucion/AplicacionAlarmas*.class target/v032/paquete/net/nextret/alarmas/asm/ejecucion/ServicioAlarmas*.class
cp src/main/resources/diagnostico-sql-esquema.json target/v032/paquete/
(cd target/v032/paquete && "$JAVA_HOME/bin/jar" xf ../../../lib/gson-2.13.2.jar)
rm -rf target/v032/paquete/META-INF/versions
rm -f target/v032/paquete/META-INF/*.SF target/v032/paquete/META-INF/*.RSA target/v032/paquete/META-INF/*.DSA
mkdir -p target/v032/paquete/licenses
cp licenses/GSON-LICENSE.txt licenses/MSSQL-JDBC-LICENSE.txt target/v032/paquete/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: net.nextret.alarmas.asm.ejecucion.sql.AplicacionAlarmasSql\nClass-Path: lib/mssql-jdbc.jar\nImplementation-Version: 0.3.2\nImplementation-Build: webhook-cliente-v032\n\n' > target/v032/MANIFEST.MF
"$JAVA_HOME/bin/jar" cfm target/v032/AlarmasASM-v0.3.2.jar target/v032/MANIFEST.MF -C target/v032/paquete .
"$JAVA_HOME/bin/java" -Djsse.enableCBCProtection=false -jar target/v032/AlarmasASM-v0.3.2.jar --version
