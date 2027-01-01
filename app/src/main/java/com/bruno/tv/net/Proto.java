package com.bruno.tv.net;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Lo justo de Protocol Buffers para hablar con Android TV. */
final class Proto {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private static void varint(ByteArrayOutputStream o, long v) {
        while ((v & ~127L) != 0) {
            o.write((int) (v & 127) | 128);
            v >>>= 7;
        }
        o.write((int) v);
    }

    Proto num(int field, long value) {
        varint(out, (long) field << 3);
        varint(out, value);
        return this;
    }

    Proto bytes(int field, byte[] value) {
        varint(out, (long) field << 3 | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
        return this;
    }

    Proto str(int field, String value) {
        return bytes(field, value.getBytes(StandardCharsets.UTF_8));
    }

    Proto msg(int field, Proto value) {
        return bytes(field, value.out.toByteArray());
    }

    void writeTo(OutputStream o) throws IOException {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        varint(f, out.size());
        out.writeTo(f);
        synchronized (o) {
            o.write(f.toByteArray());
            o.flush();
        }
    }

    private static long varint(InputStream in) throws IOException {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int b = in.read();
            if (b < 0) throw new EOFException("La tele cerró la conexión");
            v |= (long) (b & 127) << shift;
            if ((b & 128) == 0) return v;
        }
        throw new IOException("Mensaje no válido");
    }

    /** Campos de un mensaje: Long para números, byte[] para el resto. */
    static Map<Integer, Object> parse(byte[] data) throws IOException {
        Map<Integer, Object> fields = new HashMap<>();
        InputStream in = new java.io.ByteArrayInputStream(data);
        while (in.available() > 0) {
            long tag = varint(in);
            int field = (int) (tag >>> 3);
            int type = (int) (tag & 7);
            if (type == 0) {
                fields.put(field, varint(in));
            } else if (type == 2) {
                long n = varint(in);
                if (n > in.available()) throw new IOException("Mensaje no válido");
                byte[] b = new byte[(int) n];
                if (n > 0) in.read(b);
                fields.put(field, b);
            } else {
                in.skip(type == 1 ? 8 : 4);
            }
        }
        return fields;
    }

    static Map<Integer, Object> read(InputStream in) throws IOException {
        long n = varint(in);
        if (n < 0 || n > 1 << 20) throw new IOException("Mensaje demasiado grande");
        byte[] data = new byte[(int) n];
        for (int at = 0; at < n; ) {
            int got = in.read(data, at, (int) n - at);
            if (got < 0) throw new EOFException("La tele cerró la conexión");
            at += got;
        }
        return parse(data);
    }
}
