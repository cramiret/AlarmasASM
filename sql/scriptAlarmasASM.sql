/* Revision de tipos y relaciones - 07/12/2026.
   Requiere dbo.Clientes existente en UserManagement, con idCliente int PK.
   Fechas datetime2(3) en UTC por contrato; Java debe convertir el offset del origen.
   FechaInicioIncidenciaUtc/FechaLastUpdateUtc son obligatorias; una restriccion exige
   FechaFinIncidenciaUtc en cerradas. Recuperacion y envios permanecen NULL hasta ocurrir.
   Los textos largos se conservan completos; validar limites de campos acotados
   en Java, sin truncamiento silencioso. Datos opcionales ausentes siguen NULL.
   Este script crea tablas nuevas: no migra ni altera las tablas ya existentes.
   No modificar dbo.Clientes; las relaciones no propagan borrados ni actualizaciones.
*/
USE [UserManagement]
GO


SET ANSI_NULLS ON
GO

SET QUOTED_IDENTIFIER ON
GO

CREATE TABLE [dbo].[AlarmasActivasASM](
	[IncidenciaId] [int] IDENTITY(1,1) NOT NULL,
	[idRobot] [int] NOT NULL,
	[idTest] [int] NOT NULL,
	[idPaso] [int] NOT NULL,
	[idError] [int] NOT NULL,
	[idCliente] [int] NOT NULL,
	[idGrupTest] [int] NOT NULL,
	[NameTest] [nvarchar](512) NOT NULL,
	[NamePaso] [nvarchar](512) NOT NULL,
	[NameRobot] [nvarchar](512) NOT NULL,
	[NameIdentificador] [nvarchar](256) NOT NULL, /*Campo id elastic*/
	[Entorno] [nvarchar](50) NULL,
	[TipoError] [nvarchar](max) NULL, /*Campo iaClassError o errorMsg*/
	[ClaseErrorIa] [nvarchar](512) NULL,
	[DescErrorIa] [nvarchar](max) NULL,
	[FechaInicioIncidenciaUtc] [datetime2](3) NOT NULL,
	[FechaLastUpdateUtc] [datetime2](3) NOT NULL,
	[FechaFinIncidenciaUtc] [datetime2](3) NULL,
	[FechaDownUtc] [datetime2](3) NULL,
	[FechaUpUtc] [datetime2](3) NULL,
	[FechaEnvioDownUtc] [datetime2](3) NULL,
	[FechaEnvioUpUtc] [datetime2](3) NULL,
	[TipoCierre] [nvarchar](30) NULL, /*RECUPERACION o ADMINISTRATIVO; NULL mientras sigue abierta*/
	[MotivoCierre] [nvarchar](max) NULL,
	[Estado] [nvarchar](50) NULL,
	[EjecucionesConsecutivas] [int] NULL,
	[EnRecuperacion] [bit] NOT NULL CONSTRAINT [DF_AlarmasActivasASM_EnRecuperacion] DEFAULT (0), /*0: contador de fallos; 1: contador de OK consecutivos durante recuperacion*/
 CONSTRAINT [PK_AlarmasActivasASM] PRIMARY KEY CLUSTERED 
(
	[IncidenciaId] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON) ON [PRIMARY]
) ON [PRIMARY]
GO

CREATE TABLE [dbo].[AlarmasActivasDetalle](
	[IncidenciaId] [int] NOT NULL,
	[idRobot] [int] NOT NULL,
	[idTest] [int] NOT NULL,
	[idPaso] [int] NOT NULL,
	[idError] [int] NOT NULL,
	[idCliente] [int] NOT NULL,
	[idGrupTest] [int] NOT NULL,
	[NameTest] [nvarchar](512) NOT NULL,
	[NamePaso] [nvarchar](512) NOT NULL,
	[NameRobot] [nvarchar](512) NOT NULL,
	[NameIdentificador] [nvarchar](256) NOT NULL, /*Campo id elastic*/
	[Entorno] [nvarchar](50) NULL,
	[TipoError] [nvarchar](max) NULL, /*Campo iaClassError o errorMsg*/
	[ClaseErrorIa] [nvarchar](512) NULL,
	[DescErrorIa] [nvarchar](max) NULL,
	[FechaResultadoUtc] [datetime2](3) NULL, /*Campo @timestamp*/
	[PathCaptura] [nvarchar](max) NULL,
	[PathVideo] [nvarchar](max) NULL,
	[PathReport] [nvarchar](max) NULL,
	[PathHar] [nvarchar](max) NULL,
	[PathLog] [nvarchar](max) NULL,
	[Browser] [nvarchar](50) NULL, /*Chrome, Edge, Firefox, etc*/
	[Movil] [nvarchar](50) NULL, /*Android, Iphone, etc*/
	[UrlFailed] [nvarchar](max) NULL,
 CONSTRAINT [PK_AlarmasActivasDetalle] PRIMARY KEY CLUSTERED 
(
	[IncidenciaId] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON) ON [PRIMARY]
) ON [PRIMARY]
GO

