# AlarmasASM v0.1 — ensayo MASM BETA de dos horas

Este ejecutable consulta Elasticsearch por HTTPS, aplica el motor existente y persiste en SQL Server. Genera un reporte HTML y JSON incremental. No envía notificaciones ni consulta perfiles o tolerancias de la base.

## Ejecutar desde el PC de desarrollo

1. Descomprimir **todo** el ZIP en una carpeta con permiso de escritura. Mantener juntos el JAR, `lib`, `certs` y `config`.
2. Revisar `config/piloto-sql.local.properties`. El paquete de prueba apunta a los tres nodos Elastic facilitados y a **192.168.7.110:1433 / UserManagement**. No contiene usuarios ni contraseñas. La plantilla del repositorio usa direcciones de ejemplo.
3. Abrir `comprobar-sql-piloto.cmd`. Pedirá usuario y contraseña SQL; la contraseña queda oculta. Solo ejecuta SELECT y consultas de metadatos: comprueba conexión, base, columnas, precisión temporal, claves primarias, IDENTITY, trigger de archivo y asociación `itnow-asm → idCliente=1`. No instala objetos, modifica datos, contacta Elastic ni envía mensajes. Se espera `COMPROBACION_SQL_CORRECTA_SIN_ESCRITURAS` y código 0. Si falla, compartir su `resumen-ejecucion.json`.
4. Una vez correcta la comprobación, abrir `ejecutar-piloto-sql-2h.cmd`. Pedirá credenciales SQL y Elastic. Usa Java de JAVA_HOME si está definido y es válido; en otro caso, Java del PATH. No requiere JDK para ejecutar el JAR; está compilado para Java 8.
5. Mantener abierta la consola. El programa muestra la ruta del HTML y el resultado de cada lectura. El archivo se actualiza al terminar cada ciclo: abrirlo en un navegador y recargar para ver el avance. Al terminar permanece disponible en disco.

Las credenciales también pueden proporcionarse en las variables de la sesión `ASM_SQL_USER`, `ASM_SQL_PASSWORD`, `ASM_ELASTIC_USER` y `ASM_ELASTIC_PASSWORD`. No guardarlas en el archivo properties, en un CMD ni en la URL JDBC. Nunca se incluyen en los reportes. Los reportes sí contienen datos operativos de incidencias; revisarlos antes de compartirlos.

## Reportes

Cada arranque crea su propia carpeta `ejecuciones-sql/masm-beta_<fecha>_<identificador>/` con:

- `resumen-ejecucion.html`: totales; incidencias observadas agrupadas por ID; una fila por ejecución con ventana UTC, checkpoint, recibidos, nuevos procesados, duplicados, transiciones WARNING/DOWN/UP y resultados tardíos/ambiguos; detalle desplegable con tour, paso, robot, error, IA y evolución de contadores.
- `resumen-ejecucion.json`: los mismos datos estructurados, diagnóstico inicial y eventos confirmados por ciclo.

Recibidos incluye relecturas por solapamiento. Nuevos procesados suma APLICADO y SIN_INCIDENCIA; tardíos, ambiguos y excluidos se contabilizan aparte. Un fallo repetido aumenta el contador y aparece en el historial, pero no equivale a una nueva transición DOWN. El resumen por incidencia representa el último estado observado por **este proceso**, no una lectura completa de toda la base.

El HTML conserva los eventos del ensayo aunque el trigger elimine detalle y eventos SQL al cerrar una incidencia. No recupera eventos de ejecuciones anteriores. El reporte se reemplaza de forma atómica después de cada ciclo; una interrupción abrupta puede dejar el último ciclo sin reportar aunque algunos documentos ya estén confirmados en SQL. Los recibos de la base conservan la protección contra duplicados.

## Alcance y tiempos

- Índice lógico `itnow-asm`; tecnología exacta `MASM`; tour contiene literalmente `BETA_` **o** robot contiene `Beta` sin distinguir mayúsculas. Se incluyen pasos `type=Result`; se excluyen agrupados y `onDemand=true`.
- Cualquier `idError` entero distinto de 0 cuenta como fallo. Tolerancias iniciales configuradas: `engine.toleranciaError=2` y `engine.toleranciaUp=1`. Primer fallo WARNING, segundo DOWN; un OK del mismo paso recupera y cierra. Las tolerancias de este ensayo son fijas para todos los tours, sin leer AlarmasTestConfig.
- Duración de dos horas desde que arranca Java, incluyendo autenticación y comprobaciones. Primera lectura inmediata al terminar la preparación; siguientes cada dos minutos, secuenciales. Normalmente habrá hasta 60 ciclos. Una lectura lenta descarta turnos vencidos, sin lanzar ejecuciones simultáneas.
- Primera ventana: últimos cuatro minutos. Después: **checkpoint confirmado menos cuatro minutos hasta ahora**. A una cadencia de dos minutos, la ventana normal abarca seis minutos: cuatro de solapamiento y dos de avance. Si hubo interrupciones, puede ser más amplia para cubrir el tramo pendiente. No hace una carga inicial de 24 horas.
- Al alcanzar el límite deja de iniciar páginas/documentos. Una petición, transacción SQL o limpieza de PIT ya en curso puede terminar después, según sus tiempos de espera. No se corta una confirmación SQL a la fuerza.
- Todas las fechas del reporte son UTC. SQL recibe datetime2(3) en UTC, con precisión de milisegundos. No se deducen recuperaciones por cambio de paso, ausencia de datos o cambio de robot.

## Persistencia y reinicio

