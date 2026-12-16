# AlarmasASM v0.1 — despliegue PRE por archivos

Pendientes registrados para una entrega futura: [logs de texto, diagnostico SQL y ZIP con src/bin](docs/09_pendientes_sql_y_logs.md).

Java 8. Lectura HTTPS de Elasticsearch, motor MASM BETA, reporte HTML/JSON, estado local duradero y notificaciones webhook. **Este JAR no usa SQL, correo ni Tivoli.** Exporta scripts SQL para cargarlos manualmente; el exportador ya paso su prueba con ROLLBACK en SQL Server 2008 R2.

## Ejecutar en Windows

1. Descomprimir en una carpeta con permisos de escritura. Usar una carpeta distinta por entorno. Mantener el certificado en `certs/elastic-ca.crt` y configurar endpoints, cliente y credenciales en `config/preproductivo.local.properties` (UTF-8). Este archivo y los secretos estan excluidos de GitHub.
2. Ejecutar `00_carga-inicial.cmd` una sola vez con estado vacio. Pregunta horas (0..240; 0 consulta los ultimos 120 segundos), webhook S/N y exportacion SQL S/N. Usa toleranciaError=2 y toleranciaUp=1. Una carga amplia puede tardar; no ejecutar otra instancia simultaneamente.
3. Ejecutar `01_servicio-continuo.cmd` y elegir intervalo en segundos (60,120,180,240,300, etc.). Queda en bucle hasta Ctrl+C. Siempre habilita webhook y exportacion SQL. Al reiniciar se vuelve a ejecutar **01**, conservando `estado-local` completo.
4. Revisar `reportes-preproductivo/<ejecucion>/resumen-ejecucion.html`, `ciclos.jsonl`, `historial-incidencias.jsonl`, `intentos-webhook.jsonl` y las vistas de `estado-local`. Los `.sql` acumulativos quedan en `scripts-generados`. La prueba con ROLLBACK fue validada por el usuario el 14/12/2026: cinco controles OK, cierre por trigger, 7 recibos, 1 activa, 1 cerrada y cero transacciones abiertas.

`00` rechaza estado existente. Para otra reconstruccion usar otra carpeta, nunca borrar una carpeta mientras el proceso esta ejecutandose. `01` completa primero una carga 00 interrumpida respetando sus opciones originales. Despues sincroniza una vez el estado actual de las activas que PRE no conoce, aunque 00 se haya ejecutado con N.

Cada ciclo relee desde el ultimo limite **completamente consultado menos cinco minutos** hasta el presente. Tras una caida recupera todo el intervalo pendiente por bloques de una hora; no omite el hueco. Los recibos en disco evitan volver a procesar documentos ya confirmados. Documentos nuevos demasiado tardios o con fecha empatada para el mismo seguimiento se conservan como TARDIO/AMBIGUO y no cambian contadores: requieren revision; el reporte de ciclos los cuenta. No se garantiza captar documentos ingresados con mas de cinco minutos de retraso respecto del checkpoint.

## Configuracion y contrato

Filtro fijo de esta version: technology=MASM y nombreTest contiene BETA_ o nombreRobot contiene Beta (sin distinguir mayusculas para robot); solo Result, excluye GroupedResult/onDemand. Todo idError distinto de cero cuenta como fallo. Primer fallo WARNING, segundo DOWN; un OK recupera. Identidad de seguimiento cliente/tecnologia/tour/paso, independiente del robot.

En la copia privada: endpoint PRE configurado, Node=ISMSQLSRV1, Source/Application vacios y Componente=robot_tour. WARNING/DOWN/recuperacion se encolan antes de enviar y se audita cada intento con su JSON exacto. No se envian fallos repetidos sin cambio de estado. HTTP 2xx es aceptacion tecnica; el cliente debe confirmar el tratamiento. Si el proceso cae despues del POST y antes del registro local puede repetirse el aviso: Idempotency-Key estable ayuda al receptor a deduplicarlo. El endpoint HTTP requiere `webhook.allowHttp=true`; Elastic siempre usa HTTPS con validacion de cadena y nombre.