CREATE TABLE [dbo].[AlarmasActivasEventos](
	[EventoId] [int] IDENTITY(1,1) NOT NULL,
	[IncidenciaId] [int] NOT NULL,
	[FechaEventoUtc] [datetime2](3) NOT NULL,
	[NameEvento] [nvarchar](50) NULL,
	[DescEvento] [nvarchar](max) NULL,
 CONSTRAINT [PK_AlarmasActivasEventos] PRIMARY KEY CLUSTERED 
(
	[EventoId] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON) ON [PRIMARY]
) ON [PRIMARY]
GO

CREATE TABLE [dbo].[AlarmasCerradasASM](
	[IncidenciaId] [int] NOT NULL,
	[idRobot] [int] NOT NULL,
	[idTest] [int] NOT NULL,
	[idPaso] [int] NOT NULL,
	[idError] [int] NOT NULL,
	[idCliente] [int] NOT NULL,
	[idGrupTest] [int] NOT NULL,
	[NameTest] [nvarchar](512) NOT NULL,
	[NamePaso] [nvarchar](512) NOT NULL,
	[NameRobot] [nvarchar](512) NOT NULL,
	[NameIdentificador] [nvarchar](256) NOT NULL, /*Campo id elastic*/
	[Entorno] [nvarchar](50) NULL,
	[TipoError] [nvarchar](max) NULL, /*Campo iaClassError o errorMsg*/
	[ClaseErrorIa] [nvarchar](512) NULL,
	[DescErrorIa] [nvarchar](max) NULL,
	[FechaInicioIncidenciaUtc] [datetime2](3) NOT NULL,
	[FechaLastUpdateUtc] [datetime2](3) NOT NULL,
	[FechaFinIncidenciaUtc] [datetime2](3) NULL,
	[FechaDownUtc] [datetime2](3) NULL,
	[FechaUpUtc] [datetime2](3) NULL,
	[FechaEnvioDownUtc] [datetime2](3) NULL,
	[FechaEnvioUpUtc] [datetime2](3) NULL,
	[TipoCierre] [nvarchar](30) NULL, /*RECUPERACION o ADMINISTRATIVO; NULL mientras sigue abierta*/
	[MotivoCierre] [nvarchar](max) NULL,
	[Estado] [nvarchar](50) NULL,
	[EjecucionesConsecutivas] [int] NULL,
	[EnRecuperacion] [bit] NOT NULL CONSTRAINT [DF_AlarmasCerradasASM_EnRecuperacion] DEFAULT (0), /*0: contador de fallos; 1: contador de OK consecutivos durante recuperacion*/
 CONSTRAINT [CK_AlarmasCerradasASM_Cierre] CHECK (
    [TipoCierre] IS NOT NULL AND [TipoCierre] IN (N'RECUPERACION', N'ADMINISTRATIVO') AND
    [MotivoCierre] IS NOT NULL AND LEN(LTRIM(RTRIM([MotivoCierre]))) > 0 AND
    [FechaFinIncidenciaUtc] IS NOT NULL AND [FechaFinIncidenciaUtc] >= [FechaInicioIncidenciaUtc]
 ),
 CONSTRAINT [PK_AlarmasCerradasASM] PRIMARY KEY CLUSTERED 
(
	[IncidenciaId] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON) ON [PRIMARY]
) ON [PRIMARY]
GO

