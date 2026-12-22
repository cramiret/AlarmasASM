package net.nextret.alarmas.asm.exportacion.sql;

import com.google.gson.*;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;
import net.nextret.alarmas.asm.dominio.Model;

/** Cuerpo de carga acumulativa; el exportador lo ejecuta como lote anidado en TRY/CATCH. */
final class GuionCargaSql {
    private final EsquemaCargaSql.Salida salida;
    private final Map<Integer, MapeadorIncidenciaSql.Filas> contadoresPendientes = new LinkedHashMap<Integer, MapeadorIncidenciaSql.Filas>();
    private final JsonObject identidad;
    private final String fuente;
    private final MapeadorIncidenciaSql mapeador;
    private final boolean incremental;
    private final java.util.function.Consumer<String> observacion;
    private static final Pattern FISICO = Pattern.compile("^\\.ds-(.+)-\\d{4}\\.\\d{2}\\.\\d{2}-\\d{6,}$");

    GuionCargaSql(EsquemaCargaSql.Salida salida, JsonObject identidad, java.util.function.Consumer<String> observacion) {
        this(salida,identidad,observacion,false);
    }
    GuionCargaSql(EsquemaCargaSql.Salida salida, JsonObject identidad, java.util.function.Consumer<String> observacion, boolean incremental) {
        this.salida = salida; this.identidad = identidad; this.fuente = identidad.get("origen").getAsString(); this.observacion = observacion;this.incremental=incremental;this.mapeador=new MapeadorIncidenciaSql(incremental);
    }
    private void l(String sql) throws IOException { salida.linea(sql); }
    private static String v(Object valor) { return LiteralesSql.valor(valor); }
    private static String c(String columna) { return LiteralesSql.identificador(columna); }
    private static void exigir(boolean condicion, String mensaje) { if (!condicion) throw new IllegalArgumentException(mensaje); }
    private static String texto(JsonObject j, String campo, int maximo) {
        JsonElement x = j.get(campo);
        exigir(x != null && x.isJsonPrimitive() && x.getAsJsonPrimitive().isString(), "Texto de diario invalido: " + campo);
        String s = x.getAsString(); exigir(!s.trim().isEmpty() && s.length() <= maximo, "Longitud de diario invalida: " + campo); return s;
    }
    private static int entero(String s) { int n = new java.math.BigDecimal(s).intValueExact(); exigir(n > 0, "ID funcional no positivo"); return n; }
    private static String igualdadTexto(String columna, String literal) {
        return columna + " COLLATE Latin1_General_BIN2=" + literal + " COLLATE Latin1_General_BIN2 AND DATALENGTH(" + columna + ")=DATALENGTH(" + literal + ")";
    }
    void iniciar() throws IOException {
        l("SET NOCOUNT ON;");
        l("DECLARE @Fuente nvarchar(128), @Recurso nvarchar(255), @Reserva int, @IdSql int, @Coincidencias int, @Cambios int;");
        l("DECLARE @Nuevos bigint, @Duplicados bigint, @Altas bigint, @Cierres bigint, @FechasEnvio bigint;");
        l("SELECT @Nuevos=0,@Duplicados=0,@Altas=0,@Cierres=0,@FechasEnvio=0;");
        l("SET @Fuente=" + v(fuente) + "; SET @Recurso=N'asm:'+@Fuente;");
        l("EXEC @Reserva=sys.sp_getapplock @Resource=@Recurso,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=10000;");
        l("IF @Reserva<0 RAISERROR(N'No se pudo reservar el origen para la carga.',16,1);");
        l("DECLARE @Mapa TABLE(IdLocal int PRIMARY KEY, IdSql int NULL, idCliente int, Entorno nvarchar(50), idTest int, idPaso int, Inicio datetime2(3), EstadoAnterior nvarchar(50), ContadorAnterior int, RecuperandoAnterior bit, IdentificadorAnterior nvarchar(256), DownAnterior datetime2(3));");
        l("DECLARE @Contadores TABLE(IdLocal int PRIMARY KEY, ContadorAntes int, EstadoAntes nvarchar(50), RecuperandoAntes bit, IdentificadorAntes nvarchar(256), DownAntes datetime2(3));");
        for (Map.Entry<String, JsonElement> par : identidad.getAsJsonObject("clientes").entrySet()) {
            String indice = v(par.getKey());
            l("IF NOT EXISTS (SELECT 1 FROM dbo.Clientes WITH (HOLDLOCK) WHERE idCliente=" + par.getValue().getAsInt() + " AND "
                    + igualdadTexto("CONVERT(nvarchar(max),IndexElasticCliente)", indice) + ") RAISERROR(N'El catalogo cliente/indice no coincide con el origen exportado.',16,1);");
        }
    }
    List<String> resultado(JsonObject tx) throws IOException {
        String clase = texto(tx, "clasificacion", 20);
        exigir(Arrays.asList("APLICADO", "SIN_INCIDENCIA", "TARDIO", "AMBIGUO").contains(clase), "Clasificacion de recibo desconocida");
        String indice = texto(tx, "indice", 512), documento = texto(tx, "documentoId", 512), clave = texto(tx, "clave", 512);
        String[] partes = clave.split(":", -1); exigir(partes.length == 4, "Clave de seguimiento invalida");
        int cliente = entero(partes[0]), test = entero(partes[2]), paso = entero(partes[3]); String entorno = partes[1];
        boolean admitido=false;if(identidad.has("tecnologias")){for(JsonElement t:identidad.getAsJsonArray("tecnologias"))if(entorno.equals(t.getAsString()))admitido=true;}else admitido=entorno.equals(identidad.get("tecnologia").getAsString());
        exigir(admitido && entorno.length() <= 50, "Tecnologia de recibo incompatible");
        Matcher fisico = FISICO.matcher(indice); String logico = fisico.matches() ? fisico.group(1) : indice;
        JsonElement idCliente = identidad.getAsJsonObject("clientes").get(logico);
        exigir(idCliente != null && idCliente.getAsInt() == cliente, "Indice sin el cliente configurado");
        String huella = texto(tx, "huella", 64);
        exigir(huella.equals(Model.hex(Model.digest(fuente, indice, documento))), "Huella de origen/indice/documento incompatible");
        String hash = LiteralesSql.sha256(huella), fecha = v(Instant.parse(texto(tx, "fechaUtc", 64)));
        String seguimiento = "idCliente=" + cliente + " AND Entorno COLLATE Latin1_General_BIN2=" + v(entorno) + " COLLATE Latin1_General_BIN2 AND idTest=" + test + " AND idPaso=" + paso;
        MapeadorIncidenciaSql.Filas filas = clase.equals("APLICADO") ? mapeador.mapear(tx) : null;
        boolean repetido = filas != null && tx.get("accion").getAsString().equals("FALLO_REPETIDO");
        if (filas != null) {
            if (!repetido) volcarContador(filas.getIncidenciaIdLocal());
            resolver(filas);
        }
        l("IF EXISTS (SELECT 1 FROM dbo.AlarmasResultadosProcesados WITH (UPDLOCK,HOLDLOCK) WHERE DocumentoHash=" + hash + ")");
        l("BEGIN");
        if (filas != null) l(" IF @IdSql IS NULL RAISERROR(N'Hay un recibo aplicado sin su incidencia activa o cerrada; revisar la restauracion.',16,1);");
        l(" IF NOT EXISTS (SELECT 1 FROM dbo.AlarmasResultadosProcesados WHERE DocumentoHash=" + hash + " AND "
                + igualdadTexto("FuenteClave", v(fuente)) + " AND " + igualdadTexto("IndiceElastic", v(indice)) + " AND "
                + igualdadTexto("DocumentoElastic", v(documento)) + " AND " + seguimiento + " AND FechaResultadoUtc=" + fecha
                + " AND EstadoProceso COLLATE Latin1_General_BIN2=" + v(clase) + " COLLATE Latin1_General_BIN2) RAISERROR(N'Recibo existente incompatible; no se omitira como duplicado.',16,1);");
        l(" SET @Duplicados=@Duplicados+1;");
        l("END ELSE BEGIN");
        if (clase.equals("APLICADO") || clase.equals("SIN_INCIDENCIA"))
            l(" IF EXISTS (SELECT 1 FROM dbo.AlarmasResultadosProcesados WITH (UPDLOCK,HOLDLOCK) WHERE FuenteClave=@Fuente AND " + seguimiento + " AND EstadoProceso IN ('APLICADO','SIN_INCIDENCIA') AND FechaResultadoUtc>=" + fecha + ") RAISERROR(N'Carga fuera de orden o recibos incompletos; revisar antes de continuar.',16,1);");
        if (filas != null) {
            if (repetido) {
                int local = filas.getIncidenciaIdLocal();
                l(" IF @IdSql IS NULL RAISERROR(N'Falta la incidencia del contador pendiente.',16,1);");
                l(" IF NOT EXISTS (SELECT 1 FROM @Contadores WHERE IdLocal="+local+") INSERT INTO @Contadores SELECT IdLocal,ContadorAnterior,EstadoAnterior,RecuperandoAnterior,IdentificadorAnterior,DownAnterior FROM @Mapa WHERE IdLocal="+local+";");
            } else aplicar(filas, tx.getAsJsonObject("evento").get("contadorAntes").getAsInt());
        }
        else if (clase.equals("SIN_INCIDENCIA"))
            l(" IF EXISTS (SELECT 1 FROM dbo.AlarmasActivasASM WITH (UPDLOCK,HOLDLOCK) WHERE " + seguimiento + ") RAISERROR(N'Un OK sin incidencia local coincide con una activa en SQL.',16,1);");
        l(" INSERT INTO dbo.AlarmasResultadosProcesados(DocumentoHash,FuenteClave,IndiceElastic,DocumentoElastic,idCliente,Entorno,idTest,idPaso,FechaResultadoUtc,FechaProcesoUtc,EstadoProceso) VALUES("
                + hash + ",@Fuente," + v(indice) + "," + v(documento) + "," + cliente + "," + v(entorno) + "," + test + "," + paso + "," + fecha + ",SYSUTCDATETIME()," + v(clase) + ");");
        l(" SET @Nuevos=@Nuevos+1;"); l("END;");
        if (filas != null) {
            if (repetido) contadoresPendientes.put(filas.getIncidenciaIdLocal(), filas);
            Map<String, Object> r = filas.getResumen();
            l("UPDATE @Mapa SET EstadoAnterior=" + v(r.get("Estado")) + ",ContadorAnterior=" + v(r.get("EjecucionesConsecutivas"))
                    + ",RecuperandoAnterior=" + v(r.get("EnRecuperacion")) + ",IdentificadorAnterior=" + v(r.get("NameIdentificador"))
                    + ",DownAnterior=" + v(r.get("FechaDownUtc")) + " WHERE IdLocal=" + filas.getIncidenciaIdLocal() + ";");
            for (String aviso : filas.getObservaciones()) observacion.accept("Incidencia local " + filas.getIncidenciaIdLocal() + ": " + aviso);
            return filas.getObservaciones();
        }
        return Collections.emptyList();
    }
    private String seguimiento(Map<String, Object> r, String alias, boolean inicio) {
        String a = alias.isEmpty() ? "" : alias + ".";
        String where = a + "idCliente=" + v(r.get("idCliente")) + " AND " + a + "Entorno COLLATE Latin1_General_BIN2=" + v(r.get("Entorno"))
                + " COLLATE Latin1_General_BIN2 AND " + a + "idTest=" + v(r.get("idTest")) + " AND " + a + "idPaso=" + v(r.get("idPaso"));
        return inicio ? where + " AND " + a + "FechaInicioIncidenciaUtc=" + v(r.get("FechaInicioIncidenciaUtc")) : where;
    }
    private void resolver(MapeadorIncidenciaSql.Filas f) throws IOException {
        Map<String, Object> r = f.getResumen(); int local = f.getIncidenciaIdLocal();
        l("IF NOT EXISTS (SELECT 1 FROM @Mapa WHERE IdLocal=" + local + ") BEGIN");
        l(" SELECT @IdSql=MIN(IncidenciaId),@Coincidencias=COUNT(*) FROM (SELECT IncidenciaId FROM dbo.AlarmasActivasASM WITH (UPDLOCK,HOLDLOCK) WHERE "
                + seguimiento(r, "", true) + " UNION ALL SELECT IncidenciaId FROM dbo.AlarmasCerradasASM WITH (UPDLOCK,HOLDLOCK) WHERE " + seguimiento(r, "", true) + ") coincidencias;");
        l(" IF @Coincidencias>1 RAISERROR(N'Hay varias incidencias para la misma clave y fecha de inicio.',16,1);");
        l(" INSERT INTO @Mapa(IdLocal,IdSql,idCliente,Entorno,idTest,idPaso,Inicio) VALUES(" + local + ",@IdSql," + v(r.get("idCliente")) + "," + v(r.get("Entorno")) + "," + v(r.get("idTest")) + "," + v(r.get("idPaso")) + "," + v(r.get("FechaInicioIncidenciaUtc")) + "); END;");
        if(incremental) l("UPDATE m SET EstadoAnterior=a.Estado,ContadorAnterior=a.EjecucionesConsecutivas,RecuperandoAnterior=a.EnRecuperacion,IdentificadorAnterior=a.NameIdentificador,DownAnterior=a.FechaDownUtc FROM @Mapa m JOIN dbo.AlarmasActivasASM a ON a.IncidenciaId=m.IdSql WHERE m.IdLocal="+local+" AND m.ContadorAnterior IS NULL;");
        l("SELECT @IdSql=IdSql FROM @Mapa WHERE IdLocal=" + local + ";");
        l("IF @IdSql IS NOT NULL AND ((SELECT COUNT(*) FROM dbo.AlarmasActivasASM WITH (UPDLOCK,HOLDLOCK) WHERE IncidenciaId=@IdSql)+(SELECT COUNT(*) FROM dbo.AlarmasCerradasASM WITH (UPDLOCK,HOLDLOCK) WHERE IncidenciaId=@IdSql))>1 RAISERROR(N'La identidad SQL esta reutilizada entre activas y cerradas; revisar antes de importar.',16,1);");
    }
    private void aplicar(MapeadorIncidenciaSql.Filas f, int contadorAntes) throws IOException {
        Map<String, Object> r = f.getResumen(); int local = f.getIncidenciaIdLocal();
        if (contadorAntes == 0) {
            l(" IF @IdSql IS NOT NULL RAISERROR(N'Hay una incidencia previa sin el recibo de apertura; acordar bootstrap.',16,1);");
            l(" IF EXISTS (SELECT 1 FROM dbo.AlarmasActivasASM WITH (UPDLOCK,HOLDLOCK) WHERE " + seguimiento(r, "", false) + ") RAISERROR(N'Existe otra incidencia activa para el seguimiento; no se sobrescribira.',16,1);");
            l(insertar("AlarmasActivasASM", r, false));
            l(" SET @IdSql=CONVERT(int,SCOPE_IDENTITY()); IF @IdSql IS NULL RAISERROR(N'No se obtuvo la identidad SQL de la incidencia.',16,1);");
            l(" IF EXISTS (SELECT 1 FROM dbo.AlarmasCerradasASM WITH (UPDLOCK,HOLDLOCK) WHERE IncidenciaId=@IdSql) RAISERROR(N'El IDENTITY de activas colisiona con una cerrada; no se cambiara la semilla automaticamente.',16,1);");
            l(" UPDATE @Mapa SET IdSql=@IdSql WHERE IdLocal=" + local + "; SET @Altas=@Altas+1;");
        } else {
            l(" IF @IdSql IS NULL RAISERROR(N'Falta el alta anterior de la incidencia; se requiere la carga acumulativa.',16,1);");
            l(" IF NOT EXISTS (SELECT 1 FROM @Mapa m JOIN dbo.AlarmasActivasASM a WITH (UPDLOCK,HOLDLOCK) ON a.IncidenciaId=m.IdSql WHERE m.IdLocal=" + local
                    + " AND " + seguimiento(r, "a", true) + " AND m.ContadorAnterior=" + contadorAntes
                    + " AND a.EjecucionesConsecutivas=m.ContadorAnterior AND a.EnRecuperacion=m.RecuperandoAnterior AND a.Estado COLLATE Latin1_General_BIN2=m.EstadoAnterior COLLATE Latin1_General_BIN2"
                    + " AND " + igualdadTexto("a.NameIdentificador", "m.IdentificadorAnterior") + " AND ((a.FechaDownUtc IS NULL AND m.DownAnterior IS NULL) OR a.FechaDownUtc=m.DownAnterior) AND a.TipoCierre IS NULL) RAISERROR(N'La activa SQL no coincide con el estado previo esperado; no se sobrescribira.',16,1);");
            Map<String,Object> cambiosResumen=new LinkedHashMap<String,Object>(r);
            // Un OK conserva el contador SQL de fallos. El conteo UP vive solo en el motor.
            if(incremental&&Boolean.TRUE.equals(r.get("EnRecuperacion")))cambiosResumen.remove("EjecucionesConsecutivas");
            l(actualizar("AlarmasActivasASM", cambiosResumen, "IncidenciaId=@IdSql"));
            l(" IF @@ROWCOUNT<>1 RAISERROR(N'Actualizacion de incidencia no univoca.',16,1);");
        }
        if (!f.getDetalle().isEmpty()) {
            l(" DELETE FROM dbo.AlarmasActivasDetalle WHERE IncidenciaId=@IdSql;");
            l(insertar("AlarmasActivasDetalle", f.getDetalle(), true));
        }
        if (!f.getEvento().isEmpty()) l(insertar("AlarmasActivasEventos", f.getEvento(), true));
        if (f.esCierre()) {
            // Compatible tambien con FK NO ACTION de los hijos: el AFTER no puede saltarlas.
            l(" DELETE FROM dbo.AlarmasActivasDetalle WHERE IncidenciaId=@IdSql;");
            l(" DELETE FROM dbo.AlarmasActivasEventos WHERE IncidenciaId=@IdSql;");
            l(" DELETE FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdSql;");
            l(" IF EXISTS (SELECT 1 FROM dbo.AlarmasActivasASM WHERE IncidenciaId=@IdSql) RAISERROR(N'La incidencia sigue activa despues del cierre.',16,1);");
            l(" IF NOT EXISTS (SELECT 1 FROM dbo.AlarmasCerradasASM WHERE IncidenciaId=@IdSql AND " + seguimiento(r, "", true)
                    + " AND TipoCierre=N'RECUPERACION' AND FechaFinIncidenciaUtc=" + v(r.get("FechaFinIncidenciaUtc")) + (incremental?" AND EjecucionesConsecutivas="+v(r.get("EjecucionesConsecutivas")):"") + ") RAISERROR(N'El trigger no archivo correctamente la incidencia.',16,1);");
            l(" SET @Cierres=@Cierres+1;");
        }
    }
    /** Un UPDATE por tramo de repeticiones; se vuelca antes de una transicion o al finalizar la carga. */
    private void volcarContador(int local) throws IOException {
        MapeadorIncidenciaSql.Filas f=contadoresPendientes.remove(local);if(f==null)return;
        Map<String,Object> r=f.getResumen();
        l("IF EXISTS (SELECT 1 FROM @Contadores WHERE IdLocal="+local+") BEGIN");
        l(" SELECT @IdSql=IdSql FROM @Mapa WHERE IdLocal="+local+";");
        l(" IF NOT EXISTS (SELECT 1 FROM @Contadores p JOIN dbo.AlarmasActivasASM a WITH (UPDLOCK,HOLDLOCK) ON a.IncidenciaId=@IdSql WHERE p.IdLocal="+local
            +" AND a.EjecucionesConsecutivas=p.ContadorAntes AND a.EnRecuperacion=p.RecuperandoAntes AND a.Estado COLLATE Latin1_General_BIN2=p.EstadoAntes COLLATE Latin1_General_BIN2 AND "
            +igualdadTexto("a.NameIdentificador","p.IdentificadorAntes")+" AND ((a.FechaDownUtc IS NULL AND p.DownAntes IS NULL) OR a.FechaDownUtc=p.DownAntes) AND a.TipoCierre IS NULL) RAISERROR(N'El contador SQL no coincide con el estado previo esperado.',16,1);");
        Map<String,Object> cambios=new LinkedHashMap<String,Object>();
        for(String campo:Arrays.asList("EjecucionesConsecutivas","EnRecuperacion","NameIdentificador","FechaLastUpdateUtc"))cambios.put(campo,r.get(campo));
        l(" -- Contador consolidado: sin evento ni detalle por repeticion.");
        l(actualizar("AlarmasActivasASM",cambios,"IncidenciaId=@IdSql"));
        l(" IF @@ROWCOUNT<>1 RAISERROR(N'Actualizacion de contador no univoca.',16,1);");
        l(" DELETE FROM @Contadores WHERE IdLocal="+local+"; END;");
    }
    void intento(JsonObject tx) throws IOException {
        if (!tx.get("aceptado").getAsBoolean()) return;
        JsonObject aviso = tx.getAsJsonObject("aviso"); String tipo = texto(aviso, "tipo", 50);
        if (tipo.equals("WARNING")) return;
        exigir(tipo.equals("DOWN") || tipo.equals("RECUPERACION"), "Tipo de aviso no admitido");
        int local = aviso.get("incidenciaId").getAsInt(); exigir(local > 0, "Incidencia de aviso invalida");
        String fecha = v(Instant.parse(texto(tx, "inicioUtc", 64))), campo = tipo.equals("DOWN") ? "FechaEnvioDownUtc" : "FechaEnvioUpUtc";
        l("SELECT @IdSql=IdSql FROM @Mapa WHERE IdLocal=" + local + ";");
        l("IF @IdSql IS NULL OR NOT EXISTS (SELECT 1 FROM @Mapa WHERE IdLocal=" + local + ") RAISERROR(N'El aviso aceptado no tiene incidencia SQL resuelta.',16,1);");
        l("IF NOT EXISTS (SELECT 1 FROM dbo.AlarmasActivasASM WITH (UPDLOCK,HOLDLOCK) WHERE IncidenciaId=@IdSql) AND NOT EXISTS (SELECT 1 FROM dbo.AlarmasCerradasASM WITH (UPDLOCK,HOLDLOCK) WHERE IncidenciaId=@IdSql) RAISERROR(N'Falta la incidencia del aviso aceptado.',16,1);");
        for (String tabla : new String[]{"AlarmasActivasASM", "AlarmasCerradasASM"}) {
            l("UPDATE a SET " + campo + "=" + fecha + ",FechaLastUpdateUtc=SYSUTCDATETIME() FROM dbo." + tabla + " a JOIN @Mapa m ON m.IdSql=a.IncidenciaId WHERE m.IdLocal=" + local
                    + " AND a.idCliente=m.idCliente AND a.Entorno COLLATE Latin1_General_BIN2=m.Entorno COLLATE Latin1_General_BIN2 AND a.idTest=m.idTest AND a.idPaso=m.idPaso AND a.FechaInicioIncidenciaUtc=m.Inicio AND (a." + campo + " IS NULL OR a." + campo + "<" + fecha + ");");
            l("SET @FechasEnvio=@FechasEnvio+@@ROWCOUNT;");
        }
    }
    void terminar(JsonObject estado, long resultados) throws IOException {
        for (Integer local : new ArrayList<Integer>(contadoresPendientes.keySet())) volcarContador(local);
        String hasta = valorFecha(estado, "limiteCompletadoUtc"), observado = valorFecha(estado, "maximoObservadoUtc");
        l("IF @Nuevos+@Duplicados<>" + resultados + " RAISERROR(N'El numero de recibos cargados no coincide con el archivo.',16,1);");
        l("IF NOT EXISTS (SELECT 1 FROM dbo.AlarmasLecturaProgreso WITH (UPDLOCK,HOLDLOCK) WHERE FuenteClave=@Fuente) BEGIN");
        l(" INSERT INTO dbo.AlarmasLecturaProgreso(FuenteClave,VentanaHastaUtc,UltimoResultadoObservadoUtc,FechaActualizacionUtc) VALUES(@Fuente," + hasta + "," + observado + ",SYSUTCDATETIME());");
        l("END ELSE BEGIN");
        l(" UPDATE dbo.AlarmasLecturaProgreso SET VentanaHastaUtc=CASE WHEN " + hasta + " IS NOT NULL AND (VentanaHastaUtc IS NULL OR VentanaHastaUtc<" + hasta + ") THEN " + hasta + " ELSE VentanaHastaUtc END,"
                + "UltimoResultadoObservadoUtc=CASE WHEN " + observado + " IS NOT NULL AND (UltimoResultadoObservadoUtc IS NULL OR UltimoResultadoObservadoUtc<" + observado + ") THEN " + observado + " ELSE UltimoResultadoObservadoUtc END,FechaActualizacionUtc=SYSUTCDATETIME()"
                + " WHERE FuenteClave=@Fuente AND ((" + hasta + " IS NOT NULL AND (VentanaHastaUtc IS NULL OR VentanaHastaUtc<" + hasta + ")) OR (" + observado + " IS NOT NULL AND (UltimoResultadoObservadoUtc IS NULL OR UltimoResultadoObservadoUtc<" + observado + ")));");
        l("END;");
        l("SELECT @Fuente AS FuenteClave,@Nuevos AS ResultadosNuevos,@Duplicados AS DuplicadosOmitidos,@Altas AS IncidenciasCreadas,@Cierres AS IncidenciasCerradas,@FechasEnvio AS FechasEnvioActualizadas;");
    }
    private static String valorFecha(JsonObject j, String campo) { return j.get(campo).isJsonNull() ? "NULL" : v(Instant.parse(j.get(campo).getAsString())); }
    private static String insertar(String tabla, Map<String, Object> fila, boolean hija) {
        StringBuilder columnas = new StringBuilder(), valores = new StringBuilder();
        if (hija) { columnas.append("[IncidenciaId]"); valores.append("@IdSql"); }
        for (Map.Entry<String, Object> par : fila.entrySet()) {
            if (columnas.length() > 0) { columnas.append(','); valores.append(','); }
            columnas.append(c(par.getKey())); valores.append(v(par.getValue()));
        }
        return " INSERT INTO dbo." + LiteralesSql.identificador(tabla) + "(" + columnas + ") VALUES(" + valores + ");";
    }
    private static String actualizar(String tabla, Map<String, Object> fila, String donde) {
        StringBuilder cambios = new StringBuilder();
        for (Map.Entry<String, Object> par : fila.entrySet()) {
            if (cambios.length() > 0) cambios.append(','); cambios.append(c(par.getKey())).append('=').append(v(par.getValue()));
        }
        return " UPDATE dbo." + LiteralesSql.identificador(tabla) + " SET " + cambios + " WHERE " + donde + ";";
    }
}
