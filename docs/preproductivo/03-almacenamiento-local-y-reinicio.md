# Revision: almacenamiento local y recuperacion

Estado: propuesta aprobada por Cristian el 2026-12-14. La primera implementacion de AlmacenEstadoLocal y sus pruebas estan preparadas para revision individual; vease [revision de la implementacion](04-revision-almacen-implementado.md). No se ha generado el nuevo JAR de despliegue ni se ha publicado el proyecto.

## Lo que hace el codigo actual

Archivo de referencia: `src/main/java/asm/PreviewStore.java`. Sigue siendo el simulador anterior; no se ha trasladado como si ya cubriera el nuevo servicio.

| Contenido del JSON actual | Uso |
| --- | --- |
| source | Comprueba el origen del estado al abrirlo |
| receipts | Huellas de documentos y resultado del procesamiento; evita reaplicar lo guardado |
| alarms | Estado, contador, fase de recuperacion, fechas y ultimo fallo de cada incidencia activa |
| last | Ultima fecha aplicada por seguimiento; detecta resultados tardios y empates |
| closed | Resumen de incidencias recuperadas |

`process()` modifica esa estructura en memoria. `commit()` escribe una copia temporal, fuerza su contenido a disco y reemplaza el JSON mediante movimiento atomico. Al abrir de nuevo el mismo archivo se restauran contadores y recibos. OfflineTests comprueba continuidad de recuperacion parcial entre aperturas y que releer los documentos guardados devuelve DUPLICADO.

En el comando preview de Main, el bloqueo de archivo rodea el uso del almacen y commit se ejecuta al terminar de procesar el lote. PreviewStore no adquiere por si solo ese bloqueo. Por tanto, no debemos atribuir a esa clase aislamiento entre procesos cuando se usa directamente.

## Lo que falta para los modos 00/01

El JSON completo, incluidos todos los recibos y cerradas, permanece en memoria. No hay progreso de ventanas, intencion de carga historica, eventos activos separados, cola durable de webhook ni registro de aceptaciones. Tampoco se valida una version de formato o la compatibilidad completa de filtros y tolerancias.

Si el proceso termina antes de commit, las modificaciones en memoria no forman parte del archivo confirmado. El reemplazo atomico evita publicar media copia bajo las condiciones soportadas por el sistema de archivos, pero no sustituye un protocolo de recuperacion del servicio ni garantiza que un webhook ya enviado no vuelva a salir. Un JSON que no puede leerse debe dar error; no es un estado vacio.

## Propuesta de almacenamiento nuevo

Paquete: `net.nextret.alarmas.asm.persistencia.archivos`. Primera clase a implementar y revisar: `AlmacenEstadoLocal`, responsable de abrir, confirmar y restaurar el estado. Los nombres que siguen describen responsabilidades propuestas, no clases o formatos ya implementados.

El registro persistente de transacciones sera la fuente de verdad. Cada confirmacion incluira conjuntamente el recibo del documento, cambios de alarma/detalle/eventos, secuencias de identidad y avisos pendientes que correspondan. Se confirmaran unidades acotadas durante la lectura; guardar solo al cerrar el JAR no es suficiente.

Habra instantaneas verificadas para acelerar el arranque. Los archivos JSON de consulta que simulan las tablas seran vistas de transacciones confirmadas: si una interrupcion deja una vista desactualizada, se reconstruye antes de continuar. No se tratara un conjunto de archivos escritos por separado como una transaccion atomica.

| Estado que debe conservarse | Regla |
| --- | --- |
| Identidad del estado | Version del formato, origen estable, catalogo cliente/indice, filtros y tolerancias compatibles; sin contraseñas |
| Carga inicial | Rango desde/hasta fijado, opciones de webhook/SQL y fase pendiente/completada |
| Progreso de lectura | Limite superior de la ultima ventana completa y confirmada; maximo timestamp observado separado |
| Resultados procesados | Identidad origen + indice fisico + _id, conservada incluso despues de cerrar la incidencia |
| Incidencias activas | Clave cliente/tecnologia/tour/paso, ID local, fechas, estado, contador y fase de recuperacion |
| Detalle y eventos activos | Evidencia real, campos normalizados e identidad estable de evento; se eliminan del estado activo al cerrar |
| Incidencias cerradas | Resumen con ID local, fechas, TipoCierre y MotivoCierre; sin conservar como activas sus tablas de detalle/eventos |
| Webhooks | Cuerpo e identidad estable, orden por seguimiento, intentos y aceptacion del destino |
| Exportaciones SQL | Identidad, contenido pendiente y confirmacion de generacion; se regeneran sin volver a aplicar resultados |