/* Perfiles de envio: identidad propia y cliente propietario. */
CREATE TABLE [dbo].[AlarmasPerfilEnvio](
    [idPerfil] [int] IDENTITY(1,1) NOT NULL,
    [idCliente] [int] NOT NULL,
    [FechaCreacionUtc] [datetime2](3) NOT NULL,
    [FechaUpdateUtc] [datetime2](3) NULL,
    [TipoEnvio] [int] NULL, /*Tivoli, Email, Webhook, etc*/
    [CatalogoEnvio] [nvarchar](max) NULL, /*Destinatarios, Urls, Comandos, etc*/
    [EnvioRestringido] [bit] NULL, /*Omite envio al activarse*/
    CONSTRAINT [PK_AlarmasPerfilEnvio] PRIMARY KEY CLUSTERED ([idPerfil] ASC),
    /* Clave candidata para impedir asignaciones a otro cliente. */
    CONSTRAINT [UQ_AlarmasPerfilEnvio_PerfilCliente] UNIQUE NONCLUSTERED
        ([idPerfil] ASC, [idCliente] ASC),
    CONSTRAINT [FK_AlarmasPerfilEnvio_Clientes] FOREIGN KEY ([idCliente])
        REFERENCES [dbo].[Clientes] ([idCliente])
        ON DELETE NO ACTION ON UPDATE NO ACTION
) ON [PRIMARY] TEXTIMAGE_ON [PRIMARY]
GO

/* Una configuracion por tour y cliente, independiente del destino de envio. */
CREATE TABLE [dbo].[AlarmasTestConfig](
    [idTest] [int] NOT NULL,
    [idCliente] [int] NOT NULL,
    [FechaCreacionUtc] [datetime2](3) NOT NULL,
    [FechaUpdateUtc] [datetime2](3) NULL,
    [ToleranciaDown] [int] NOT NULL,
    [ToleranciaUp] [int] NOT NULL
        CONSTRAINT [DF_AlarmasTestConfig_ToleranciaUp] DEFAULT (1),
    CONSTRAINT [PK_AlarmasTestConfig] PRIMARY KEY CLUSTERED
        ([idTest] ASC, [idCliente] ASC),
    CONSTRAINT [CK_AlarmasTestConfig_ToleranciaDown] CHECK ([ToleranciaDown] >= 1),
    CONSTRAINT [CK_AlarmasTestConfig_ToleranciaUp] CHECK ([ToleranciaUp] >= 1),
    CONSTRAINT [FK_AlarmasTestConfig_Clientes] FOREIGN KEY ([idCliente])
        REFERENCES [dbo].[Clientes] ([idCliente])
        ON DELETE NO ACTION ON UPDATE NO ACTION
) ON [PRIMARY]
GO

/* Cero o una asignacion de envio por tour y cliente.
   Cambiar idPerfil no modifica las tolerancias de AlarmasTestConfig. */
CREATE TABLE [dbo].[AlarmasTestPerfil](
    [idTest] [int] NOT NULL,
    [idCliente] [int] NOT NULL,
    [idPerfil] [int] NOT NULL,
    [FechaCreacionUtc] [datetime2](3) NOT NULL,
    [FechaUpdateUtc] [datetime2](3) NULL,
    CONSTRAINT [PK_AlarmasTestPerfil] PRIMARY KEY CLUSTERED
        ([idTest] ASC, [idCliente] ASC),
    CONSTRAINT [FK_AlarmasTestPerfil_TestConfig] FOREIGN KEY
        ([idTest], [idCliente])
        REFERENCES [dbo].[AlarmasTestConfig] ([idTest], [idCliente])
        ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT [FK_AlarmasTestPerfil_PerfilEnvio] FOREIGN KEY
        ([idPerfil], [idCliente])
        REFERENCES [dbo].[AlarmasPerfilEnvio] ([idPerfil], [idCliente])
        ON DELETE NO ACTION ON UPDATE NO ACTION
) ON [PRIMARY]
GO

CREATE NONCLUSTERED INDEX [IX_AlarmasTestPerfil_PerfilCliente]
ON [dbo].[AlarmasTestPerfil] ([idPerfil] ASC, [idCliente] ASC)
GO

/* Script de creacion para instalaciones nuevas, no migracion de tablas existentes.
   Orden de alta: perfil y configuracion del tour, despues su asignacion.
   Las FK compuestas garantizan coincidencia de cliente. No hay borrado en cascada.
   Un tour configurado sin asignacion no tiene destino de envio.
   No se define FK al catalogo maestro de tours hasta confirmar su estructura.
*/

