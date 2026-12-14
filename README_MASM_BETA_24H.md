# Marcha blanca MASM BETA: incidencias e historial de 24 horas

Paquete ReporteMASM_BETA_24h_v0.1.zip. Java 8, HTTPS con la CA recibida. Solo genera HTML y JSON: no se conecta a SQL, no cambia perfiles/tolerancias y no envia notificaciones. No modifica documentos de Elasticsearch.

## Ejecutar

1. Descomprimir el ZIP en el PC con acceso a Elastic, conservando config y certs junto al JAR.
2. Ejecutar probar-masm-beta-24h.cmd e introducir usuario/password de Elastic. La password no se muestra ni se guarda.
3. Abrir incidencias.html dentro de la nueva subcarpeta reportes-beta-24h/incidencias_<fechaUTC>_<identificador>/ . Compartir incidencias.json para revisar incidencias e historial.

El certificado CA publico ya esta incluido en certs/elastic-ca.crt; no hay que instalarlo en Windows ni en cacerts global. El lanzador usa JAVA_HOME si contiene java.exe; en otro caso Java del PATH. Asigna hasta 1024 MB. Cada ejecucion conserva un directorio nuevo.

## Seleccion exacta de la marcha blanca

Indice logico itnow-asm, cliente 1. Ventana fija [ahora-24 horas, ahora). En cada pagina se filtra en Elasticsearch:

- technology exactamente MASM.
- nombreTest contiene el texto literal BETA_ (se distinguen mayusculas), O nombreRobot contiene Beta (sin distinguir mayusculas).
- type=Result; se excluye onDemand=true. GroupedResult no participa.

El guion bajo es literal, no es un comodin SQL. El marcador puede estar en medio del nombre del tour, no se limita a prefijos. La union de ambos criterios incluye tours BETA aunque el robot tenga otro nombre y robots Beta aunque el tour no lleve el marcador. El lector verifica de nuevo esta seleccion; no evalua un documento de otra tecnologia o fuera de BETA si el servidor lo devolviera.

Se usan campos keyword ya presentes y se descargan solo 17 campos necesarios, paginando con PIT + search_after. El total exacto se cuenta una vez. Las consultas contienen wildcard con asterisco inicial para respetar contiene; pueden requerir que el cluster permita search.allow_expensive_queries. Un error HTTP no provoca una consulta alternativa sin filtro BETA. No se cambia configuracion del cluster. Referencia: https://www.elastic.co/guide/en/elasticsearch/reference/8.19/query-dsl-wildcard-query.html .

## Procesamiento e historial

Regla confirmada: idError entero 0 es OK; cualquier entero distinto de cero es fallo, conocido o no, incluidos valores negativos. No se requiere lista error.codes. Un dato ausente, no numerico, fraccionario o fuera del rango int sigue siendo invalido y no se inventa como OK.

Para todos los tours: toleranciaError=2 y toleranciaUp=1. Primer fallo del mismo cliente/entorno/tour/paso: WARNING. Segundo consecutivo: DOWN. Un OK del mismo paso: recuperacion. Robot se conserva como evidencia, no divide el contador. Cambiar de paso no recupera automaticamente una incidencia de otro paso.

Cada incidencia conserva las fechas observadas, estados, severidad maxima, maximo de fallos consecutivos, ultimo error e IA. Su historial contiene los resultados que participaron mientras estuvo abierta: WARNING, DOWN, fallos repetidos sin cambio de estado, recuperacion parcial si se cambia la tolerancia UP y recuperacion final. Por evento: fecha, robot, idError, antes/despues, contador y significado, motivo, error/IA e identidad del resultado. Los OK sin incidencia abierta no se listan individualmente.

Los empates de timestamp o resultados tardios mantienen la politica conservadora del motor: no se reevaluan. Si corresponden al intervalo de una incidencia activa se incluyen en su historial con aplicado=false. El reporte los advierte y conserva hasta 1000 observaciones de orden temporal con documento/seguimiento; el resumen cuenta las no mostradas. No se trunca silenciosamente el historial de incidencias: si se supera su limite, falla la reconstruccion.

El HTML ofrece las incidencias y su historial desplegable; el JSON conserva la misma informacion. No incluye el listado completo de resultados ni la consulta completa. Hay contadores globales de resultados, WARNING/DOWN, recuperaciones, abiertas y codigos observados, junto con evidencia de lectura completa/paginas.

## Parametros de config/masm-beta-24h.local.properties

Por defecto: report.hours=24, query.technology=MASM, query.betaOnly=true, query.resultOnly=true, query.minimalSource=true, technologies=MASM, report.includeHistory=true, report.toleranciaError=2, report.toleranciaUp=1. Catalogo local: itnow-asm:1, conforme a la relacion SQL ya revisada.

Las fechas se muestran en UTC y pueden visualizarse con otra zona Java mediante report.displayZone. Para repetir el mismo rango, copiar hastaUtcExclusiva del JSON a report.untilUtc. Manteniendo 24 horas se conserva el limite inferior. Las llegadas tardias posteriores pueden cambiar una segunda consulta del mismo rango.

Limites: 500 documentos por pagina, 1.000.000 documentos, 100.000 incidencias y 1.000.000 eventos de historial. Superar un limite o recibir una pagina incompleta produce un diagnostico, no un reporte truncado presentado como valido. Codigos de salida: 0 completa sin observaciones; 3 completa con resultados ambiguos/tardios; 2 fallo de reconstruccion con reporte diagnostico; 1 fallo local previo o al guardar archivos.

## Limite para comparar con el sistema antiguo

Se parte SIN_INCIDENCIAS_PREVIAS. El primer fallo de la ventana no demuestra el inicio real si la incidencia ya existia antes. No se infieren cierres administrativos ni estados previos; para una comparacion exacta del borde inicial se necesita acordar el estado de partida. Las referencias de prueba no son IDs de incidencias SQL.

La traza real recibida de tres minutos se reviso: 36 registros, 29 resultados de pasos OK y 7 agrupados excluidos; el unico idError=1 pertenecia a un GroupedResult BETA. Por eso no correspondia abrir WARNING con aquella muestra.

Esta es una prueba preparatoria de la marcha blanca, no el lector periodico productivo con persistencia. build-report.sh/cmd generan el JAR y ejecutan pruebas de filtros, errores no cero, paginas, historial, contadores y recuperacion. Los ensayos son locales; la ejecucion de esta nueva prueba en la red real queda pendiente.

La configuracion privada, certs/ y reportes-beta-24h/ estan excluidos de Git. El ZIP contiene la CA publica y nodos locales de prueba, sin credenciales ni claves privadas.
