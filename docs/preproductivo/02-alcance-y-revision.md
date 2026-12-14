# Despliegue preproductivo: alcance y orden de revision

**Propuesta, pendiente de revision del usuario. No se ha compilado ni publicado el nuevo deploy.**

## Evidencia de la prueba de 99 horas

Ventana UTC: `[2026-12-09T23:03:10.030Z, 2026-12-14T02:03:10.030Z)`.

| Metrica | Resultado |
| --- | --- |
| Documentos recibidos / unicos | 1045 / 1045 |
| Resultados OK | 836 |
| Resultados fallidos | 209, todos idError=1 |
| Incidencias que llegaron a DOWN | 2 |
| Recuperaciones | 0 |
| Ambiguos / tardios / duplicados | 0 / 0 / 0 |
| Lectura completa / PIT liberado | Si / si |

Historial verificado paso a paso:

- Tour 100031 / paso 5: WARNING(1), DOWN(2), 103 fallos repetidos; contador final 105.
- Tour 100033 / paso 5: WARNING(1), DOWN(2), 102 fallos repetidos; contador final 104.

Las ultimas evidencias de estos seguimientos son del 10/12/2026; no hay recuperacion observada de esos pasos en el tramo. Esto no acredita ausencia de datos en otros tours/pasos.

Dos intentos de correo registrados, ambos con TLS validado y rechazo en SMTP_AUTENTICACION; cero mensajes aceptados. El resumen del ultimo intento deja otra incidencia sin intentar al detener el lote. No se atribuye el rechazo a una causa especifica de password/politica porque el reporte saneado no permite distinguirlas. El nuevo despliegue excluira este canal.

## Dos modos del nuevo ejecutable

| Modo | Entrada | Webhook | Script SQL | Estado y reporte |
| --- | --- | --- | --- | --- |
| 00 Inicial | Horas enteras 1..240 | Pregunta S/N | Pregunta S/N | Siempre |
| 01 Continuo | Intervalo al arrancar; ejemplos 60, 120, 180, 240 o 300 segundos | Siempre | Siempre | Siempre, por ciclo |

Ambos compartiran la misma fuente logica, filtros MASM BETA, normalizador, motor y almacenamiento local. Umbrales por defecto: error=2 y recuperacion=1, sin leer AlarmasTestConfig. No se ejecutaran los scripts SQL desde Java. FTP/SFTP y comandos quedan para otra entrega.

**Confirmado por usuario:** 00 solo se permite con estado vacio. Si ya existe un estado, se continua con 01. Otra reconstruccion historica utiliza otra carpeta de estado; no se borra ni reinicia el estado existente. Una carpeta con configuracion o un archivo de reserva no equivale por si sola a un estado inicializado. Un estado dañado tampoco se trata como vacio.

Antes de iniciar la descarga se guardara la intencion de carga: origen, rango inicial desde/hasta, opciones elegidas y fase de inicializacion. Si 00 se interrumpe antes de completar la carga, 01 encontrara ese rango pendiente y terminara la recuperacion historica antes del modo continuo. No saltara a ahora menos cinco minutos aunque aun no exista un checkpoint de una primera ventana completada. Los recibos de cualquier prefijo confirmado impediran recontarlo al repetirlo.

## Ventana propuesta del modo continuo

```text
desde = ultimo_limite_de_ventana_completada - 5 minutos
hasta = instante UTC fijado para el ciclo
```

Con un intervalo de 120 segundos normalmente se consultan siete minutos: cinco de solapamiento y dos nuevos. Los recibos impiden aplicar dos veces los resultados releidos. Tras una caida no se consulta solamente `ahora - 5 minutos`, porque eso perderia el tramo pendiente. La recuperacion de interrupciones largas se dividira en lotes para no cargar toda la lectura en memoria.

El checkpoint solo avanzara al completar todas las paginas y confirmar localmente sus cambios. La fecha maxima observada sera informativa y separada de ese limite. Los datos tardios/ambiguos conservaran una politica explicita; releer no garantiza recuperar retrasos de ingestion fuera del margen de cinco minutos.

## Estado durable propuesto

La memoria mantendra los seguimientos activos necesarios para evaluar el siguiente resultado. Los recibos, eventos y cola de webhook se guardaran en disco; no se conservara indefinidamente en RAM todo el historial de lecturas. El almacenamiento debera contemplar escrituras atomicas, registro de cambios y recuperacion de una interrupcion durante la escritura, ademas de impedir dos procesos escritores en la misma carpeta.