/* Cierre automatico: preparar TipoCierre, MotivoCierre y FechaFinIncidenciaUtc
   antes del DELETE, mediante UPDATE y DELETE en la MISMA transaccion.
   El registro conserva su ultimo Estado operativo; TipoCierre distingue el cierre.
   RECUPERACION requiere FechaUpUtc; ADMINISTRATIVO no representa un UP.
   El trigger no envia mensajes. El resumen se archiva con el mismo IncidenciaId.
   Detalle y eventos se eliminan, no se archivan.
   Si falla cualquier operacion se revierte la transaccion completa.
   No usar TRUNCATE TABLE: no dispara el trigger de DELETE.
   Si se agregan FK de detalle/eventos a activas con NO ACTION, debera revisarse
   el flujo: las FK se comprueban ANTES del AFTER y bloquearian el borrado padre.
*/
CREATE TRIGGER [dbo].[TR_AlarmasActivasASM_ArchivarCierre]
ON [dbo].[AlarmasActivasASM]
AFTER DELETE
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;

    IF NOT EXISTS (SELECT 1 FROM deleted) RETURN;

    BEGIN TRY
        IF EXISTS (
            SELECT 1 FROM deleted
            WHERE [TipoCierre] IS NULL
               OR [TipoCierre] NOT IN (N'RECUPERACION', N'ADMINISTRATIVO')
               OR [MotivoCierre] IS NULL
               OR LEN(LTRIM(RTRIM([MotivoCierre]))) = 0
               OR [FechaFinIncidenciaUtc] IS NULL
               OR [FechaFinIncidenciaUtc] < [FechaInicioIncidenciaUtc]
               OR ([TipoCierre] = N'RECUPERACION' AND [FechaUpUtc] IS NULL)
               OR ([TipoCierre] = N'ADMINISTRATIVO' AND [FechaUpUtc] IS NOT NULL)
        )
        BEGIN
            RAISERROR (N'Antes de borrar, informar tipo, motivo y fecha de cierre validos. FechaUpUtc solo corresponde a recuperacion.', 16, 1);
        END;

        INSERT INTO [dbo].[AlarmasCerradasASM] (
        [IncidenciaId],
        [idRobot],
        [idTest],
        [idPaso],
        [idError],
        [idCliente],
        [idGrupTest],
        [NameTest],
        [NamePaso],
        [NameRobot],
        [NameIdentificador],
        [Entorno],
        [TipoError],
        [ClaseErrorIa],
        [DescErrorIa],
        [FechaInicioIncidenciaUtc],
        [FechaLastUpdateUtc],
        [FechaFinIncidenciaUtc],
        [FechaDownUtc],
        [FechaUpUtc],
        [FechaEnvioDownUtc],
        [FechaEnvioUpUtc],
        [TipoCierre],
        [MotivoCierre],
        [Estado],
        [EjecucionesConsecutivas],
        [EnRecuperacion]
        )
        SELECT
        d.[IncidenciaId],
        d.[idRobot],
        d.[idTest],
        d.[idPaso],
        d.[idError],
        d.[idCliente],
        d.[idGrupTest],
        d.[NameTest],
        d.[NamePaso],
        d.[NameRobot],
        d.[NameIdentificador],
        d.[Entorno],
        d.[TipoError],
        d.[ClaseErrorIa],
        d.[DescErrorIa],
        d.[FechaInicioIncidenciaUtc],
        d.[FechaLastUpdateUtc],
        d.[FechaFinIncidenciaUtc],
        d.[FechaDownUtc],
        d.[FechaUpUtc],
        d.[FechaEnvioDownUtc],
        d.[FechaEnvioUpUtc],
        d.[TipoCierre],
        d.[MotivoCierre],
        d.[Estado],
        d.[EjecucionesConsecutivas],
        d.[EnRecuperacion]
        FROM deleted AS d;

        DELETE detalle
        FROM [dbo].[AlarmasActivasDetalle] AS detalle
        INNER JOIN deleted AS d ON d.[IncidenciaId] = detalle.[IncidenciaId];

        DELETE evento
        FROM [dbo].[AlarmasActivasEventos] AS evento
        INNER JOIN deleted AS d ON d.[IncidenciaId] = evento.[IncidenciaId];
    END TRY
    BEGIN CATCH
        DECLARE @Mensaje nvarchar(4000);
        SET @Mensaje = ERROR_MESSAGE();
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        RAISERROR (N'%s', 16, 1, @Mensaje);
        RETURN;
    END CATCH;
END
GO
