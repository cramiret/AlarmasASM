# AlarmasASM v0.3 — filtros configurables y evidencias MASM

Java 8, Elastic HTTPS, persistencia directa en SQL Server 2008 R2 y webhook PRE opcional. Mantiene el motor, tolerancias 2/1, deduplicacion, cierre por trigger y contrato webhook `cliente-20261217` de v0.2. La configuracion de entrega selecciona tecnologia **MASM**, con tour que contiene **BETA_** o robot que contiene **Beta**. BETA es un filtro por nombre, no una tecnologia.

## Instalar o actualizar

El ZIP privado contiene `src/` (proyecto completo, pruebas y herramientas de compilacion) y `bin/` (JAR, driver JDBC, certificado, configuracion y lanzadores). Las credenciales compartidas quedan solo en `bin/config/asm-v03.local.properties`; la plantilla publica las deja vacias. Si se vacian usuario/password de Elastic o SQL, el JAR solicita los campos ausentes y guarda el mismo properties.

1. Detener el servicio anterior y conservar su carpeta, reportes y cola antes de instalar en una carpeta independiente.
2. Revisar `bin/config/asm-v03.local.properties`: SQL 192.168.7.110:1433/UserManagement en la entrega privada, nodos Elastic y CA, y endpoint webhook PRE. La CA se lee desde `bin/certs/elastic-ca.crt`, sin instalarla en Windows.
3. Ejecutar `02_validar-persistencia-rollback.cmd` en destino: valida lectura/escritura y archivo por trigger con datos sinteticos dentro de una transaccion que termina en ROLLBACK. Produce HTML/JSON; no consulta Elastic ni envia notificaciones. IDENTITY puede avanzar sin conservar filas.
4. Para continuar lo ya procesado, ejecutar **01_servicio-continuo-sql.cmd**, intervalo **120**, **S para cargar activas**, y **N para webhook** mientras se valida la persistencia. No hace falta repetir 00 para continuar el mismo alcance.
5. Para consultar historial o ampliar el alcance, ejecutar primero **00_carga-inicial-sql.cmd**, de **0 a 240 horas**; 0 significa 120 segundos. Tambien pregunta webhook S/N y carga de activas S/N.

Todos los lanzadores incluyen **`-Djsse.enableCBCProtection=false`**, UTF-8 y memoria maxima 512 MB. Usan JAVA_HOME si existe o java del PATH. No se modifica java.security. El driver externo es `bin/lib/mssql-jdbc.jar`, el mismo utilizado en el diagnostico del servidor.

## Configuracion de filtros

```properties
query.technologies=MASM
query.testName.contains=BETA_
query.testName.ignoreCase=false
query.robotName.contains=Beta
query.robotName.ignoreCase=true
query.names.operator=OR
```

La expresion es tecnologia MASM **Y** (nombreTest contiene BETA_ **O** nombreRobot contiene Beta). OR requiere una de las condiciones activas; AND requiere todas las activas. Un contains vacio desactiva esa condicion, no la tecnologia. Ambos vacios seleccionan todos los nombres de las tecnologias elegidas:

```properties
query.technologies=MASM
query.testName.contains=
query.robotName.contains=
```

Los textos son literales: asteriscos, interrogaciones, barras y guiones bajos no se interpretan como patrones introducidos por el administrador. El lector escapa los comodines al construir la consulta. ignoreCase admite true/false; en esta entrega se utiliza plegado ASCII para coincidir con los identificadores BETA/Beta. Los demas caracteres se conservan literalmente.

`query.technologies` admite MASM, SELENIUM o ambas separadas por comas, sin repetidos. MASM es la configuracion entregada y la tecnologia contrastada con los reportes del cliente; la rama Selenium conserva su mapeo previo y sus pruebas locales, pendiente de validar con sus propios datos. Una tecnologia futura sin mapeo admitido provoca error al arrancar; no se persiste como si fuera MASM.

La configuracion se lee al iniciar. Para cambiar filtros se edita el archivo y se reinicia 01. No hay recarga automatica durante una ventana. Un mismo objeto de seleccion se usa para la consulta Elastic, validacion del consumidor, recarga seleccionada y sincronizacion de activas. En SQL los nombres se comparan con la misma regla Java, evitando diferencias de LIKE, comodines o collation. Se conserva ademas el contexto de otras activas de esas tecnologias para no reiniciar contadores si un robot/tour cambia de nombre y vuelve a coincidir.

Los filtros efectivos aparecen en el HTML/JSON. El informe distingue activas cargadas como contexto y activas cargadas dentro del filtro. Las tablas de conteos SQL muestran los totales de la base; el listado de activas corresponde al alcance seleccionado. Cambiar filtros no borra ni cierra incidencias fuera del alcance. Los avisos ya pendientes conservan su orden y destino; el cambio de seleccion no los descarta.

Las claves antiguas query.technology/query.betaOnly se migran en memoria al leer una configuracion v0.2. La plantilla v0.3 utiliza solo las seis claves nuevas. Si las claves de tecnologia vieja y nueva se contradicen, se detiene el arranque con un error descriptivo.

## Evidencias MASM

| Elastic | AlarmasActivasDetalle |
| --- | --- |
| pathError | PathCaptura |
| pathVideo | PathVideo |
| harFile | **PathLog** |
| urlFailed | **PathReport** |
| — | PathHar = NULL |
| — | UrlFailed = NULL |

Esto aplica a toda tecnologia MASM, tenga o no BETA en sus nombres. Se conservan los valores exactos, incluidos TXT/ZIP para log y HTML/ZIP para reporte, sin deducir nombres a partir de otra extension. Los campos pathLog/pathReport de una muestra no sustituyen a los origenes confirmados harFile/urlFailed.

