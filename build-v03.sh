#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Indicar JAVA_HOME de un JDK 9 o posterior para compilar con --release 8}"
rm -rf target/v03
mkdir -p target/v03/classes target/v03/test-classes target/v03/paquete
find src/main/java/net -name '*.java' > target/v03/sources.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp lib/gson-2.13.2.jar -d target/v03/classes @target/v03/sources.txt
find src/test/java/net/nextret/alarmas/asm/ejecucion/sql -name '*.java' > target/v03/tests.txt
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 -cp 'target/v03/classes:lib/gson-2.13.2.jar' -d target/v03/test-classes @target/v03/tests.txt
for prueba in PruebasSqlV02 PruebasRepositorioSql PruebasContratoWebhook PruebasFiltrosV03 PruebasEvidenciasV03; do
  "$JAVA_HOME/bin/java" -Xmx256m -cp 'target/v03/test-classes:target/v03/classes:lib/gson-2.13.2.jar' net.nextret.alarmas.asm.ejecucion.sql.$prueba
done
cp -R target/v03/classes/net target/v03/paquete/
# El ejecutable v0.3 no incorpora el exportador de ficheros .sql ni las entradas v0.1.
rm -f target/v03/paquete/net/nextret/alarmas/asm/exportacion/sql/ExportadorScriptsSql*.class
rm -f target/v03/paquete/net/nextret/alarmas/asm/ejecucion/AplicacionAlarmas*.class target/v03/paquete/net/nextret/alarmas/asm/ejecucion/ServicioAlarmas*.class
cp src/main/resources/diagnostico-sql-esquema.json target/v03/paquete/
(cd target/v03/paquete && "$JAVA_HOME/bin/jar" xf ../../../lib/gson-2.13.2.jar)
rm -rf target/v03/paquete/META-INF/versions
rm -f target/v03/paquete/META-INF/*.SF target/v03/paquete/META-INF/*.RSA target/v03/paquete/META-INF/*.DSA
mkdir -p target/v03/paquete/licenses
cp licenses/GSON-LICENSE.txt licenses/MSSQL-JDBC-LICENSE.txt target/v03/paquete/licenses/
printf 'Manifest-Version: 1.0\nMain-Class: net.nextret.alarmas.asm.ejecucion.sql.AplicacionAlarmasSql\nClass-Path: lib/mssql-jdbc.jar\nImplementation-Version: 0.3\nImplementation-Build: filtros-evidencias-v03\n\n' > target/v03/MANIFEST.MF
"$JAVA_HOME/bin/jar" cfm target/v03/AlarmasASM-v0.3.jar target/v03/MANIFEST.MF -C target/v03/paquete .
"$JAVA_HOME/bin/java" -Djsse.enableCBCProtection=false -jar target/v03/AlarmasASM-v0.3.jar --version
