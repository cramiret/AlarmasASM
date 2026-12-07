/* Complemento al ultimo scriptAlarmasASM.sql. SQL Server 2008 R2.
   Ejecutar una sola vez. No migra ni modifica el esquema de alarmas existente.
   Conservacion inicial: NO purgar recibos; su retencion debera cubrir toda relectura.
   Una clave por origen estable + _index + _id. Texto con comparacion BIN2.
*/
USE [UserManagement]
GO
CREATE TABLE dbo.AlarmasLecturaProgreso (
    FuenteClave nvarchar(128) COLLATE Latin1_General_BIN2 NOT NULL,
    VentanaHastaUtc datetime2(3) NULL,
    UltimoResultadoObservadoUtc datetime2(3) NULL,
    FechaActualizacionUtc datetime2(3) NOT NULL,
    CONSTRAINT PK_AlarmasLecturaProgreso PRIMARY KEY (FuenteClave)
);
GO
CREATE TABLE dbo.AlarmasResultadosProcesados (
    DocumentoHash binary(32) NOT NULL,
    FuenteClave nvarchar(128) COLLATE Latin1_General_BIN2 NOT NULL,
    IndiceElastic nvarchar(512) COLLATE Latin1_General_BIN2 NOT NULL,
    DocumentoElastic nvarchar(512) COLLATE Latin1_General_BIN2 NOT NULL,
    idCliente int NOT NULL,
    Entorno nvarchar(50) COLLATE Latin1_General_BIN2 NOT NULL,
    idTest int NOT NULL,
    idPaso int NOT NULL,
    FechaResultadoUtc datetime2(3) NOT NULL,
    FechaProcesoUtc datetime2(3) NOT NULL CONSTRAINT DF_AlarmasResultadosProcesados_Fecha DEFAULT SYSUTCDATETIME(),
    EstadoProceso varchar(20) NOT NULL,
    CONSTRAINT PK_AlarmasResultadosProcesados PRIMARY KEY (DocumentoHash),
    CONSTRAINT CK_AlarmasResultadosProcesados_Estado CHECK (EstadoProceso IN ('APLICADO','SIN_INCIDENCIA','TARDIO','AMBIGUO'))
);
CREATE NONCLUSTERED INDEX IX_AlarmasResultadosProcesados_Paso
ON dbo.AlarmasResultadosProcesados (FuenteClave,idCliente,Entorno,idTest,idPaso,FechaResultadoUtc)
INCLUDE (EstadoProceso);
GO
/* VentanaHastaUtc solo se avanzara en el lector REST futuro tras completar
   TODAS las paginas de una ventana valida, incluso si esta vacia. No avanzar
   por timestamp del ultimo documento. El lector offline no modifica ese campo.
   UltimoResultadoObservadoUtc es informativo y no acredita completitud.
   Los recibos no tienen FK a activas: sobreviven a su cierre para evitar reaperturas.
*/
