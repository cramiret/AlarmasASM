/* scriptTestingTrigger.sql
   SQL Server 2008 R2. Ejecutar COMPLETO en SSMS tras instalar la ultima version
   de scriptAlarmasASM.sql. No instala ni modifica el trigger ni el esquema.

   Pruebas:
     1. Recuperacion individual.
     2. Cierre administrativo individual, sin UP.
     3. Tres cierres mixtos en una sola sentencia DELETE.
     4. Una incidencia testigo abierta permanece intacta.
     5. Comprobar eliminacion de detalles y eventos (dos eventos con igual fecha).
     6. Comparar todas las columnas archivadas, incluidos Unicode y textos largos.

   Una sola transaccion, ROLLBACK tanto en exito como en error, sin COMMIT.
   No modifica dbo.Clientes: utiliza un cliente ya existente.
   Solo elimina las incidencias creadas por esta ejecucion, nunca datos previos.
   El ROLLBACK elimina las filas de prueba, pero SQL Server puede consumir valores
   IDENTITY: los huecos en IncidenciaId/EventoId son normales; no se hace RESEED.
*/
USE [UserManagement];
GO
SET NOCOUNT ON;
SET XACT_ABORT ON;

-- No deshacer una transaccion que el operador ya tuviera abierta.
IF @@TRANCOUNT <> 0
BEGIN
    RAISERROR (N'Ejecutar en una ventana sin transacciones abiertas.', 16, 1);
    RETURN;
END;

DECLARE @Fase nvarchar(200);
DECLARE @Marca nvarchar(80);
DECLARE @Cliente int;
DECLARE @Inicio datetime2(3);
DECLARE @Fin datetime2(3);
DECLARE @TextoLargo nvarchar(max);
SET @Marca = N'TEST_TRIGGER_' + CONVERT(nvarchar(36), NEWID());
SET @Inicio = CONVERT(datetime2(3), '2026-12-07T01:02:03.123', 126);
SET @Fin = DATEADD(millisecond, 1234, @Inicio);
SET @TextoLargo = REPLICATE(CAST(N'Diagnostico de prueba: áéíóú ñ 漢字. ' AS nvarchar(max)), 100);

DECLARE @Casos TABLE (
    Caso int PRIMARY KEY,
    TipoCierre nvarchar(30) NULL,
    Estado nvarchar(50) NOT NULL,
    Motivo nvarchar(max) NULL
);
INSERT INTO @Casos (Caso, TipoCierre, Estado, Motivo)
VALUES
 (1, N'RECUPERACION', N'DOWN', N'OK confirmado: recuperacion individual.'),
 (2, N'ADMINISTRATIVO', N'WARNING', N'Tour desactivado: cierre administrativo individual.'),
 (3, N'RECUPERACION', N'WARNING', N'Recuperacion en borrado multiple.'),
 (4, N'ADMINISTRATIVO', N'DOWN', N'Paso obsoleto en borrado multiple.'),
 (5, N'RECUPERACION', N'DOWN', N'Recuperacion en borrado multiple.'),
 (6, NULL, N'WARNING', NULL);

DECLARE @Nuevas TABLE (IncidenciaId int PRIMARY KEY, NameIdentificador nvarchar(256) NOT NULL);
DECLARE @Esperadas TABLE (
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
    [NameIdentificador] [nvarchar](256) NOT NULL,
    [Entorno] [nvarchar](50) NULL,
    [TipoError] [nvarchar](max) NULL,
    [ClaseErrorIa] [nvarchar](512) NULL,
    [DescErrorIa] [nvarchar](max) NULL,
    [FechaInicioIncidenciaUtc] [datetime2](3) NOT NULL,
    [FechaLastUpdateUtc] [datetime2](3) NOT NULL,
    [FechaFinIncidenciaUtc] [datetime2](3) NULL,
    [FechaDownUtc] [datetime2](3) NULL,
    [FechaUpUtc] [datetime2](3) NULL,
    [FechaEnvioDownUtc] [datetime2](3) NULL,
    [FechaEnvioUpUtc] [datetime2](3) NULL,
    [TipoCierre] [nvarchar](30) NULL,
    [MotivoCierre] [nvarchar](max) NULL,
    [Estado] [nvarchar](50) NULL,
    [EjecucionesConsecutivas] [int] NULL,
    [EnRecuperacion] [bit] NOT NULL
);
DECLARE @Resultados TABLE (Orden int PRIMARY KEY, Prueba nvarchar(200), Resultado varchar(10));

