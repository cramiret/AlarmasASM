package net.nextret.alarmas.asm.exportacion.sql;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import net.nextret.alarmas.asm.exportacion.sql.ExportadorScriptsSql.Resultado;

/** Prueba nativa de la nueva consolidacion, siempre con ROLLBACK. Datos sinteticos reservados. */
final class PruebaContadoresSql {
    private PruebaContadoresSql(){}
    static void escribir(Path carpeta,Resultado contador,Resultado cierre)throws Exception {
        Files.createDirectories(carpeta);StringBuilder s=new StringBuilder();
        s.append("-- AlarmasASM v0.1: prueba de contadores y eventos. No confirma datos. IDENTITY puede avanzar.\r\nUSE [UserManagement];\r\nGO\r\n");
        s.append("IF DB_NAME()<>N'UserManagement' OR @@TRANCOUNT<>0 BEGIN RAISERROR(N'Usar UserManagement en una ventana sin transacciones abiertas.',16,1); RETURN; END;\r\nSET NOCOUNT ON; SET XACT_ABORT ON;\r\nBEGIN TRY\r\nBEGIN TRANSACTION;\r\n");
        String fuente=LiteralesSql.valor(ExportadorScriptsSqlTests.FUENTE),tour=Integer.toString(ExportadorScriptsSqlTests.TOUR_A);
        s.append("IF EXISTS(SELECT 1 FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave="+fuente+") OR EXISTS(SELECT 1 FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave="+fuente+") OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE idCliente=1 AND idTest="+tour+") OR EXISTS(SELECT 1 FROM dbo.AlarmasCerradasASM WHERE idCliente=1 AND idTest="+tour+") RAISERROR(N'Existen datos previos reservados para esta prueba; no se modificaran.',16,1);\r\n");
        EsquemaCargaSql.escribir(sql->s.append(sql).append("\r\n"));
        s.append("DECLARE @Carga nvarchar(max),@Id int,@Fecha datetime2(3);\r\n");
        ejecutar(s,contador);
        s.append("SELECT @Id=IncidenciaId,@Fecha=FechaLastUpdateUtc FROM dbo.AlarmasActivasASM WHERE idCliente=1 AND idTest="+tour+";\r\n");
        String estado="(SELECT COUNT(*) FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@Id)=2 AND EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@Id AND EjecucionesConsecutivas=4 AND Estado=N'DOWN')";
        s.append("IF @Id IS NULL OR NOT ("+estado+") OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@Id AND NameEvento NOT IN(N'WARNING',N'DOWN',N'UP')) RAISERROR(N'Fallo: cuatro resultados deben dejar contador=4 y solo WARNING/DOWN.',16,1);\r\n");
        ejecutar(s,contador);
        s.append("IF NOT ("+estado+") OR NOT EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@Id AND FechaLastUpdateUtc=@Fecha) RAISERROR(N'Fallo: repetir contador altera datos.',16,1);\r\n");
        ejecutar(s,cierre);ejecutar(s,cierre);ejecutar(s,contador);
        s.append("IF EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@Id) OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasDetalle WHERE IncidenciaId=@Id) OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@Id) OR (SELECT COUNT(*) FROM dbo.AlarmasCerradasASM WHERE IncidenciaId=@Id AND TipoCierre=N'RECUPERACION')<>1 OR (SELECT COUNT(*) FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave="+fuente+")<>5 RAISERROR(N'Fallo: recuperacion, repeticion o archivo antiguo.',16,1);\r\n");
        s.append("SELECT N'OK: contador=4, dos eventos de apertura, repeticion idempotente, UP y cierre por trigger' AS ResultadoPrueba;\r\nROLLBACK TRANSACTION;\r\n");
        s.append("IF EXISTS(SELECT 1 FROM dbo.AlarmasResultadosProcesados WHERE FuenteClave="+fuente+") OR EXISTS(SELECT 1 FROM dbo.AlarmasLecturaProgreso WHERE FuenteClave="+fuente+") OR EXISTS(SELECT 1 FROM dbo.AlarmasActivasASM WHERE idCliente=1 AND idTest="+tour+") OR EXISTS(SELECT 1 FROM dbo.AlarmasCerradasASM WHERE idCliente=1 AND idTest="+tour+") RAISERROR(N'Quedaron datos de prueba despues del ROLLBACK.',16,1);\r\nSELECT N'REVERTIDA: no quedan filas de prueba' AS ResultadoFinal,@@TRANCOUNT AS TransaccionesAbiertasEsperado0;\r\nEND TRY\r\nBEGIN CATCH\r\nDECLARE @Mensaje nvarchar(4000); SET @Mensaje=ERROR_MESSAGE(); IF XACT_STATE()<>0 ROLLBACK TRANSACTION; RAISERROR(N'%s',16,1,@Mensaje);\r\nEND CATCH;\r\n");
        try(Writer w=new OutputStreamWriter(Files.newOutputStream(carpeta.resolve("scriptTestingContadores.sql")),StandardCharsets.UTF_16LE)){w.write('\uFEFF');w.write(s.toString());}
    }
    private static void ejecutar(StringBuilder s,Resultado r)throws Exception {
        s.append("SET @Carga=CAST(N'' AS nvarchar(max));\r\n");
        for(String linea:ExportadorScriptsSqlTests.cuerpo(ExportadorScriptsSqlTests.contenido(r.getArchivo())).split("\\r?\\n"))s.append("SET @Carga=@Carga+").append(LiteralesSql.valor(linea+"\r\n")).append(";\r\n");
        s.append("EXEC sys.sp_executesql @Carga;\r\n");
    }
}
