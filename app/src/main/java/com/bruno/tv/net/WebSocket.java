package com.bruno.tv.net;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** Cliente WebSocket mínimo (solo texto). */
final class WebSocket {
    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private final SecureRandom random = new SecureRandom();
    volatile boolean open = true;

    WebSocket(Socket socket, String host, String path) throws IOException {
        this.socket = socket;
        this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        this.out = socket.getOutputStream();
        socket.setSoTimeout(10000);
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        out.write(("GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nUpgrade: websocket\r\n"
                + "Connection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: "
                + base64(nonce) + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
        StringBuilder head = new StringBuilder();
        while (!head.toString().endsWith("\r\n\r\n")) {
            head.append((char) in.readUnsignedByte());
            if (head.length() > 8192) {
                throw new IOException("Respuesta no válida de la tele");
            }
        }
        if (!head.toString().startsWith("HTTP/1.1 101")) {
            throw new IOException("La tele rechazó la conexión");
        }
    }

    /** Sin java.util.Base64 para no depender de nada en las pruebas. */
    static String base64(byte[] data) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int n = (data[i] & 255) << 16;
            if (i + 1 < data.length) n |= (data[i + 1] & 255) << 8;
            if (i + 2 < data.length) n |= data[i + 2] & 255;
            s.append(abc.charAt(n >> 18)).append(abc.charAt(n >> 12 & 63));
            s.append(i + 1 < data.length ? abc.charAt(n >> 6 & 63) : '=');
            s.append(i + 2 < data.length ? abc.charAt(n & 63) : '=');
        }
        return s.toString();
    }

    void timeout(int ms) throws IOException {
        socket.setSoTimeout(ms);
    }

    void send(String text) throws IOException {
        frame(1, text.getBytes(StandardCharsets.UTF_8));
    }

    private synchronized void frame(int opcode, byte[] data) throws IOException {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write(0x80 | opcode);
        if (data.length < 126) {
            f.write(0x80 | data.length);
        } else {
            f.write(0x80 | 126);
            f.write(data.length >> 8);
            f.write(data.length);
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        f.write(mask, 0, 4);
        for (int i = 0; i < data.length; i++) {
            f.write(data[i] ^ mask[i % 4]);
        }
        out.write(f.toByteArray());
        out.flush();
    }

    /** Siguiente mensaje de texto completo. */
    String read() throws IOException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (true) {
            int first = in.readUnsignedByte();
            int second = in.readUnsignedByte();
            long length = second & 127;
            if (length == 126) length = in.readUnsignedShort();
            else if (length == 127) length = in.readLong();
            if (length < 0 || length + message.size() > 1 << 20) {
                throw new IOException("Mensaje demasiado grande");
            }
            byte[] mask = new byte[4];
            if ((second & 128) != 0) in.readFully(mask);
            byte[] data = new byte[(int) length];
            in.readFully(data);
            if ((second & 128) != 0) {
                for (int i = 0; i < data.length; i++) data[i] ^= mask[i % 4];
            }
            int opcode = first & 15;
            if (opcode == 8) {
                throw new IOException("La tele cerró la conexión");
            }
            if (opcode == 9) {
                frame(10, data);
            } else if (opcode != 10) {
                message.write(data, 0, data.length);
                if ((first & 128) != 0) {
                    return new String(message.toByteArray(), StandardCharsets.UTF_8);
                }
            }
        }
    }

    /** Lee en segundo plano para contestar a los pings y detectar cortes. */
    void drain() throws IOException {
        timeout(0);
        Thread t = new Thread(() -> {
            try {
                while (true) read();
            } catch (IOException e) {
                open = false;
            }
        });
        t.setDaemon(true);
        t.start();
    }

    void close() {
        open = false;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
