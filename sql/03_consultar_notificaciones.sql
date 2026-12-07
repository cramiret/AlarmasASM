USE [UserManagement]
GO
-- Estado de los mensajes y datos necesarios para diagnosticar entregas.
SELECT OrdenEnvio,NotificacionId,IncidenciaId,idCliente,idPerfil,TipoEvento,Canal,
       Estado,Intentos,MaxIntentos,FechaCreacionUtc,FechaAceptacionUtc,
       ProximoIntentoUtc,UltimoError
FROM dbo.AlarmasNotificacionesASM ORDER BY OrdenEnvio DESC;

SELECT i.IntentoId,i.NotificacionId,i.NumeroIntento,i.FechaInicioUtc,i.FechaFinUtc,
       i.Estado,i.CodigoRespuesta,i.CodigoError
FROM dbo.AlarmasNotificacionIntentosASM i ORDER BY i.IntentoId DESC;

-- Perfiles definidos: 1 Webhook, 2 Tivoli (no implementado), 3 Email.
SELECT p.idCliente,t.idTest,p.idPerfil,p.TipoEnvio,p.EnvioRestringido
FROM dbo.AlarmasTestPerfil t
JOIN dbo.AlarmasPerfilEnvio p ON p.idPerfil=t.idPerfil AND p.idCliente=t.idCliente;