Estado a preservar: identidad y secuencia local de incidencias/eventos, activas, ultimo detalle de fallo, eventos activos, resumen de cerradas, recibos de documentos, limite completado y maximo observado, cola y registro de intentos webhook, y manifiesto de exportaciones SQL. La simulacion sera compatible con los conceptos de las tablas existentes, sin requerir conexion SQL.

No basta guardar al cerrar normalmente: el checkpoint, los contadores y los recibos deben quedar consistentes aunque se mate el proceso, se reinicie Windows o se agote la memoria. Cada ciclo debe poder reintentarse sin volver a aplicar los documentos confirmados.

**Confirmado por usuario:** si 00 se ejecuta con notificaciones N, no se reproducira mas tarde toda esa historia. Al activar 01 se sincronizara una vez el estado actual de las incidencias abiertas que PRE aun no conozca; luego se notificaran las transiciones nuevas. No se generaran recuperaciones historicas para incidencias que ya estaban cerradas antes de esa sincronizacion.

La sincronizacion no creara un evento nuevo en cada reinicio. Se conservara su identidad y se reutilizara si ya esta pendiente en la cola; los estados ya aceptados por el destino no se vuelven a sincronizar sin una razon funcional nueva. La recuperacion de una inicializacion incompleta conservara la decision N para sus eventos historicos y aplicara la sincronizacion al completar esa fase. Los detalles del orden de confirmacion se revisaran con las clases de cola/almacenamiento.

## Exportador SQL: asuntos que hay que resolver

Se generaran datos compatibles con SQL Server 2008 R2 para las tablas acordadas. No se propone DROP/TRUNCATE, cambios automaticos del esquema ni instalacion de tablas. Los scripts deberan soportar repetir una carga sin duplicar datos y conservar correctamente las relaciones de incidencias/detalles/eventos y el trigger de cierre existente.

El reporte de 99h tiene nombrePaso nulo en ambos casos, mientras NamePaso es NOT NULL en las tablas. Cristian autorizo el 2026-12-14 usar `Paso <idPaso> - Undefined` cuando falte el nombre, dejando una observacion de exportacion. El almacen ya conserva idGrupTest y la evidencia original; un grupo ausente no se sustituira por un ID inventado ni se truncaran nombres o descripciones.

La implementacion preparada para revisar conserva los IDENTITY SQL y relaciona los IDs locales mediante cliente/entorno/tour/paso/inicio, usando una variable de tabla del lote. El archivo es acumulativo y los recibos controlan repeticiones; el cierre utiliza el AFTER DELETE existente. La [revision del generador](06-generador-scripts-sql.md) detalla estas decisiones y las pruebas nativas pendientes. No se modifican Clientes, perfiles ni tolerancias existentes.

## Orden para revisar el fuente

Base de packages: `net.nextret.alarmas.asm`. Los nombres siguientes son propuesta de modulos, no clases ya implementadas:

| Package / modulo | Responsabilidad |
| --- | --- |
| configuracion | Parametros, perfiles locales y referencias de credenciales |
| dominio | Resultado normalizado, incidencia, evento y tolerancias |
| conexiones.elastic | HTTPS, consulta, PIT y paginas |
| procesamiento | Normalizacion, deduplicacion, contadores y cambios de estado |
| persistencia.archivos | Confirmacion local, recuperacion, recibos y estado |
| notificaciones.webhook | Contrato PRE, identidad, cola, transporte y reintentos |
| exportacion.sql | Escritura de scripts de datos para las tablas acordadas |
| reportes | HTML/JSON por ciclo, incidencias e intentos de webhook |
| ejecucion | Arranque inicial y bucle secuencial del servicio |

Revisaremos primero el contrato y mapeador webhook; luego lector/motor; almacenamiento y reinicio; exportador; finalmente comandos y ejecucion continua. Cada archivo tendra una reseña de su uso y sus dependencias. Los prototipos existentes se conservaran como referencia mientras se revisa la migracion; no se renombrara en bloque codigo no revisado ni se incluira correo/JDBC/Tivoli por accidente en el nuevo JAR.

## Revision del lector y siguiente archivo

