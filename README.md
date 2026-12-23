# AlarmasASM v0.3.2

**Entrega vigente:** [contrato webhook cliente y campos configurables](README_V032.md). Compilar con `build-v032.sh` o `build-v032.cmd`. Conserva los [contadores de fallos de v0.3.1](README_V031.md). El ZIP privado incluye `src/` y `bin/`; GitHub conserva solo la plantilla sin credenciales.

Entrega SQL anterior: [v0.2](README_V02.md).

**Entrega anterior v0.1:** [despliegue PRE por archivos](README_PREPRODUCTIVO.md): Elastic HTTPS, MASM BETA, reportes, webhook y recuperacion local. Iniciar con `00_carga-inicial.cmd` y continuar con `01_servicio-continuo.cmd`. Compilar con `build-preproductivo.sh` o `.cmd`.

Lo que sigue documenta los prototipos anteriores con SQL/correo; no describe el JAR v0.3.2.

# Alarmas ASM v0.1 con webhook y correo

Integracion de prueba Elastic MASM BETA de 1 a 100 horas con correo por incidencia DOWN, sin SQL: [README_ELASTIC_MAIL_24H.md](README_ELASTIC_MAIL_24H.md). Pregunta las horas y permite credenciales en configuracion local protegida con DPAPI Windows. Conserva recibos locales para reanudar sin repetir aceptados.

Comprobador independiente de SMTP y webhook local, sin SQL ni Elastic: [README_PRUEBAS_NOTIFICACIONES.md](README_PRUEBAS_NOTIFICACIONES.md). JAR separado con correo HTML/texto, fechas UTC y locales del PC y envio unico al destinatario de pruebas.

Ensayo periodico de dos horas con SQL y reporte HTML/JSON: [README_PILOTO_SQL.md](README_PILOTO_SQL.md). Incluye un JAR separado sin envios, lectura cada dos minutos y deduplicacion durable; usa tolerancias fijas 2/1 sin consultar perfiles. La prueba independiente de 24 horas y su historial estan en [README_MASM_BETA_24H.md](README_MASM_BETA_24H.md).

Diagnostico HTTPS independiente para Java 8: ver [README_ELASTIC.md](README_ELASTIC.md). No activa todavia la lectura periodica REST.

Java 8, SQL Server 2008 R2, base UserManagement. El ejecutable principal procesa respuestas JSON de Elasticsearch, con un motor del mismo paso y un adaptador JDBC para el ultimo esquema beta. Incluye webhook y correo por perfil, con cola durable. La prueba independiente [README_REPORTE.md](README_REPORTE.md) consulta REST por HTTPS y reconstruye incidencias de tres horas en JSON/HTML sin SQL ni envios; el lector periodico productivo aun esta pendiente. No usa la web de Kibana como endpoint REST.


## Activar webhook o correo por perfil (v0.1)

Codigos confirmados: **1=WEBHOOK, 2=IBM TIVOLI, 3=EMAIL**. Tivoli se registra BLOQUEADA/CANAL_NO_IMPLEMENTADO: no se ejecuta ningun comando ni se sustituye por otro canal. No se modifican perfiles existentes ni su numeracion.

1. Si ya estan instaladas las tablas y el trigger, ejecutar **solo** `sql/02_cola_notificaciones.sql` una vez. No volver a ejecutar el script de creacion base ni el complemento de progreso que ya se hayan instalado. Este script adicional no realiza envios ni modifica el trigger.
2. Guardar un objeto JSON valido en `AlarmasPerfilEnvio.CatalogoEnvio`, segun los ejemplos de `config/perfiles/webhook.json` y `email.json`. Son ejemplos con destinos `.invalid`, NO configuraciones operativas. Establecer TipoEnvio 1 o 3 y EnvioRestringido=0. Asignar el perfil al cliente/tour mediante AlarmasTestPerfil, respetando las FK.
3. Definir las credenciales referenciadas en variables de entorno locales. Para webhook, ASM_WEBHOOK_AUTHORIZATION contiene el valor completo de Authorization, por ejemplo el prefijo Bearer y el token. Si el webhook no usa autenticacion, omitir authorizationEnv del JSON. En correo, ASM_SMTP_USER/ASM_SMTP_PASSWORD se consultan solo si auth=true; para relay autorizado puede configurarse auth=false.
4. Habilitar sql.writeEnabled=true y notifications.enabled=true en la configuracion local. En modo `sql`, el motor guarda las transiciones en la cola dentro de la transaccion de la alarma y despues despacha hasta notifications.maxPerRun mensajes disponibles. **preview nunca envia ni conecta a SQL**, incluso con ese ajuste habilitado.
5. `ejecutar-envios.cmd` (o `java -jar alarmas-asm.jar dispatch config/asm.properties`) procesa la cola pendiente sin releer archivos ni cambiar contadores. No es un servicio en bucle: ejecutar de nuevo para los reintentos vencidos, manualmente o con una tarea programada cuando se acuerde. Se necesita el mismo driver JDBC externo y variables SQL de v0.1.

