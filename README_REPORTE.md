# Prueba de incidencias de las ultimas tres horas - AlarmasASM v0.1

Ejecutable independiente Java 8. Consulta Elasticsearch por HTTPS con la CA recibida y utiliza las clases Engine y OfflineReader del proyecto. No se conecta a SQL, no carga perfiles y no envia notificaciones. No modifica los documentos de Elastic; abre y libera un contexto temporal de busqueda (PIT).

## Ejecutar en el PC con acceso a Elastic

1. Descomprimir ReporteIncidencias_3h_v0.1.zip en una carpeta con permiso de escritura. Conservar config y certs junto al JAR.
2. Ejecutar probar-incidencias-3h.cmd. Usa JAVA_HOME si contiene java.exe; en otro caso Java del PATH. El lanzador asigna hasta 1024 MB al proceso. El JAR esta compilado para Java 8.
3. Introducir usuario y password de Elastic; la password se oculta y no se guarda. Tambien admite ASM_ELASTIC_USER y ASM_ELASTIC_PASSWORD definidos en la sesion.
4. Esperar a que finalice y abrir incidencias.html en la nueva subcarpeta reportes/incidencias_<fechaUTC>_<identificador>/ . En la misma carpeta esta incidencias.json para compartir y contrastar.

El paquete incluye los tres nodos comunicados, itnow-asm y la CA publica en certs/elastic-ca.crt. No requiere instalar certificados en Windows ni en cacerts global de Java. Las credenciales no estan incluidas. Si falla TLS o el nombre/IP del servidor, se mantiene la validacion y no se fuerza la conexion.

## Parametros de esta prueba

config/reporte.local.properties contiene:

- report.hours=3: ventana [ahora-3 horas, ahora), fijada al comenzar.
- report.toleranciaError=2 y report.toleranciaUp=1 para todos los tours. No se consultan tolerancias SQL.
- report.onlyDown=false: incluye WARNING y DOWN, abiertas y recuperadas. Cambiar a true muestra solo las que alcanzaron DOWN, incluso si despues se recuperaron.
- report.clientIndices=itnow-asm:1,bsm-asm:2: catalogo local de prueba conforme a la relacion SQL revisada. No modifica dbo.Clientes.
- report.displayZone=UTC: fechas HTML con zona explicita. Puede configurarse Europe/Madrid u otra zona Java. JSON siempre conserva fechas UTC.
- report.pageSize=500: documentos por pagina; maximo admitido 2000.
- report.maxDocuments=1000000 y report.maxIncidents=100000: limites de proteccion; si se superan, la ejecucion falla sin publicar resultados truncados como completos.
- Regla actual: idError entero 0 es OK; cualquier otro entero es fallo sin catalogo. La antigua propiedad error.codes ya no se utiliza en el fuente vigente; los JAR anteriores conservan su comportamiento hasta sustituirlos.

Para repetir una ventana, copiar hastaUtcExclusiva del JSON a report.untilUtc. Manteniendo report.hours=3 se conserva el mismo rango. Ejemplo: report.untilUtc=2026-12-09T15:00:00Z. La consulta repetida puede ver documentos que hayan llegado tarde despues de la primera ejecucion.

## Logica y contenido

Seguimiento por cliente + entorno + tour + paso, conforme al motor actual. Robot es evidencia del resultado, no separa el contador. Se excluyen GroupedResult y onDemand=true. Se conservan SELENIUM y MASM.

Primer fallo: WARNING. Dos fallos consecutivos del mismo paso: DOWN. Un OK de ese mismo paso: recuperacion. Un OK de otro paso no cierra la incidencia. No se infiere traslado entre pasos ni recuperacion global del tour.

Solo las incidencias se listan individualmente: IDs y nombres de tour/paso/robot, entorno/cliente, fechas observadas de inicio/ultima observacion/DOWN/cierre, estado final, severidad maxima, maximo de fallos consecutivos, ultimo error y su IA, y cambios WARNING/DOWN/RECUPERACION. La referencia de prueba es local al reporte y no es un IncidenciaId SQL. El estado RECUPERADA conserva si antes llego a DOWN. No se infieren cierres administrativos desde resultados de Elastic.

