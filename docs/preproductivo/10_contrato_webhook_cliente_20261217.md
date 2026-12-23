# Revision historica

Este contrato fue sustituido en v0.3.2. Consultar [el contrato vigente](../../README_V032.md) para Source, SubComponent, InstructionID, escenario, Application/ApplicationType y Summary.

# Contrato webhook aprobado el 17/12/2026

Sustituye el mapeo de cuerpos de la revision inicial para la compilacion SQL v0.2. La captura del cliente es una referencia de datos; no autoriza ejecutar peticiones ni acceder a los enlaces internos. Cristian aprobo estos cambios, con Identifier estable y destino PRE, el 17/12/2026.

| Campo | Valor / origen |
| --- | --- |
| EventType | `ROBOTS` |
| AlertName | Nombre del tour; espacios sustituidos por `_` |
| AlertDescription | Frase de error clasificado por IA con `aiErrorClass` (`ClaseErrorIa` en SQL). UP describe recuperacion |
| Node | Mismo nombre de tour que AlertName |
| InstanceId | `Paso <idPaso>` del resultado real |
| Severity | WARNING `"2"`, DOWN `"5"`, recuperacion/UP `"0"` |
| Source | `kapacitor`, configurable |
| ComponentType | Tecnologia real, `MASM` en esta marcha blanca |
| Component | Nombre del robot |
| SubComponent | `""` |
| Componente | Nombre del tour, sin concatenar el robot |
| Instancia | Nombre del robot |
| Identifier | `ASM_<idCliente>_<tecnologia>_<idTest>_<idPaso>` |
| Summary | Error original, paso, estado, robot, contador y UTC. UP describe recuperacion |
| InstructionID | `""` |
| escenario | `PRE` en esta entrega; tambien admite `PREPRODUCCION` y `PRODUCCION` |
| Application | `RBISM`, configurable |
| ApplicationType | `PCLD`, configurable |

Se omiten Sistema, Owner y URL. Son exactamente 18 propiedades, todas cadenas. InstanceId y el paso de Summary se generan a partir del mismo idPaso, evitando la inconsistencia Paso 2 / paso 5 de la captura.

`aiErrorReason` es razonamiento y no sustituye a `aiErrorClass`. Si falta la clase, AlertDescription indica «Sin clasificación IA disponible». Si falta errorMsg, Summary conserva el idError sin inventar una causa. Los eventos UP no reutilizan el texto de error como si siguiera vigente.

## Endpoint y escenario

`webhook.escenario` se configura junto con `webhook.url`. El host PRE conocido admite PRE o PREPRODUCCION; el host PRO conocido admite exclusivamente PRODUCCION. El JAR rechaza combinaciones cruzadas. Los receptores locales/de prueba usan la etiqueta configurada. No se decide el escenario a partir del equipo Windows donde se ejecuta el JAR.

El valor de la entrega privada sigue siendo PRE y no se contacta el receptor real durante la compilacion o las pruebas locales. La capa de comunicacion L2L y el fallo DNS previamente observado se revisan con redes; son independientes del JSON.

## Identidad y compatibilidad

Identifier conserva cliente, tecnologia, tour y paso. Cambiar de robot no rompe la correlacion entre WARNING, DOWN y UP. El Idempotency-Key tecnico sigue identificando cada aviso y es distinto del Identifier del cuerpo.

La cola SQL incorpora el identificador `cliente-20261217` y su configuracion en la huella de instalacion. No se reescriben cuerpos pendientes ni avisos aceptados de una cola creada por otra compilacion. Una incompatibilidad detiene el arranque para conservar la evidencia. Los datos SQL y el origen de progreso permanecen sin cambios. No se debe vaciar una cola antigua para eludir el aviso.

MapeadorWebhookV1 conserva el contrato historico exclusivamente para leer/reproducir los diarios v0.1. El servicio SQL utiliza MapeadorWebhook y el contrato nuevo.

## Verificacion

PruebasContratoWebhook comprueba los 18 campos y sus tipos, clasificacion IA frente a error original/razonamiento, IA ausente, coherencia del paso, tres severidades, Identifier estable entre robots/estados, escenarios y traslado real desde el normalizador a la cola. No ejecuta SQL ni envia HTTP.
