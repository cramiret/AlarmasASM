# Revision: ExportadorScriptsSql

Preparado el 2026-12-14 tras aprobar LiteralesSql. Cristian aprobo ExportadorScriptsSql, GuionCargaSql y EsquemaCargaSql el 2026-12-14; queda revisado este bloque. No se ha ejecutado SQL, no esta integrado en 00/01 y no se ha publicado ni generado el JAR del nuevo despliegue.

## Clases y entrada

| Clase | Responsabilidad |
| --- | --- |
| ExportadorScriptsSql | Aprobado por Cristian el 2026-12-14. Captura un corte estable del almacen, genera SQL/reporte, publica archivos verificados y registra el manifiesto local |
| GuionCargaSql | Aprobado por Cristian el 2026-12-14. Emite el lote que aplica recibos, resuelve IDs, actualiza incidencias, ejecuta cierres y conserva progreso/fechas de envio |
| EsquemaCargaSql | Aprobado por Cristian el 2026-12-14. Emite las comprobaciones de columnas, claves, identidades, catalogo y trigger mediante metadatos; no modifica el esquema |

Se reutilizan MapeadorIncidenciaSql y LiteralesSql, ya aprobados. Al almacen se agrega unicamente identidad(), consulta que devuelve una copia de la identidad funcional sin credenciales; no modifica contadores ni progreso.

exportar(almacen, carpeta) mantiene el almacen estable durante el recorrido y reserva la carpeta de salida. El servicio debe generar los archivos al terminar sus ciclos secuenciales; mientras genera un archivo, otros escritores del mismo almacen esperan. Los valores iniciales de Opciones son UserManagement, APLICAR y limite de 64 MiB por archivo SQL codificado.

PRUEBA_ROLLBACK genera el mismo flujo de carga con @ConfirmarCarga=0. APLICAR deja @ConfirmarCarga=1. Java no ejecuta ninguno: el operador abre y ejecuta el archivo completo en SSMS. No debe existir otra transaccion abierta. Tras USE, el archivo comprueba la base actual antes de iniciar la transaccion; no continua en otra base si falla la seleccion del destino.

## Archivos y confirmacion local

La identidad es sql1 + UUID del estado + ultima secuencia funcional + modo + base. Las transacciones EXPORTACION no cambian ese corte: exportar otra vez sin datos nuevos devuelve el mismo archivo y no agrega manifiestos indefinidamente.

El SQL se escribe en UTF-16LE con BOM, con saltos CRLF, y el reporte en UTF-8. El reporte incluye hash SHA-256 del SQL, bytes, corte, modo, resultados/cierres incluidos y observaciones del marcador Undefined. Conserva las primeras cien observaciones y el total, indicando si la lista esta limitada.

Se fuerzan los archivos temporales y se publican mediante movimiento atomico. Un archivo existente solo se reutiliza si su hash coincide; nunca se sobrescribe otro contenido bajo la misma identidad. Si la generacion falla o supera el limite, no se publica un SQL parcial. Si se interrumpe entre publicar y registrar el manifiesto, la siguiente generacion puede verificar el archivo ya completo y terminar el registro.

registrarExportacion confirma generacion, no aplicacion en la BDD. La validacion del nombre de la base y del UUID evita utilizarlos como rutas o instrucciones arbitrarias. El contenido es reproducible: no introduce una fecha de generacion cambiante en el SQL. Los cambios de formato deben versionar el identificador sql1.

## Aplicacion repetida de los datos

Cada carga completa utiliza una transaccion y una reserva sp_getapplock por origen. Por documento:

1. Validar la huella SHA-256 calculada en Java para origen + indice fisico + _id. SQL Server 2008 no necesita calcular SHA2_256.
2. Buscar DocumentoHash y comparar tambien origen, indice, documento, cliente, entorno, tour, paso, fecha y clasificacion. Si coincide, omitir sus cambios y contar un duplicado. Una coincidencia incompatible produce error.
3. Para un documento nuevo aplicado, comprobar el orden respecto de los recibos aceptados y el estado anterior esperado. Un documento tardio o ambiguo conserva su clasificacion sin modificar alarmas.
4. Escribir el estado/evento y su recibo dentro de la misma transaccion. Un OK sin incidencia solo agrega recibo. Las fechas de proceso corresponden a la escritura SQL.

Los recibos sobreviven al cierre. Repetir una carga no debe reabrir incidencias, incrementar contadores, duplicar eventos ni cambiar fechas de modificacion. Un archivo antiguo conserva los limites completos y maximos observados mas recientes que ya existan en SQL.

Esta es la conducta implementada en las instrucciones emitidas; falta acreditar su ejecucion con la prueba nativa en el servidor.

## IDs y cierre mediante el trigger

La incidencia se localiza por cliente + entorno + tour + paso + fecha de inicio. Una variable de tabla temporal al lote relaciona ID local con ID SQL; no se crea una tabla permanente de equivalencias. Los IDENTITY existentes se conservan y SCOPE_IDENTITY obtiene cada alta real. El evento usa tambien su IDENTITY SQL, y su JSON conserva el ID local para trazabilidad.

El lote rechaza varias coincidencias para la misma clave/inicio, activas ajenas, IDs reutilizados entre activas y cerradas, recibos sin su incidencia o estados anteriores incompatibles. No cambia semillas ni adopta silenciosamente estado previo sin recibos.