Los OK sin incidencia solo aparecen como contador global. El JSON incluye el total exacto esperado, documentos recibidos, paginas consultadas, deduplicados, codigos observados y estado de liberacion del PIT. No incluye cuerpos completos de resultados sanos, password ni cabeceras HTTP.

## Limites de reconstruccion que afectan a la comparacion

La prueba arranca SIN_INCIDENCIAS_PREVIAS. La fecha de inicio es el primer fallo observado dentro de la ventana; no acredita el inicio real de una incidencia anterior. Si una alarma ya estaba DOWN antes de esas tres horas, su estado/contador previo no esta disponible. Para una comparacion exacta con un sistema persistente se necesita acordar el estado inicial o una ventana de preparacion.

Los documentos con la misma identidad origen/_index/_id se cuentan una sola vez durante esta ejecucion. Un nuevo documento con el mismo timestamp del ultimo aplicado al mismo paso se registra AMBIGUO y no cambia el contador; un anterior se registra TARDIO. Es la politica conservadora existente. El reporte marca COMPLETADA_CON_OBSERVACIONES cuando hay esos casos; no garantiza contadores definitivos para ellos.

Cada ejecucion comienza de cero y escribe una carpeta de reportes nueva. No usa ni altera estado-preview.json, recibos SQL o progreso del servicio. No es todavia el lector periodico productivo.

La prueba especifica de marcha blanca de 24 horas esta descrita en [README_MASM_BETA_24H.md](README_MASM_BETA_24H.md): solo MASM, tour BETA_ o robot Beta, e historial de cada incidencia sin listar resultados sanos.

## Lectura completa y fallos

Se usa PIT + search_after, orden ascendente por @timestamp y _shard_doc para desempatar. Se conserva el ultimo PIT recibido, se comprueba ausencia de timeout/fallos de shards, se cuenta el total exacto en la primera pagina y se contrasta con el numero descargado. No se limita a los primeros diez documentos o a 10000. No se cambia de nodo a mitad de un PIT; un fallo de pagina obliga a repetir la ventana.

FALLIDA / lecturaCompleta=false significa que no debe usarse para concluir que no hubo incidencias. No se publica una lista parcial como reporte final. Un 403 al abrir PIT requiere revisar el permiso read sobre el data stream. Si el cierre del PIT no se confirma, se indica; el contexto expirara por keep_alive=2m.

Codigos de salida: 0 = lectura completa sin ambiguedades; 3 = lectura completa con resultados ambiguos/tardios; 2 = fallo durante la reconstruccion con reporte diagnostico; 1 = error local previo o al guardar archivos. La etiqueta completa se refiere a la lectura de la ventana del PIT, no a documentos que aun no se hayan indexado ni al estado anterior a la ventana.

## Compilacion y verificaciones

build-report.sh usa JAVA_HOME de JDK 9+ y --release 8. build-report.cmd usa JDK 8. Compilan un JAR independiente con Gson y las clases necesarias; no incluye SqlConnections, JdbcStore ni clases de notificaciones. Las pruebas cubren recuperacion, varios pasos/clientes, duplicados, empates, limites, escape HTML, paginacion, total exacto, cursores, fallos y un receptor HTTPS exclusivamente local. El diagnostico real recibido confirmo Elasticsearch 8.19.15, cuenta autenticada, lectura autorizada y mismo cluster en los tres nodos; esta reconstruccion nueva aun requiere su ejecucion en esa red.

config/*.local.properties, certs/ y reportes/ quedan excluidos de Git. El repositorio conserva una plantilla de configuracion sin nodos privados. Los reportes contienen informacion operativa de las incidencias.

Referencias: https://www.elastic.co/guide/en/elasticsearch/reference/8.19/point-in-time-api.html y https://www.elastic.co/guide/en/elasticsearch/reference/8.19/paginate-search-results.html .
