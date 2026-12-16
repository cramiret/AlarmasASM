# Seguimiento de la solicitud SQL y logs

Actualizacion 16/12/2026: el diagnostico recibido confirma conexion y esquema correctos en el servidor. La entrega [v0.2](../README_V02.md) incorpora persistencia SQL directa, log de errores unico de hasta 2.000.000 bytes y una prueba de escritura con ROLLBACK. La validacion de escritura nativa de v0.2 queda pendiente de ejecutar en destino. El registro general de arranque/ciclos/notificaciones se conserva en reportes JSONL; ampliar ese registro a un log textual general sigue siendo una mejora futura.

La solicitud original se conserva a continuacion como referencia; no describe el estado actual de la entrega.

Solicitud registrada el 15/12/2026. Esta nota no modifica el JAR por archivos
que se encuentra en pruebas ni supone que la conexion JDBC ya funcione.

## Logs de texto

- Incorporar un archivo de log de texto secuencial que se pueda entregar al
  departamento de desarrollo o al cliente.
- Registrar arranque, ciclos de lectura, procesamiento, persistencia,
  notificaciones y errores con fecha y nivel, para relacionarlos con los reportes.
- No incluir contraseñas, cabeceras de autenticacion ni secretos.
- Definir nombre, ubicacion y rotacion antes de preparar la entrega.

## Version con persistencia SQL

- Preparar una version Java 8 que consulte Elasticsearch y persista en
  SQL Server 2008 R2, base UserManagement, cuando se resuelva la conectividad.
- Subir el codigo a GitHub y entregar tambien el JAR compilado.
- Conservar la entrega actual por archivos mientras se valida la alternativa SQL.
- No dar por resuelta la compatibilidad JDBC/TLS: probarla en desarrollo y en
  el servidor de destino antes de considerar operativa esta version.

## Primero: JAR de diagnostico de SQL

Preparar un ejecutable independiente para comprobar conectividad y esquema,
sin consultar Elastic ni enviar notificaciones.

Alcances de tablas que debe contemplar la comprobacion:

| Alcance | Tablas de actividad |
| --- | --- |
| Cuatro tablas | dbo.AlarmasActivasASM, dbo.AlarmasActivasDetalle, dbo.AlarmasActivasEventos y dbo.AlarmasCerradasASM |
| Seis tablas | Las cuatro anteriores, mas dbo.AlarmasLecturaProgreso y dbo.AlarmasResultadosProcesados |

Verificar conexion, autenticacion, base de datos, version del motor y parametros
JDBC/TLS; despues existencia de tablas, columnas, tipos, nulabilidad, PK, FK,
IDENTITY y trigger de cierre. dbo.Clientes es una dependencia del sistema y su
relacion cliente/indice se comprobara como consulta auxiliar, sin modificarla.

El diagnostico inicial sera de lectura: no hara DROP, CREATE, INSERT, UPDATE ni
DELETE sobre datos del cliente. Debe producir un reporte y el log de texto para
comparar la ejecucion en el PC de desarrollo y en el servidor. Las credenciales
se configuraran localmente y no se publicaran en GitHub.

## Estructura del ZIP solicitado

```text
AlarmasASM_SQL_<version>/
  src/                 # Codigo fuente y archivos necesarios para compilar
  bin/
    <diagnostico>.jar
    <lanzador>.cmd
    config/
    lib/               # Dependencias externas, si corresponden
    logs/
    reportes/
  LEEME.txt
```

El nombre y la version concretos se decidiran al preparar la entrega. El ZIP
debe permitir revisar el fuente en src y ejecutar las pruebas desde bin con
Java 8, sin necesitar un JDK en el equipo de destino. Las compilaciones y los
datos de ejecucion se entregaran aparte de las credenciales locales.

Orden pendiente: logs y diagnostico JDBC/esquema; revision de los resultados;
integracion de persistencia SQL; pruebas; subida a GitHub y compilacion de la
version con consultas y persistencia en BD.