### Configuracion y datos enviados

Webhook: POST JSON UTF-8 con eventoId, incidenciaId, tipoEvento (WARNING/DOWN/UP), cliente/entorno/tour/paso/robot, nombres, estado anterior/nuevo, fechas UTC, contador y error original/IA. Es un contrato generico candidato pendiente de validar con el receptor real, no un formato itnow certificado. Se envia Idempotency-Key con un ID estable. HTTP 2xx se considera aceptacion tecnica; redirecciones y otros estados son fallo, no se siguen redirecciones. No se interpreta aun una confirmacion de negocio en el cuerpo HTTP.

Correo: asunto con tipo de evento e incidencia y cuerpo de texto UTF-8 que contiene el mismo JSON legible. Message-ID es estable entre intentos. TLS: STARTTLS obligatorio o SSL; NONE requiere habilitar email.allowPlaintext=true para un relay donde se haya acordado. Para HTTP sin TLS se requiere webhook.allowHttp=true. No se desactiva la validacion de certificados o de nombre del servidor. Configurar tiempos de conexion, lectura y escritura SMTP en asm.properties. En webhook hay limites de conexion/lectura y tamaño del payload; HttpURLConnection de Java 8 no aporta un timeout independiente de escritura.

CatalogoEnvio debe contener direcciones y referencias de variables de entorno, **no contraseñas ni tokens en texto** (tampoco tokens en la URL). No se imprimen conversaciones SMTP ni se guardan cuerpos de respuesta HTTP o excepciones del transporte que puedan revelar secretos. Se guardan codigos de fallo y respuesta.

### Reintentos, orden y restricciones

Solo se encolan cambios WARNING, DOWN y UP. No se repiten fallos sin transicion ni se envia recuperacion parcial. El cierre administrativo manual a traves del trigger no genera UP ni notificacion automatica. La cola es independiente de activas/detalle/eventos: un UP queda pendiente aunque el trigger elimine esos registros.

Sin perfil: se registra OMITIDA/SIN_PERFIL. Perfil restringido o con EnvioRestringido NULL: OMITIDA. Canal no implementado o catalogo no JSON: BLOQUEADA. Las omisiones no se reactivan automaticamente al cambiar configuracion. Los perfiles existentes cuyo CatalogoEnvio sea texto legado deben convertirse al JSON documentado para usar estos dos canales.

El perfil y su catalogo se copian al mensaje al crearlo. Antes de cada intento se comprueba que el perfil siga existiendo, pertenezca al cliente y no este restringido. Editar el destino no redirige los mensajes ya encolados: mantienen su snapshot. Para cancelar o cambiar un mensaje pendiente se requiere una accion administrativa explicita; esta version no incluye interfaz para ello.

Un despachador por base mediante reserva SQL de sesion; las llamadas de red ocurren **fuera de una transaccion SQL**. Al arrancar, los intentos EN_CURSO abandonados se registran INDETERMINADO y se reprograman o agotan. Si se pierde la conexion SQL despues de que el receptor haya aceptado, puede haber repeticion externa: Idempotency-Key permite deduplicar si el webhook lo implementa; SMTP/Message-ID no garantizan una entrega unica ni lectura humana.

