# Revision del codigo: AlmacenEstadoLocal

Implementado tras la aprobacion de la propuesta el 14/12/2026. Cristian aprobo el codigo de AlmacenEstadoLocal, DiarioEstadoLocal, IndiceRecibos y CodecEstadoLocal el 2026-12-14. Queda revisado este bloque de almacenamiento. No esta conectado aun a los comandos 00/01, no se han enviado datos a PRE, no se ha creado el JAR del nuevo despliegue ni se ha publicado en GitHub.

## Clases

Todas bajo `src/main/java/net/nextret/alarmas/asm/persistencia/archivos/`:

| Clase | Responsabilidad |
| --- | --- |
| AlmacenEstadoLocal | Aprobado por Cristian el 2026-12-14. API del estado: procesa con el motor, conserva progreso y carga inicial, ordena avisos, registra intentos y publica vistas |
| DiarioEstadoLocal | Aprobado por Cristian el 2026-12-14. Bloqueo exclusivo, transacciones con longitud/secuencia/checksums, sincronizacion de archivos y control reemplazado atomicamente |
| IndiceRecibos | Aprobado por Cristian el 2026-12-14. Indice derivado en 256 archivos, registros con CRC y cache de hasta 1.024 entradas; reconstruible desde el diario |
| CodecEstadoLocal | Aprobado por Cristian el 2026-12-14. Serializacion explicita de Event y Alarm, incluyendo Instant, idGrupTest y la evidencia original; sin reflexion sobre java.time |

El almacen usa los tipos de dominio y el motor aprobados, y el MapeadorWebhook aprobado. No importa el paquete antiguo asm. PreviewStore sigue siendo la referencia del simulador anterior.

## Metodos para revisar primero

| Metodo | Efecto |
| --- | --- |
| abrir | Adquiere el bloqueo, comprueba identidad/controles, restaura transacciones y reconstruye recibos |
| iniciarCarga | Guarda rango y opciones antes de consultar; rechaza otra carga 00 si ya comenzo una |
| aplicar | Valida resultado y cliente/indice, detecta duplicados, evalua el motor y confirma recibo + estado + evento + aviso |
| confirmarVentana | Avanza el limite completo acreditado por el llamador; rechaza huecos o retrocesos |
| cargaPendiente / desdeSiguienteVentana | Permiten terminar la carga pendiente y recuperar desde el limite completo con cinco minutos de solapamiento |
| sincronizarActivas | Programa una vez el estado de las activas sin aviso previo; al terminar habilita CONTINUO |
| pendientes | Retorna como maximo el primer aviso de cada seguimiento, en copias independientes |
| registrarIntento | Conserva codigo HTTP, fecha, duracion y resultado; mantiene el cuerpo/ID para reintentos y elimina de pendientes los aceptados |
| generarVistas | Publica JSON coherentes de una misma secuencia con manifest de hashes; no ejecuta SQL |
| registrarExportacion | Guarda identidad/hash/nombre de un script generado, sin afirmar que se cargo en SQL Server |
| recorrerTransacciones | Permite recorrer el diario sin cargarlo completo para reportes o el futuro exportador |
| close | Libera los archivos y el bloqueo; los resultados anteriores ya estaban confirmados |

Configuracion incluye origen estable, catalogo indice/cliente, tecnologia, filtro BETA, tolerancias, nodo y destino. No incluye claves de Elastic, SMTP ni SQL. Cambiar esa identidad exige otra carpeta o una migracion explicita. Los limites operativos pueden aumentarse al reabrir.

Los nombres de tour y robot se exigen para poder construir tambien la sincronizacion posterior. nombrePaso puede faltar. Todo idError distinto de cero es fallo. El almacen deriva su propia huella de origen + indice fisico + _id; no confia en un e.key proporcionado por el llamador.

## Confirmacion y reinicio

El contenido de una transaccion se escribe en el diario con cabecera verificable, secuencia, SHA-256 y marca final. Se fuerza el archivo a disco y luego se publica control.json mediante un archivo temporal forzado y reemplazo atomico. Solo entonces se actualizan la memoria y el indice derivado.

Si una operacion falla durante esa secuencia, el almacen queda inutilizable hasta cerrar y reabrir. Una operacion puede haberse confirmado aunque el llamador haya recibido un error: al repetirla despues del reinicio, su recibo evita reaplicarla. Nunca se envian webhooks desde esta clase.

El control contiene version, identidad, ID del estado, longitud/secuencia confirmadas y hash final, protegido por checksum. Al arrancar se verifica todo el prefijo confirmado. Un archivo mas corto, checksum incorrecto o control ausente/corrupto con datos existentes detiene la apertura. Solo se trunca lo situado despues de un limite confirmado previamente verificado.

El estado vacio puede tener metadatos de formato, bloqueo, .gitkeep o config.properties. Tener esos archivos no impide iniciar 00; la fase VACIO cambia solo cuando se confirma iniciarCarga.

Las fases son VACIO, CARGA_INICIAL, SINCRONIZANDO y CONTINUO. Terminar 00 no cambia su opcion de generacion SQL: esta pasa a ser obligatoria al entrar en CONTINUO. Antes de aplicar resultados nuevos, 01 debe terminar el rango historico pendiente y llamar a sincronizarActivas. Repetir esa llamada despues de un reinicio conserva los IDs de los avisos ya programados.

