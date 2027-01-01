package com.bruno.tv.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

/** Android TV / Google TV (protocolo de mando v2): emparejar en 6467, controlar en 6466. */
public final class AndroidTv implements Tv {
    private static final int FEATURES = 622;

    private final String host;
    private final int remotePort;
    private final int pairPort;
    private final KeyManager[] keys;
    private final Host app;
    private SSLSocket socket;
    private OutputStream out;
    private volatile boolean open;

    public AndroidTv(String host, KeyManager[] keys, Host app) {
        this(host, 6466, 6467, keys, app);
    }

    public AndroidTv(String host, int remotePort, int pairPort, KeyManager[] keys, Host app) {
        this.host = host;
        this.remotePort = remotePort;
        this.pairPort = pairPort;
        this.keys = keys;
        this.app = app;
    }

    static int code(Key k) {
        switch (k) {
            case POWER: return 26;
            case VOL_UP: return 24;
            case VOL_DOWN: return 25;
            case MUTE: return 164;
            case CH_UP: return 166;
            case CH_DOWN: return 167;
            case UP: return 19;
            case DOWN: return 20;
            case LEFT: return 21;
            case RIGHT: return 22;
            case OK: return 23;
            case BACK: return 4;
            case HOME: return 3;
            case MENU: return 82;
            case REWIND: return 89;
            case PLAY: return 126;
            case PAUSE: return 127;
            case FORWARD: return 90;
            default: return 7 + k.name().charAt(1) - '0';
        }
    }

    public void connect() throws Exception {
        if (app.load("paired:" + host) == null) {
            pair();
        }
        try {
            remote();
        } catch (SSLException e) {
            // La tele ya no reconoce este móvil: la próxima vez se empareja de nuevo.
            app.save("paired:" + host, null);
            throw e;
        }
    }

    private static Proto outer() {
        return new Proto().num(1, 2).num(2, 200);
    }

    private static void expect(InputStream in, int field) throws IOException {
        Map<Integer, Object> m = Proto.read(in);
        if (!Long.valueOf(200).equals(m.get(2)) || !m.containsKey(field)) {
            throw new IOException("La tele rechazó el emparejamiento");
        }
    }

    private static byte[] unsigned(BigInteger n) {
        byte[] b = n.toByteArray();
        return b[0] == 0 ? Arrays.copyOfRange(b, 1, b.length) : b;
    }

    static byte[] secret(RSAPublicKey client, RSAPublicKey server, String code) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        d.update(unsigned(client.getModulus()));
        d.update(unsigned(client.getPublicExponent()));
        d.update(unsigned(server.getModulus()));
        d.update(unsigned(server.getPublicExponent()));
        for (int i = 2; i < 6; i += 2) {
            d.update((byte) Integer.parseInt(code.substring(i, i + 2), 16));
        }
        return d.digest();
    }

    private void pair() throws Exception {
        app.status("Emparejando…");
        try (SSLSocket s = Tls.open(host, pairPort, keys, app, "pin:atvpair:" + host)) {
            InputStream in = s.getInputStream();
            OutputStream o = s.getOutputStream();
            outer().msg(10, new Proto().str(1, "atvremote").str(2, "Bruno TV")).writeTo(o);
            expect(in, 11);
            Proto hex = new Proto().num(1, 3).num(2, 6);
            outer().msg(20, new Proto().msg(1, hex).num(3, 1)).writeTo(o);
            expect(in, 20);
            outer().msg(30, new Proto().msg(1, hex).num(2, 1)).writeTo(o);
            expect(in, 31);
            String code = app.askCode();
            if (code == null) throw new IOException("Emparejamiento cancelado");
            code = code.trim();
            if (!code.matches("[0-9a-fA-F]{6}")) throw new IOException("El código tiene 6 caracteres (0-9 y A-F)");
            byte[] secret = secret((RSAPublicKey) s.getSession().getLocalCertificates()[0].getPublicKey(),
                    (RSAPublicKey) s.getSession().getPeerCertificates()[0].getPublicKey(), code);
            if ((secret[0] & 255) != Integer.parseInt(code.substring(0, 2), 16)) {
                throw new IOException("Código incorrecto");
            }
            outer().msg(40, new Proto().bytes(1, secret)).writeTo(o);
            expect(in, 41);
        }
        app.save("paired:" + host, "1");
    }

    private void remote() throws Exception {
        socket = Tls.open(host, remotePort, keys, app, "pin:atv:" + host);
        socket.setSoTimeout(0);
        InputStream in = socket.getInputStream();
        out = socket.getOutputStream();
        CountDownLatch ready = new CountDownLatch(1);
        IOException[] failure = new IOException[1];
        open = true;
        Thread reader = new Thread(() -> {
            try {
                while (true) {
                    Map<Integer, Object> m = Proto.read(in);
                    if (m.containsKey(1)) {
                        Proto info = new Proto().num(3, 1).str(4, "1").str(5, "atvremote").str(6, "1.0.0");
                        new Proto().msg(1, new Proto().num(1, FEATURES).msg(2, info)).writeTo(out);
                    } else if (m.containsKey(2)) {
                        new Proto().msg(2, new Proto().num(1, FEATURES)).writeTo(out);
                        ready.countDown();
                    } else if (m.containsKey(8)) {
                        Object value = Proto.parse((byte[]) m.get(8)).get(1);
                        new Proto().msg(9, new Proto().num(1, value == null ? 0 : (Long) value)).writeTo(out);
                    } else if (m.containsKey(40)) {
                        ready.countDown();
                    }
                }
            } catch (IOException e) {
                failure[0] = e;
                open = false;
                ready.countDown();
            }
        });
        reader.setDaemon(true);
        reader.start();
        if (!ready.await(10, TimeUnit.SECONDS) || !open) {
            close();
            if (failure[0] != null) throw failure[0];
            throw new IOException("La tele no responde");
        }
    }

    public void send(Key key) throws IOException {
        if (!open) throw new IOException("Sin conexión");
        new Proto().msg(10, new Proto().num(1, code(key)).num(2, 3)).writeTo(out);
    }

    public void close() {
        open = false;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
    }
}
