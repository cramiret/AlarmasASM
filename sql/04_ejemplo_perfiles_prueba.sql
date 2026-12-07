/* Alarmas ASM v0.1 - ejemplo SQL Server 2008 R2.
   Crea DOS perfiles NUEVOS: 1 Webhook y 3 Email, para dos tours de prueba
   del mismo cliente. NO actualiza ni borra perfiles/asignaciones/configuraciones.

   Completar IDs reales. Primera ejecucion con @Guardar=0: ROLLBACK.
   Tras revisar, cambiar a @Guardar=1 para conservar los registros nuevos.
   @PermitirEnvios=0 crea perfiles restringidos; cambiar a 1 solo para habilitar
   expresamente estos NUEVOS perfiles (y notifications.enabled=true en el JAR).
   El script no realiza envios de red ni crea alarmas.
   Requiere dbo.Clientes y las tres tablas del ultimo script de esquema.
   No verifica el catalogo externo de tours: usar IDs de prueba autorizados.
*/
USE [UserManagement];
GO
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF @@TRANCOUNT <> 0
BEGIN
    RAISERROR (N'Ejecutar en una ventana sin transacciones abiertas.',16,1);
    RETURN;
END;

DECLARE @IdCliente int;
DECLARE @IdTestWebhook int;
DECLARE @IdTestEmail int;
DECLARE @Guardar bit;
DECLARE @PermitirEnvios bit;
DECLARE @ToleranciaDown int;
DECLARE @ToleranciaUp int;
DECLARE @PerfilWebhook int;
DECLARE @PerfilEmail int;
DECLARE @Ahora datetime2(3);
DECLARE @CatalogoWebhook nvarchar(max);
DECLARE @CatalogoEmail nvarchar(max);

-- COMPLETAR: no se asume un cliente o tour por defecto.
SET @IdCliente = NULL;
SET @IdTestWebhook = NULL;
SET @IdTestEmail = NULL;
SET @Guardar = 0;
SET @PermitirEnvios = 0;
-- Solo se usan si el tour NO tiene todavia fila en AlarmasTestConfig.
SET @ToleranciaDown = 2;
SET @ToleranciaUp = 1;
SET @Ahora = SYSUTCDATETIME();

-- Sustituir los destinos .invalid por destinos reales de pruebas.
-- Guardar referencias a variables de entorno, nunca tokens o passwords.
SET @CatalogoWebhook = N'{
  "url": "https://destino.example.invalid/alertas",
  "authorizationEnv": "ASM_WEBHOOK_AUTHORIZATION"
}';
-- Para webhook sin autenticacion, quitar authorizationEnv del JSON.
SET @CatalogoEmail = N'{
  "smtpHost": "smtp.example.invalid",
  "smtpPort": 587,
  "tls": "STARTTLS",
  "auth": true,
  "usernameEnv": "ASM_SMTP_USER",
  "passwordEnv": "ASM_SMTP_PASSWORD",
  "from": "alarmas@example.invalid",
  "to": ["operacion@example.invalid"],
  "subjectPrefix": "Alarmas ASM PRUEBAS"
}';

IF @IdCliente IS NULL OR @IdTestWebhook IS NULL OR @IdTestEmail IS NULL
   OR @IdCliente < 1 OR @IdTestWebhook < 1 OR @IdTestEmail < 1
BEGIN
    RAISERROR (N'Completar IdCliente y los dos IDs de tours de prueba con valores positivos.',16,1);
    RETURN;
END;
IF @IdTestWebhook = @IdTestEmail
BEGIN
    RAISERROR (N'Usar dos tours distintos: solo se permite un perfil por tour y cliente.',16,1);
    RETURN;
END;
IF @ToleranciaDown < 1 OR @ToleranciaUp < 1 OR @ToleranciaDown IS NULL OR @ToleranciaUp IS NULL
BEGIN
    RAISERROR (N'Las tolerancias de prueba deben ser mayores o iguales a uno.',16,1);
    RETURN;
END;

