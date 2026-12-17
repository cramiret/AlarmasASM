# AlarmasASM v0.2 — Java 8, SQL directo y webhook

Entrega para la marcha blanca **MASM BETA**. Consulta Elastic por HTTPS, aplica el motor aprobado (cualquier `idError != 0` es fallo; tolerancias 2/1), guarda directamente en SQL Server 2008 R2 y genera HTML/JSON. **No genera archivos de carga SQL**, ni usa SMTP, perfiles de envío o comandos Tivoli.

El diagnóstico recibido del servidor confirmó Java 1.8.0_221, conexión JDBC y esquema sin errores. La escritura de este nuevo adaptador debe verificarse con `02_validar-persistencia-rollback.cmd` en el mismo servidor; las pruebas locales usan transportes y conexiones simulados.

## Instalar y ejecutar

El ZIP privado incluye `src/` (fuentes, pruebas y compilación) y `bin/` (ejecutable, driver, certificado, configuración y lanzadores). Extraerlo completo, con permiso de escritura. Detener el servicio v0.1 antes de iniciar el nuevo.

1. En `bin/config/asm-v02.local.properties`, revisar los destinos y las credenciales. La entrega privada lleva las credenciales de pruebas compartidas; la plantilla pública `asm-v02.properties` las deja vacías. No enviar la configuración privada a GitHub.
2. Ejecutar **`02_validar-persistencia-rollback.cmd`** primero. Solo conecta a SQL; crea cuatro resultados sintéticos dentro de una transacción, comprueba el archivo por trigger y cuatro recibos, y hace ROLLBACK. Compara los conteos de las seis tablas antes/después y deja un reporte. No consulta Elastic ni envía webhook. El contador IDENTITY puede avanzar aunque se reviertan las filas.
3. Ejecutar **`00_carga-inicial-sql.cmd`**: pregunta horas `0..240`, webhook S/N y carga de activas SQL S/N. `0` consulta los últimos 120 segundos. Con las dos activas ya cargadas en la BDD, responder **S** a cargar activas. Para comprobar inicialmente sin PRE, responder **N** a webhook.
4. Ejecutar **`01_servicio-continuo-sql.cmd`**: pregunta intervalo en segundos (por ejemplo 120), webhook S/N y carga de activas S/N. Continúa desde el progreso SQL. Con webhook S, sincroniza una vez el estado actual de las activas que la nueva cola todavía no conoce; no reproduce su historial antiguo.

Todos los lanzadores incluyen `-Djsse.enableCBCProtection=false`, igual que el diagnóstico validado. Usan `JAVA_HOME` si está definido; en otro caso, `java` del PATH. Se mantiene la combinación JDBC/TLS probada en el servidor; no se modifica `java.security`. El driver externo es `bin/lib/mssql-jdbc.jar`.

Las credenciales se leen de `auth.elastic.username`, `auth.elastic.password`, `sql.username` y `sql.password`. Si algún campo queda vacío, pregunta **solo ese dato**, guarda la configuración local y conserva el resto. Las contraseñas se ocultan cuando Java dispone de consola. No están incrustadas en el código ni en el JAR. La CA de Elastic está en `bin/certs/elastic-ca.crt`; no hace falta instalarla en Windows.

**Cargar activas N** significa iniciar el motor sin hidratarlas, no borrar SQL. Si una nueva decisión contradice una activa existente, la transacción se rechaza para evitar sobrescribirla. Es una opción para una base/ámbito sin activas; usar S en reinicios y en esta instalación.

## Tablas y confirmación

Se consultan/modifican exclusivamente estas seis tablas de actividad:

- `dbo.AlarmasActivasASM`: altas y actualización de estado/contador.
- `dbo.AlarmasActivasDetalle`: evidencia de WARNING/DOWN; no se reemplaza por cada fallo repetido.
- `dbo.AlarmasActivasEventos`: WARNING, DOWN y UP; nunca FALLO_REPETIDO.
- `dbo.AlarmasCerradasASM`: archivo mediante el trigger AFTER DELETE existente. Al recuperar, se eliminan primero los hijos y después la activa; no se conservan detalle/eventos de cerradas.
- `dbo.AlarmasResultadosProcesados`: recibos durables por documento, incluidos OK sin incidencia y resultados tardíos/ambiguos.
- `dbo.AlarmasLecturaProgreso`: límite de la ventana completada y máximo resultado observado.

