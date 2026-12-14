package net.nextret.alarmas.asm.exportacion.sql;

import java.io.IOException;

/** Preflight de solo lectura, emitido antes de compilar/ejecutar la carga dinamica. */
final class EsquemaCargaSql {
    interface Salida { void linea(String sql) throws IOException; }
    private EsquemaCargaSql() {}
    static void escribir(Salida salida) throws IOException {
        salida.linea("DECLARE @Esperadas TABLE(Tabla sysname, Columna sysname, Tipo sysname, Longitud int, Escala int, Nulable bit, Identidad bit);");
        for (String tabla : new String[]{"AlarmasActivasASM", "AlarmasCerradasASM", "AlarmasActivasDetalle"}) {
            campo(salida, tabla, "IncidenciaId", "int", 4, 0, false, tabla.equals("AlarmasActivasASM"));
            for (String columna : new String[]{"idRobot", "idTest", "idPaso", "idError", "idCliente", "idGrupTest"}) campo(salida, tabla, columna, "int", 4, 0, false, false);
            for (String columna : new String[]{"NameTest", "NamePaso", "NameRobot"}) campo(salida, tabla, columna, "nvarchar", 1024, 0, false, false);
            campo(salida, tabla, "NameIdentificador", "nvarchar", 512, 0, false, false);
            campo(salida, tabla, "Entorno", "nvarchar", 100, 0, true, false);
            campo(salida, tabla, "TipoError", "nvarchar", -1, 0, true, false);
            campo(salida, tabla, "ClaseErrorIa", "nvarchar", 1024, 0, true, false);
            campo(salida, tabla, "DescErrorIa", "nvarchar", -1, 0, true, false);
        }
        for (String tabla : new String[]{"AlarmasActivasASM", "AlarmasCerradasASM"}) {
            for (String columna : new String[]{"FechaInicioIncidenciaUtc", "FechaLastUpdateUtc", "FechaFinIncidenciaUtc", "FechaDownUtc", "FechaUpUtc", "FechaEnvioDownUtc", "FechaEnvioUpUtc"})
                campo(salida, tabla, columna, "datetime2", 0, 3, !(columna.equals("FechaInicioIncidenciaUtc") || columna.equals("FechaLastUpdateUtc")), false);
            campo(salida, tabla, "TipoCierre", "nvarchar", 60, 0, true, false);
            campo(salida, tabla, "MotivoCierre", "nvarchar", -1, 0, true, false);
            campo(salida, tabla, "Estado", "nvarchar", 100, 0, true, false);
            campo(salida, tabla, "EjecucionesConsecutivas", "int", 4, 0, true, false);
            campo(salida, tabla, "EnRecuperacion", "bit", 1, 0, false, false);
        }
        campo(salida, "AlarmasActivasDetalle", "FechaResultadoUtc", "datetime2", 0, 3, true, false);
        for (String columna : new String[]{"PathCaptura", "PathVideo", "PathReport", "PathHar", "PathLog", "UrlFailed"}) campo(salida, "AlarmasActivasDetalle", columna, "nvarchar", -1, 0, true, false);
        for (String columna : new String[]{"Browser", "Movil"}) campo(salida, "AlarmasActivasDetalle", columna, "nvarchar", 100, 0, true, false);
        campo(salida, "AlarmasActivasEventos", "EventoId", "int", 4, 0, false, true);
        campo(salida, "AlarmasActivasEventos", "IncidenciaId", "int", 4, 0, false, false);
        campo(salida, "AlarmasActivasEventos", "FechaEventoUtc", "datetime2", 0, 3, false, false);
        campo(salida, "AlarmasActivasEventos", "NameEvento", "nvarchar", 100, 0, true, false);
        campo(salida, "AlarmasActivasEventos", "DescEvento", "nvarchar", -1, 0, true, false);
        campo(salida, "AlarmasLecturaProgreso", "FuenteClave", "nvarchar", 256, 0, false, false);
        for (String columna : new String[]{"VentanaHastaUtc", "UltimoResultadoObservadoUtc", "FechaActualizacionUtc"})
            campo(salida, "AlarmasLecturaProgreso", columna, "datetime2", 0, 3, !columna.equals("FechaActualizacionUtc"), false);
        campo(salida, "AlarmasResultadosProcesados", "DocumentoHash", "binary", 32, 0, false, false);
        campo(salida, "AlarmasResultadosProcesados", "FuenteClave", "nvarchar", 256, 0, false, false);
        for (String columna : new String[]{"IndiceElastic", "DocumentoElastic"}) campo(salida, "AlarmasResultadosProcesados", columna, "nvarchar", 1024, 0, false, false);
        for (String columna : new String[]{"idCliente", "idTest", "idPaso"}) campo(salida, "AlarmasResultadosProcesados", columna, "int", 4, 0, false, false);
        campo(salida, "AlarmasResultadosProcesados", "Entorno", "nvarchar", 100, 0, false, false);
        for (String columna : new String[]{"FechaResultadoUtc", "FechaProcesoUtc"}) campo(salida, "AlarmasResultadosProcesados", columna, "datetime2", 0, 3, false, false);
        campo(salida, "AlarmasResultadosProcesados", "EstadoProceso", "varchar", 20, 0, false, false);
        salida.linea("IF EXISTS (SELECT 1 FROM @Esperadas e LEFT JOIN sys.tables t ON t.schema_id=SCHEMA_ID(N'dbo') AND t.name=e.Tabla LEFT JOIN sys.columns c ON c.object_id=t.object_id AND c.name=e.Columna LEFT JOIN sys.types y ON y.user_type_id=c.user_type_id WHERE c.column_id IS NULL OR y.name<>e.Tipo OR c.is_identity<>e.Identidad OR (e.Nulable=1 AND c.is_nullable=0) OR (e.Tipo=N'datetime2' AND c.scale<>e.Escala) OR (e.Tipo<>N'datetime2' AND ((e.Longitud=-1 AND c.max_length<>-1) OR (e.Longitud<>-1 AND c.max_length<>-1 AND c.max_length<e.Longitud)))) RAISERROR(N'El esquema de alarmas es incompatible; no se modifico automaticamente.',16,1);");
        salida.linea("DECLARE @Claves TABLE(Tabla sysname, Columna sysname);");
        for (String tabla : new String[]{"AlarmasActivasASM", "AlarmasActivasDetalle", "AlarmasActivasEventos", "AlarmasCerradasASM", "AlarmasLecturaProgreso", "AlarmasResultadosProcesados"}) {
            String pk = tabla.equals("AlarmasActivasEventos") ? "EventoId" : tabla.equals("AlarmasLecturaProgreso") ? "FuenteClave" : tabla.equals("AlarmasResultadosProcesados") ? "DocumentoHash" : "IncidenciaId";
            salida.linea("INSERT INTO @Claves VALUES(N'" + tabla + "',N'" + pk + "');");
        }
        salida.linea("IF EXISTS (SELECT 1 FROM @Claves e WHERE NOT EXISTS (SELECT 1 FROM sys.indexes i JOIN sys.tables t ON t.object_id=i.object_id JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE t.schema_id=SCHEMA_ID(N'dbo') AND t.name=e.Tabla AND i.is_primary_key=1 AND k.key_ordinal=1 AND c.name=e.Columna AND NOT EXISTS (SELECT 1 FROM sys.index_columns otro WHERE otro.object_id=i.object_id AND otro.index_id=i.index_id AND otro.key_ordinal>1))) RAISERROR(N'Clave primaria incompatible en las tablas de carga.',16,1);");
        salida.linea("IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.Clientes') AND name=N'idCliente' AND system_type_id=56) OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.Clientes') AND name=N'IndexElasticCliente' AND system_type_id IN (167,231)) RAISERROR(N'Falta el catalogo dbo.Clientes compatible.',16,1);");
        salida.linea("IF NOT EXISTS (SELECT 1 FROM sys.triggers r WHERE r.object_id=OBJECT_ID(N'dbo.TR_AlarmasActivasASM_ArchivarCierre') AND r.parent_id=OBJECT_ID(N'dbo.AlarmasActivasASM') AND r.is_disabled=0 AND r.is_instead_of_trigger=0 AND EXISTS(SELECT 1 FROM sys.trigger_events e WHERE e.object_id=r.object_id AND e.type_desc=N'DELETE') AND NOT EXISTS(SELECT 1 FROM sys.trigger_events e WHERE e.object_id=r.object_id AND e.type_desc<>N'DELETE')) RAISERROR(N'Falta el trigger AFTER DELETE de archivo habilitado.',16,1);");
        salida.linea("IF EXISTS (SELECT 1 FROM sys.triggers r JOIN sys.tables t ON t.object_id=r.parent_id JOIN @Claves k ON k.Tabla=t.name WHERE t.schema_id=SCHEMA_ID(N'dbo') AND r.is_disabled=0 AND r.object_id<>OBJECT_ID(N'dbo.TR_AlarmasActivasASM_ArchivarCierre')) RAISERROR(N'Hay triggers adicionales habilitados en las tablas de carga; revisar antes de importar.',16,1);");
        salida.linea("IF EXISTS (SELECT 1 FROM sys.foreign_keys f WHERE f.referenced_object_id=OBJECT_ID(N'dbo.AlarmasActivasASM') AND f.parent_object_id NOT IN (OBJECT_ID(N'dbo.AlarmasActivasDetalle'),OBJECT_ID(N'dbo.AlarmasActivasEventos')) AND f.is_disabled=0) RAISERROR(N'Existen referencias adicionales a activas; revisar antes de cerrar incidencias.',16,1);");
    }
    private static void campo(Salida s, String tabla, String columna, String tipo, int longitud, int escala, boolean nulable, boolean identidad) throws IOException {
        s.linea("INSERT INTO @Esperadas VALUES(N'" + tabla + "',N'" + columna + "',N'" + tipo + "'," + longitud + "," + escala + "," + (nulable ? 1 : 0) + "," + (identidad ? 1 : 0) + ");");
    }
}