La memoria mantendra el estado operativo y caches acotadas. Los recibos, cerradas, historial de intentos y registro persistente se consultaran en disco; no se cargara todo el historico indefinidamente en RAM. La implementacion debera concretar indices, compactacion y limites antes de aprobar su uso continuo.

La instancia mantendra un bloqueo exclusivo de la carpeta desde su apertura hasta su cierre. Un segundo proceso debe fallar con un mensaje claro en lugar de escribir sobre el mismo estado o quedar esperando indefinidamente.

## Arranque y recuperacion propuestos

1. Adquirir el bloqueo y comprobar identidad y version del estado. Una corrupcion o incompatibilidad detiene el arranque con diagnostico; nunca reinicia contadores silenciosamente.
2. Restaurar la ultima instantanea valida y reproducir solo transacciones completas y verificadas. Una escritura final incompleta se distingue de una corrupcion de datos confirmados. La implementacion y las pruebas deben demostrar esa distincion antes de descartar o truncar nada.
3. Reconstruir vistas y avisos pendientes sin volver a ejecutar el motor para documentos ya confirmados.
4. Si 00 quedo incompleto, terminar su rango original y conservar sus opciones. Si eligio webhook N, no convertir esos eventos historicos en envios al reanudar.
5. Al completar la inicializacion, sincronizar una vez las incidencias abiertas que PRE no conozca, segun lo aprobado. Reutilizar una sincronizacion pendiente tras un reinicio.
6. Continuar desde el ultimo limite completo menos cinco minutos hasta el limite fijado para el ciclo. Recuperar todo el intervalo pendiente tras una parada larga mediante ventanas acotadas.

La fecha de progreso solo avanza cuando la ventana se completo y sus cambios quedaron confirmados. Si falla una pagina, se conserva el limite anterior. Al repetir la ventana se omiten los recibos confirmados y se procesan los restantes.

Los resultados tardios o con empate por seguimiento mantienen una clasificacion explicita y auditable; no se inventa su orden con _shard_doc ni se suman automaticamente a los contadores. _shard_doc solo desempata la paginacion dentro del PIT, no identifica un documento entre ejecuciones.

## Relacion con los envios

Primero se confirma localmente el resultado y su aviso pendiente; despues se intenta el webhook. Los reintentos mantienen el mismo ID de evento y el mismo cuerpo. Un fallo de red no hace volver a evaluar el resultado ni avanzar el contador.

Si PRE acepta un aviso y el proceso cae antes de guardar esa aceptacion, puede repetirse el envio. La identidad estable ayuda a correlacionar y, si el receptor admite idempotencia, a deduplicar. No se puede garantizar entrega externa exactamente una vez solo con archivos locales. Los intentos confirmados se conservaran para comparar con PRE.

## Pruebas necesarias para aprobar la implementacion

- Reinicio con WARNING, DOWN y recuperacion parcial; contadores y fechas conservados.
- Relectura solapada antes y despues de cerrar una incidencia, sin reaplicar documentos.
- Interrupcion durante confirmacion y durante escritura de una instantanea; sin recibos y alarmas desparejados.
- Fallo de pagina y reanudacion sin adelantar el progreso.
- Interrupcion de 00 antes de la primera ventana y durante la carga; 01 termina el tramo pendiente.
- Sincronizacion de activas tras 00 con webhook N y reinicio con un envio pendiente.
- Dos procesos, estado corrupto y configuracion incompatible; rechazo explicito.
- Lectura prolongada con limites de memoria, tamaño de archivos y compactacion comprobados.

La nueva suite AlmacenEstadoLocalTests comprueba reinicios, recuperacion parcial, deduplicacion en disco, carga inicial interrumpida, sincronizacion, fallos de confirmacion, corrupcion, bloqueo, limites, pagina fallida y terminaciones abruptas de procesos hijos. La compactacion automatica y las pruebas prolongadas sobre Windows/NTFS siguen pendientes. Las pruebas existentes de PreviewStore acreditan el simulador anterior y no sustituyen estos escenarios.