`dbo.Clientes` se consulta para validar la relación configurada cliente/índice y no se modifica. No se consultan tolerancias ni perfiles: valores 2/1 en la configuración.

Al terminar 00 o cada ciclo 01 se confirman **las seis tablas en una misma transacción JDBC**. Se ejecutan lotes internos de hasta 500 resultados para limitar tamaño de comandos; son parte de la misma transacción, sin COMMIT intermedio. Un fallo revierte el ciclo y no adelanta el progreso. Los fallos repetidos se consolidan en actualizaciones del contador, sin filas nuevas de evento/detalle. No se alteran las tablas ni se cambia el trigger.

`FechaLastUpdateUtc` conserva el instante del último resultado aplicado, necesario para continuar el motor tras reiniciar. Las fechas `FechaEnvioDownUtc` / `FechaEnvioUpUtc` guardan el **primer intento** de envío, aunque falle, sin cambiar el orden temporal del motor. Son distintas de una aceptación HTTP. El contador al recuperarse cuenta recuperaciones consecutivas y con toleranciaUp=1 queda en 1.

No se eliminan ni se reconstruyen las 50 cerradas existentes. Los resultados que caen dentro de una incidencia ya archivada se registran como tardíos con motivo `YA_ARCHIVADO_EN_SQL`, sin crear otro cierre. Los recibos existentes de otros orígenes también evitan reprocesar documentos de ese cliente/tecnología. El orden temporal también se restaura desde los recibos de seguimientos sin activa. Los documentos nuevos anteriores al último resultado aplicado del seguimiento se marcan TARDIO; los empates temporales, AMBIGUO, sin cambiar contadores.

## Continuidad y webhook

El origen de progreso nuevo es `ASM_MASM_BETA_SQL_V02`. No se reutiliza ciegamente el checkpoint del piloto anterior. Si todavía no existe, 01 empieza con 120 segundos; por eso conviene ejecutar 00 primero para traer el tramo deseado.

01 consulta desde el límite confirmado menos **cinco minutos** hasta ahora. Tras una caída larga incluye también el tramo de la caída, dividido en lecturas de una hora; no salta directamente a los últimos cinco minutos. Los recibos evitan contar dos veces. Si una página falla o está incompleta, se descarta el trabajo del ciclo. Un documento que llegue con más retraso que el solapamiento requiere una lectura histórica explícita; no se garantiza recogerlo automáticamente.

SQL es el estado del motor. La carpeta **`estado-sql-v02/`** guarda solo la cola de webhook y el lote preparado antes del COMMIT. Tras un cierre inesperado, el JAR compara los recibos de ese lote con SQL antes de activar o descartar los avisos. Si se pierde la respuesta del COMMIT, no asume que falló ni cuenta otra vez. No borrar esta carpeta mientras haya avisos pendientes ni copiar encima el diario v0.1.

Webhook N **no hace peticiones HTTP**, incluidos reintentos pendientes. Puede conservar una recuperación pendiente para una incidencia previamente anunciada, de forma que al volver a S se mantenga el orden. Webhook S procesa WARNING, DOWN y recuperación por orden de cada seguimiento; un fallo bloquea los siguientes avisos del mismo seguimiento, no otros tours. HTTP 2xx significa aceptación técnica, no confirmación de tratamiento del cliente. Un corte entre aceptación remota y guardado local aún puede producir reenvío; el receptor debe deduplicar por la clave estable enviada.

Contrato revisado el **17/12/2026** (`cliente-20261217`): `EventType=ROBOTS`, `Node` y `Componente` llevan el tour, `InstanceId=Paso <idPaso>`, `Component` e `Instancia` llevan el robot. Se conserva `Identifier=ASM_<cliente>_<tecnologia>_<tourId>_<pasoId>` entre WARNING/DOWN/UP y aunque cambie el robot. El cuerpo tiene 18 campos: se omiten `Sistema`, `Owner` y `URL`.

`AlertDescription` utiliza `aiErrorClass` de Elastic (`ClaseErrorIa` en SQL), con el texto «El tour ... ha generado un error clasificado por la IA como: ...». Si falta esa clasificación, indica «Sin clasificación IA disponible». No usa el razonamiento IA ni deduce la clase a partir de `errorMsg`. `Summary` conserva el error original, paso, estado, robot, contador y fecha UTC. En UP ambos textos describen recuperación, sin presentar el error anterior como actual.

