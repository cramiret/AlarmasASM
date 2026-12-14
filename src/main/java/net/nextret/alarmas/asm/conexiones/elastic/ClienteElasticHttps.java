package net.nextret.alarmas.asm.conexiones.elastic;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import javax.net.ssl.*;

/** Transporte HTTPS privado del lector; valida cadena y hostname y no sigue redirecciones. */
public final class ClienteElasticHttps implements ElasticWindowReader.Transport {
    private final SSLContext ssl;
    private final String autorizacion;
    private final int conectarMs, leerMs;
    public ClienteElasticHttps(Properties p, String usuario, String clave) throws Exception {
        if (usuario == null || usuario.isEmpty() || usuario.contains(":") || clave == null || clave.isEmpty())
            throw new IllegalArgumentException("Credenciales Elastic incompletas");
        ssl = contexto(p);
        autorizacion = "Basic " + Base64.getEncoder().encodeToString((usuario + ":" + clave).getBytes(StandardCharsets.UTF_8));
        conectarMs = ConsultaLectorElastic.positive(p, "connect.timeoutMs", 5000);
        leerMs = ConsultaLectorElastic.positive(p, "read.timeoutMs", 60000);
    }
    public static SSLContext contexto(Properties p) throws Exception {
        String ca = p.getProperty("tls.caCertificatePath", "").trim(), trust = p.getProperty("tls.trustStorePath", "").trim();
        if (!ca.isEmpty() && !trust.isEmpty()) throw new IllegalArgumentException("Usar CA o truststore, no ambos");
        if (ca.isEmpty() && trust.isEmpty()) return SSLContext.getDefault();
        KeyStore almacen = KeyStore.getInstance(p.getProperty("tls.trustStoreType", "JKS"));
        if (!ca.isEmpty()) {
            almacen.load(null, null); Collection<? extends java.security.cert.Certificate> certificados;
            try (InputStream in = Files.newInputStream(Paths.get(ca))) { certificados = CertificateFactory.getInstance("X.509").generateCertificates(in); }
            if (certificados.isEmpty()) throw new IllegalArgumentException("CA sin certificados");
            int n = 0;
            for (java.security.cert.Certificate certificado : certificados) {
                X509Certificate x = (X509Certificate) certificado; x.checkValidity(); boolean[] uso = x.getKeyUsage();
                if (x.getBasicConstraints() < 0 || (uso != null && (uso.length <= 5 || !uso[5]))) throw new IllegalArgumentException("Certificado CA invalido");
                almacen.setCertificateEntry("ca-" + n++, x);
            }
        } else {
            String clave = System.getenv(p.getProperty("tls.trustStorePasswordEnv", "ASM_ELASTIC_TRUSTSTORE_PASSWORD"));
            if (clave == null) throw new IllegalArgumentException("Falta variable de password del truststore");
            char[] chars = clave.toCharArray();
            try (InputStream in = Files.newInputStream(Paths.get(trust))) { almacen.load(in, chars); } finally { Arrays.fill(chars, '\0'); }
        }
        TrustManagerFactory tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()); tm.init(almacen);
        SSLContext ssl = SSLContext.getInstance("TLSv1.2"); ssl.init(null, tm.getTrustManagers(), null); return ssl;
    }
    @Override public JsonObject request(URL nodo, String ruta, String metodo, JsonObject cuerpo) throws Exception {
        ConsultaLectorElastic.endpoint(nodo.toString());
        if (!ruta.startsWith("/") || ruta.startsWith("//")) throw new IllegalArgumentException("Ruta Elastic invalida");
        HttpsURLConnection conexion = (HttpsURLConnection) new URL(nodo, ruta).openConnection();
        try {
            conexion.setSSLSocketFactory(ssl.getSocketFactory()); conexion.setInstanceFollowRedirects(false);
            conexion.setConnectTimeout(conectarMs); conexion.setReadTimeout(leerMs); conexion.setRequestMethod(metodo);
            conexion.setRequestProperty("Accept", "application/json"); conexion.setRequestProperty("Authorization", autorizacion);
            if (cuerpo != null) {
                byte[] bytes = cuerpo.toString().getBytes(StandardCharsets.UTF_8); conexion.setDoOutput(true);
                conexion.setRequestProperty("Content-Type", "application/json; charset=UTF-8"); conexion.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = conexion.getOutputStream()) { out.write(bytes); }
            }
            int estado = conexion.getResponseCode();
            if (estado != 200) throw new IOException("ELASTIC_HTTP_" + estado);
            try (InputStream in = conexion.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] bloque = new byte[8192]; int n;
                while ((n = in.read(bloque)) != -1) { if (out.size() + n > 16 * 1024 * 1024) throw new IOException("ELASTIC_RESPUESTA_EXCESIVA"); out.write(bloque, 0, n); }
                return JsonParser.parseString(new String(out.toByteArray(), StandardCharsets.UTF_8)).getAsJsonObject();
            }
        } finally { conexion.disconnect(); }
    }
}