avisoProgramadoPRE significa que hay o hubo un aviso durable para esa incidencia; no afirma que PRE lo haya recibido. La aceptacion se conserva separadamente en los intentos. Si el proceso muere despues de una aceptacion externa y antes de registrar su resultado, el mismo aviso puede volver a enviarse. No se garantiza entrega externa exactamente una vez.

## Vistas y archivos privados

Carpeta recomendada: estado-local, excluida de Git. Las pruebas usan carpetas temporales fuera del proyecto. Una carpeta personalizada de ejecucion tambien debe mantenerse fuera de la publicacion.

control.json y transacciones.bin son autoritativos. indice-recibos se reconstruye; no hay que trasladarlo como si fuera la unica evidencia de procesamiento.

generarVistas publica una carpeta vistas/generacion-UUID con los archivos AlarmasLecturaProgreso, AlarmasResultadosProcesados, AlarmasActivasASM, AlarmasActivasDetalle, AlarmasActivasEventos, AlarmasCerradasASM, WebhooksPendientes, IntentosWebhook y Exportaciones, todos JSON. manifest.json contiene secuencia y SHA-256 por archivo. vistas/actual.json se reemplaza al terminar y apunta a esa generacion. Las generaciones anteriores se retiran despues de publicar la nueva.

Al cerrar una incidencia desaparecen de las vistas activas su detalle y eventos; una nueva incidencia con la misma clave tiene otro ID. El diario conserva las transacciones originales como evidencia tecnica de recuperacion. No equivale a una tabla historica de detalle/eventos publicada. Esta primera implementacion no compacta ni depura automaticamente ese diario; cualquier politica de retencion fisica debera tratar tambien el diario y los reportes.

Estas vistas usan el modelo local; no son ficheros SQL ni garantizan por si solas los tipos y nombres exactos del esquema SQL Server. El mapeo y los IDs de carga se revisaran con el exportador.

## Limites de esta implementacion

- Defaults: 10.000 activas, 100.000 seguimientos, 10.000 avisos pendientes, 8 MiB por transaccion, 1 GiB de diario y presupuesto estimado de 64 MiB para el estado operativo. El presupuesto es una estimacion conservadora de datos, no una medida del heap completo de Java.
- Un limite provoca error, sin saltarse documentos ni avanzar el progreso. Aumentar un limite al reabrir permite continuar. No se borran recibos para ganar espacio.
- El arranque reproduce el diario completo. Las vistas no se utilizan para omitir su validacion. Compactacion y aceleracion mediante instantaneas quedan para una revision posterior.
- Los JSON son locales y las escrituras requieren un sistema de archivos con reemplazo atomico. No hay fallback silencioso a una copia no atomica.
- Se intenta sincronizar el directorio donde Java lo permite. Java 8 no ofrece fsync portable de directorios en Windows. Las pruebas de procesos terminados no demuestran resistencia absoluta a un corte electrico, fallos de hardware o peculiaridades de un recurso de red.
- En esta version las incidencias se cierran por la recuperacion devuelta por el motor. No se agrega una interfaz de cierre administrativo ni se inventa un UP para ese caso.

## Pruebas y ejecucion

Fuente: src/test/java/net/nextret/alarmas/asm/persistencia/archivos/AlmacenEstadoLocalTests.java.

En macOS/Linux: JAVA_HOME del JDK 9 o posterior y ./verificar-almacen.sh. Comprueba compatibilidad con Java 8 mediante --release 8. En Windows: JAVA_HOME del JDK 8 y verificar-almacen.cmd. Ambos compilan y prueban; no generan un JAR de despliegue.

La suite se ejecuta con un heap maximo de 96 MiB, crea carpetas temporales y no consulta servicios externos. Incluye WARNING/DOWN/recuperacion, recuperacion parcial, errores desconocidos y negativos, recibos entre reinicios, orden de avisos, aceptaciones, carga incompleta, sincronizacion incompleta, corrupcion, bloqueo, limites de disco/memoria operativa, 1.200 recibos con consulta fuera de cache y fallo de pagina integrado con el lector mediante transporte simulado.

Inyecta fallos tras cabecera, contenido, sincronizacion del diario, antes del control y despues del control. Ademas, tres procesos hijos terminan con Runtime.halt antes de confirmar, despues de confirmar y durante la escritura de vistas. El proceso padre vuelve a abrir y comprueba los datos durables y los avisos. Se inyecta tambien OutOfMemoryError al abrir y al confirmar para comprobar liberacion del bloqueo y reapertura; esta prueba no agota realmente el heap.

Resultado local del 2026-12-14: 139 comprobaciones correctas con --release 8 y -Xmx96m. Se verificaron tambien los hashes de todas las vistas generadas y la deteccion de una particion de recibos desaparecida durante la ejecucion. No se utilizaron servicios externos ni se genero un JAR de despliegue.

Validacion nativa en Windows/Java 8 y una prueba prolongada con datos representativos siguen pendientes antes de usarlo como servicio.
