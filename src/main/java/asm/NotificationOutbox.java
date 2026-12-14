package asm;
import net.nextret.alarmas.asm.dominio.Model.*;
import java.sql.*;
import java.util.*;

final class NotificationOutbox {
    static void enqueue(Connection db,Properties p,Event e,Decision d,Alarm previous,int id) throws SQLException {
        if(!Boolean.parseBoolean(p.getProperty("notifications.enabled","false")) || Notification.eventType(d)==null) return;
        Notification n=Notification.create(e,d,previous,id);
        String status="OMITIDA", reason="SIN_PERFIL";
        try(PreparedStatement st=db.prepareStatement("SELECT p.idPerfil,p.TipoEnvio,p.CatalogoEnvio,p.EnvioRestringido FROM dbo.AlarmasTestPerfil t JOIN dbo.AlarmasPerfilEnvio p ON p.idPerfil=t.idPerfil AND p.idCliente=t.idCliente WHERE t.idTest=? AND t.idCliente=?")) {
            st.setInt(1,e.test); st.setInt(2,e.client);
            try(ResultSet rs=st.executeQuery()) {if(rs.next()) {
                n.profile=rs.getInt(1); int type=rs.getInt(2); boolean typeNull=rs.wasNull(); n.catalog=rs.getString(3);
                boolean restricted=rs.getBoolean(4); boolean restrictionUndefined=rs.wasNull();
                n.channel=typeNull?"DESCONOCIDO":type==1?"WEBHOOK":type==3?"EMAIL":type==2?"TIVOLI":"DESCONOCIDO";
                if(restricted || restrictionUndefined) reason="PERFIL_RESTRINGIDO_O_SIN_DEFINIR";
                else if(!"WEBHOOK".equals(n.channel) && !"EMAIL".equals(n.channel)) {status="BLOQUEADA"; reason="CANAL_NO_IMPLEMENTADO";}
                else {try {n.settings(); status="PENDIENTE"; reason=null;} catch(RuntimeException invalid) {status="BLOQUEADA"; reason="CATALOGO_JSON_INVALIDO";}}
                if(rs.next()) throw new SQLException("Mas de un perfil de envio para el tour/cliente");
            }}
        }
        try(PreparedStatement st=db.prepareStatement("INSERT INTO dbo.AlarmasNotificacionesASM (NotificacionId,IncidenciaId,idCliente,idPerfil,TipoEvento,Canal,CatalogoEnvio,Contenido,Estado,MaxIntentos,UltimoError) VALUES (?,?,?,?,?,?,?,?,?,?,?)")) {
            st.setString(1,n.id); st.setInt(2,id); st.setInt(3,e.client);
            if(n.profile==null) st.setNull(4,Types.INTEGER); else st.setInt(4,n.profile);
            st.setNString(5,n.type); st.setNString(6,n.channel); st.setNString(7,n.catalog); st.setNString(8,n.payload); st.setString(9,status);
            st.setInt(10,Notification.positive(p,"notifications.maxAttempts",5)); st.setString(11,reason); st.executeUpdate();
        }
    }
}
