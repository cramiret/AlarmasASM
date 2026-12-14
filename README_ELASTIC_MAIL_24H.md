# AlarmasASM v0.1 — Elastic MASM BETA de 1 a 100 horas y correo por DOWN

Esta prueba consulta **una vez** las últimas horas de `itnow-asm`, reconstruye incidencias y envía un correo histórico por cada incidencia que alcanzó DOWN. Al iniciar pregunta cuántas horas: **un entero entre 1 y 100**, por ejemplo 24, 36 o 48. No accede a SQL, no lee perfiles ni modifica datos de Elastic. No es el proceso periódico de dos horas.

## Ejecutar en el PC de desarrollo

Descomprimir todo el paquete en una carpeta con permiso de escritura. Mantener juntos el JAR, `config`, `certs` y `licenses`. Está compilado para Java 8 y también puede ejecutarse con el Java 23 de desarrollo ya probado. Los CMD usan JAVA_HOME si apunta a Java válido; de lo contrario, Java del PATH.

1. Revisar `config/elastic-mail.local.properties`: tres nodos HTTPS facilitados, CA Elastic incluida, SMTP `smtp.office365.com:587`, remitente `ismalarmas@nextret.net` y destinatario único **crt.extern@nextret.net**. El ZIP no incluye contraseñas.
2. Ejecutar **00_configurar-credenciales.cmd** una vez en cada equipo, con el usuario Windows que ejecutará la prueba. Introducir usuario y contraseña de Elastic y SMTP; las contraseñas se piden ocultas y se confirman. Se crea `config/credenciales.dpapi`, cifrado, y la configuración guarda su ruta. En producción introducir las credenciales correspondientes a ese entorno.
3. Ejecutar **01_consultar-horas-y-enviar.cmd** e introducir las horas, por ejemplo `48`. Si se completó 00, lee las credenciales guardadas y no vuelve a pedirlas. La consulta termina antes de enviar el lote. No conecta a SMTP si no hay DOWN pendientes. Se conserva el nombre antiguo del CMD como alias de compatibilidad, pero también pregunta las horas.
4. Abrir los HTML indicados en consola, revisar el JSON y contrastar los correos recibidos. Todos están marcados **PRUEBA** y conservan los instantes históricos.
5. Si hay un fallo de correo, usar **02_reanudar-envios-sin-consultar.cmd** para continuar el mismo reporte. No consulta Elastic ni SQL y no pregunta otra ventana: conserva exactamente las horas del reporte guardado. Omite los envíos ya aceptados.

Sin credenciales guardadas se conserva la opción anterior de variables de sesión `ASM_ELASTIC_USER`, `ASM_ELASTIC_PASSWORD`, `ASM_SMTP_USER`, `ASM_SMTP_PASSWORD`, o entrada por consola. Se conservan validación de certificado/nombre y TLS de cada servicio; SMTP y Elastic tienen configuraciones de confianza separadas.

## Credenciales en configuración local

El asistente utiliza **Windows DPAPI con alcance CurrentUser** mediante Windows PowerShell, sin guardar una clave de descifrado en el JAR. El archivo cifrado protege los dos pares usuario/contraseña y se lee en memoria cuando se necesita cada servicio. No se pasan secretos en los argumentos del proceso PowerShell ni se imprimen sus valores. El asistente no consulta Elastic/SMTP ni envía correos.

Ejecutar 00 por separado en desarrollo y producción, bajo el usuario Windows de ejecución. No asumir que basta con copiar el archivo cifrado a otro equipo o cuenta. Si se cambia de cuenta Windows, volver a configurar. Al repetir el asistente se conserva una copia previa también cifrada, `credenciales.dpapi.bak`. No se desactiva ninguna validación TLS al usar esta configuración.

La precedencia por servicio es: **par completo `auth.*` en properties → archivo DPAPI configurado → variables de entorno/consola**. Si se indica un archivo DPAPI que no existe o no puede descifrarse, se detiene con diagnóstico: no sustituye silenciosamente las credenciales de producción por otras variables de sesión. Tampoco mezcla un usuario parcial del archivo con una contraseña de otro origen.

Si se necesita explícitamente una configuración en claro, el archivo contiene las cuatro entradas comentadas que pueden completarse localmente:

