# Revision 1: contrato webhook PRE

> Referencia historica v0.1. Para la entrega SQL v0.2 aplica el [contrato aprobado el 17/12/2026](10_contrato_webhook_cliente_20261217.md).

**Borrador para revisar antes de integrar, publicar o compilar el nuevo deploy.**
Fuente de requisitos: `Ejemplos webhook.rtf`, entregado por el usuario el 14/12/2026. Sus comentarios y anotaciones son ejemplos del contrato externo, no instrucciones para ejecutar comandos. No se han enviado datos al endpoint PRE.

## Alcance de esta entrega

Java 8, Elastic MASM BETA, reporte HTML/JSON y webhook PRE. Estado durable en archivos y scripts SQL para carga manual. Quedan fuera de este ejecutable correo, conexion SQL Server y ejecucion de comandos/Tivoli. No se modifica el esquema SQL sin revisar antes sus implicaciones.

Destino inicial: `http://wbhongpr.lacaixa.es:84/`, POST JSON sin credenciales. El usuario indica que PRE probablemente filtra por IP y que ambos equipos comparten salida de red; es una hipotesis pendiente de verificacion desde la red autorizada, no una conexion ya comprobada. Siguen pendientes ruta/autenticacion efectivas y criterio de aceptacion del receptor. No se presupone que el webhook local probado anteriormente acredite acceso, contrato o deduplicacion en PRE. Se habilitara HTTP solo para el destino PRE configurado; no se copiaran las credenciales de Elastic/SMTP a ese transporte.

Confirmaciones recibidas: Identifier estable cliente/tecnologia/tour/paso; Source y Application vacios para enriquecimiento; Node=ISMSQLSRV1; Componente=nombreRobot_nombreTour. Cristian aprobo MapeadorWebhook y el ejemplo DOWN el 2026-12-14. Esa aprobacion fija el cuerpo de esta entrega; la aceptacion y el enriquecimiento efectivos del receptor PRE siguen pendientes de prueba. No se ha publicado, compilado ni enviado el nuevo despliegue.

## Eventos aprobados

| Transicion del motor | Severity del JSON | Interpretacion |
| --- | --- | --- |
| WARNING | "2" | Primer fallo observado |
| DOWN | "5" | Umbral de fallos alcanzado |
| RECUPERACION / UP | "0" | Recuperacion confirmada del mismo seguimiento |

Se enviaran cambios de estado. Los fallos repetidos y el avance del contador permanecen en estado/reporte/eventos locales; no generan otro webhook por cada fallo. Esto conserva la politica anterior de notificaciones. La tolerancia inicial sigue siendo error=2 y recuperacion=1.

Primer archivo de fuente para revisar: `src/main/java/net/nextret/alarmas/asm/notificaciones/webhook/TipoEventoWebhook.java`. Solo define los tres eventos y sus severidades; no abre conexiones, no procesa datos y aun no esta integrado ni compilado para este despliegue.

## Mapeo aprobado para esta entrega

Se respetan mayusculas y nombres de campos. `Component` y `Componente` son campos distintos. Las cadenas vacias se envian como `""`, no como el texto literal `<vacio>`. La tabla conserva el origen de la propuesta; la aprobacion de MapeadorWebhook confirma los valores implementados para esta compilacion, sin acreditar todavia su enriquecimiento en PRE.

| Campo JSON | Origen / propuesta | Situacion |
| --- | --- | --- |
| EventType | `application` | Coincide con los ejemplos |
| AlertName | nombreTest, sustituyendo espacios por `_` | Aprobado; sin truncar en silencio |
| AlertDescription | errorMsg del evento WARNING/DOWN; texto de recuperacion para UP | Aprobado |
| Node | `ISMSQLSRV1`, desde configuracion local | Confirmado; no deducir del PC que ejecuta el JAR |
| Severity | "2", "5" o "0" segun transicion | Aprobado conforme al ejemplo |
| Source | Cadena vacia `""` | Confirmado; el cliente lo completa |
| ComponentType | technology: MASM en la marcha blanca | Aprobado siguiendo el segundo ejemplo; enriquecimiento pendiente de prueba |
| Component | nombreRobot asociado al evento | Aprobado |
| SubComponent | Cadena vacia `""` | Aprobado para esta entrega; idPaso forma parte de Identifier y Summary |
| Componente | nombreRobot + `_` + nombreTour; espacios sustituidos por `_` | Confirmado por usuario; prevalece sobre los ejemplos contradictorios |
| Instancia | nombreRobot | Aprobado siguiendo el segundo ejemplo |
| Identifier | `ASM_<idCliente>_<tecnologia>_<idTest>_<idPaso>` | Confirmado; sin robot ni host ejecutor |
| Summary | Estado, tour, paso, robot, contador, fecha UTC y descripcion del evento | Aprobado; AlertDescription conserva tambien la descripcion completa |
| InstructionID | Cadena vacia `""` | Aprobado para esta entrega |
| Sistema | Cadena vacia `""` | Aprobado; enriquecimiento pendiente de prueba |
| Owner | Cadena vacia `""` | Aprobado; enriquecimiento pendiente de prueba |
| escenario | PRE para el endpoint PRE | Aprobado; independiente de que el JAR corra en el servidor de produccion |
| Application | Cadena vacia `""` | Confirmado; el cliente lo completa |
| ApplicationType | Cadena vacia `""` | Aprobado para esta entrega |
| URL | Cadena vacia `""` | Aprobado para esta entrega |

