# AlarmasASM v0.3.1 — contador SQL exclusivo de fallos

EjecucionesConsecutivas cuenta exclusivamente los **fallos consecutivos** de cada incidencia activa. Los UP se cuentan en memoria, sin agregar columnas SQL ni modificar el trigger. Se mantienen Java 8, filtros configurables MASM BETA por defecto, evidencias MASM corregidas, deduplicacion, persistencia directa, reportes y webhook PRE del contrato cliente-20261217.

## Comportamiento acordado

Con toleranciaError=2, una incidencia pasa por WARNING/1, DOWN/2, DOWN/3 y asi sucesivamente. No se satura al alcanzar el umbral: si procesa 40 fallos nuevos del mismo seguimiento, SQL mostrara 40 al confirmar el ciclo, aunque no haya cambios de severidad.

| Resultado | Estado | EjecucionesConsecutivas SQL | EnRecuperacion | UP en memoria |
| --- | --- | ---: | ---: | ---: |
| Fallo 1 | WARNING | 1 | 0 | 0 |
| Fallo 2 | DOWN | 2 | 0 | 0 |
| Fallo 40 | DOWN | 40 | 0 | 0 |
| Primer UP, toleranciaUp=3 | DOWN | 40 | 1 | 1 |
| Segundo UP, toleranciaUp=3 | DOWN | 40 | 1 | 2 |
| Tercer UP, toleranciaUp=3 | Cerrada por recuperacion | 40 | 1 | 3 |

La toleranciaUp entregada sigue siendo **1**: el primer OK cierra y el trigger archiva los 40 fallos. El ejemplo de tres UP muestra el funcionamiento cuando el administrador aumenta ese umbral.

Si un fallo interrumpe una recuperacion parcial, la nueva racha de fallos empieza en 1 y el contador UP vuelve a 0. La incidencia conserva DOWN si ya lo habia alcanzado, como en el comportamiento previo. La identidad sigue siendo cliente/tecnologia/tour/paso; el cambio de robot no crea otro seguimiento.

Al cargar una activa desde SQL, EjecucionesConsecutivas conserva el valor almacenado. Si EnRecuperacion=1, se inicializa el contador UP en memoria a **1**, aunque antes de parar hubiese acumulado mas UP. Los recibos omiten resultados ya confirmados: el siguiente OK nuevo cuenta como el segundo UP. No se recupera un contador UP duradero desde archivos o SQL.

El numero de UP puede aparecer en los reportes y en la evidencia temporal de transacciones/notificaciones para diagnostico; eso no se utiliza como checkpoint de recuperacion al reiniciar. El reinicio siempre reconstruye ese avance desde el flag SQL conforme a la regla anterior.

## Escritura y cierre

- Un tramo de FALLO_REPETIDO se consolida en UPDATE del resumen al terminar el lote, antes del COMMIT del ciclo. No genera nuevos eventos ni reemplaza el detalle por cada fallo.
- Los lotes internos JDBC siguen dentro de una sola transaccion por 00 o ciclo 01; no hay COMMIT intermedio. Los cambios se hacen visibles juntos al final.
- Un OK actualiza EnRecuperacion y la trazabilidad del resultado, sin asignar de nuevo EjecucionesConsecutivas.
- Una recuperacion parcial no cambia severidad, no cierra ni crea evento UP.
- Al alcanzar toleranciaUp, el JAR elimina hijos y activa. El trigger AFTER DELETE existente copia el resumen con el contador de fallos intacto a AlarmasCerradasASM.
- El adaptador verifica tambien que el archivo por trigger conservo ese contador. No se agregan columnas ni se cambia el esquema.
- Si falla SQL, el trabajo del ciclo y los contadores en memoria no se confirman. La relectura no cuenta dos veces el mismo fallo ni el mismo UP.

El webhook conserva sus 18 campos. WARNING/DOWN usan el contador de fallos en Summary; UP utiliza el contador de recuperaciones en memoria. Evita describir un cierre de 40 fallos como si hubiese acumulado 40 OK.

