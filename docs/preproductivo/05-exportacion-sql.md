# Revision: exportacion SQL para carga manual

Se inicia este bloque tras aprobar CodecEstadoLocal el 2026-12-14. Package: `net.nextret.alarmas.asm.exportacion.sql`. El formato de referencia sigue siendo sql/scriptAlarmasASM.sql y su complemento sql/01_progreso_y_deduplicacion.sql, compatibles con SQL Server 2008 R2.

Cristian aprobo MapeadorIncidenciaSql, LiteralesSql, ExportadorScriptsSql, GuionCargaSql y EsquemaCargaSql el 2026-12-14. Queda revisado el bloque y se prepara scriptTestingExportador.sql con ROLLBACK para validarlo en SQL Server. La generacion todavia no esta conectada a los comandos 00/01. No se ha ejecutado SQL ni modificado el esquema. No se ha generado el JAR de despliegue ni publicado en GitHub.

## Primera clase: MapeadorIncidenciaSql

Aprobada por Cristian el 2026-12-14.

Recibe una transaccion RESULTADO/APLICADO confirmada por AlmacenEstadoLocal y devuelve filas inmutables para resumen, detalle y evento, ademas de observaciones. Los recibos SIN_INCIDENCIA, TARDIO y AMBIGUO se trataran en la generacion del script; no son incidencias y no deben convertirse en filas de alarmas.

| Destino | Regla implementada |
| --- | --- |
| IDs funcionales y grupo | Valores normalizados reales; idGrupTest es obligatorio en SQL y no se inventa si falta |
| NameTest / NameRobot / NamePaso | Evidencia del ultimo fallo; si falta NamePaso: `Paso <idPaso> - Undefined`, autorizado por Cristian y declarado en observaciones |
| NameIdentificador del resumen | id del resultado actual, incluido el OK de recuperacion |
| idError / TipoError / ClaseErrorIa / DescErrorIa | Ultimo fallo, incluso al recuperar; cualquier entero no cero es fallo |
| FechaInicioIncidenciaUtc | Primer fallo que abre la incidencia |
| FechaLastUpdateUtc | SYSUTCDATETIME() al escribir realmente la fila en SQL, no una fecha de modificacion historica inventada |
| FechaDownUtc | Resultado que alcanza DOWN |
| FechaUpUtc / FechaFinIncidenciaUtc | OK que confirma la recuperacion; NULL mientras sigue abierta |
| Estado / EjecucionesConsecutivas / EnRecuperacion | Valores del motor aprobado; la cerrada conserva la ultima severidad y el contador de recuperacion |
| TipoCierre / MotivoCierre | Datos de recuperacion confirmados en el diario |
| FechaResultadoUtc del detalle | Fecha del ultimo fallo; un OK no sustituye el detalle |
| PathReport / PathLog | source.pathReport / source.pathLog para MASM; NULL si faltan |
| PathCaptura / PathVideo / PathHar | source.pathError / source.pathVideo / source.harFile |
| Movil | Regla ya usada: iPhone/Pixel reconocible en el nombre; NULL si no se reconoce o hay ambas familias |
| Browser / UrlFailed | Solo para SELENIUM; NULL para MASM, aunque llegue un urlFailed terminado en ZIP |
| Evento | Fecha, accion y JSON de la evidencia/contadores con IDs locales para trazabilidad |

No se emite IncidenciaId ni EventoId como valor de columna SQL desde este mapeador. Los IDs locales son metadatos del resultado Filas; la generacion de instrucciones debera resolverlos a IDs SQL. No se utilizaran directamente como IDENTITY del servidor.

Los campos de envio se omiten de estas filas: asi una actualizacion del resultado no borra fechas ya cargadas. El generador debera aplicar las fechas de avisos DOWN/UP desde intentos aceptados del diario, sin tratar un intento fallido como envio correcto. La fecha registrada de inicio del intento es evidencia conocida; no se inventa una fecha de aceptacion remota.

Importante: el esquema actual no tiene una columna llamada FechaCierraIncidenciaUtc. El almacen utiliza ese nombre local; el destino existente es FechaFinIncidenciaUtc. Esta revision no agrega ni renombra columnas.

