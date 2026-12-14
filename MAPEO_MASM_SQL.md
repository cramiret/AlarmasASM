# Correspondencias MASM → SQL del ensayo v0.1

Las tablas activas y cerradas comparten el resumen. Detalle y eventos existen únicamente mientras la incidencia está activa. No se cambian las tablas mediante este ejecutable.

| Destino SQL | Origen o regla |
| --- | --- |
| IncidenciaId | IDENTITY de activas; el mismo ID se archiva en cerradas, sin nuevo IDENTITY |
| idCliente | dbo.Clientes.IndexElasticCliente; itnow-asm → 1; se valida también el índice físico de cada hit |
| Entorno | technology = MASM |
| idTest / idPaso / idRobot / idGrupTest | idTest / idPaso / idRobot / idGrupTest |
| NameTest / NamePaso / NameRobot | nombreTest / nombrePaso / nombreRobot |
| NameIdentificador | id del resultado más reciente que actualizó la incidencia, incluido el OK de cierre |
| idError / TipoError | idError / errorMsg del último fallo |
| ClaseErrorIa / DescErrorIa | aiErrorClass / aiErrorReason del último fallo |
| FechaInicioIncidenciaUtc | @timestamp del primer fallo que abre la incidencia |
| FechaLastUpdateUtc | Momento UTC de escritura de la actualización |
| FechaDownUtc | @timestamp del resultado que alcanza DOWN |
| FechaUpUtc / FechaFinIncidenciaUtc | @timestamp del OK que alcanza la tolerancia de recuperación; NULL mientras no cierre |
| Estado | WARNING o DOWN; al archivar conserva la última severidad, conforme al esquema actual |
| EjecucionesConsecutivas | Fallos consecutivos; durante recuperación, OK consecutivos |
| EnRecuperacion | Distingue qué está contando EjecucionesConsecutivas |
| TipoCierre / MotivoCierre | RECUPERACION y motivo del umbral de OK al cerrar mediante el motor |
| FechaEnvioDownUtc / FechaEnvioUpUtc | No se rellenan en este ensayo sin envíos |
| Detalle.FechaResultadoUtc | @timestamp del último fallo que actualizó el detalle |
| Detalle.PathCaptura / PathVideo / PathHar | pathError / pathVideo / harFile, literales o NULL |
| Detalle.PathReport / PathLog | pathReport / pathLog, exactamente esos nombres; NULL si faltan |
| Detalle.Movil | Modelo reconocible en nombreTest: iPhone17, Iphone_14 → iPhone14, Pixel9, variantes Pro/Max/XL; NULL si no se reconoce o aparecen ambas familias |
| Detalle.Browser / UrlFailed | NULL para MASM; son campos de SELENIUM |
| Eventos.EventoId | IDENTITY independiente; evita colisiones por timestamp |
| Eventos.FechaEventoUtc / NameEvento | @timestamp y decisión del motor: WARNING, DOWN, FALLO_REPETIDO, RECUPERACION o RECUPERACION_PARCIAL |
| Eventos.DescEvento | JSON con resultado, documento, estados, contadores y fase de recuperación anterior/posterior |

No se deducen rutas de informes/logs a partir del nombre del tour. `urlFailed` no se utiliza para poblar rutas MASM aunque venga con un nombre ZIP. Las rutas permanecen como texto: no se descargan ni se abren.

Los nombres, grupo y límites de texto requeridos se validan; no se truncan ni se inventan valores para completar NOT NULL. El detalle se sustituye por la evidencia del último fallo. Un OK de recuperación no reemplaza los nombres/errores del último fallo en el resumen; las fechas y NameIdentificador sí reflejan el resultado que produjo el cierre.

Para ordenar y procesar se usa @timestamp en UTC; no se sustituye por `fecha` o `fechaProcesado`. Un recibo identifica el documento con SHA-256 de origen, índice físico e ID, usando UTF-8 con longitudes prefijadas y comparando también los valores originales. El cursor durable corresponde a una ventana completada, no al ID del último hit ni a un PIT temporal.