Por defecto: intento inmediato y hasta cuatro reintentos separados por 30, 120, 300 y 900 segundos. MaxIntentos se congela por mensaje; las esperas proceden de la configuracion del despachador. Solo se reintenta cuando se vuelve a ejecutar el despachador y la fecha ha vencido.

Se mantiene orden por incidencia: un mensaje posterior espera al anterior. AGOTADA o BLOQUEADA bloquean los siguientes hasta resolver el problema o decidir una omision explicitamente; OMITIDA permite continuar. `sql/03_consultar_notificaciones.sql` permite revisar mensajes, intentos y asignaciones. No incorpora acciones de reenvio/omision automaticas ni purgas.

FechaEnvioDownUtc/FechaEnvioUpUtc se actualizan despues de la aceptacion, tanto en activas como en cerradas. WARNING y todos los intentos se consultan en la cola, porque la tabla principal no tiene una fecha especifica de envio warning. La aceptacion SMTP/HTTP no acredita lectura ni tratamiento posterior.

### Validacion de esta entrega

Pruebas: motor/lector/reinicio, receptores HTTP y SMTP simulados exclusivamente en localhost y dobles JDBC para seleccion del perfil/registro en cola. No se han contactado destinos reales. La cola y su recuperacion transaccional deben verificarse en SQL Server 2008 R2: no hay instancia de SQL disponible en esta sesion. Tampoco se han probado certificados, autenticacion, relay ni el contrato del webhook reales.

La configuracion de entrega viene desactivada por defecto. Activarla afecta solo a **nuevas transiciones**: releer documentos ya procesados no genera notificaciones retroactivas. Las entregas anteriores se conservan como referencia; el paquete vigente se llama AlarmasASM_v0.1.zip y el JAR alarmas-asm.jar.

Referencias del transporte SMTP:
- https://eclipse-ee4j.github.io/angus-mail/FAQ.html
- https://github.com/javaee/javamail/blob/master/mail/src/main/java/com/sun/mail/smtp/package.html

## Crear perfiles de prueba sin modificar existentes

`sql/04_ejemplo_perfiles_prueba.sql` crea dos perfiles nuevos (1 Webhook, 3 Email) y los asigna a dos tours distintos del mismo cliente. Completar primero IdCliente, IdTestWebhook e IdTestEmail y los destinos de pruebas. Si alguno ya tiene perfil asignado, se revierte todo sin sustituirlo. Las configuraciones de tolerancias existentes se conservan; solo se crean las ausentes.

Por defecto @Guardar=0 revierte la simulacion y @PermitirEnvios=0 deja los perfiles restringidos. Tras revisar, @Guardar=1 conserva las altas; @PermitirEnvios=1 habilita solo esos nuevos perfiles. No se realizan envios desde SQL. Los datos reales de CatalogoEnvio deben contener referencias a variables de entorno, sin contraseñas ni tokens.

## Probar sin SQL ni credenciales

Descomprimir el paquete y ejecutar `ejecutar-preview.cmd` desde Windows con Java 8. El JAR ya esta compilado; no requiere JDK para ejecutarse. Crear o modificar archivos dentro de la carpeta requiere permiso de escritura.

Se leen los tres fixtures. Primer arranque: 10 resultados admitidos, 3 excluidos, 1 alarma WARNING, 9 resultados sin incidencia. Se crea `estado-preview.json`. Segundo arranque: los mismos 10 documentos son duplicados; permanece una sola alarma. Este archivo es una simulacion local persistente, NO la base de datos. Para reiniciar exclusivamente la simulacion se puede guardar una copia y retirar ese archivo. No borrar los recibos SQL para reiniciar el servicio real.

Los datos de los fixtures son reconstruidos, con IDs tecnicos sinteticos; no demuestran completitud de ejecuciones ni anonimización integral. El archivo de estado contiene evidencia de los resultados: no publicarlo sin revisar su contenido.

## Progreso y duplicados

El complemento `sql/01_progreso_y_deduplicacion.sql` crea dos tablas nuevas:

