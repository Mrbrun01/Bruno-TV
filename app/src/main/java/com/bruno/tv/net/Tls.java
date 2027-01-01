package com.bruno.tv.net;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Las teles usan certificados autofirmados: se guarda la huella la primera vez
 * y después solo se acepta esa misma.
 */
public final class Tls {
    static Socket plain(String host, int port) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), 4000);
        } catch (IOException e) {
            s.close();
            throw e;
        }
        return s;
    }

    static SSLSocket open(String host, int port, KeyManager[] keys, Tv.Host app, String pinKey)
            throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys, new TrustManager[]{new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String a) { }
            public void checkServerTrusted(X509Certificate[] c, String a) { }
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        }}, null);
        Socket raw = plain(host, port);
        try {
            SSLSocket s = (SSLSocket) context.getSocketFactory().createSocket(raw, host, port, true);
            if (keys != null) {
                s.setEnabledProtocols(new String[]{"TLSv1.2"});
            }
            s.setSoTimeout(10000);
            s.startHandshake();
            byte[] cert = s.getSession().getPeerCertificates()[0].getEncoded();
            StringBuilder print = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(cert)) {
                print.append(String.format("%02x", b & 255));
            }
            String known = app.load(pinKey);
            if (known == null) {
                app.save(pinKey, print.toString());
            } else if (!known.equals(print.toString())) {
                throw new IOException("La identidad de la tele ha cambiado. Olvídala y vuelve a añadirla.");
            }
            return s;
        } catch (Exception e) {
            raw.close();
            throw e;
        }
    }
}