BEGIN TRY
    SET @Fase = N'Precondiciones';
    IF OBJECT_ID(N'dbo.AlarmasActivasASM', N'U') IS NULL
       OR OBJECT_ID(N'dbo.AlarmasCerradasASM', N'U') IS NULL
       OR OBJECT_ID(N'dbo.AlarmasActivasDetalle', N'U') IS NULL
       OR OBJECT_ID(N'dbo.AlarmasActivasEventos', N'U') IS NULL
       OR OBJECT_ID(N'dbo.Clientes', N'U') IS NULL
        RAISERROR (N'Faltan tablas requeridas. Instalar primero el script actualizado.', 16, 1);

    IF NOT EXISTS (
        SELECT 1 FROM sys.triggers
        WHERE object_id = OBJECT_ID(N'dbo.TR_AlarmasActivasASM_ArchivarCierre', N'TR')
          AND parent_id = OBJECT_ID(N'dbo.AlarmasActivasASM', N'U')
          AND is_disabled = 0 AND is_instead_of_trigger = 0
    )
        RAISERROR (N'El trigger AFTER DELETE no existe o no esta habilitado.', 16, 1);

    SELECT TOP (1) @Cliente = idCliente FROM dbo.Clientes ORDER BY idCliente;
    IF @Cliente IS NULL
        RAISERROR (N'Se necesita al menos un cliente existente; la prueba no crea clientes.', 16, 1);

    BEGIN TRANSACTION;
    SET @Fase = N'Crear seis incidencias exclusivas de la prueba';
    INSERT INTO dbo.AlarmasActivasASM (
        idRobot, idTest, idPaso, idError, idCliente, idGrupTest,
        NameTest, NamePaso, NameRobot, NameIdentificador, Entorno,
        TipoError, ClaseErrorIa, DescErrorIa,
        FechaInicioIncidenciaUtc, FechaLastUpdateUtc, FechaDownUtc,
        FechaEnvioDownUtc, Estado, EjecucionesConsecutivas, EnRecuperacion
    )
    OUTPUT inserted.IncidenciaId, inserted.NameIdentificador INTO @Nuevas
    SELECT
        -2000000000, -2000000000 + c.Caso, c.Caso, 24, @Cliente, -2000000000,
        N'Tour de prueba ' + CONVERT(nvarchar(10), c.Caso),
        N'Paso de prueba ' + CONVERT(nvarchar(10), c.Caso), N'Robot de prueba',
        @Marca + N'_' + CONVERT(nvarchar(10), c.Caso), N'SELENIUM',
        @TextoLargo, N'Timeout', @TextoLargo,
        @Inicio, @Inicio,
        CASE WHEN c.Estado = N'DOWN' THEN @Inicio ELSE NULL END,
        CASE WHEN c.Estado = N'DOWN' THEN DATEADD(millisecond, 1, @Inicio) ELSE NULL END,
        c.Estado, 3, 0
    FROM @Casos c;

    IF (SELECT COUNT(*) FROM @Nuevas) <> 6
        RAISERROR (N'No se crearon las seis incidencias esperadas.', 16, 1);
    -- No sobrescribir ni borrar un historico preexistente ante una identidad desajustada.
    IF EXISTS (SELECT 1 FROM dbo.AlarmasCerradasASM h JOIN @Nuevas n ON h.IncidenciaId = n.IncidenciaId)
        RAISERROR (N'Un ID generado ya existe en cerradas; revisar la identidad del entorno.', 16, 1);

    INSERT INTO dbo.AlarmasActivasDetalle (
        IncidenciaId, idRobot, idTest, idPaso, idError, idCliente, idGrupTest,
        NameTest, NamePaso, NameRobot, NameIdentificador, Entorno,
        TipoError, ClaseErrorIa, DescErrorIa, FechaResultadoUtc,
        PathCaptura, PathVideo, PathReport, PathHar, PathLog, Browser, Movil, UrlFailed
    )
    SELECT
        a.IncidenciaId, a.idRobot, a.idTest, a.idPaso, a.idError, a.idCliente, a.idGrupTest,
        a.NameTest, a.NamePaso, a.NameRobot, a.NameIdentificador, a.Entorno,
        a.TipoError, a.ClaseErrorIa, a.DescErrorIa, @Inicio,
        N'/test/captura.png', N'/test/video.mp4', N'/test/report.html',
        N'/test/archivo.har', N'/test/log.txt', N'Chrome', NULL, N'/test/fallo'
    FROM dbo.AlarmasActivasASM a JOIN @Nuevas n ON a.IncidenciaId = n.IncidenciaId;

    -- Dos eventos con exactamente el mismo timestamp por incidencia.
    INSERT INTO dbo.AlarmasActivasEventos (IncidenciaId, FechaEventoUtc, NameEvento, DescEvento)
    SELECT n.IncidenciaId, @Inicio, N'TEST_TRIGGER', @Marca + N' evento ' + CONVERT(nvarchar(10), v.Numero)
    FROM @Nuevas n CROSS JOIN (SELECT 1 AS Numero UNION ALL SELECT 2) v;

    IF (SELECT COUNT(*) FROM dbo.AlarmasActivasDetalle d JOIN @Nuevas n ON d.IncidenciaId = n.IncidenciaId) <> 6
       OR (SELECT COUNT(*) FROM dbo.AlarmasActivasEventos e JOIN @Nuevas n ON e.IncidenciaId = n.IncidenciaId) <> 12
        RAISERROR (N'No se crearon todos los detalles/eventos de prueba.', 16, 1);

    SET @Fase = N'Preparar metadatos de cierre';
    UPDATE a
    SET TipoCierre = c.TipoCierre,
        MotivoCierre = c.Motivo + N' ' + @TextoLargo,
        FechaFinIncidenciaUtc = @Fin,
        FechaLastUpdateUtc = @Fin,
        FechaUpUtc = CASE WHEN c.TipoCierre = N'RECUPERACION' THEN @Fin ELSE NULL END,
        FechaEnvioUpUtc = NULL,
        EnRecuperacion = CASE WHEN c.TipoCierre = N'RECUPERACION' THEN 1 ELSE 0 END,
        EjecucionesConsecutivas = CASE WHEN c.TipoCierre = N'RECUPERACION' THEN 2 ELSE 3 END
    FROM dbo.AlarmasActivasASM a
    JOIN @Nuevas n ON a.IncidenciaId = n.IncidenciaId
    JOIN @Casos c ON a.NameIdentificador = @Marca + N'_' + CONVERT(nvarchar(10), c.Caso)
    WHERE c.Caso <= 5;

    -- Capturar las 27 columnas antes del DELETE, incluido el testigo abierto.
    INSERT INTO @Esperadas (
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
        a.[IncidenciaId],
        a.[idRobot],
        a.[idTest],
        a.[idPaso],
        a.[idError],
        a.[idCliente],
        a.[idGrupTest],
        a.[NameTest],
        a.[NamePaso],
        a.[NameRobot],
        a.[NameIdentificador],
        a.[Entorno],
        a.[TipoError],
        a.[ClaseErrorIa],
        a.[DescErrorIa],
        a.[FechaInicioIncidenciaUtc],
        a.[FechaLastUpdateUtc],
        a.[FechaFinIncidenciaUtc],
        a.[FechaDownUtc],
        a.[FechaUpUtc],
        a.[FechaEnvioDownUtc],
        a.[FechaEnvioUpUtc],
        a.[TipoCierre],
        a.[MotivoCierre],
        a.[Estado],
        a.[EjecucionesConsecutivas],
        a.[EnRecuperacion]
    FROM dbo.AlarmasActivasASM a JOIN @Nuevas n ON a.IncidenciaId = n.IncidenciaId;

    SET @Fase = N'Recuperacion individual';
    DELETE a FROM dbo.AlarmasActivasASM a JOIN @Nuevas n ON a.IncidenciaId = n.IncidenciaId
    WHERE n.NameIdentificador = @Marca + N'_1';
    IF (SELECT COUNT(*) FROM dbo.AlarmasCerradasASM h JOIN @Nuevas n ON h.IncidenciaId = n.IncidenciaId) <> 1
        RAISERROR (N'La recuperacion individual no archivo exactamente una incidencia.', 16, 1);
    INSERT INTO @Resultados VALUES (1, @Fase, 'OK');

    SET @Fase = N'Cierre administrativo individual';
    DELETE a FROM dbo.AlarmasActivasASM a JOIN @Nuevas n ON a.IncidenciaId = n.IncidenciaId
    WHERE n.NameIdentificador = @Marca + N'_2';
    IF (SELECT COUNT(*) FROM dbo.AlarmasCerradasASM h JOIN @Nuevas n ON h.IncidenciaId = n.IncidenciaId) <> 2
        RAISERROR (N'El cierre administrativo no incremento el historico en una incidencia.', 16, 1);
    INSERT INTO @Resultados VALUES (2, @Fase, 'OK');

    SET @Fase = N'Tres incidencias en una sola sentencia DELETE';
    DELETE a FROM dbo.AlarmasActivasASM a JOIN @Nuevas n ON a.IncidenciaId = n.IncidenciaId
    WHERE n.NameIdentificador IN (@Marca + N'_3', @Marca + N'_4', @Marca + N'_5');
    IF (SELECT COUNT(*) FROM dbo.AlarmasCerradasASM h JOIN @Nuevas n ON h.IncidenciaId = n.IncidenciaId) <> 5
        RAISERROR (N'El DELETE multiple no archivo las tres incidencias.', 16, 1);
    INSERT INTO @Resultados VALUES (3, @Fase, 'OK');

    SET @Fase = N'Limpieza de las cinco incidencias cerradas';
    IF EXISTS (SELECT 1 FROM dbo.AlarmasActivasASM a JOIN @Esperadas e ON a.IncidenciaId = e.IncidenciaId WHERE e.TipoCierre IS NOT NULL)
       OR EXISTS (SELECT 1 FROM dbo.AlarmasActivasDetalle d JOIN @Esperadas e ON d.IncidenciaId = e.IncidenciaId WHERE e.TipoCierre IS NOT NULL)
       OR EXISTS (SELECT 1 FROM dbo.AlarmasActivasEventos v JOIN @Esperadas e ON v.IncidenciaId = e.IncidenciaId WHERE e.TipoCierre IS NOT NULL)
        RAISERROR (N'Quedan activas, detalles o eventos de las incidencias cerradas.', 16, 1);
    INSERT INTO @Resultados VALUES (4, @Fase, 'OK');

    SET @Fase = N'Testigo abierto conservado';
    IF (SELECT COUNT(*) FROM dbo.AlarmasActivasASM a JOIN @Nuevas n ON a.IncidenciaId = n.IncidenciaId) <> 1
       OR (SELECT COUNT(*) FROM dbo.AlarmasActivasDetalle d JOIN @Nuevas n ON d.IncidenciaId = n.IncidenciaId) <> 1
       OR (SELECT COUNT(*) FROM dbo.AlarmasActivasEventos v JOIN @Nuevas n ON v.IncidenciaId = n.IncidenciaId) <> 2
       OR EXISTS (SELECT 1 FROM dbo.AlarmasCerradasASM h WHERE h.NameIdentificador = @Marca + N'_6')
        RAISERROR (N'El cierre altero indebidamente la incidencia testigo o sus hijos.', 16, 1);
    INSERT INTO @Resultados VALUES (5, @Fase, 'OK');

    SET @Fase = N'Comparar las 27 columnas archivadas y el testigo';
    -- Comparacion binaria de textos y de longitud, incluyendo nvarchar(max).
    IF EXISTS (
        SELECT
            e.[IncidenciaId],
            e.[idRobot],
            e.[idTest],
            e.[idPaso],
            e.[idError],
            e.[idCliente],
            e.[idGrupTest],
            CONVERT(varbinary(max), e.[NameTest]),
            DATALENGTH(e.[NameTest]),
            CONVERT(varbinary(max), e.[NamePaso]),
            DATALENGTH(e.[NamePaso]),
            CONVERT(varbinary(max), e.[NameRobot]),
            DATALENGTH(e.[NameRobot]),
            CONVERT(varbinary(max), e.[NameIdentificador]),
            DATALENGTH(e.[NameIdentificador]),
            CONVERT(varbinary(max), e.[Entorno]),
            DATALENGTH(e.[Entorno]),
            CONVERT(varbinary(max), e.[TipoError]),
            DATALENGTH(e.[TipoError]),
            CONVERT(varbinary(max), e.[ClaseErrorIa]),
            DATALENGTH(e.[ClaseErrorIa]),
            CONVERT(varbinary(max), e.[DescErrorIa]),
            DATALENGTH(e.[DescErrorIa]),
            e.[FechaInicioIncidenciaUtc],
            e.[FechaLastUpdateUtc],
            e.[FechaFinIncidenciaUtc],
            e.[FechaDownUtc],
            e.[FechaUpUtc],
            e.[FechaEnvioDownUtc],
            e.[FechaEnvioUpUtc],
            CONVERT(varbinary(max), e.[TipoCierre]),
            DATALENGTH(e.[TipoCierre]),
            CONVERT(varbinary(max), e.[MotivoCierre]),
            DATALENGTH(e.[MotivoCierre]),
            CONVERT(varbinary(max), e.[Estado]),
            DATALENGTH(e.[Estado]),
            e.[EjecucionesConsecutivas],
            e.[EnRecuperacion]
        FROM @Esperadas e
        EXCEPT
        SELECT
            r.[IncidenciaId],
            r.[idRobot],
            r.[idTest],
            r.[idPaso],
            r.[idError],
            r.[idCliente],
            r.[idGrupTest],
            CONVERT(varbinary(max), r.[NameTest]),
            DATALENGTH(r.[NameTest]),
            CONVERT(varbinary(max), r.[NamePaso]),
            DATALENGTH(r.[NamePaso]),
            CONVERT(varbinary(max), r.[NameRobot]),
            DATALENGTH(r.[NameRobot]),
            CONVERT(varbinary(max), r.[NameIdentificador]),
            DATALENGTH(r.[NameIdentificador]),
            CONVERT(varbinary(max), r.[Entorno]),
            DATALENGTH(r.[Entorno]),
            CONVERT(varbinary(max), r.[TipoError]),
            DATALENGTH(r.[TipoError]),
            CONVERT(varbinary(max), r.[ClaseErrorIa]),
            DATALENGTH(r.[ClaseErrorIa]),
            CONVERT(varbinary(max), r.[DescErrorIa]),
            DATALENGTH(r.[DescErrorIa]),
            r.[FechaInicioIncidenciaUtc],
            r.[FechaLastUpdateUtc],
            r.[FechaFinIncidenciaUtc],
            r.[FechaDownUtc],
            r.[FechaUpUtc],
            r.[FechaEnvioDownUtc],
            r.[FechaEnvioUpUtc],
            CONVERT(varbinary(max), r.[TipoCierre]),
            DATALENGTH(r.[TipoCierre]),
            CONVERT(varbinary(max), r.[MotivoCierre]),
            DATALENGTH(r.[MotivoCierre]),
            CONVERT(varbinary(max), r.[Estado]),
            DATALENGTH(r.[Estado]),
            r.[EjecucionesConsecutivas],
            r.[EnRecuperacion]
        FROM (
            SELECT a.* FROM dbo.AlarmasActivasASM a JOIN @Nuevas n ON a.IncidenciaId = n.IncidenciaId
            UNION ALL
            SELECT h.* FROM dbo.AlarmasCerradasASM h JOIN @Nuevas n ON h.IncidenciaId = n.IncidenciaId
        ) r
    )
        RAISERROR (N'El archivado o el testigo perdieron datos, fechas, indicadores o textos.', 16, 1);
    INSERT INTO @Resultados VALUES (6, @Fase, 'OK');

    SET @Fase = N'ROLLBACK final';
    ROLLBACK TRANSACTION;
    IF @@TRANCOUNT <> 0
        RAISERROR (N'Quedo una transaccion abierta tras el ROLLBACK.', 16, 1);

    IF EXISTS (SELECT 1 FROM dbo.AlarmasActivasASM WHERE LEFT(NameIdentificador, LEN(@Marca) + 1) = @Marca + N'_')
       OR EXISTS (SELECT 1 FROM dbo.AlarmasCerradasASM WHERE LEFT(NameIdentificador, LEN(@Marca) + 1) = @Marca + N'_')
       OR EXISTS (SELECT 1 FROM dbo.AlarmasActivasDetalle WHERE LEFT(NameIdentificador, LEN(@Marca) + 1) = @Marca + N'_')
       OR EXISTS (SELECT 1 FROM dbo.AlarmasActivasEventos WHERE LEFT(DescEvento, LEN(@Marca)) = @Marca)
        RAISERROR (N'La verificacion posterior detecto filas de prueba remanentes.', 16, 1);

    INSERT INTO @Resultados VALUES (7, N'ROLLBACK confirmado: sin filas de prueba', 'OK');
    SELECT Orden, Prueba, Resultado FROM @Resultados ORDER BY Orden;
    SELECT N'PRUEBAS CORRECTAS: transaccion revertida.' AS Resumen,
           @Marca AS IdentificadorPrueba, @@TRANCOUNT AS TransaccionesAbiertas;
END TRY
BEGIN CATCH
    DECLARE @Error nvarchar(4000);
    DECLARE @NumeroError int;
    SET @Error = ERROR_MESSAGE();
    SET @NumeroError = ERROR_NUMBER();
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    SELECT N'ERROR: prueba interrumpida; transaccion revertida si seguia abierta.' AS Resultado,
           @Fase AS Fase, @NumeroError AS NumeroError, @Error AS Detalle,
           @@TRANCOUNT AS TransaccionesAbiertas;
    RAISERROR (N'Prueba fallida en "%s": %s', 16, 1, @Fase, @Error);
END CATCH;