- `AlarmasResultadosProcesados`: recibo por origen estable, `_index` y `_id`, con SHA-256 de componentes UTF-8 precedidos por su longitud. La PK binaria y los textos BIN2 respetan mayusculas. Al encontrar una huella, se comparan tambien los componentes originales antes de considerarlo duplicado. Los recibos permanecen tras cerrar la incidencia. Registra tambien OK sin alarma, resultados tardios y empates temporales ambiguos.
- `AlarmasLecturaProgreso`: contiene el limite superior de ventana completada y, separadamente, el mayor timestamp observado. El lector offline no avanza `VentanaHastaUtc`, porque los fixtures no prueban una ventana completa de Elasticsearch. La fecha observada es informativa, no un cursor seguro.

Por documento, en una transaccion: reservar el origen con `sp_getapplock`, comprobar recibo, leer estado y tolerancias, evaluar, persistir alarma/detalle/evento, cerrar mediante el trigger si procede, registrar recibo y actualizar progreso informativo; despues COMMIT. Si falla cualquier paso, se hace ROLLBACK y al reintentar no se vuelve a contar lo que ya quedo consolidado. No se realizan llamadas de red de notificaciones dentro de esa transaccion.

El piloto REST de dos horas avanza el limite de ventana solo tras consumir todas sus paginas sin errores, tambien en ventanas vacias. Tras reiniciar se relee con solapamiento: los recibos impiden contar de nuevo. No se guarda un PIT como checkpoint durable. No purgar recibos hasta acordar toda la politica de relectura/retencion.

Si hay una activa o un cierre anterior del paso pero no hay recibos consolidados, el modo SQL se detiene: importar estado antiguo requiere una politica de bootstrap, no se presupone que la nueva tabla de deduplicacion ya lo protege.

El origen `source.key` debe identificar el mismo conjunto logico de datos en todos los reinicios; no usar un nombre aleatorio o un nombre diferente por archivo. Todas las instancias que escriban el mismo conjunto de alarmas deben usar ese origen y respetar la reserva. El bloqueo no protege frente a escritores externos que no sigan este protocolo.

## Cliente por indice de Elasticsearch

`dbo.Clientes.IndexElasticCliente` determina el cliente: por ejemplo `itnow-asm` corresponde a idCliente=1 y `bsm-asm` a idCliente=2. El modo SQL lee este catalogo existente al comenzar cada lote y no lo modifica. Debe disponer de permiso SELECT sobre dbo.Clientes. Un indice asignado mas de una vez, una asignacion invalida o un documento de indice desconocido detienen el lote antes de escribir alarmas.

El lector admite el nombre logico exacto y el formato de indice fisico observado en las muestras: `.ds-itnow-asm-2026.09.21-000001`. Extrae `itnow-asm` para consultar el catalogo; el cambio de fecha/generacion por rollover conserva el cliente. No hace coincidencias parciales: `itnow-asm-extra` requiere su propia entrada. No infiere nombres de aliases ni otros formatos desconocidos. IndexElasticCliente debe contener un solo nombre literal en minusculas, sin URL, espacios ni comodines; los clientes sin indice configurado se omiten del catalogo.

`_source.idCliente` es opcional. Si aparece, debe ser entero y coincidir con el catalogo; una contradiccion es error. No se modifica el documento original para añadirlo. Se conservan `_index` fisico y `_id` originales para deduplicar. Un recibo SQL que ya pertenece a otro cliente provoca error: no se reasignan silenciosamente documentos ya consolidados. La propiedad de un indice con historico debe conservarse; cambiarla requiere una migracion explicita, tambien para los estados de simulacion previos.

En preview no se consulta SQL. `preview.clientIndices=itnow-asm:1` define el catalogo de simulacion; admite varias entradas separadas por comas, por ejemplo `itnow-asm:1,bsm-asm:2`. Las copias locales de configuraciones anteriores deben añadir esa propiedad. No existe un cliente por defecto cuando falta la relacion.

