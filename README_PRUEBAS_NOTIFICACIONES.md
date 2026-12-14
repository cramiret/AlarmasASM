# AlarmasASM v0.1 — comprobador de correo y webhook

JAR independiente para Java 8 o posterior. Usa las cuatro muestras DOWN del reporte MASM BETA de 24 horas. No contiene adaptadores SQL, lector Elastic, perfiles de base ni programador periódico. No consulta servicios al abrir una vista previa y no ejecuta envíos por lotes.

## Pasos en PC de desarrollo y luego Windows Server

Descomprimir **todo** el paquete en una carpeta con permiso de escritura. Usar una copia separada en cada equipo para distinguir los resultados. Los CMD utilizan JAVA_HOME si apunta a un Java válido; en otro caso, Java del PATH. No se necesita JDK para ejecutar.

| Archivo | Qué hace |
| --- | --- |
| 00_ver-correos-prueba.cmd | Regenera las cuatro vistas previas HTML/EML con la zona local de ese PC; no abre conexiones |
| 01_comprobar-smtp.cmd | Negocia TLS, valida certificado y comprueba usuario/contraseña; no envía correo ni transmite DATA |
| 02_enviar-un-correo.cmd | Repite la comprobación y envía **un solo DOWN**, el primero de las muestras, al destinatario de pruebas |
| 03_receptor-webhook-local.cmd | Mantiene un capturador en 127.0.0.1:8787 hasta Ctrl+C; no envía correos |
| 04_probar-webhook-local.cmd | Con el receptor abierto, envía dos veces ese mismo primer DOWN para validar la deduplicación |

Primero ejecutar 00 y 01. Se espera `SMTP_CORRECTO_SIN_ENVIO`. Después ejecutar 02 **una vez** y verificar la llegada a `crt.extern@nextret.net`, incluyendo no deseados si corresponde. Ejecutar 03 y, en otra ventana, 04 para revisar el webhook. Repetir el procedimiento en el otro equipo.

**Cada doble clic en 02 inicia un nuevo intento real de envío.** No hay reintentos automáticos. Si se pierde la conexión después de DATA, el mensaje puede haberse aceptado aunque el cliente no lo confirme: revisar bandeja antes de repetir. SMTP no garantiza entrega única por Message-ID. Que el primer equipo envíe correctamente no verifica la red ni la autenticación del segundo.

## Identidad, fechas y contenido

La copia local del paquete está configurada para `ismalarmas@nextret.net` → **únicamente** `crt.extern@nextret.net`, sin CC/CCO ni destinatarios heredados. `mail.allowedRecipient` debe coincidir con `mail.to`; se rechaza una discrepancia. No se deducen destinatarios del JSON de incidencias.

El correo contiene texto y HTML alternativos. Se eliminó el renglón visible «Evento de prueba». La identidad técnica permanece en JSON y cabeceras para correlacionar pruebas, sin incorporarla al contenido visible.

`mail.timeZone=SYSTEM` usa la zona horaria de Windows/Java **al arrancar**. Ejemplo si el PC está en Europe/Madrid: `2026-12-09T06:13:18Z (2026-12-09 07:13:18 Local Time; Europe/Madrid +01:00)`. En otro PC se verá su hora local correspondiente. Incluye zona y offset para distinguir cambios de horario de verano y se preserva siempre el UTC original. Puede fijarse una zona IANA si más adelante se acuerda; no se aplica un UTC+1 fijo.

Son reproducciones históricas, marcadas PRUEBA; no representan incidencias nuevas ni IDs SQL. Al alcanzar DOWN los cuatro casos tenían contador 2. Los contadores finales del reporte son 20, 270, 270 y 20 y se muestran por separado. Cuando falta nombre de paso se indica sin inventarlo. No se genera UP porque esas cuatro incidencias no se recuperaron en el tramo observado.

## SMTP y credenciales

Revisar `config/notificaciones.local.properties`. Se usa STARTTLS obligatorio, TLS 1.2 y validación de certificado y nombre del servidor. No se carga un java.security alternativo ni se habilita TLS 1.0 para este comprobador.

Como se eligió **autenticación con usuario/contraseña**, la configuración inicial del paquete usa `smtp.office365.com:587`, el endpoint que Microsoft documenta para envío autenticado de cliente. El antiguo `nextret-net.mail.protection.outlook.com:25` es un endpoint MX: su existencia no demuestra que admita AUTH. Se incluye una copia `notificaciones-legado.local.properties` y un CMD de comprobación del host antiguo, sin cambio automático de destino ni reintentos entre servidores.

La comprobación primero conecta con TLS **sin credenciales**, revisa los métodos AUTH anunciados y cierra esa conexión. Solo si anuncia LOGIN o PLAIN solicita las credenciales y abre una segunda conexión para autenticarse. La comprobación no inicia una transacción de correo.