Las credenciales se configuran en auth.elastic.username/password del archivo local. Si una falta o esta vacia, se solicita al arrancar y se guarda atomicamente en ese mismo .properties; el siguiente arranque no vuelve a preguntarla. La password se oculta cuando existe consola interactiva. Las configuraciones antiguas que solo referencian DPAPI siguen funcionando; `configurar-credenciales.cmd` mantiene esa alternativa (DPAPI CurrentUser Windows). DPAPI se configura en cada equipo y usuario; no es portable. Nunca publicar la copia local ni sus reportes, certificados, estado o ZIP privado. No cambiar cliente, tolerancias, filtros, Node o destino de un estado existente: iniciar otra carpeta.

`poll.maxCycles=0` mantiene el servicio permanente; un positivo limita ciclos para pruebas. Limites de proteccion del estado: 10.000 activas, 100.000 seguimientos, 10.000 avisos pendientes, diario 1 GiB. Al alcanzarlos se detiene la transaccion sin truncar datos; no hay purga automatica. Supervisar disco, cola y errores del reporte. Reintentos de webhook separados al menos `webhook.retrySeconds` (30s por defecto); preservan orden por seguimiento y no caducan automaticamente. Receptor caido puede llenar la cola y frenar procesamiento hasta resolverlo.

## Fuente, pruebas y compilacion

Codigo del despliegue: `src/main/java/net/nextret/alarmas/asm`. `AplicacionAlarmas` inicia; `ServicioAlarmas` orquesta; `ConfiguracionServicio` valida; `ClienteElasticHttps` conecta; el lector pagina; el normalizador entrega al motor; `AlmacenEstadoLocal` confirma; `DespachadorWebhook` envia; `ReporteServicio` proyecta; el exportador SQL genera archivos sin conexion.

Con JAVA_HOME de JDK 9 o posterior: `bash verificar-almacen.sh`, `bash verificar-exportacion.sh`, `bash verificar-servicio.sh`, `bash verificar-transportes.sh` (solo localhost), luego `bash build-preproductivo.sh`. Equivalentes .cmd en Windows. La compilacion usa `--release 8`; la ejecucion requiere Java 8 o posterior. JAR en `target/preproductivo/AlarmasASM-v0.1.jar`. Dependencia incluida: Gson 2.13.2 (licencia Apache 2.0 en licenses).

Pruebas locales verifican reinicio, interrupciones, deduplicacion, motor, paginacion incompleta, exportacion reproducible y entrega simulada. No verifican el endpoint real PRE real; la validacion nativa del exportador con ROLLBACK fue confirmada por el usuario el 14/12/2026. Los prototipos anteriores `src/main/java/asm`, sus lanzadores, muestras y documentos se conservan como referencia y **no se incluyen en este JAR**.

## Revision del 15/12/2026

00 admite 0..240 horas; 0 equivale exactamente a los ultimos 120 segundos. Se exporta un SQL acumulativo al completar 00 y al completar cada ciclo 01; los bloques de lectura intermedios generan reportes y vistas, sin un SQL por bloque. Un ciclo incompleto no publica una carga SQL.

AlarmasActivasEventos solo recibe WARNING, DOWN y UP. FALLO_REPETIDO no inserta evento ni detalle: consolida EjecucionesConsecutivas (con identificador del ultimo resultado, marca de recuperacion y fecha de actualizacion) en un UPDATE por tramo de repeticiones al preparar la carga. Si luego hay un cambio de estado/cierre, el SQL vuelca antes ese contador para mantener las validaciones y el trigger. Las recuperaciones parciales actualizan el resumen y no insertan eventos. Los recibos de AlarmasResultadosProcesados se conservan para todos los resultados unicos. El diario local mantiene la informacion necesaria para recuperar contadores e historial tras reinicios.

Los scripts nuevos usan prefijo sql2 para distinguirlos del formato anterior. Son acumulativos y omiten los recibos ya cargados; no eliminan eventos antiguos que ya se hayan importado con el formato 1. El esquema SQL permanece igual. La nueva consolidacion debe validarse en la instancia real con ROLLBACK antes de usarla de forma habitual.

Para actualizar una instalacion existente: detenerla con Ctrl+C, respaldar su carpeta completa y sustituir el JAR; conservar config y estado-local juntos. Continuar con 01, sin volver a ejecutar 00. Las colas previas se conservan y se reintentan: no se descartan avisos pendientes. Para una prueba independiente de 0 horas, usar otra carpeta de estado vacia.