Cristian aprobo ElasticWindowReader el 2026-12-14 y solicito adaptar su paquete. La lectura paginada reside ahora en `net.nextret.alarmas.asm.conexiones.elastic.ElasticWindowReader`; `ConsultaLectorElastic` conserva sus consultas y validaciones puras. El lector nuevo recibe un transporte por constructor y no importa clases del prototipo `asm`. El transporte debe validar el codigo HTTP y devolver el JSON o lanzar una excepcion.

`asm.ElasticWindowReader` queda como adaptador de compatibilidad para los ejecutables y pruebas anteriores: conecta el transporte HTTPS existente con el lector nuevo y traduce su señal de parada. No contiene otra implementacion de paginacion. Los scripts de construccion anteriores incluyen las nuevas clases. El transporte HTTPS definitivo del nuevo despliegue se revisara por separado; esta adaptacion no lo da por aprobado ni integra aun los modos 00/01.

Validacion local: fuentes principales y pruebas comprobados con `javac --release 8` en una carpeta temporal. Pasan ElasticReportTests (113 comprobaciones), MasmTraceTests (142), BetaReportTests (143), ElasticMailSourceTests, PollingTests (116, JDBC simulado) y OfflineTests (41). No se consultaron Elastic ni SQL reales, no se enviaron notificaciones y no se genero un JAR de despliegue.

Cristian aprobo el motor el 2026-12-14 y solicito trasladar tambien los tipos de dominio. El motor reside ahora en `src/main/java/net/nextret/alarmas/asm/procesamiento/Engine.java`, y Event, Policy, Alarm y Decision permanecen agrupados en `dominio/Model.java`. Se actualizaron imports, referencias y los ocho scripts de construccion afectados. Decision tiene constructor publico para que el motor pueda crearla desde procesamiento; no se modificaron reglas, campos ni claves persistidas. No quedan copias del motor ni de Model en el paquete asm.

La unica operacion `evaluate` recibe resultado, alarma previa y tolerancias; copia la alarma previa para no modificarla y devuelve alarma resultante, evento y decision de cierre. Con error=2 y recuperacion=1: primer fallo WARNING(1), segundo DOWN(2), fallos siguientes FALLO_REPETIDO con contador creciente y primer OK RECUPERACION(1) con cierre. Un OK sin incidencia no abre una alarma. Con recuperacion mayor que uno, los OK parciales reutilizan el contador; un fallo intermedio lo reinicia a uno conservando DOWN si ya se habia alcanzado.

El motor presupone que el llamador selecciono la alarma del mismo cliente/tecnologia/tour/paso y resolvio duplicados y orden. No consulta, persiste ni envia; devuelve una decision. La opcion anterior alwaysWarning existe, pero no se propone habilitarla en la marcha blanca con tolerancias 2/1.

Tras el traslado pasan las diez suites OfflineTests, IncidentReportTests, ElasticReportTests, MasmTraceTests, BetaReportTests, ElasticMailSourceTests, PollingTests, NotificationTests, OutboxTests y ClientIndexCatalogTests. Compilacion de comprobacion con --release 8, sin crear un JAR de despliegue. Las notificaciones se probaron solo con receptores locales y JDBC fue simulado; no se consultaron servicios reales. Siguiente revision: [almacenamiento local y reinicio](03-almacenamiento-local-y-reinicio.md), partiendo del simulador PreviewStore y sus limites actuales.

Cristian aprobo la propuesta y el codigo de AlmacenEstadoLocal, DiarioEstadoLocal, IndiceRecibos y CodecEstadoLocal el 2026-12-14. La nueva suite supera 139 comprobaciones, con reinicios, procesos terminados abruptamente y fallos de confirmacion. Queda aprobada la [revision individual del bloque](04-revision-almacen-implementado.md); todavia no esta integrado en los comandos 00/01. La siguiente revision corresponde al [mapeo y exportacion SQL](05-exportacion-sql.md).

GitHub: comprobado acceso al repositorio publico cramiret/AlarmasASM con permiso push. La revision local parte del commit inicial 7ca68d8 y hay cambios locales de las pruebas anteriores. Antes de publicar se seleccionaran los fuentes y documentacion, excluyendo credenciales, reportes del cliente, certificados privados y estado de ejecucion. Primero se revisa el fuente, luego commit/push, despues compilacion y prueba en desarrollo, conforme al orden pedido.
