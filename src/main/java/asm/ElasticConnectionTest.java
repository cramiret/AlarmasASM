package asm;

import com.google.gson.*;
import javax.net.ssl.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.time.*;
import java.util.*;

/** Diagnostico de solo lectura. No usa SQL, el motor de alertas ni notificaciones. */
public final class ElasticConnectionTest {
    private ElasticConnectionTest() {}
    public static void main(String[] args) {
        try {
            if(args.length!=1) throw new IllegalArgumentException("Uso: java -jar elastic-connection-test.jar config/elastic-test.local.properties");
            Properties p=new Properties(); Path config=Paths.get(args[0]);
            try(Reader r=Files.newBufferedReader(config,StandardCharsets.UTF_8)) {p.load(r);}
            String[] credentials=credentials(p);String user=credentials[0],pass=credentials[1];
            SSLContext ssl=context(p,System.getenv(p.getProperty("tls.trustStorePasswordEnv","ASM_ELASTIC_TRUSTSTORE_PASSWORD")));
            JsonObject report=run(p,user,pass,ssl);
            Path output=Paths.get(p.getProperty("report.path","diagnosticos/elastic-report.json")).toAbsolutePath();
            Files.createDirectories(output.getParent());
            // Cada ejecucion reemplaza el informe local, no afecta datos del cluster.
            Files.write(output,new GsonBuilder().setPrettyPrinting().create().toJson(report).getBytes(StandardCharsets.UTF_8));
            System.out.println("Informe: "+output);
            for(JsonElement item:report.getAsJsonArray("nodes")) {
                JsonObject n=item.getAsJsonObject(); System.out.println(n.get("node").getAsString()+" -> "+n.get("result").getAsString());
                if(n.has("guidance")) System.out.println("  "+n.get("guidance").getAsString());
            }
            System.out.println("No se escribio en Elasticsearch ni SQL; no se enviaron notificaciones.");
            if(!report.get("allNodesPassed").getAsBoolean()) System.exit(2);
        } catch(Exception e) {
            System.err.println("Diagnostico no ejecutado: "+e.getClass().getSimpleName()+". "+safeMessage(e)); System.exit(1);
        }
    }
    static String[] credentials(Properties p) {
        String user=System.getenv(p.getProperty("elastic.usernameEnv","ASM_ELASTIC_USER"));
        String pass=System.getenv(p.getProperty("elastic.passwordEnv","ASM_ELASTIC_PASSWORD"));
        if(user==null || pass==null) {
            Console console=System.console();
            if(console==null)throw new IllegalArgumentException("Definir ASM_ELASTIC_USER y ASM_ELASTIC_PASSWORD en la sesion o ejecutar desde una consola interactiva");
            if(user==null)user=console.readLine("Usuario Elasticsearch: ");
            if(pass==null){char[] chars=console.readPassword("Password Elasticsearch (oculta): ");if(chars==null)throw new IllegalArgumentException("Entrada cancelada");pass=new String(chars);Arrays.fill(chars,'\0');}
        }
        if(user==null || user.isEmpty() || pass.isEmpty() || user.indexOf(':')>=0)throw new IllegalArgumentException("Usuario/password no validos");
        return new String[]{user,pass};
    }
    static JsonObject run(Properties p,String user,String pass,SSLContext ssl) throws Exception {
        String dataStream=p.getProperty("elastic.dataStream","itnow-asm");
        if(!dataStream.matches("[A-Za-z0-9._-]+")) throw new IllegalArgumentException("Nombre de indice/data stream invalido");
        int connect=positive(p,"connect.timeoutMs",5000),read=positive(p,"read.timeoutMs",15000);
        int minutes=positive(p,"query.lookbackMinutes",60);
        String[] nodes=p.getProperty("elastic.nodes","").split(",");
        if(nodes.length<1 || nodes.length>10) throw new IllegalArgumentException("Configurar entre uno y diez nodos");
        // Validar TODAS las URL antes de autenticar contra cualquiera.
        List<URL> urls=new ArrayList<URL>(); for(String raw:nodes) urls.add(endpoint(raw.trim()));
        Instant until=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS),from=until.minusSeconds(minutes*60L);
        JsonObject query=query(from,until); String body=new Gson().toJson(query);
        JsonObject report=new JsonObject(); report.addProperty("javaVersion",System.getProperty("java.version"));
        report.addProperty("os",System.getProperty("os.name")); report.addProperty("dataStream",dataStream);
        report.addProperty("fromUtc",from.toString()); report.addProperty("untilUtc",until.toString());
        report.addProperty("tlsValidation","REQUIRED_CHAIN_AND_HOSTNAME"); report.add("query",query);
        JsonArray results=new JsonArray(); boolean all=true;
        String cluster=null; boolean sameCluster=true,allClusterInfo=true;
        for(URL url:urls) {
            JsonObject result=new JsonObject(); result.addProperty("node",url.toString());
            result.addProperty("tcp","NOT_TESTED"); result.addProperty("tls","NOT_TESTED");
            result.addProperty("authentication","NOT_TESTED"); result.addProperty("search","NOT_TESTED");
            try {
                try(Socket tcp=new Socket()) {tcp.connect(new InetSocketAddress(url.getHost(),port(url)),connect);}
                result.addProperty("tcp","OK");
            } catch(IOException network) {
                result.addProperty("tcp","FAILED"); result.addProperty("tcpFailure",networkFailure(network));
                result.addProperty("result","TCP_FAILED"); result.addProperty("guidance","Comprobar ruta/VPN/firewall y puerto desde este servidor.");
                results.add(result); all=false; allClusterInfo=false; continue;
            }
            try {
                try(Socket raw=new Socket()) {
                    raw.connect(new InetSocketAddress(url.getHost(),port(url)),connect); raw.setSoTimeout(read);
                    try(SSLSocket tls=(SSLSocket)ssl.getSocketFactory().createSocket(raw,url.getHost(),port(url),true)) {
                        SSLParameters parameters=tls.getSSLParameters(); parameters.setEndpointIdentificationAlgorithm("HTTPS"); tls.setSSLParameters(parameters);
                        tls.setEnabledProtocols(new String[]{"TLSv1.2"}); tls.setSoTimeout(read); tls.startHandshake();
                        SSLSession session=tls.getSession(); result.addProperty("tls","OK"); result.addProperty("tlsProtocol",session.getProtocol());
                        X509Certificate cert=(X509Certificate)session.getPeerCertificates()[0];
                        result.addProperty("certificateSubject",cert.getSubjectX500Principal().getName());
                        result.addProperty("certificateIssuer",cert.getIssuerX500Principal().getName());
                        result.addProperty("certificateExpiresUtc",cert.getNotAfter().toInstant().toString());
                    }
                }
            } catch(IOException failure) {
                result.addProperty("tls","FAILED"); result.addProperty("result",tlsFailure(failure));
                result.addProperty("guidance","No se enviaron credenciales a este nodo. Pedir CA/cadena de confianza y nombre DNS/SAN valido; revisar TLS 1.2 y fecha del servidor.");
                results.add(result); all=false; allClusterInfo=false; continue;
            }
            try {
                // Esta llamada puede estar limitada; su fallo no impide probar _search.
                Reply auth=request(new URL(url,"/_security/_authenticate"),"GET",null,user,pass,ssl,connect,read);
                result.addProperty("authenticationHttp",auth.status);
                if(auth.status==200) {
                    JsonObject data=object(auth.body); result.addProperty("authentication","OK");
                    if(data.has("username")) result.addProperty("authenticatedUser",data.get("username").getAsString());
                } else result.addProperty("authentication",auth.status==401?"REJECTED":"ENDPOINT_NOT_AVAILABLE_OR_NOT_AUTHORIZED");

                Reply search=request(new URL(url,"/"+dataStream+"/_search?allow_partial_search_results=false"),"POST",body,user,pass,ssl,connect,read);
                result.addProperty("searchHttp",search.status);
                if(search.status==200) {
                    JsonObject response=object(search.body);
                    boolean partial=response.has("timed_out") && response.get("timed_out").getAsBoolean();
                    if(response.has("_shards") && response.getAsJsonObject("_shards").has("failed")) {
                        int failed=response.getAsJsonObject("_shards").get("failed").getAsInt(); result.addProperty("failedShards",failed); partial|=failed>0;
                    }
                    JsonArray hits=response.getAsJsonObject("hits").getAsJsonArray("hits"); result.addProperty("returnedDocuments",hits.size());
                    if(hits.size()>0) result.addProperty("sampleBackingIndex",hits.get(0).getAsJsonObject().get("_index").getAsString());
                    boolean rejected=auth.status==401;
                    result.addProperty("search",partial?"PARTIAL_OR_TIMEOUT":"OK");
                    result.addProperty("result",partial?"SEARCH_INCOMPLETE":rejected?"AUTH_REJECTED_BUT_SEARCH_READABLE":"OK");
                    if(partial || rejected) all=false;
                    if(rejected) result.addProperty("guidance","La busqueda responde pero la autenticacion fue rechazada: revisar acceso anonimo/proxy y credenciales.");
                    if(hits.size()==0) result.addProperty("note","HTTP 200 con cero documentos es acceso valido; ampliar el rango si se esperan resultados.");
                } else {
                    result.addProperty("search","FAILED"); result.addProperty("result",search.status==401?"AUTH_FAILED":search.status==403?"INDEX_ACCESS_FORBIDDEN":search.status==404?"INDEX_OR_ENDPOINT_NOT_FOUND":"SEARCH_HTTP_ERROR");
                    result.addProperty("guidance",search.status==401?"Comprobar credenciales/autenticacion.":search.status==403?"Solicitar permiso read sobre el data stream/indice.":search.status==404?"Confirmar itnow-asm y la ruta REST.":"Revisar la consulta con el administrador; no se guarda el cuerpo de error remoto."); all=false;
                }
                // GET / puede devolver 403 sin cluster:monitor/main. No es fallo de _search.
                if(Boolean.parseBoolean(p.getProperty("query.clusterInfo","true"))) {
                    try {
                    Reply root=request(new URL(url,"/"),"GET",null,user,pass,ssl,connect,read); result.addProperty("clusterInfoHttp",root.status);
                    if(root.status==200) {
                        JsonObject info=object(root.body);
                        String uuid=info.has("cluster_uuid")?info.get("cluster_uuid").getAsString():null;
                        if(uuid!=null && !"_na_".equals(uuid)) {
                            result.addProperty("clusterUuid",uuid); if(cluster==null) cluster=uuid; else if(!cluster.equals(uuid)) sameCluster=false;
                        } else allClusterInfo=false;
                        if(info.has("version")) result.addProperty("elasticVersion",info.getAsJsonObject("version").get("number").getAsString());
                    } else allClusterInfo=false;
                    } catch(Exception optionalInfoFailure) {allClusterInfo=false; result.addProperty("clusterInfoNote","Informacion de cluster no disponible; no invalida _search.");}
                } else allClusterInfo=false;
            } catch(Exception failure) {
                result.addProperty("result","HTTPS_REQUEST_FAILED"); result.addProperty("guidance","Revisar tiempo de espera, proxy, certificado y respuesta HTTP/JSON con el administrador."); all=false; allClusterInfo=false;
            }
            results.add(result);
        }
        report.add("nodes",results); report.addProperty("allNodesPassed",all && sameCluster);
        report.addProperty("sameCluster",!sameCluster?"MISMATCH":allClusterInfo?"CONFIRMED":"NOT_CONFIRMED_WITH_CURRENT_PERMISSIONS");
        return report;
    }
    static JsonObject query(Instant from,Instant until) {
        JsonObject q=new JsonObject(); q.addProperty("size",1); q.addProperty("track_total_hits",false); q.addProperty("_source",false); q.addProperty("timeout","10s");
        JsonObject rangeValue=new JsonObject(); rangeValue.addProperty("gte",from.toString()); rangeValue.addProperty("lt",until.toString());
        JsonObject date=new JsonObject(); date.add("@timestamp",rangeValue); JsonObject range=new JsonObject(); range.add("range",date);
        JsonArray filter=new JsonArray(); filter.add(range); JsonArray exclusions=new JsonArray();
        for(String[] pair:new String[][]{{"type","GroupedResult"},{"onDemand","true"}}) {JsonObject value=new JsonObject(); value.addProperty(pair[0],pair[1]); JsonObject term=new JsonObject();term.add("term",value);exclusions.add(term);}
        JsonObject bool=new JsonObject(); bool.add("filter",filter); bool.add("must_not",exclusions); JsonObject query=new JsonObject(); query.add("bool",bool);q.add("query",query);
        JsonObject sort=new JsonObject();sort.addProperty("@timestamp","desc");JsonArray sorts=new JsonArray();sorts.add(sort);q.add("sort",sorts); return q;
    }
    static URL endpoint(String raw) throws Exception {
        URI uri=new URI(raw);
        if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null || (uri.getPath()!=null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath()))) throw new IllegalArgumentException("Cada nodo debe ser una URL HTTPS sin credenciales, rutas ni parametros");
        if(uri.getPort()==0 || uri.getPort()>65535) throw new IllegalArgumentException("Puerto invalido"); return uri.toURL();
    }
    static SSLContext context(Properties p,String password) throws Exception {
        String file=p.getProperty("tls.trustStorePath","").trim();
        String caFile=p.getProperty("tls.caCertificatePath","").trim();
        if(!caFile.isEmpty() && !file.isEmpty()) throw new IllegalArgumentException("Usar tls.caCertificatePath O tls.trustStorePath, no ambos");
        if(!caFile.isEmpty()) {
            java.security.cert.CertificateFactory factory=java.security.cert.CertificateFactory.getInstance("X.509");
            Collection<? extends java.security.cert.Certificate> certificates;
            try(InputStream in=Files.newInputStream(Paths.get(caFile))) {certificates=factory.generateCertificates(in);}
            if(certificates.isEmpty()) throw new IllegalArgumentException("El archivo CA no contiene certificados X.509");
            KeyStore roots=KeyStore.getInstance("JKS");roots.load(null,null);int n=0;
            for(java.security.cert.Certificate certificate:certificates) {
                X509Certificate ca=(X509Certificate)certificate;ca.checkValidity();
                boolean[] usage=ca.getKeyUsage();
                if(ca.getBasicConstraints()<0 || (usage!=null && (usage.length<=5 || !usage[5])))
                    throw new IllegalArgumentException("El archivo debe contener certificados de CA habilitados para firmar certificados");
                roots.setCertificateEntry("elastic-ca-"+(n++),ca);
            }
            TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(roots);
            SSLContext ssl=SSLContext.getInstance("TLSv1.2");ssl.init(null,tm.getTrustManagers(),null);return ssl;
        }
        if(file.isEmpty()) return SSLContext.getDefault();
        if(password==null) throw new IllegalArgumentException("Falta variable de password del truststore local");
        KeyStore store=KeyStore.getInstance(p.getProperty("tls.trustStoreType","JKS"));
        char[] chars=password.toCharArray(); try(InputStream in=Files.newInputStream(Paths.get(file))) {store.load(in,chars);} finally {Arrays.fill(chars,'\0');}
        TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(store);
        SSLContext ssl=SSLContext.getInstance("TLSv1.2");ssl.init(null,tm.getTrustManagers(),null);return ssl;
    }
    static final class Reply {final int status;final String body;Reply(int status,String body){this.status=status;this.body=body;}}
    static Reply request(URL url,String method,String body,String user,String pass,SSLContext ssl,int connect,int read) throws Exception {
        return request(url,method,body,user,pass,ssl,connect,read,1048576);
    }
    static Reply request(URL url,String method,String body,String user,String pass,SSLContext ssl,int connect,int read,int maxBytes) throws Exception {
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        c.setSSLSocketFactory(ssl.getSocketFactory()); c.setInstanceFollowRedirects(false); c.setConnectTimeout(connect);c.setReadTimeout(read);c.setRequestMethod(method);
        c.setRequestProperty("Accept","application/json"); c.setRequestProperty("Authorization","Basic "+Base64.getEncoder().encodeToString((user+":"+pass).getBytes(StandardCharsets.UTF_8)));
        try {
            if(body!=null) {byte[] data=body.getBytes(StandardCharsets.UTF_8);c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=UTF-8");c.setFixedLengthStreamingMode(data.length);try(OutputStream out=c.getOutputStream()){out.write(data);}}
            int status=c.getResponseCode(); String text="";
            // Nunca guardar ni imprimir cuerpos de error ni cabeceras de autorizacion.
            if(status==200) try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1) {if(out.size()+n>maxBytes) throw new IOException("Respuesta excesiva");out.write(buf,0,n);}text=new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
            return new Reply(status,text);
        } finally {c.disconnect();}
    }
    static JsonObject object(String body) {return new JsonParser().parse(body).getAsJsonObject();}
    static int port(URL url) {return url.getPort()<0?443:url.getPort();}
    static int positive(Properties p,String key,int value) {int n=Integer.parseInt(p.getProperty(key,Integer.toString(value)));if(n<1 || n>3600000)throw new IllegalArgumentException("Parametro fuera de rango: "+key);return n;}
    static String networkFailure(IOException error) {
        if(error instanceof SocketTimeoutException) return "CONNECT_TIMEOUT";
        if(error instanceof NoRouteToHostException) return "NO_ROUTE_TO_HOST";
        if(error instanceof UnknownHostException) return "DNS_RESOLUTION_FAILED";
        if(error instanceof ConnectException) return "CONNECTION_REFUSED_OR_CONNECT_FAILED";
        return "NETWORK_IO_ERROR";
    }
    static String tlsFailure(Throwable error) {
        for(Throwable t=error;t!=null;t=t.getCause()) {
            String m=t.getMessage()==null?"":t.getMessage().toLowerCase(Locale.ROOT);
            if(m.contains("subject alternative") || m.contains("no name matching")) return "TLS_HOSTNAME_OR_IP_MISMATCH";
            if(m.contains("pkix") || m.contains("certification path")) return "TLS_UNTRUSTED_CERTIFICATE";
            if(m.contains("expired") || m.contains("not yet valid")) return "TLS_CERTIFICATE_DATE_ERROR";
        }
        return "TLS_HANDSHAKE_FAILED";
    }
    static String safeMessage(Exception e) {
        // Las excepciones de configuracion son propias; nunca incluir passwords ni respuestas.
        return e instanceof IllegalArgumentException ? e.getMessage() : "Revisar configuracion, truststore y permisos del archivo de informe.";
    }
}