BEGIN TRY
    BEGIN TRANSACTION;
    IF NOT EXISTS (SELECT 1 FROM dbo.Clientes WHERE idCliente=@IdCliente)
        RAISERROR (N'El cliente no existe en dbo.Clientes; este script no crea clientes.',16,1);

    -- No reemplazar asignaciones existentes, ni siquiera si apuntan al mismo canal.
    IF EXISTS (
        SELECT 1 FROM dbo.AlarmasTestPerfil WITH (UPDLOCK,HOLDLOCK)
        WHERE idCliente=@IdCliente AND idTest IN (@IdTestWebhook,@IdTestEmail)
    )
        RAISERROR (N'Un tour ya tiene perfil asignado. No se modifico la asignacion existente: elegir otros tours de prueba.',16,1);

    -- Conservar exactamente las tolerancias y fechas de cualquier config existente.
    INSERT INTO dbo.AlarmasTestConfig
        (idTest,idCliente,FechaCreacionUtc,FechaUpdateUtc,ToleranciaDown,ToleranciaUp)
    SELECT t.idTest,@IdCliente,@Ahora,NULL,@ToleranciaDown,@ToleranciaUp
    FROM (SELECT @IdTestWebhook AS idTest UNION ALL SELECT @IdTestEmail) AS t
    WHERE NOT EXISTS (
        SELECT 1 FROM dbo.AlarmasTestConfig AS c WITH (UPDLOCK,HOLDLOCK)
        WHERE c.idTest=t.idTest AND c.idCliente=@IdCliente
    );

    INSERT INTO dbo.AlarmasPerfilEnvio
        (idCliente,FechaCreacionUtc,FechaUpdateUtc,TipoEnvio,CatalogoEnvio,EnvioRestringido)
    VALUES (@IdCliente,@Ahora,NULL,1,@CatalogoWebhook,CASE WHEN @PermitirEnvios=1 THEN 0 ELSE 1 END);
    SET @PerfilWebhook = CONVERT(int,SCOPE_IDENTITY());

    INSERT INTO dbo.AlarmasPerfilEnvio
        (idCliente,FechaCreacionUtc,FechaUpdateUtc,TipoEnvio,CatalogoEnvio,EnvioRestringido)
    VALUES (@IdCliente,@Ahora,NULL,3,@CatalogoEmail,CASE WHEN @PermitirEnvios=1 THEN 0 ELSE 1 END);
    SET @PerfilEmail = CONVERT(int,SCOPE_IDENTITY());

    INSERT INTO dbo.AlarmasTestPerfil (idTest,idCliente,idPerfil,FechaCreacionUtc,FechaUpdateUtc)
    VALUES (@IdTestWebhook,@IdCliente,@PerfilWebhook,@Ahora,NULL),
           (@IdTestEmail,@IdCliente,@PerfilEmail,@Ahora,NULL);

    SELECT t.idCliente,t.idTest,p.idPerfil,p.TipoEnvio,p.EnvioRestringido,
           c.ToleranciaDown,c.ToleranciaUp,
           CASE WHEN @Guardar=1 THEN N'ALTA A CONSERVAR' ELSE N'SIMULACION: SE REVERTIRA' END AS Resultado
    FROM dbo.AlarmasTestPerfil t
    JOIN dbo.AlarmasPerfilEnvio p ON p.idPerfil=t.idPerfil AND p.idCliente=t.idCliente
    JOIN dbo.AlarmasTestConfig c ON c.idTest=t.idTest AND c.idCliente=t.idCliente
    WHERE t.idCliente=@IdCliente AND t.idTest IN (@IdTestWebhook,@IdTestEmail);

    IF @Guardar=1
    BEGIN
        COMMIT TRANSACTION;
        SELECT N'Guardado: dos perfiles nuevos y dos asignaciones nuevas. No se modificaron perfiles previos.' AS Resultado;
    END
    ELSE
    BEGIN
        ROLLBACK TRANSACTION;
        SELECT N'Simulacion revertida: sin filas nuevas. Los contadores IDENTITY pueden haber avanzado.' AS Resultado;
    END;
END TRY
BEGIN CATCH
    DECLARE @Error nvarchar(4000);
    SET @Error=ERROR_MESSAGE();
    IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
    RAISERROR (N'%s',16,1,@Error);
END CATCH;
GO