Se leen `dbo.Clientes` y metadatos del esquema. Los datos del ensayo se escriben únicamente en:

| Tabla | Uso |
| --- | --- |
| AlarmasLecturaProgreso | Límite de ventana completada y máximo timestamp observado por separado |
| AlarmasResultadosProcesados | Recibo por documento para deduplicación durable |
| AlarmasActivasASM | Estado y contador actual por cliente, tecnología, tour y paso |
| AlarmasActivasDetalle | Evidencia del último fallo de cada activa |
| AlarmasActivasEventos | Transiciones y fallos repetidos de las activas |
| AlarmasCerradasASM | Archivo al cerrar, mediante el trigger AFTER DELETE existente |

El nombre real de las tablas de detalle/eventos es `AlarmasActivasDetalle` / `AlarmasActivasEventos`. El motor no escribe en Clientes, perfiles, configuración de tours ni cola de notificaciones. El JAR del piloto no incluye despachadores SMTP/webhook y rechaza `notifications.enabled=true`.

Cada documento se confirma en una transacción con su estado, detalle/evento, recibo y progreso informativo. El cierre actualiza metadatos y borra la activa; el trigger archiva el resumen y elimina detalle/eventos en esa misma transacción. Si falla SQL, el documento actual se revierte y el programa se detiene. Los anteriores pueden estar confirmados y se reflejan en el reporte.

El checkpoint de ventana solo avanza al consumir y persistir todas las páginas, también en una ventana vacía. Ante fallos de lectura se conserva el límite previo y se reintenta en el siguiente turno. Los documentos ya confirmados se omiten sin alterar contadores. La identidad combina origen estable, `_index` físico y `_id`; no usa únicamente el timestamp.

Mantener `source.key=itnow-asm:MASM:BETA:pilot-v0.1` entre reinicios. Una reserva SQL de sesión evita dos consumidores simultáneos con ese mismo origen. No protege frente a escritores externos que no respeten la reserva. Cambiar el origen, borrar recibos o reasignar un índice con histórico requiere una decisión de migración.

Los documentos nuevos anteriores al último procesado del paso quedan TARDIO; empates de timestamp quedan AMBIGUO, sin cambiar estado. El solapamiento no garantiza capturar retrasos de ingestión mayores que la ventana ni reconstruye contadores con esos resultados: se muestran para revisión. No ejecutar este piloto junto a otro motor que escriba las mismas alarmas sin coordinar el estado inicial.

No se crean, eliminan, vacían ni recrean tablas automáticamente. Deben existir el último esquema acordado, su trigger y el complemento de progreso. La limpieza posterior la realiza el operador. Si hay activas/cerradas previas del paso pero faltan recibos, el programa se detiene para evitar inventar la continuidad.

## Certificados y SQL Server antiguo

Elastic usa `certs/elastic-ca.crt`, leído directamente por este JAR con validación de certificado y nombre/IP. No hace falta instalarlo en Windows ni junto a Java. La CA de Elastic **no configura la confianza de SQL Server**.

SQL utiliza por defecto cifrado, validación de certificado y TLS 1.2. Si SQL presenta otra CA, solicitarla y preparar un truststore Java propio para SQL; indicar `sql.trustStorePath` y su contraseña mediante `ASM_SQL_TRUSTSTORE_PASSWORD`. El certificado SQL debe identificar al servidor usado en la URL, o debe utilizarse el nombre DNS válido acordado con el administrador. No se desactiva la validación automáticamente.

Se incluye Microsoft JDBC **12.10.2.jre8**, con licencia MIT, compatible a nivel de Java 8. Su conexión con este **SQL Server 2008 R2 concreto todavía no se ha probado**; incluirlo no acredita soporte del motor antiguo. La versión 10.50.1600.1 mostrada en la captura es anterior a las actualizaciones de TLS 1.2 documentadas por Microsoft. Puede requerir intervención del administrador antes de conectar con Java actual. La comprobación de solo lectura permite identificar ese punto sin poblar alarmas.

Referencias oficiales: [TLS 1.2 en SQL Server](https://learn.microsoft.com/en-us/troubleshoot/sql/database-engine/connect/tls-1-2-support-microsoft-sql-server), [matriz del controlador JDBC](https://learn.microsoft.com/en-us/sql/connect/jdbc/microsoft-jdbc-driver-for-sql-server-support-matrix).

## Validación de esta entrega

Pruebas del motor/lector, regresión de reportes con HTTPS local, JDBC simulado con confirmación/rollback, deduplicación, cierre/limpieza simulada, interrupción de ventana, límite de duración con reloj simulado, precisión/esquema y generación del HTML. No se ha ejecutado contra SQL Server real ni realizado un ensayo real de dos horas desde esta máquina. La transaccionalidad del trigger debe validarse también en el servidor con el script SQL de pruebas existente.

Código de salida: 0 finalización normal o comprobación SQL correcta; 2 ensayo terminado con observaciones/fallos de lectura; 1 fallo de preparación o SQL. Los detalles se guardan sin contraseñas en el reporte. El CMD deja la consola abierta con una pausa al terminar.

Compilar desde fuentes: `build-poll.sh` con JAVA_HOME de JDK 9+ (destino Java 8), o `build-poll.cmd` en Windows con JDK 8. El resultado es `target/alarmas-asm-piloto.jar`; el controlador externo se conserva en `lib/mssql-jdbc.jar` junto al JAR de ejecución. Correspondencias de campos: [MAPEO_MASM_SQL.md](MAPEO_MASM_SQL.md).
