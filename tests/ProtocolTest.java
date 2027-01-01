package com.bruno.tv.net;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** Teles simuladas para comprobar que cada protocolo envía lo que debe. */
public class ProtocolTest {
    static final BlockingQueue<String> seen = new LinkedBlockingQueue<>();
    static KeyManager[] serverKeys, clientKeys;
    static RSAPublicKey serverKey, clientKey;
    static volatile String code;

    static class App implements Tv.Host {
        final Map<String, String> data = new ConcurrentHashMap<>();
        public String load(String k) { return data.get(k); }
        public void save(String k, String v) { if (v == null) data.remove(k); else data.put(k, v); }
        public void status(String m) { }
        public String askCode() { return code; }
    }

    interface Handler { void handle(Socket s) throws Exception; }

    static int serve(boolean tls, Handler h) throws Exception {
        ServerSocket server;
        if (tls) {
            SSLContext c = SSLContext.getInstance("TLS");
            c.init(serverKeys, new TrustManager[]{new X509TrustManager() {
                public void checkClientTrusted(java.security.cert.X509Certificate[] x, String a) { }
                public void checkServerTrusted(java.security.cert.X509Certificate[] x, String a) { }
                public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
            }}, null);
            SSLServerSocket s = (SSLServerSocket) c.getServerSocketFactory().createServerSocket(0);
            s.setWantClientAuth(true);
            server = s;
        } else {
            server = new ServerSocket(0);
        }
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Socket s = server.accept();
                    new Thread(() -> {
                        try { h.handle(s); } catch (EOFException e) { } catch (Exception e) { seen.add("error " + e); }
                    }).start();
                } catch (IOException e) { return; }
            }
        });
        t.setDaemon(true);
        t.start();
        return server.getLocalPort();
    }

    static String head(InputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        while (!s.toString().endsWith("\r\n\r\n")) {
            int b = in.read();
            if (b < 0) throw new EOFException();
            s.append((char) b);
        }
        return s.toString();
    }

    static String wsRead(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        in.readUnsignedByte();
        int n = in.readUnsignedByte() & 127;
        if (n == 126) n = in.readUnsignedShort();
        byte[] mask = new byte[4], d = new byte[n];
        in.readFully(mask);
        in.readFully(d);
        for (int i = 0; i < n; i++) d[i] ^= mask[i % 4];
        return new String(d, StandardCharsets.UTF_8);
    }

    static void wsSend(OutputStream o, String s) throws IOException {
        byte[] d = s.getBytes(StandardCharsets.UTF_8);
        o.write(0x81);
        if (d.length < 126) o.write(d.length);
        else { o.write(126); o.write(d.length >> 8); o.write(d.length); }
        o.write(d);
        o.flush();
    }

    static String upgrade(Socket s) throws IOException {
        String h = head(s.getInputStream());
        s.getOutputStream().write("HTTP/1.1 101 Switching Protocols\r\n\r\n".getBytes());
        return h;
    }

    static void expect(String part) throws Exception {
        String got = seen.poll(5, TimeUnit.SECONDS);
        if (got == null || !got.contains(part)) throw new AssertionError("esperaba " + part + ", llegó " + got);
    }

    static KeyManager[] keys(String file) throws Exception {
        KeyStore k = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(file)) { k.load(in, "android".toCharArray()); }
        KeyManagerFactory f = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        f.init(k, "android".toCharArray());
        Certificate c = k.getCertificate("k");
        if (file.contains("server")) serverKey = (RSAPublicKey) c.getPublicKey();
        else clientKey = (RSAPublicKey) c.getPublicKey();
        return f.getKeyManagers();
    }

    public static void main(String[] args) throws Exception {
        serverKeys = keys(args[0] + "/server.p12");
        clientKeys = keys(args[0] + "/client.p12");
        roku();
        samsung();
        lg();
        androidTv();
        xiaomi();
        System.out.println("TODO CORRECTO");
    }

    static void roku() throws Exception {
        int port = serve(false, s -> {
            seen.add(head(s.getInputStream()).split("\r\n")[0]);
            s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes());
            s.close();
        });
        RokuTv tv = new RokuTv("127.0.0.1", port);
        tv.connect();
        expect("GET /query/device-info");
        tv.send(Key.VOL_UP);
        expect("POST /keypress/VolumeUp");
    }

    static void samsung() throws Exception {
        int port = serve(true, s -> {
            seen.add(upgrade(s).split("\r\n")[0]);
            wsSend(s.getOutputStream(), "{\"event\":\"ms.channel.connect\",\"data\":{\"token\":\"123\"}}");
            while (true) seen.add(wsRead(s.getInputStream()));
        });
        App app = new App();
        SamsungTv tv = new SamsungTv("127.0.0.1", port, app);
        tv.connect();
        expect("samsung.remote.control?name=QnJ1bm8gVFY=");
        tv.send(Key.N7);
        expect("KEY_7");
        tv.close();
        tv.connect();
        expect("&token=123");
        tv.close();
    }

    static void lg() throws Exception {
        int buttons = serve(false, s -> {
            upgrade(s);
            while (true) seen.add(wsRead(s.getInputStream()));
        });
        int port = serve(true, s -> {
            upgrade(s);
            wsRead(s.getInputStream());
            wsSend(s.getOutputStream(), "{\"type\":\"registered\",\"id\":\"register\",\"payload\":{\"client-key\":\"abc\"}}");
            wsRead(s.getInputStream());
            wsSend(s.getOutputStream(), "{\"id\":\"pointer\",\"payload\":{\"socketPath\":\"ws://x:" + buttons + "/p\"}}");
            while (true) seen.add(wsRead(s.getInputStream()));
        });
        App app = new App();
        LgTv tv = new LgTv("127.0.0.1", port, 1, app);
        tv.connect();
        if (!"abc".equals(app.load("token:127.0.0.1"))) throw new AssertionError("clave LG");
        tv.send(Key.OK);
        expect("name:ENTER");
        tv.send(Key.POWER);
        expect("turnOff");
        tv.close();
    }

    static void androidTv() throws Exception {
        int pair = serve(true, s -> {
            InputStream in = s.getInputStream();
            OutputStream o = s.getOutputStream();
            for (int reply : new int[]{11, 20, 31}) {
                Proto.read(in);
                new Proto().num(1, 2).num(2, 200).msg(reply, new Proto()).writeTo(o);
            }
            byte[] got = (byte[]) Proto.parse((byte[]) Proto.read(in).get(40)).get(1);
            seen.add(Arrays.equals(got, AndroidTv.secret(clientKey, serverKey, code)) ? "secreto ok" : "secreto mal");
            new Proto().num(1, 2).num(2, 200).msg(41, new Proto()).writeTo(o);
        });
        int remote = serve(true, s -> {
            InputStream in = s.getInputStream();
            OutputStream o = s.getOutputStream();
            new Proto().msg(1, new Proto().num(1, 622)).writeTo(o);
            Proto.read(in);
            new Proto().msg(2, new Proto().num(1, 622)).writeTo(o);
            Proto.read(in);
            new Proto().msg(8, new Proto().num(1, 7)).writeTo(o);
            while (true) {
                Map<Integer, Object> m = Proto.read(in);
                if (m.containsKey(9)) seen.add("pong " + Proto.parse((byte[]) m.get(9)).get(1));
                else seen.add("key " + Proto.parse((byte[]) m.get(10)).get(1));
            }
        });
        // Un código válido: sus dos primeros caracteres salen del propio secreto.
        String tail = "BEEF";
        code = String.format("%02X", AndroidTv.secret(clientKey, serverKey, "00" + tail)[0] & 255) + tail;
        App app = new App();
        AndroidTv tv = new AndroidTv("127.0.0.1", remote, pair, clientKeys, app);
        tv.connect();
        expect("secreto ok");
        expect("pong 7");
        tv.send(Key.HOME);
        expect("key 3");
        tv.close();
    }

    static void xiaomi() throws Exception {
        int port = serve(false, s -> {
            seen.add(head(s.getInputStream()).split("\r\n")[0]);
            s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes());
            s.close();
        });
        XiaomiTv tv = new XiaomiTv("127.0.0.1", port);
        tv.connect();
        expect("GET /request?action=isalive");
        tv.send(Key.OK);
        expect("keycode=enter");
    }
}