`sql/05_validar_clientes_indices.sql` (revision 2) permite comprobar el catalogo real desde SSMS sobre UserManagement (SQL Server 2008 R2). Es solo lectura: muestra contexto, catalogo con nombres invalidos/duplicados, las asociaciones itnow-asm=1 y bsm-asm=2, ocho ejemplos de resolucion con rollover/rechazo y diez pruebas del validador de nombres. Se esperan OK en las dos asociaciones, OK_* en los ocho casos y OK en las diez pruebas de nombres; clientes sin indice pueden aparecer SIN_INDICE_CONFIGURADO. Corrige un falso ERROR_NOMBRE_INDICE observado en ambos nombres validos; la revision anterior se conserva en sql/revisiones/05_validar_clientes_indices_r1.sql solo como referencia. No escribe datos, no ejecuta el motor ni notificaciones. Esta prueba SQL no sustituye comprobar despues el driver y la conexion JDBC desde Java.

Los eventos anteriores al ultimo consolidado del mismo paso se registran TARDIO sin reevaluar el estado; los nuevos documentos con igual timestamp se registran AMBIGUO. Necesitan revision/reconciliacion posterior. Esta politica conservadora evita reaperturas silenciosas, pero no reconstruye contadores historicos automaticamente.

## Reglas implementadas

- `Result` admitido; `GroupedResult` y `onDemand=true` excluidos antes de validar IDs.
- Se normalizan IDs numericos/string sin truncar decimales; el cliente se obtiene del catalogo por indice y no necesita venir en el documento. Se conserva `MASM`, no se renombra a APPIUM.
- Codigo entero 0 = OK; cualquier entero distinto de cero es fallo, sea conocido o no, conforme a la regla confirmada por el usuario. No se requiere catalogo ni se consulta la antigua propiedad error.codes. Valores ausentes, no numericos, fraccionarios o fuera del rango int siguen siendo errores de validacion; no se convierten en OK. La prueba de trazabilidad [README_TRAZA_MASM.md](README_TRAZA_MASM.md) muestra los registros originales y bloquea seguimientos con datos invalidos cuya continuidad no se puede validar.
- WARNING desde el primer fallo (W=1 en este prototipo). DOWN usa ToleranciaDown; UP usa ToleranciaUp. M=1 cierra al primer OK. Con M>1 se reutiliza EjecucionesConsecutivas y EnRecuperacion; un fallo interrumpe la recuperacion y reinicia en 1. Se conserva DOWN al interrumpir recuperacion, salvo politica explicita siempre warning.
- El motor conserva la ultima severidad en el cierre y rellena TipoCierre=RECUPERACION, MotivoCierre, FechaFinIncidenciaUtc y FechaUpUtc. El trigger copia a cerradas y borra detalle/eventos. La evidencia del ultimo fallo se conserva en el resumen aunque el cierre sea por OK.
- Con notifications.enabled=false no se generan envios ni se rellena FechaEnvioDownUtc/FechaEnvioUpUtc; con true se actualizan solo tras aceptacion tecnica. No hay recordatorios ni alertas sin datos. La ausencia de perfil de envio no impide persistir alarmas en esta version.
- Siempre warning puede habilitarse en el simulador o por `cliente:tour` en `alwaysWarningTours` para SQL. No se infiere del prefijo LANPROVA.

## Limites funcionales antes de produccion

No se infiere recuperacion ni traslado al cambiar de paso: falta el identificador fiable de ejecucion. No se implementan franjas horarias, calendario, cierres administrativos automaticos, consolidacion de seguimientos, umbrales W configurables ni reconciliacion de resultados tardios. Los eventos de configuracion/cierre administrativo siguen siendo decisiones pendientes de integrar; el trigger SQL ya admite su cierre manual validado. Cada paso se sigue por cliente/tecnologia/tour/paso; robot es evidencia, conforme a la decision actual.

Los nombres y grupo son opcionales en algunos documentos de Elastic, pero NOT NULL en las tablas acordadas. Un OK sin incidencia no necesita esos metadatos para crear filas de alarma. Una alarma nueva y su detalle de fallo SI los requieren: si faltan, la transaccion falla, no registra el documento como procesado y no inventa nombres/grupo. Debemos definir el enriquecimiento desde catalogos o la nulabilidad antes de conectar todos los datos reales. Los limites de texto se validan en el lector.