```properties
auth.elastic.username=USUARIO_ELASTIC
auth.elastic.password=PASSWORD_ELASTIC
auth.smtp.username=USUARIO_SMTP
auth.smtp.password=PASSWORD_SMTP
```

Completar ambos campos de cada servicio; no compartir ese archivo ni publicarlo. Si después se ejecuta 00, el asistente elimina esas cuatro entradas del properties tras guardar las nuevas credenciales cifradas. Para mantener varios perfiles locales en una misma carpeta, asignar un `credentials.dpapiFile` distinto a cada archivo de configuración.

La protección DPAPI nativa **todavía debe verificarse en los Windows de destino**: en esta sesión macOS se probaron la resolución de configuración, el contenedor mediante un sustituto criptográfico, errores de descifrado y que los reportes no revelan valores. La llamada nativa se basa en [ProtectedData de Microsoft](https://learn.microsoft.com/en-us/dotnet/api/system.security.cryptography.protecteddata?view=netframework-4.8) y su alcance [CurrentUser](https://learn.microsoft.com/en-us/dotnet/api/system.security.cryptography.dataprotectionscope).

El acceso real al SMTP ya fue confirmado en desarrollo con el comprobador anterior. Esta integración completa se ha verificado con servicios locales simulados; falta ejecutarla contra la red real. El Windows Server se verifica por separado: los resultados recibidos hasta ahora corresponden a Windows 11 / Java 23.0.1.

## Consulta y motor

Los límites temporales se fijan una vez al comenzar la lectura, después de preparar credenciales/TLS: `[ahora - horas elegidas, ahora)`. Se conservan para todas las páginas. Utiliza PIT, `search_after`, orden ascendente por @timestamp y un desempate `_shard_doc`, valida todos los shards y libera el PIT.

La consola rechaza cero, negativos, decimales y valores superiores a 100. El límite también se aplica en el lector y en el plan de correos, y no se puede ampliar cambiando una propiedad. `report.hours=24` es solo el valor ofrecido al pulsar Enter, no elimina la pregunta. En una ejecución sin consola puede pasarse un tercer argumento: `java -jar alarmas-asm-elastic-mail.jar query-send config/elastic-mail.local.properties 48`. El valor sigue validándose antes de conectar a los servicios. El reporte incluye `horasConsultadas` y los límites UTC efectivos.

Filtros forzados para esta entrega:

- Tecnología exacta MASM y resultados de pasos `type=Result`.
- Tour contiene literalmente `BETA_` **o** robot contiene `Beta`, sin distinguir mayúsculas en el robot.
- Excluye agrupados y onDemand=true.
- Cliente local del índice: itnow-asm → idCliente=1, sin consultar dbo.Clientes.
- Todo idError entero distinto de cero es fallo; 0 es OK. Tolerancia error 2 / recuperación 1, sin configuración SQL.

Usa el mismo lector y motor de los reportes anteriores. Cuenta por cliente, tecnología, tour y paso; no infiere recuperación por cambio de paso/robot o por falta de resultados. Comienza sin estado anterior a la ventana. La primera caída observada puede haber empezado antes: el reporte no acredita inicio ni contadores previos al tramo consultado.

El HTML/JSON incluye WARNING, DOWN, recuperaciones, fallos repetidos y contadores, sin listar individualmente todos los resultados sanos. Los límites de documentos/incidencias/historial no truncan silenciosamente: si se exceden, la reconstrucción falla y no se envían correos. Una lectura incompleta, datos inválidos o resultados ambiguos/tardíos bloquean **todo el lote**; se conserva el diagnóstico para revisar la continuidad antes de avisar.

## Qué correos se envían

Un correo por cada incidencia que **alcanzó DOWN**, usando el resultado que produjo esa transición. No uno por cada fallo repetido. No se envían WARNING ni UP en esta prueba. Si el caso se recuperó después dentro del tramo, el mensaje muestra el estado final RECUPERADA y la fecha de recuperación posterior: es reproducción histórica, no aviso de una caída nueva vigente.

Con tolerancia 2, el contador al DOWN suele ser 2; el contador final del reporte puede ser otro. Se muestran por separado. El cuerpo contiene HTML y texto, sin renglón visible «Evento de prueba». Las fechas muestran UTC más la hora local del PC, con zona/offset. La identidad técnica queda en JSON/cabeceras para comparar reporte y correo.

Se utiliza el destinatario único validado con `mail.allowedRecipient`; no se leen CC/CCO ni listas heredadas. Hay una pausa mínima de 2,5 segundos entre intentos, además del tiempo de conexión/autenticación. Cada mensaje tiene un reporte de intento propio. Una aceptación SMTP no acredita llegada a bandeja: se contrasta con el destinatario.

## Reportes y reanudación sin SQL

Cada lectura crea `resultados-elastic-mail/incidencias_<fecha>_<id>/` con:

| Archivo/carpeta | Contenido |
| --- | --- |
| incidencias.html / incidencias.json | Ventana, resumen, incidencias y todo su historial |
| notificaciones-down.json | Un evento de correo por cada DOWN seleccionable |
| vistas-previas | HTML, EML y JSON de los correos, usando la zona local del PC |
| resumen-envios.html / resumen-envios.json | Aceptados en esta ejecución, omitidos, pendientes y resultados por incidencia |
| intentos-smtp | Diagnóstico de cada intento de correo |

`ultimo-reporte.json` apunta al último JSON consultado y registra su SHA-256 para detectar modificaciones antes de reanudar. Un reporte inválido no se convierte en un lote de cero incidencias. Si falló la lectura, corregir la causa y repetir 01; 02 no reconstruye páginas pendientes.

Los recibos durables están en **historial-envios-mail**. Identifican el evento DOWN por índice físico, documento y seguimiento, junto al remitente/destinatario. Una reserva de archivo impide dos lotes de envío simultáneos que compartan ese directorio. Un correo ya aceptado se omite incluso al reiniciar o al aparecer el mismo evento DOWN en otro reporte.

Antes de DATA se registra EN_CURSO. Si se corta el proceso y no se confirma la aceptación, el recibo queda pendiente de revisión y no se reenvía automáticamente. Verificar bandeja y reporte de intento antes de decidir cómo reconciliarlo. Un fallo previo al envío, como autenticación rechazada, permite reintentar con 02 tras corregirlo. El lote se detiene ante un nuevo error SMTP; los casos posteriores quedan pendientes.

**No borrar el historial para reintentar ni copiar solo el JAR si se desea conservar esa protección.** Los recibos son locales por carpeta/equipo. Ejecutar en otro PC con un historial vacío puede volver a enviar esos mensajes. La ventana móvil también puede cortar el inicio de una incidencia persistente y producir otro DOWN reconstruido con otro documento: esta deduplicación por evento no sustituye el estado de un servicio de alertas continuo. Para reanudar exactamente el mismo análisis, usar 02, no otra consulta 01.

No se garantiza entrega externa «exactamente una vez»: SMTP puede aceptar y perderse después su respuesta. La política conserva los indeterminados para revisión. Las referencias de prueba no son IDs de incidencias SQL.

## Código de salida y comprobaciones

Código 0: lote completado, incluidos casos sin DOWN o ya aceptados; 2: hay fallos/indeterminados que requieren revisión; 1: fallo de consulta, preparación o integridad del reporte. Los reportes no guardan contraseñas ni conversaciones SMTP.

`build-elastic-mail.sh` con JDK 9+ compila con destino Java 8; `build-elastic-mail.cmd` permite reconstruir con JDK 8 en Windows. Incluye pruebas de 1/24/36/48/100 horas, rechazo de valores fuera de rango, configuración de credenciales y recibos locales. El JAR final se prueba contra HTTPS Elastic y SMTP simulados en localhost: 48 horas, rechazo de 101 antes de conectar, credenciales desde properties, varias páginas, dos DOWN, un WARNING, recuperación posterior, reanudación sin servicios disponibles y bloqueo de lectura parcial. No se incluyen controladores JDBC ni se instala un servicio.

Los archivos de reportes, recibos y configuración local no deben publicarse sin revisar. El ZIP contiene la CA pública de Elastic, pero ninguna contraseña, archivo DPAPI ni clave privada. Si se actualiza una carpeta anterior, conservar la configuración local propia y el directorio de recibos; no reemplazarlos por las plantillas ni vaciar el historial para probar más horas.