Los valores confirmados se configuran mediante `webhook.source=kapacitor`, `webhook.application=RBISM`, `webhook.applicationType=PCLD` y `webhook.escenario=PRE`. Se admite `PRE` o `PREPRODUCCION` para el endpoint PRE; `PRODUCCION` para el endpoint PRO. En esta entrega el destino sigue siendo **PRE**. El JAR rechaza las combinaciones cruzadas de los dos hosts conocidos. `webhook.node` ya no define Node en v0.2; el host ejecutor se conserva únicamente como contexto operativo cuando corresponde.

El endpoint sigue en la configuración privada. La resolución DNS y el acceso real a PRE dependen de la red del equipo; modificar el cuerpo JSON no resuelve `DNS_NO_RESUELTO`.

La identidad de la cola incluye el contrato y los valores configurados. Una cola creada por la compilación previa provoca una parada visible en lugar de enviar cuerpos mezclados. Conservar esos archivos para revisar su migración; no borrarlos ni cambiar `state.source` para evitar el aviso. Como todavía no se ha iniciado el servicio SQL, usar esta nueva entrega en una carpeta independiente permite comenzar con la cola vacía y las activas hidratadas desde SQL. Los diarios v0.1 conservan su mapeador histórico y no se reescriben con el contrato nuevo.

Solo un escritor v0.2 puede operar sobre UserManagement a la vez (bloqueo de sesión SQL), y una carpeta de cola tiene un único proceso. No protege frente a aplicaciones antiguas o modificaciones manuales que no respeten el bloqueo; detener el escritor anterior.

## Reportes y errores

- `reportes-sql-v02/<ejecucion>/resumen-ejecucion.html` y `.json`: activas actuales, cerradas procesadas en esta ejecución, conteos SQL, últimos ciclos e intentos de webhook. Las 50 cerradas previas aparecen en el conteo total, no como nuevos cierres de la ejecución.
- `ciclos.jsonl`: todos los ciclos, con rango, resultados nuevos, duplicados, acciones, persistencia y errores. El HTML conserva los últimos 100 ciclos; el JSON incluye los últimos 1.000 intentos de webhook y su payload.
- `logs/errores-bd.log`: **un solo archivo UTF-8, máximo 2.000.000 bytes**. Cuando se llena, retira información antigua y mantiene la reciente en el mismo archivo, sin `.1` ni copias acumuladas. Incluye UTC, fase, SQLState/código y traza breve; oculta las contraseñas configuradas.

El tamaño de la cola pendiente está limitado a 10.000 avisos; hay límites adicionales de lectura y tamaño de lote para fallar de forma visible sin consumir memoria indefinidamente. Resolver el acceso a PRE si crecen los pendientes. Para revisar una ejecución, compartir reportes, `errores-bd.log` y, si hace falta investigar reintentos, la cola; **omitir el archivo privado de configuración**.

## Compilar y verificar

`build-v02.cmd` usa JDK 8. `build-v02.sh` usa JDK 9+ con `--release 8`. Ambos compilan, ejecutan las pruebas v0.2 y generan `target/v02/AlarmasASM-v0.2.jar`. Para ejecutar, copiar el JAR a `bin/` conservando el driver externo en `bin/lib/`. No requiere Maven ni una IDE. La librería Gson y las licencias se incluyen; no hace falta descargar dependencias para recompilar.

Las pruebas locales cubren deduplicación, reinicio real de objetos, rollback, respuesta COMMIT perdida, fallo de página, hidratación del contador, orden del webhook, aceptación HTTP con fallo SQL posterior, liberación de bloqueos, credenciales y límite UTF-8 del log. Los dobles JDBC verifican COMMIT/rollback e invalidación de conexiones; **no ejecutan SQL Server ni sustituyen la validación nativa 02**. Se conservan los verificadores y fuentes v0.1 como referencia; el JAR v0.2 excluye sus entradas principales y el exportador de archivos `.sql`.

Detalles del bloqueo y la transacción en [sp_getapplock](https://learn.microsoft.com/sql/relational-databases/system-stored-procedures/sp-getapplock-transact-sql?view=sql-server-ver16) y [transacciones implícitas](https://learn.microsoft.com/en-us/sql/t-sql/statements/set-implicit-transactions-transact-sql?view=sql-server-ver16). El adaptador abre la transacción mediante una lectura de tabla antes de solicitar el bloqueo transaccional y confirma solo al finalizar el ciclo.