El HTML etiqueta el contador como **Fallos consecutivos** y muestra aparte **UP en memoria**. El JSON declara contadorSql=FALLOS_CONSECUTIVOS. Para las activas del proceso, el reporte utiliza el avance UP real en memoria cuando coincide con la fila SQL confirmada; al reiniciar muestra el primer UP asumido.

## Actualizar y comprobar

El ZIP privado incluye src/ con el proyecto completo y bin/ con JAR, driver, CA, configuracion y tres lanzadores. GitHub conserva la plantilla publica sin credenciales.

1. Detener la version anterior y conservar sus carpetas, reportes y cola.
2. Revisar **bin/config/asm-v031.local.properties**. Contiene las credenciales y destinos existentes, filtros MASM BETA y tolerancias 2/1. Si se vacian las credenciales, se solicitan al arrancar y se guardan en la misma configuracion.
3. Ejecutar **02_validar-persistencia-rollback.cmd**: ahora genera **40 fallos y 1 recuperacion**, comprueba 41 recibos y una incidencia archivada con contador **40**, y hace ROLLBACK. Los conteos de las seis tablas deben quedar iguales. IDENTITY puede avanzar. No consulta Elastic ni envia webhook.
4. Continuar con **01_servicio-continuo-sql.cmd**, intervalo 120, cargar activas S y webhook N/S segun la prueba. Para reconstruir un tramo historico, 00 admite 0..240 horas (0 equivale a 120 segundos).

Todos los lanzadores conservan **-Djsse.enableCBCProtection=false**, UTF-8 y un maximo de memoria de 512 MB. El driver externo sigue en bin/lib/mssql-jdbc.jar y la CA de Elastic en bin/certs/elastic-ca.crt.

Se mantiene **state.source=ASM_MASM_BETA_SQL_V02**, el progreso/recibos SQL y la carpeta estado-sql-v02. Ese nombre historico no aplica ningun filtro adicional. Una cola v0.3 con el mismo contrato, base y endpoint es compatible; conservar y revisar las de contratos mas antiguos antes de copiarlas. No cambiar el origen ni borrar recibos para actualizar.

Las cerradas anteriores no se recalculan: si una version anterior ya archivo el contador de recuperaciones, ese numero no permite deducir cuantos fallos hubo. De igual modo, una activa que venga recuperandose de una version antigua puede haber perdido el contador de fallos original; se conserva el valor SQL existente y no se inventa otro. Con toleranciaUp=1 las recuperaciones se cerraban en el mismo ciclo y normalmente no quedan activas en ese estado al actualizar.

El detalle de [filtros y evidencias de v0.3](README_V03.md) sigue vigente; usar los nuevos lanzadores y archivos v031 para esta version. No se ejecuta una reparacion masiva de evidencias antiguas.

## Pruebas y compilacion

Compilar con **build-v031.cmd** (JDK 8) o **build-v031.sh** (JDK 9+ y --release 8). Generan target/v031/AlarmasASM-v0.3.1.jar y ejecutan las suites previas junto con PruebasContadoresV031.

La nueva suite cubre 40 fallos, incremento 40 -> 43 sin cambio de estado, ausencia de eventos/detalles por repeticion, cierre que conserva 43, UP de tolerancia 1 y 3, interrupcion de recuperacion, reinicio con EnRecuperacion=1, duplicados UP, rollback de UP y restauracion JDBC simulada. Comprueba que el OK no escriba la columna de fallos ni cree columnas UP.

Las pruebas locales y los dobles JDBC no ejecutan SQL Server real; validar en el servidor con 02 antes de dejar 01 en servicio. El motor EngineV1 conserva exclusivamente la semantica historica de los diarios v0.1, que no se reescriben con el contador nuevo.

Reportes en reportes-sql-v02/<ejecucion>/ y log de errores en logs/errores-bd.log, un archivo UTF-8 de maximo 2.000.000 bytes. Compartir reportes y log para revisar la prueba; el ZIP y el properties local contienen credenciales y son privados.
