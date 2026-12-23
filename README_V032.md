# AlarmasASM v0.3.2 — contrato webhook acordado con cliente

Java 8, consultas Elastic y persistencia SQL directa. Se conserva el comportamiento de [contadores v0.3.1](README_V031.md), filtros MASM BETA, evidencias MASM, recuperacion tras reinicio y el trigger existente. Esta revision cambia exclusivamente el contrato y la configuracion de los avisos webhook, ademas del numero de version.

## Configuracion

La configuracion vigente es **config/asm-v032.local.properties**. GitHub incluye **config/asm-v032.properties** sin credenciales; el ZIP privado contiene la copia local con los valores ya configurados. Si se dejan las credenciales vacias, se solicitan al arrancar y se guardan en el archivo local.

```properties
webhook.eventType=ROBOTS
webhook.source=ROBOTS_ASM
webhook.subComponent=Externo / Nextret
webhook.instructionId=Webhook_ROBOTS_ASM
webhook.escenario=Preproduccio
webhook.application=
webhook.applicationType=
```

Los nombres de las propiedades respetan mayusculas y minusculas. Los valores se leen en UTF-8 y se eliminan espacios sobrantes al principio y al final. **escenario conserva el texto configurado**: Preproduccio se envia exactamente asi, sin convertirlo a mayusculas.

EventType, Source y escenario no admiten valores vacios. SubComponent, InstructionID, Application y ApplicationType admiten cadena vacia y siempre permanecen en el JSON. El valor por defecto de los dos ultimos es vacio; no se sustituyen por RBISM/PCLD. Todos estos campos son configurables y forman parte de la identidad de la cola.

El endpoint PRE `http://wbhongpr.lacaixa.es:84/` admite Preproduccio, PRE y PREPRODUCCION. El endpoint PRO `http://wbhongps.lacaixa.es:84/` exige Produccio o PRODUCCION. La validacion de entorno ignora mayusculas, pero el cuerpo conserva la escritura configurada. Cambiar al endpoint PRO requiere tambien ajustar escenario; esta entrega privada sigue apuntando a PRE.

## JSON

Se mantienen exactamente los 18 campos, todos de tipo texto. Identifier conserva el formato **ASM_cliente_tecnologia_tour_paso** y Severity conserva WARNING="2", DOWN="5", RECUPERACION="0".

En WARNING/DOWN, AlertDescription sigue describiendo la clasificacion IA. **Summary ahora incluye tambien la clase IA antes del error original**, de esta forma:

```text
El tour <tour> ha generado un error en el paso <id> (<nombre>): clasificado por la IA como: <aiErrorClass> | <errorMsg> | DOWN | Robot <robot> | fallos consecutivos: 2 | UTC <fecha>
```

La clase es aiErrorClass, no aiErrorReason. Si falta se indica "Sin clasificación IA disponible". Una recuperacion conserva su descripcion de recuperacion y su contador de OK, sin presentar un error antiguo como actual. FALLO_REPETIDO sigue sin generar una notificacion por cada repeticion.

El ejemplo DOWN acordado con cliente se verifica campo por campo en [src/test/resources/webhook-v032/02_down_cliente.json](src/test/resources/webhook-v032/02_down_cliente.json). El ZIP incluye cuerpos WARNING, DOWN y UP reconstruidos offline de resultados historicos reales en **bin/ejemplos-webhook/**; no se han enviado ni constituyen confirmacion de recepcion por cliente.

## Actualizar desde v0.3.1

1. Detener el servicio anterior y conservar su carpeta, reportes y **estado-sql-v02**. No ejecutar dos versiones a la vez contra la misma base.
2. Descomprimir la nueva entrega, revisar **bin/config/asm-v032.local.properties** y ejecutar **02_validar-persistencia-rollback.cmd** si se quiere repetir la comprobacion del servidor. Conserva la prueba de 40 fallos y un UP con ROLLBACK; no consulta Elastic ni envia webhook.
3. Continuar con **01_servicio-continuo-sql.cmd**, intervalo 120 y cargar activas S. Responder S al webhook cuando se desee iniciar los envios del contrato nuevo; N mantiene solo SQL y reportes.

No hace falta repetir 00 ni crear tablas. Se mantienen **state.source=ASM_MASM_BETA_SQL_V02**, progreso, recibos y las seis tablas existentes. Los contadores de fallos y la recuperacion en memoria no cambian respecto de v0.3.1.

La nueva cola usa **state.directory=estado-sql-v032** y contrato **cliente-v032**. No copiar cola-webhook.json ni lote-pendiente.json de v0.3.1 a esta carpeta: sus cuerpos ya estan serializados con otro contrato y el programa rechaza mezclarlos. Conservar la cola anterior intacta, especialmente si contiene avisos pendientes o un lote preparado, para revisar su resultado contra los reportes y recibos antes de decidir una gestion adicional. No se borran, convierten ni reenvian automaticamente avisos antiguos de incidencias cerradas.

Al activar webhook en la nueva cola, el servicio sincroniza una vez el estado actual de las activas cargadas desde SQL y procesa las transiciones nuevas. Por tanto puede volver a anunciar una activa que ya conocia el receptor con el contrato anterior; **Identifier no cambia**, para permitir su correlacion. Mantener despues la carpeta estado-sql-v032 entre reinicios, sin cambiar origen, endpoint o campos del contrato silenciosamente.

Todos los lanzadores conservan **-Djsse.enableCBCProtection=false**. Log unico UTF-8 en **logs/errores-bd.log**, maximo 2.000.000 bytes; reportes JSON/HTML en **reportes-sql-v02/**. El nombre historico de esa carpeta no cambia la version que aparece dentro del reporte.

## Compilar y validar

**build-v032.cmd** con JDK 8 o **build-v032.sh** con JDK 9+ y --release 8 genera **target/v032/AlarmasASM-v0.3.2.jar**. El driver SQL sigue siendo externo en lib/mssql-jdbc.jar y la CA Elastic sigue en certs/elastic-ca.crt. El ejecutable no genera scripts SQL ni incorpora el exportador de ficheros SQL.

El build ejecuta las siete suites de SQL, credenciales, contrato webhook, filtros, evidencias, contadores v0.3.1 y contrato v0.3.2: **346 comprobaciones**, incluyendo 68 nuevas. Verifican el ejemplo exacto del cliente, campos vacios presentes, propiedades configurables e inmutables, escenarios, identidad estable, IA/error, serializacion y rechazo de colas de otro contrato sin modificar sus archivos. No se conecta al SQL Server, Elastic ni PRE reales durante estas pruebas.