La recarga desde SQL reconstruye harFile desde PathLog y urlFailed desde PathReport. Para filas antiguas, conserva en memoria un TXT/ZIP que todavia este en PathHar si PathLog esta vacio; de igual modo puede recuperar un HTML/ZIP antiguo en UrlFailed si PathReport esta vacio. Tienen prioridad las columnas correctas. Un HAR real no se convierte en log MASM.

**Alcance de los datos anteriores:** la recarga no ejecuta una reparacion masiva de filas antiguas. Las nuevas escrituras de detalle usan el mapeo corregido; el fallo repetido sigue actualizando el contador sin reemplazar el detalle. Una PathReport que nunca se guardo no se puede reconstruir cambiando .png o .txt por .html: requiere recuperar urlFailed de la fuente original. No se crean rutas ficticias ni se purgan evidencias antiguas durante la lectura.

Selenium mantiene harFile -> PathHar y urlFailed -> UrlFailed, con PathLog/PathReport NULL; sus reglas no cambian por esta correccion MASM.

## Continuidad, SQL y webhook

Se mantienen las seis tablas existentes y sus claves/trigger: ActivasASM, ActivasDetalle, ActivasEventos, CerradasASM, LecturaProgreso y ResultadosProcesados. dbo.Clientes se consulta para validar el catalogo, sin modificarlo. No se requieren DROP/CREATE ni cambios del esquema. El ciclo confirma datos y progreso en una misma transaccion; ante fallo no adelanta el limite. Los eventos SQL siguen siendo WARNING/DOWN/UP; los fallos repetidos solo consolidan el contador.

El origen de entrega sigue siendo **`ASM_MASM_BETA_SQL_V02`** para continuar los recibos y el progreso ya existentes. Ese nombre es una identidad historica, no un filtro oculto. No cambiarlo al actualizar a v0.3. La carpeta de cola sigue siendo estado-sql-v02 y conserva la misma identidad webhook que v0.2 con el contrato actualizado; los filtros no invalidan avisos existentes. La reserva de escritor SQL es compartida con v0.2, para impedir ambos servicios a la vez.

01 lee desde el limite SQL menos cinco minutos hasta ahora, incluyendo el tiempo transcurrido durante una parada. Los recibos impiden volver a contar documentos. Al ampliar de BETA a todo MASM, ejecutar 00 con el tramo historico deseado permite incorporar documentos que estaban fuera del filtro; 01 por si solo no reconstruye todo el pasado anterior al solapamiento. Los resultados tardios y los empates se registran sin alterar retrospectivamente el motor.

Si la version anterior tenia el contrato webhook antiguo o existen dudas sobre sus pendientes, conservar la carpeta anterior y revisar la migracion antes de copiar su cola. No vaciarla para eludir un mensaje de incompatibilidad. La ultima ejecucion 01 revisada tenia webhook N y cero pendientes, pero esa observacion no acredita el estado de una ejecucion posterior.

Webhook conserva Source=kapacitor, Application=RBISM, ApplicationType=PCLD y escenario PRE; Identifier estable por cliente/tecnologia/tour/paso. Node y Componente son el tour, InstanceId el paso, AlertDescription la clasificacion IA y Summary el error original y la trazabilidad. La revision [del contrato](docs/preproductivo/10_contrato_webhook_cliente_20261217.md) sigue vigente.

Con webhook N no hay peticiones HTTP, incluidos reintentos. Al reiniciar con S y cargar activas, se sincroniza su estado actual si aun no se conoce y se tramitan pendientes. No se reproducen todas las incidencias que se abrieron y cerraron durante el tramo N. HTTP 2xx indica aceptacion tecnica. El fallo DNS y el acceso por L2L siguen dependiendo de redes; esta compilacion no acredita acceso real a PRE.

## Reportes, logs y pruebas

`reportes-sql-v02/<ejecucion>/` conserva resumen-ejecucion.html/json y ciclos.jsonl. Cada ciclo expone resultadosNuevos como candidatos, resultadosConfirmados como consolidados y clasificaciones APLICADO/SIN_INCIDENCIA/TARDIO/AMBIGUO. De este modo un ciclo fallido con candidatos no se suma como persistencia y un resultado sin accion queda explicado por su clasificacion.

El unico log de errores es `logs/errores-bd.log`, UTF-8 y maximo 2.000.000 bytes, reciclando las lineas antiguas en el mismo archivo. Se ocultan las contraseñas configuradas. Para revisar una ejecucion, compartir los reportes y el log; la configuracion privada contiene credenciales y no debe publicarse.

Compilar con **build-v03.cmd** (JDK 8) o **build-v03.sh** (JDK 9+ con --release 8). Ambos ejecutan las pruebas y generan target/v03/AlarmasASM-v0.3.jar; copiarlo a bin conservando el driver externo. No requiere Maven. Los scripts build-v02 son referencias de la entrega anterior; usar los v03 para esta version.

Las pruebas locales cubren filtros OR/AND, nombres vacios, sensibilidad, literales, multiples tecnologias, configuraciones invalidas, consulta PIT, filtro inmutable entre paginas, validacion del consumidor y continuidad de contadores. Las pruebas de evidencias verifican TXT/ZIP y HTML/ZIP, NULL, ausencia, recarga JDBC simulada, compatibilidad de filas antiguas y rama Selenium. Se conservan las suites de reinicio, transacciones, credenciales y contrato webhook. Los dobles JDBC no sustituyen ejecutar 02 en SQL Server; no se contactan SQL, Elastic o PRE reales desde la compilacion.
