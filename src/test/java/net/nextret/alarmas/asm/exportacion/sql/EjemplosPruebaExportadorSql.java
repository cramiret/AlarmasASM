package net.nextret.alarmas.asm.exportacion.sql;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import net.nextret.alarmas.asm.exportacion.sql.ExportadorScriptsSql.Resultado;

/** Entrega fixtures sinteticos y una prueba funcional para ejecutar en SQL Server con ROLLBACK. */
final class EjemplosPruebaExportadorSql {
    private EjemplosPruebaExportadorSql() {}
    static void escribir(Path carpeta, Resultado inicial, Resultado continuacion) throws Exception {
        Files.createDirectories(carpeta);
        Files.copy(inicial.getArchivo(), carpeta.resolve("01-carga-inicial-prueba.sql"), StandardCopyOption.REPLACE_EXISTING);
        Files.copy(continuacion.getArchivo(), carpeta.resolve("02-carga-continuacion-prueba.sql"), StandardCopyOption.REPLACE_EXISTING);
        Path prueba = carpeta.resolve("scriptTestingExportador.sql");
        try (Writer writer = new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(prueba), StandardCharsets.UTF_16LE))) {
            writer.write('\uFEFF');
            EsquemaCargaSql.Salida exterior = linea -> { writer.write(linea); writer.write("\r\n"); };
            exterior.linea("-- Prueba autocontenida; ejecutar completa en una consulta nueva de SSMS.");
            exterior.linea("-- Datos sinteticos, sin notificaciones. ROLLBACK de las filas; IDENTITY puede avanzar.");
            exterior.linea("USE [UserManagement];"); exterior.linea("GO");
            exterior.linea("IF DB_NAME() COLLATE Latin1_General_BIN2<>N'UserManagement' COLLATE Latin1_General_BIN2 BEGIN RAISERROR(N'La prueba requiere UserManagement como base actual.',16,1); RETURN; END;");
            exterior.linea("SET NOCOUNT ON; SET XACT_ABORT ON; SET IMPLICIT_TRANSACTIONS OFF;");
            exterior.linea("IF @@TRANCOUNT<>0 BEGIN RAISERROR(N'Ejecutar sin otra transaccion abierta.',16,1); RETURN; END;");
            exterior.linea("SELECT DB_NAME() AS BaseActual,@@SERVERNAME AS Servidor,CONVERT(nvarchar(128),SERVERPROPERTY('ProductVersion')) AS VersionMotor,ORIGINAL_LOGIN() AS LoginSql;");
            exterior.linea("DECLARE @Prueba nvarchar(max); SET @Prueba=CAST(N'' AS nvarchar(max));");
            // Todo el programa de prueba se compila a otro nivel: el CATCH exterior
            // puede revertir una transaccion propia incluso ante recompilacion fallida.
            EsquemaCargaSql.Salida s = linea -> exterior.linea("SET @Prueba=@Prueba+" + LiteralesSql.valor(linea + "\r\n") + ";");
            s.linea("-- Prueba sintetica: inicial, repeticion, cierre, repeticion y archivo antiguo despues del reciente.");
            s.linea("-- Requiere el esquema actual, Clientes 1 / itnow-asm. Siempre termina con ROLLBACK.");
            s.linea("-- No deja filas de prueba. Los IDENTITY pueden avanzar incluso con ROLLBACK.");
            s.linea("SET NOCOUNT ON; SET XACT_ABORT ON; SET IMPLICIT_TRANSACTIONS OFF;");
            s.linea("IF @@TRANCOUNT<>0 BEGIN RAISERROR(N'Ejecutar sin otra transaccion abierta.',16,1); RETURN; END;");
            s.linea("DECLARE @Fase nvarchar(100); SET @Fase=N'00_VALIDAR_ESQUEMA';");
            s.linea("BEGIN TRY"); s.linea("BEGIN TRANSACTION;"); EsquemaCargaSql.escribir(s);
            String tours = "idCliente=1 AND Entorno=N'MASM' AND idTest IN (" + ExportadorScriptsSqlTests.TOUR_A + "," + ExportadorScriptsSqlTests.TOUR_B + "," + ExportadorScriptsSqlTests.TOUR_SANO + ")";
            String fuente = LiteralesSql.valor(ExportadorScriptsSqlTests.FUENTE);
            s.linea("IF EXISTS (SELECT 1 FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave=" + fuente + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE " + tours + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasCerradasASM WHERE " + tours + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasDetalle WHERE " + tours + ") RAISERROR(N'Ya existen datos para la fuente o tours reservados de prueba; no se sobrescribiran.',16,1);");
            s.linea("DECLARE @Carga nvarchar(max), @IdA int, @IdB int, @FechaA datetime2(3), @FechaB datetime2(3), @ProgresoA datetime2(3), @ProgresoB datetime2(3);");
            s.linea("SET @Fase=N'01_CARGA_INICIAL';"); ejecutar(s, inicial.getArchivo());
            s.linea("SELECT @IdA=IncidenciaId,@FechaA=FechaLastUpdateUtc FROM dbo.AlarmasActivasASM WHERE idCliente=1 AND Entorno=N'MASM' AND idTest=" + ExportadorScriptsSqlTests.TOUR_A + ";");
            s.linea("IF @IdA IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdA AND Estado=N'DOWN' AND EjecucionesConsecutivas=2 AND NamePaso=N'Paso 5 - Undefined') RAISERROR(N'Fallo: apertura DOWN/contador/nombre.',16,1);");
            s.linea("IF (SELECT COUNT(*) FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@IdA)<>2 OR (SELECT COUNT(*) FROM dbo.AlarmasActivasDetalle WHERE IncidenciaId=@IdA)<>1 RAISERROR(N'Fallo: hijos de la activa inicial.',16,1);");
            s.linea("SELECT @ProgresoA=FechaActualizacionUtc FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave=" + fuente + ";");
            s.linea("SET @Fase=N'02_REPETIR_INICIAL'; WAITFOR DELAY '00:00:00.020';"); ejecutar(s, inicial.getArchivo());
            s.linea("IF (SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + ")<>2 OR (SELECT COUNT(*) FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@IdA)<>2 OR NOT EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdA AND FechaLastUpdateUtc=@FechaA AND EjecucionesConsecutivas=2) RAISERROR(N'Fallo: repetir la carga inicial duplico o modifico datos.',16,1);");
            s.linea("IF NOT EXISTS(SELECT 1 FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave=" + fuente + " AND FechaActualizacionUtc=@ProgresoA) RAISERROR(N'Fallo: repeticion modifico el progreso.',16,1);");
            s.linea("SET @Fase=N'03_CIERRE_Y_CONTINUACION';"); ejecutar(s, continuacion.getArchivo());
            s.linea("IF EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdA) OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasDetalle WHERE IncidenciaId=@IdA) OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@IdA) RAISERROR(N'Fallo: quedan registros activos de la recuperada.',16,1);");
            s.linea("IF (SELECT COUNT(*) FROM dbo.AlarmasCerradasASM WHERE IncidenciaId=@IdA AND TipoCierre=N'RECUPERACION' AND FechaFinIncidenciaUtc=CONVERT(datetime2(3),N'2026-12-14T00:10:01.000',126) AND FechaEnvioDownUtc=CONVERT(datetime2(3),N'2026-12-14T00:10:02.000',126) AND FechaEnvioUpUtc=CONVERT(datetime2(3),N'2026-12-14T00:10:03.000',126))<>1 RAISERROR(N'Fallo: trigger, identidad o fechas de la cerrada.',16,1);");
            s.linea("SELECT @IdB=IncidenciaId FROM dbo.AlarmasActivasASM WHERE idCliente=1 AND Entorno=N'MASM' AND idTest=" + ExportadorScriptsSqlTests.TOUR_B + ";");
            s.linea("IF (SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + " AND EstadoProceso='SIN_INCIDENCIA')<>1 OR (SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + " AND EstadoProceso='TARDIO')<>1 OR (SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + " AND EstadoProceso='AMBIGUO')<>1 OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE idCliente=1 AND idTest=" + ExportadorScriptsSqlTests.TOUR_SANO + ") RAISERROR(N'Fallo: recibos sanos/ignorados generaron estados incorrectos.',16,1);");
            s.linea("IF @IdB IS NULL OR @IdB=@IdA OR NOT EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdB AND Estado=N'WARNING' AND EjecucionesConsecutivas=1) OR (SELECT COUNT(*) FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@IdB)<>1 RAISERROR(N'Fallo: nueva incidencia o asociacion de eventos.',16,1);");
            s.linea("SELECT @FechaB=FechaLastUpdateUtc FROM dbo.AlarmasCerradasASM WHERE IncidenciaId=@IdA;");
            s.linea("SELECT @ProgresoB=FechaActualizacionUtc FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave=" + fuente + ";");
            s.linea("SET @Fase=N'04_REPETIR_CONTINUACION'; WAITFOR DELAY '00:00:00.020';"); ejecutar(s, continuacion.getArchivo());
            s.linea("IF (SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + ")<>7 OR (SELECT COUNT(*) FROM dbo.AlarmasCerradasASM WHERE IncidenciaId=@IdA)<>1 OR NOT EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdB AND Estado=N'WARNING' AND EjecucionesConsecutivas=1) OR (SELECT COUNT(*) FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@IdB)<>1 RAISERROR(N'Fallo: repetir continuacion modifico datos.',16,1);");
            s.linea("SET @Fase=N'05_ARCHIVO_ANTIGUO';"); ejecutar(s, inicial.getArchivo());
            s.linea("IF (SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + ")<>7 OR (SELECT COUNT(*) FROM dbo.AlarmasCerradasASM WHERE IncidenciaId=@IdA)<>1 OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdA) OR (SELECT COUNT(*) FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@IdB)<>1 RAISERROR(N'Fallo: relectura acumulativa duplico o reabrio incidencias.',16,1);");
            s.linea("IF NOT EXISTS(SELECT 1 FROM dbo.AlarmasCerradasASM WHERE IncidenciaId=@IdA AND FechaLastUpdateUtc=@FechaB) OR NOT EXISTS(SELECT 1 FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave=" + fuente + " AND VentanaHastaUtc=CONVERT(datetime2(3),N'2026-12-14T01:00:00.000',126) AND FechaActualizacionUtc=@ProgresoB) RAISERROR(N'Fallo: archivo antiguo modifico fechas o retrocedio el progreso.',16,1);");
            s.linea("SELECT N'OK: repeticion, cierre por trigger y archivo antiguo sin duplicados' AS ResultadoPrueba,@IdA AS IdSqlArchivado,@IdB AS IdSqlActivo;");
            s.linea("SELECT N'01_CARGA_INICIAL' AS Prueba,N'OK' AS Resultado UNION ALL SELECT N'02_REPETIR_INICIAL',N'OK' UNION ALL SELECT N'03_CIERRE_Y_CONTINUACION',N'OK' UNION ALL SELECT N'04_REPETIR_CONTINUACION',N'OK' UNION ALL SELECT N'05_ARCHIVO_ANTIGUO',N'OK';");
            s.linea("SELECT " + fuente + " AS FuentePrueba,(SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + ") AS RecibosEsperados7,(SELECT COUNT(*) FROM dbo.AlarmasActivasASM WHERE " + tours + ") AS ActivasEsperadas1,(SELECT COUNT(*) FROM dbo.AlarmasCerradasASM WHERE " + tours + ") AS CerradasEsperadas1;");
            s.linea("SET @Fase=N'06_REVERTIR_Y_COMPROBAR'; ROLLBACK TRANSACTION;");
            s.linea("IF EXISTS(SELECT 1 FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave=" + fuente + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave=" + fuente + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE " + tours + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasCerradasASM WHERE " + tours + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasDetalle WHERE " + tours + ") OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasEventos WHERE IncidenciaId IN (@IdA,@IdB)) RAISERROR(N'Fallo: quedaron filas despues del ROLLBACK.',16,1);");
            s.linea("SELECT N'REVERTIDA: no quedan filas de prueba' AS ResultadoFinal;");
            s.linea("END TRY BEGIN CATCH DECLARE @Error nvarchar(4000); SET @Error=LEFT(COALESCE(@Fase,N'PRUEBA')+N': '+ERROR_MESSAGE(),4000); IF XACT_STATE()<>0 ROLLBACK TRANSACTION; RAISERROR(N'%s',16,1,@Error); END CATCH;");
            exterior.linea("BEGIN TRY");
            exterior.linea(" EXEC sys.sp_executesql @Prueba;");
            exterior.linea(" IF @@TRANCOUNT<>0 BEGIN ROLLBACK TRANSACTION; RAISERROR(N'La prueba dejo una transaccion abierta; se revirtio.',16,1); END;");
            exterior.linea(" SELECT @@TRANCOUNT AS TransaccionesAbiertasEsperado0;");
            exterior.linea("END TRY BEGIN CATCH DECLARE @MensajeExterior nvarchar(4000); SET @MensajeExterior=ERROR_MESSAGE(); IF XACT_STATE()<>0 ROLLBACK TRANSACTION; SELECT N'ERROR' AS ResultadoFinal,@@TRANCOUNT AS TransaccionesAbiertasEsperado0; RAISERROR(N'%s',16,1,@MensajeExterior); END CATCH;");
        }
        String leeme = "Pruebas sinteticas, no datos reales ni envios reales.\n"
                + "Abrir scriptTestingExportador.sql completo en SSMS sobre UserManagement. Requiere el esquema actual y Cliente 1 asociado a itnow-asm.\n"
                + "Ejecuta inicial, inicial repetida, continuacion, continuacion repetida y archivo inicial antiguo. Comprueba las filas y revierte todo.\n"
                + "Debe mostrar cinco pruebas OK, 7 recibos / 1 activa / 1 cerrada antes del ROLLBACK, REVERTIDA y TransaccionesAbiertasEsperado0=0. Los IDENTITY pueden avanzar aunque se reviertan las filas.\n"
                + "01/02 son tambien ejecutables por separado y llevan @ConfirmarCarga=0. No ejecutarlos con una transaccion previa abierta.\n"
                + "Esta prueba todavia no se ejecuto en SQL Server. No crea tablas, no cambia perfiles y no contacta Elastic/webhook/email.\n";
        Files.write(carpeta.resolve("LEEME.txt"), leeme.getBytes(StandardCharsets.UTF_8));
    }
    private static void ejecutar(EsquemaCargaSql.Salida s, Path origen) throws Exception {
        s.linea("SET @Carga=CAST(N'' AS nvarchar(max));");
        for (String linea : ExportadorScriptsSqlTests.contenido(origen).split("\\r?\\n"))
            if (linea.startsWith("SET @Carga=@Carga+")) s.linea(linea);
        s.linea("EXEC sys.sp_executesql @Carga;");
    }
}
