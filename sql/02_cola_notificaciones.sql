/* Complemento aditivo. Ejecutar UNA VEZ despues del esquema y del progreso.
   SQL Server 2008 R2. No modifica perfiles ni el trigger de cierre.
   La cola persiste tras eliminar la activa y sus detalles/eventos.
*/
USE [UserManagement]
GO
CREATE TABLE dbo.AlarmasNotificacionesASM (
    NotificacionId uniqueidentifier NOT NULL,
    OrdenEnvio bigint IDENTITY(1,1) NOT NULL,
    IncidenciaId int NOT NULL,
    idCliente int NOT NULL,
    idPerfil int NULL,
    TipoEvento nvarchar(10) NOT NULL,
    Canal nvarchar(20) NULL,
    CatalogoEnvio nvarchar(max) NULL,
    Contenido nvarchar(max) NOT NULL,
    Estado varchar(12) NOT NULL,
    Intentos int NOT NULL CONSTRAINT DF_AlarmasNotificacionesASM_Intentos DEFAULT (0),
    MaxIntentos int NOT NULL,
    FechaCreacionUtc datetime2(3) NOT NULL CONSTRAINT DF_AlarmasNotificacionesASM_Creacion DEFAULT SYSUTCDATETIME(),
    FechaActualizacionUtc datetime2(3) NOT NULL CONSTRAINT DF_AlarmasNotificacionesASM_Update DEFAULT SYSUTCDATETIME(),
    ProximoIntentoUtc datetime2(3) NOT NULL CONSTRAINT DF_AlarmasNotificacionesASM_Proximo DEFAULT SYSUTCDATETIME(),
    FechaAceptacionUtc datetime2(3) NULL,
    UltimoError varchar(64) NULL,
    CONSTRAINT PK_AlarmasNotificacionesASM PRIMARY KEY CLUSTERED (OrdenEnvio),
    CONSTRAINT UQ_AlarmasNotificacionesASM_Id UNIQUE (NotificacionId),
    CONSTRAINT CK_AlarmasNotificacionesASM_Tipo CHECK (TipoEvento IN (N'WARNING',N'DOWN',N'UP')),
    CONSTRAINT CK_AlarmasNotificacionesASM_Estado CHECK (Estado IN ('PENDIENTE','EN_CURSO','ENVIADA','AGOTADA','OMITIDA','BLOQUEADA')),
    CONSTRAINT CK_AlarmasNotificacionesASM_Intentos CHECK (Intentos>=0 AND MaxIntentos>=1 AND Intentos<=MaxIntentos),
    CONSTRAINT CK_AlarmasNotificacionesASM_Aceptacion CHECK ((Estado='ENVIADA' AND FechaAceptacionUtc IS NOT NULL) OR (Estado<>'ENVIADA' AND FechaAceptacionUtc IS NULL))
);
CREATE NONCLUSTERED INDEX IX_AlarmasNotificacionesASM_Cola
ON dbo.AlarmasNotificacionesASM (Estado,ProximoIntentoUtc);
CREATE NONCLUSTERED INDEX IX_AlarmasNotificacionesASM_OrdenIncidencia
ON dbo.AlarmasNotificacionesASM (IncidenciaId,OrdenEnvio) INCLUDE (Estado);
GO
CREATE TABLE dbo.AlarmasNotificacionIntentosASM (
    IntentoId bigint IDENTITY(1,1) NOT NULL,
    NotificacionId uniqueidentifier NOT NULL,
    NumeroIntento int NOT NULL,
    FechaInicioUtc datetime2(3) NOT NULL CONSTRAINT DF_AlarmasNotificacionIntentosASM_Inicio DEFAULT SYSUTCDATETIME(),
    FechaFinUtc datetime2(3) NULL,
    Estado varchar(16) NOT NULL,
    CodigoRespuesta int NULL,
    CodigoError varchar(64) NULL,
    CONSTRAINT PK_AlarmasNotificacionIntentosASM PRIMARY KEY (IntentoId),
    CONSTRAINT UQ_AlarmasNotificacionIntentosASM_Numero UNIQUE (NotificacionId,NumeroIntento),
    CONSTRAINT FK_AlarmasNotificacionIntentosASM_Cola FOREIGN KEY (NotificacionId) REFERENCES dbo.AlarmasNotificacionesASM (NotificacionId),
    CONSTRAINT CK_AlarmasNotificacionIntentosASM_Estado CHECK (Estado IN ('EN_CURSO','ACEPTADO','FALLIDO','INDETERMINADO')),
    CONSTRAINT CK_AlarmasNotificacionIntentosASM_Numero CHECK (NumeroIntento>=1),
    CONSTRAINT CK_AlarmasNotificacionIntentosASM_Fin CHECK ((Estado='EN_CURSO' AND FechaFinUtc IS NULL) OR (Estado<>'EN_CURSO' AND FechaFinUtc IS NOT NULL))
);
GO
/* No FK hacia activas/cerradas o perfil: la evidencia de envio debe sobrevivir
   a los cierres y conservar su catalogo original. No se borran datos en cascada.
   No purgar EN_CURSO/PENDIENTE. AGOTADA/BLOQUEADA bloquea eventos posteriores
   de la incidencia hasta resolucion u omision administrativa explicita.
*/