Para recuperar: actualizar la activa con TipoCierre, MotivoCierre, FechaFinIncidenciaUtc y FechaUpUtc; eliminar sus hijos y borrar la activa dentro de la misma transaccion. La limpieza previa permite tambien FK NO ACTION de hijos a activas. El AFTER DELETE existente copia el resumen a AlarmasCerradasASM con el mismo ID; el generador no inserta una segunda cerrada. Se comprueba que ya no exista la activa y que aparezca la cerrada esperada.

Las fechas de envio de DOWN/UP solo se incorporan desde intentos aceptados. Se utiliza la fecha registrada de inicio de ese intento, conservando el valor mas reciente que ya exista. Se actualiza la activa o la cerrada mediante el ID y la clave/inicio completos. Cuando cambia una fecha de envio se actualiza tambien FechaLastUpdateUtc; repetir una fecha ya cargada no modifica la fila. Un intento fallido no marca envio; WARNING no tiene una columna de envio especifica en el esquema actual.

## Compatibilidad y errores

El encabezado valida metadatos de las seis tablas, dbo.Clientes y el trigger AFTER DELETE. Comprueba tipos, capacidades, escala datetime2(3), claves e identidades. La carga comprueba ademas la asociacion literal cliente/indice. No escribe perfiles, tolerancias ni Clientes; tampoco crea/renombra tablas, deshabilita triggers o utiliza IDENTITY_INSERT. Un trigger adicional habilitado en esas tablas o referencias adicionales a activas requieren revisar el flujo antes de cargar.

El cuerpo se compila con sp_executesql dentro de un TRY/CATCH exterior. Esa separacion permite capturar errores de compilacion/resolucion del lote anidado que un CATCH al mismo nivel no interceptaria, y revertir la transaccion propia. [Referencia de Microsoft sobre TRY/CATCH](https://learn.microsoft.com/en-us/sql/t-sql/language-elements/try-catch-transact-sql).

ROLLBACK elimina las filas de prueba, pero no revierte los valores consumidos de IDENTITY; puede dejar huecos en la numeracion. No se corrigen esos huecos con DBCC ni cambios automaticos. [Referencia de Microsoft sobre IDENTITY](https://learn.microsoft.com/en-us/sql/t-sql/functions/identity-transact-sql).

## Pruebas preparadas

verificar-exportacion.sh / verificar-exportacion.cmd compilan con compatibilidad Java 8 y ejecutan:

- MapeadorIncidenciaSqlTests: 121 comprobaciones de campos/literales.
- ExportadorScriptsSqlTests: 309 comprobaciones de archivos reales, hashes, repeticion, reinicio, archivos alterados, temporales, limite de bytes, campos ausentes, recibos sanos/ignorados y columnas INSERT contrastadas con el DDL. Incluye reconstruccion del lote anidado y comprobacion de las tablas que puede escribir. Se verifica que la prueba nativa contenga exactamente A+A+B+B+A, sin COMMIT y sin perder contenido al anidarla, y que los archivos rechacen una base de destino incorrecta antes de abrir su transaccion.

No se interpreta ni ejecuta TSQL en esas pruebas Java. La idempotencia en SQL, los bloqueos y el trigger requieren una ejecucion nativa; no se presenta el total anterior como prueba de ejecucion SQL.

Los ejemplos se generan en target/revision-exportacion/ejemplos:

- 01-carga-inicial-prueba.sql: WARNING/DOWN y aceptaciones de webhook simuladas. Lleva @ConfirmarCarga=0.
- 02-carga-continuacion-prueba.sql: incluye el prefijo anterior, su recuperacion, otra incidencia abierta y recibos SIN_INCIDENCIA/TARDIO/AMBIGUO. Lleva @ConfirmarCarga=0.
- scriptTestingExportador.sql: aplica inicial, inicial repetida, continuacion, continuacion repetida y archivo antiguo. Comprueba recibos, contadores, eventos, IDs, fechas y progreso antes de revertir todo. Devuelve cinco pruebas OK, un resumen previo de 7 recibos / 1 activa / 1 cerrada, REVERTIDA y TransaccionesAbiertasEsperado0=0. Los errores incluyen la fase cuando esta disponible. El programa se ejecuta a un nivel inferior de TRY/CATCH para cubrir tambien errores de compilacion y la comprobacion posterior incluye las seis tablas.

La prueba nativa necesita las tablas y el cliente 1 asociado a itnow-asm. Reserva la fuente asm-validacion-exportador-v1 y tours sinteticos 2000000101/102/103; se detiene si ya hay datos para ellos. Debe mostrar OK y REVERTIDA. No envia notificaciones reales ni usa credenciales de conexion. Aun no se ha ejecutado en SQL Server. El 2026-12-14 se preparo una copia autocontenida, instrucciones y SHA256SUMS en la carpeta de entrega pruebas-exportador-sql, junto al proyecto, comprimidos en AlarmasASM_PruebaExportadorSql_v0.1.zip.

## Limites para la siguiente integracion

El archivo es acumulativo y el lote SQL se construye como nvarchar(max) en el servidor antes de ejecutarlo. Su tamaño, tiempo de preparacion, consumo en SSMS/SQL Server y bloqueos deben medirse con datos representativos. Alcanzar 64 MiB da error y conserva el estado; no omite documentos para reducir el archivo. Retencion de exportaciones y modalidad incremental se revisaran antes de un servicio prolongado.

Generar un archivo no obliga a ejecutarlo y no acredita que el equipo cliente lo haya aplicado. Aun falta integrar las decisiones S/N de 00, la exportacion obligatoria de 01 y sus reportes generales. Las incidencias de este motor se cierran por recuperacion; no se agrega un cierre administrativo local en esta clase.
