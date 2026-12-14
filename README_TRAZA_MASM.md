# Prueba de trazabilidad MASM: ultimos tres minutos

Consulta itnow-asm mediante HTTPS y el certificado CA recibido. Ejecutable compatible con Java 8, sin SQL ni notificaciones. El objetivo es ver el listado recibido y como se aplica el motor, no reconstruir el estado anterior a la ventana.

## Ejecutar

1. Descomprimir TrazaMASM_3min_v0.1.zip, conservando config y certs junto al JAR.
2. Ejecutar probar-traza-masm-3min.cmd e introducir usuario/password de Elastic. La password se oculta y no se guarda.
3. Abrir traza-masm.html en la nueva subcarpeta de reportes-traza. Compartir traza-masm.json para revisar los documentos y decisiones.

El lanzador usa Java de JAVA_HOME si existe; en otro caso Java del PATH. Asigna hasta 1024 MB. Cada ejecucion crea una carpeta nueva y conserva la anterior. El paquete incluye la CA publica y los nodos de prueba, sin claves privadas ni credenciales.

## Consulta exacta

La ventana se fija al empezar: [ahora-3 minutos, ahora). Usa @timestamp y un term exacto technology=MASM. No elimina GroupedResult ni onDemand en la consulta: se listan y se muestra su exclusion al procesar. No filtra solo errores; los OK son necesarios para evaluar recuperaciones.

Se recorren todas las paginas con PIT y search_after, ordenando por @timestamp ascendente y _shard_doc para desempatar. La tabla conserva ese orden. El HTML muestra la primera consulta real y el resumen de paginas; el ID temporal PIT se sustituye por una etiqueta, sin cabeceras de autenticacion. No se escribe ningun documento de Elastic.

Para comparar con Kibana, usar las fechas UTC exactas desdeUtc y hastaUtcExclusiva del JSON y technology=MASM. Un Last 3 minutes ejecutado despues abarca otra ventana. Puede repetirse el rango fijando report.untilUtc a hastaUtcExclusiva; con trace.minutes=3 se conserva el limite inferior. Los documentos que lleguen tarde pueden cambiar una consulta posterior del mismo rango.

## Lectura y procesamiento separados

Primero se descarga el listado completo. Despues se aplica OfflineReader y el mismo Engine del proyecto, con toleranciaError=2 y toleranciaUp=1. Cliente: itnow-asm -> idCliente=1, segun el catalogo SQL ya revisado; aqui se usa esa relacion en configuracion local, sin consultar ni modificar la base.

Cada fila contiene orden, fecha, tour/paso/robot, idError, estado y contador antes/despues, decision y motivo, clave de seguimiento y documento Elastic original completo. Los OK sin incidencia tambien se muestran. El tercer apartado resume las incidencias y conserva sus cambios de estado.

El motor cuenta por cliente + entorno + tour + paso; robot es evidencia, no separa contadores. Primer fallo: WARNING. Dos fallos consecutivos del mismo paso: DOWN. Un OK del mismo paso: recuperacion. Un OK de otro paso no recupera la incidencia anterior. El contador se reutiliza para fallos o recuperaciones segun el estado; la traza indica cuando cuenta OK consecutivos.

Un DOWN no necesita una hora fija: tambien puede aparecer en tres minutos si llegan dos fallos consecutivos del mismo seguimiento. Si no hay fallos en esa ventana, no se fuerza un WARNING. Se parte sin incidencias previas: un resultado no permite inferir el estado que existia antes de la ventana.

## Codigo 19 y errores de datos

La primera prueba de tres horas se detuvo por Codigo de error sin clasificar: 19 despues de recibir 1612 documentos de un total esperado de 24972. No fue un fallo de conexion ni una conclusion de ausencia de incidencias. Despues el usuario confirmo la regla general: idError entero 0 es OK y cualquier otro entero es fallo. El fuente vigente ya no necesita catalogo; los paquetes antiguos no cambian hasta sustituir su JAR.

Los valores no numericos, ausentes o fuera del rango int siguen siendo invalidos. Su documento se muestra con ERROR_VALIDACION. Los siguientes resultados del mismo seguimiento quedan BLOQUEADO_POR_ERROR_PREVIO: no se suman fallos separados por un registro invalido. Los demas seguimientos pueden continuar. Si no se puede identificar con confianza el seguimiento invalido, se detiene el procesamiento de los registros posteriores de forma global. Las incidencias del paso afectado quedan marcadas como no concluyentes. Un entero no cero desconocido NO provoca este bloqueo: cuenta como fallo.

GroupedResult y onDemand=true se muestran como EXCLUIDO, conforme a las reglas existentes. Los duplicados, empates de timestamp y resultados tardios se muestran con su decision sin volver a alterar contadores. La descarga no se interrumpe por un error de normalizacion: se conserva el listado para analizarlo.

Si la descarga falla, se conserva el listado parcial claramente marcado y no se aplica el motor a ese lote parcial. No se presenta como cero incidencias valido. Limites por defecto: 500 documentos/pagina, 50000 documentos y 10000 incidencias; superar un limite produce un diagnostico, no un resultado truncado silencioso.

## Archivos y estados

El HTML contiene cuatro partes: consulta, registros/decisiones, incidencias y contadores/paginas. El JSON incluye la misma evidencia, con _index, _id, sort y _source originales; no incluye password ni cabeceras Authorization.

COMPLETADA: lectura y procesamiento validos. COMPLETADA_CON_OBSERVACIONES: existen empates o tardios no reevaluados. PROCESAMIENTO_INCOMPLETO: todos los registros se descargaron, pero alguna validacion impidio evaluar su continuidad. LECTURA_INCOMPLETA: fallo la descarga; los registros parciales no se procesaron.

Salida 0: completa sin observaciones; 3: lectura completa con observaciones o errores de evaluacion; 2: lectura incompleta con reporte diagnostico; 1: fallo local previo o al guardar archivos. Las configuraciones locales, CA y reportes estan excluidos de Git. Los reportes contienen datos operativos completos y no se publican automaticamente.

## Compilar y verificar

build-report.sh usa JDK 9+ con --release 8; build-report.cmd usa JDK 8. Ambos generan reporte-incidencias.jar y traza-masm.jar. Las pruebas verifican la consulta de tres minutos y filtro MASM en todas las paginas, conservacion de registros excluidos/invalidos, codigo 19, WARNING/DOWN/recuperacion, contadores antes/despues, bloqueo de continuidad desconocida, errores de lectura y escape HTML. No se han consultado los nodos reales desde esta sesion.