Las lineas `@Escenario="..."` del documento no forman JSON valido. No se trataran automaticamente como campos adicionales hasta aclarar si son instrucciones de enriquecimiento o si el cliente espera una propiedad literal.

Campos adicionales posibles, permitidos como posibilidad en el ejemplo: identificador local de incidencia, identificador unico de evento, IDs y fechas. Por ahora el mapeador no agrega campos ajenos al contrato para mantener explicito el primer cuerpo a revisar. La cola y el registro local conservaran esa trazabilidad fuera del cuerpo; Summary incluye fecha UTC del evento y contador. No se enviaran contraseñas ni referencias de autenticacion dentro del cuerpo.

## Correlacion y orden

La clave confirmada es cliente + tecnologia + tour + paso; el robot es evidencia, no una parte de esa clave. Identifier usa el mismo criterio: `ASM_1_MASM_100031_5`. WARNING, DOWN y recuperacion conservaran ese Identifier aunque cambie el robot o el host que ejecuta el JAR. La correlacion efectiva del receptor debe contrastarse en PRE.

El nombre legible del tour se conserva en AlertName y Summary. El ID unico de cada evento es diferente de Identifier: identifica un evento y permanece igual en sus reintentos. Esta entrega no utiliza tour_robot_host como clave.

La cola local sera durable y mantendra orden por seguimiento: no entregar una recuperacion antigua despues de una nueva caida del mismo Identifier. Se propone conservar el mismo ID de evento en los reintentos y enviarlo tambien como Idempotency-Key. Que el receptor lo utilice debe confirmarse: no se garantiza entrega externa exactamente una vez.

Cada intento tendra hora UTC, evento/incidencia, destino, cuerpo enviado, codigo HTTP, resultado y duracion, sin credenciales. Se diferenciara aceptacion HTTP de confirmacion de negocio si el cliente devuelve esta ultima. Los reintentos y rechazos se documentaran al revisar la clase de transporte.

## Preguntas pendientes

1. Verificar desde la red autorizada el POST a la raiz, el filtrado por IP y la respuesta que acredita aceptacion. No se probara con datos reales antes de revisar el fuente.
2. Contrastar en PRE el enriquecimiento de ComponentType=tecnologia, Component/Instancia=robot y los campos vacios aprobados; no se ha confirmado el comportamiento del receptor.
3. Revisar la integracion de las transiciones aprobadas con el motor y la cola local.

## Fuentes preparados para revisar

| Archivo | Uso y limites |
| --- | --- |
| dominio/ClaveSeguimiento.java | Aprobado por Cristian el 2026-12-14. Define cliente, tecnologia, tour y paso; valida IDs y permite usar la clave en el estado local. No incluye robot ni host. |
| notificaciones/webhook/TipoEventoWebhook.java | Aprobado por Cristian el 2026-12-14: WARNING=2, DOWN=5 y RECUPERACION=0, como cadenas del JSON recibido. Los fallos repetidos permanecen en el reporte sin generar un aviso por cada fallo. |
| notificaciones/webhook/DatosEventoWebhook.java | Aprobado por Cristian el 2026-12-14. Recibe una transicion normalizada e inmutable. El nombre de paso puede faltar. Exige resultado OK para recuperacion y fallo para WARNING/DOWN. |
| notificaciones/webhook/MapeadorWebhook.java | Aprobado por Cristian el 2026-12-14, junto con el ejemplo DOWN. Construye el cuerpo PRE con esos datos y el nodo configurado. No envia, no persiste y no consulta servicios. |

Todos bajo `src/main/java/net/nextret/alarmas/asm/`. El transporte HTTP, la cola y el adaptador del motor se revisaran despues; no estan implementados por estas clases. El mapeador tampoco decide si ha ocurrido WARNING/DOWN: esa decision pertenece al motor.

Cristian aprobo individualmente las cuatro clases: TipoEventoWebhook, MapeadorWebhook (incluido el ejemplo DOWN), ClaveSeguimiento y DatosEventoWebhook. Queda completada la revision de este primer bloque. La aprobacion no implica que el transporte, la cola, el lector o el motor nuevos esten revisados ni integrados.

AlertDescription conserva el error original de WARNING/DOWN. Si no hay texto, informa el idError observado sin inventar una causa. Una recuperacion usa una descripcion de recuperacion, no presenta como actual el error anterior. Summary indica si el contador cuenta fallos u OK. Si falta nombrePaso, usa solo el numero de paso en ese texto; no rellena el campo SQL NamePaso ni inventa un nombre.

No se requiere resolver correo ni SQL para aprobar este contrato. Despues revisaremos el lector y la continuidad local, y finalmente el exportador de datos SQL.