El programa pide usuario SMTP —por defecto ofrece el remitente— y contraseña oculta en la consola. También admite `ASM_SMTP_USER` y `ASM_SMTP_PASSWORD` en la sesión local. No guarda ni imprime sus valores. No introducir contraseñas en properties, CMD, muestras ni archivos que se compartan. La contraseña antigua del archivo decompilado no se copia al paquete.

La cuenta/organización debe permitir SMTP AUTH y ese método de autenticación. Si solo admite OAuth o rechaza la autenticación básica, este JAR lo informa; no obtiene tokens ni evita las políticas de la cuenta. El administrador deberá confirmar la vía de envío o habrá que incorporar OAuth en una revisión posterior. Iniciar sesión en Outlook con esa contraseña no acredita permiso SMTP AUTH.

Si la red presenta un certificado SMTP corporativo, puede indicarse una CA PEM/DER en `smtp.caCertificatePath`. Ese archivo se usa para este transporte SMTP y se mantiene la validación del nombre. Vacío usa la confianza predeterminada de Java. No se utiliza automáticamente la CA de Elastic ni la configuración SQL. No se desactiva la comprobación del certificado.

Referencias oficiales: [configurar envío desde aplicaciones en Microsoft 365](https://learn.microsoft.com/en-us/Exchange/mail-flow-best-practices/how-to-set-up-a-multifunction-device-or-application-to-send-email-using-microsoft-365-or-office-365), [habilitar SMTP AUTH](https://learn.microsoft.com/en-us/Exchange/clients-and-mobile-in-exchange-online/authenticated-client-smtp-submission).

## Reportes

Cada operación crea una carpeta en `resultados-notificaciones` con `resumen-notificaciones.html`, `resumen-notificaciones.json` y las cuatro vistas previas `.html`, `.eml` y `.json`. La consola muestra la ruta exacta. El envío real se limita a **la primera muestra**, aunque se generen cuatro vistas previas.

El reporte incluye equipo/Java, zona local, host/puerto/TLS, etapa alcanzada, métodos AUTH conocidos, resultado y errores saneados. `ACEPTADO_SMTP` confirma aceptación técnica, **no la llegada a la bandeja**. Un error previo al envío queda `FALLIDA_SIN_ENVIO`; un fallo iniciado el envío se marca conservadoramente `ENVIO_NO_CONFIRMADO_REVISAR_BANDEJA_ANTES_DE_REPETIR`. No se registran conversaciones SMTP ni respuestas completas que puedan revelar datos de autenticación.

Compartir el resumen JSON del comando 01 y, si funciona, el de 02. Los reportes y mensajes contienen datos operativos; no publicarlos junto al código sin revisar.

## Webhook local

El receptor escucha exclusivamente `http://127.0.0.1:8787/alertas`. Es HTTP limitado al mismo equipo; no escucha en las interfaces de red y no reenvía los datos. Cada máquina prueba contra su propio receptor. Un puerto ocupado produce error; puede cambiarse `webhook.port` para ambos comandos.

Acepta POST application/json de un evento con `modo=PRUEBA_REPRODUCCION` y UUID eventoId; máximo 64 KiB. `GET /salud` informa si está activo. El primer evento se guarda en `resultados-webhook/eventos/<eventoId>.json`. Repetir el mismo contenido devuelve HTTP 200 con `duplicado=true`, sin otro evento. El mismo ID con contenido distinto se rechaza con 409. Los archivos existentes permiten deduplicar también después de reiniciar el receptor.

Cada recepción confirmada se anota en `recepciones.jsonl`. `resumen-webhook.html/json` muestran los contadores y recepciones de la sesión actual. No borrar archivos de capturas mientras el receptor esté activo. Ctrl+C termina el capturador; no hay servicio ni tarea programada instalados.

## Compilación y verificación

`build-notifications-test.sh` con JDK 9+ compila con destino Java 8; `build-notifications-test.cmd` permite reconstruir con JDK 8 en Windows. Ambos ejecutan pruebas SMTP con STARTTLS y certificado local, autenticación, ausencia de DATA en diagnóstico, rechazo de credenciales/destinatario, envío único, MIME Unicode, zonas horarias y deduplicación/captura HTTP local. El resultado es `target/alarmas-asm-notificaciones.jar`, con Gson, Jakarta Mail y Jakarta Activation integrados y sus licencias.

Las pruebas realizadas usan receptores simulados locales. No se ha contactado al SMTP real ni verificado su contraseña, políticas, entrega o el Windows Server desde esta sesión. El paquete no incluye certificados privados ni controladores JDBC. Las muestras reales y la configuración local permanecen fuera de los archivos destinados al repositorio público.

La siguiente prueba con Elastic MASM BETA «Last 24h», sin SQL, queda para después de validar estos transportes. Este JAR no realiza esa consulta.