En el modo SQL las tolerancias se leen de AlarmasTestConfig por cliente y tour; su ausencia es error, sin valores productivos por defecto. Los fixtures actuales incluyen tours 256 y 100125 del cliente 1: si se prueban en SQL, deben existir sus configuraciones reales en la base de PRUEBAS. Los fixtures llevan IDs funcionales reales y no deben cargarse sobre alarmas de servicio en produccion.

## Persistir en SQL Server de pruebas

1. Instalar el ultimo `scriptAlarmasASM.sql` y validar su trigger con `scriptTestingTrigger.sql`. Luego ejecutar el complemento de progreso. No se han modificado aquellos scripts base.
2. Instalar y comprobar un controlador Microsoft JDBC para Java 8 y el SQL Server 2008 R2 concreto. Copiar el JAR validado como `lib/mssql-jdbc.jar` junto al JAR de esta entrega. No se incluye un controlador cuya conexion con ese servidor no se haya validado. No basta con que un controlador acepte Java 8: hay que verificar tambien la version de SQL y TLS.
3. Ajustar URL, puerto, TLS/certificado en la copia local de `config/asm.properties`; URL inicial localhost:1433 y base UserManagement. El controlador necesita un listener TCP accesible; la conectividad de SSMS por otro transporte no lo prueba. No se rebajan automaticamente los requisitos TLS.
4. Definir ASM_SQL_USER y ASM_SQL_PASSWORD solo en la sesion local. No se almacena la contraseña comunicada en el chat. Por ejemplo, en PowerShell:

```powershell
$env:ASM_SQL_USER = Read-Host 'Usuario SQL'
$clave = Read-Host 'Contraseña SQL' -AsSecureString
$env:ASM_SQL_PASSWORD = [System.Net.NetworkCredential]::new('', $clave).Password
```

5. Habilitar `sql.writeEnabled=true`. Ejecutar `ejecutar-sql.cmd` con los archivos JSON elegidos. Tras probar, retirar la variable de contraseña de la sesion y cerrar la ventana. El usuario SQL debe poder leer configuracion y esquema, modificar las tablas de alarmas/lectura y adquirir la reserva de aplicacion; no se conceden permisos automaticamente.

El programa no realiza cambios DDL ni instala tablas, no escribe en Clientes y no modifica perfiles/tolerancias. Cada documento es una transaccion: un error a mitad de lote puede dejar documentos anteriores confirmados; al repetir el lote se omiten mediante recibos. Errores SQL se devuelven con codigo y estado, sin imprimir la configuracion ni credenciales.

## Compilacion y pruebas

Se incluyen Gson 2.13.2, Jakarta Mail 2.0.1 y Jakarta Activation 2.0.1 (bytecode compatible con Java 8). JDBC usa la API java.sql y un driver externo; no se incorpora Hibernate en esta entrega para mantener explicitas las transacciones y el borrado que activa el trigger.

- `build.sh`: JDK 9+ mediante JAVA_HOME, compilacion `--release 8`, tests y empaquetado.
- `build.cmd`: reconstruccion en Windows con JDK 8 mediante JAVA_HOME, tests y empaquetado.
- `src/test/java/asm/OfflineTests.java`: pruebas de reglas, normalizacion, duplicados, reinicio y tardios. NotificationTests prueba HTTP/SMTP contra receptores efimeros exclusivamente en 127.0.0.1; OutboxTests usa dobles JDBC para validar perfiles y snapshots, no sustituye SQL Server. SQL requiere pruebas reales en el servidor; no se ha probado su conexion ni transaccionalidad con un motor SQL disponible en esta sesion.
- `src/test/java/asm/ClientIndexCatalogTests.java`: catalogo leido con dobles JDBC, varios clientes, rollover, asignaciones duplicadas/desconocidas, contradicciones en idCliente y reinicio de evidencia sin idCliente en _source.

Fuentes de dependencias/documentacion:
- https://github.com/google/gson (Gson, licencia Apache 2.0)
- https://learn.microsoft.com/en-us/sql/connect/jdbc/microsoft-jdbc-driver-for-sql-server-support-matrix
- https://learn.microsoft.com/en-us/sql/connect/jdbc/system-requirements-for-the-jdbc-driver