Los limites se validan por unidades UTF-16 como nvarchar: nombres y ClaseErrorIa hasta 512, NameIdentificador hasta 256, Entorno/Browser/Movil hasta 50. Error y razon IA permanecen completos. Las fechas deben caber en datetime2(3), sin redondeo silencioso. Un error de datos impide preparar esa fila, no produce valores truncados.

## Segunda clase: LiteralesSql

Aprobada por Cristian el 2026-12-14.

Convierte valores tipados a expresiones para SQL Server 2008 R2. Escapa apostrofos, conserva Unicode y usa nvarchar(max) desde el inicio de las concatenaciones largas para evitar truncamiento intermedio. Los controles y saltos de linea se expresan mediante NCHAR: un texto con una linea GO sigue siendo un valor y no un separador de lotes.

Fechas UTC mediante CONVERT(datetime2(3),...,126), booleanos como 0/1, ausentes como NULL y SHA-256 como binario hexadecimal. La unica expresion no literal admitida es el enum AHORA_UTC. Los objetos arbitrarios no se convierten a instrucciones SQL.

## Clase generadora preparada para revisar

ExportadorScriptsSql genera un archivo acumulativo hasta una secuencia confirmada del diario, para que el ultimo fichero incluya los datos de ficheros anteriores. Se debe comparar el crecimiento y tiempo de generacion antes de adoptar la modalidad continua. La [revision de la clase y sus colaboradores](06-generador-scripts-sql.md) detalla la implementacion y la validacion pendiente en SQL Server.

- Conservar los IDENTITY de SQL Server. Localizar incidencias por cliente + entorno + tour + paso + fecha de inicio. Resolver sus hijos mediante el ID SQL resultante, manteniendo los IDs locales como trazabilidad.
- Detectar coincidencias ambiguas, estado previo incompatible o activas ajenas. Rechazar la carga en esos casos en lugar de sobrescribir o duplicar incidencias. No crear una tabla permanente de equivalencias sin revisar el esquema.
- Aplicar los recibos y cambios de incidencia en una transaccion. Consultar DocumentoHash y verificar origen/indice/_id antes de omitir un documento ya cargado. Las repeticiones no deben incrementar contadores, duplicar eventos ni actualizar fechas de modificacion.
- Para recuperar, actualizar la activa con datos de cierre y eliminar ese registro dentro de la misma transaccion. El AFTER DELETE existente archiva el mismo ID en AlarmasCerradasASM y elimina sus hijos; no insertar otra cerrada en paralelo.
- Mantener los limites completos y maximos observados en AlarmasLecturaProgreso sin retrocederlos al cargar un archivo antiguo. Incluir tambien los recibos sanos/ignorados, que no generan incidencia pero evitan reprocesarlos despues.
- Comprobar la existencia y compatibilidad de las seis tablas, dbo.Clientes y el trigger. No crear/alterar tablas, deshabilitar triggers, usar IDENTITY_INSERT, vaciar datos ni modificar perfiles o tolerancias.
- Publicar el archivo y su hash solo al completar la validacion/generacion. RegistrarExportacion conserva un manifiesto de generacion, no una confirmacion de carga en SQL Server.

Estas reglas estan representadas en el generador y su cuerpo SQL, preparados para revision; las pruebas locales verifican generacion y correspondencia con el esquema. La idempotencia de la carga y la interaccion real con el trigger deben comprobarse aun en SQL Server mediante scriptTestingExportador.sql, que termina con ROLLBACK.

## Validacion realizada

121 comprobaciones locales con javac --release 8, sin ejecutar SQL Server: transacciones reales del almacen para WARNING, DOWN, repeticion y recuperacion, recuperacion parcial, grupos obligatorios, marcador Undefined, campos de tecnologia, longitudes, fechas, comillas, Unicode, textos largos, controles y representacion tipada.

La prueba reconstruye los textos de las expresiones generadas para comprobar que se conservaron completos; no sustituye una ejecucion del script en SQL Server. La suite adicional del generador supera 309 comprobaciones de publicacion, repeticion, reinicio, datos invalidos, columnas contrastadas con el DDL y construccion del programa de prueba nativa. Los scripts de verificacion ejecutan ambas suites y generan ejemplos sinteticos para la prueba nativa; no crean un JAR.
