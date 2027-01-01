package com.bruno.tv.net;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;

/** Xiaomi Mi TV con el sistema chino (PatchWall), puerto 6095. */
public final class XiaomiTv implements Tv {
    private final String base;

    public XiaomiTv(String host) {
        this(host, 6095);
    }

    public XiaomiTv(String host, int port) {
        base = "http://" + host + ":" + port + "/";
    }

    /** null si esta tele no tiene ese botón. */
    static String code(Key k) {
        switch (k) {
            case POWER: return "power";
            case VOL_UP: return "volumeup";
            case VOL_DOWN: return "volumedown";
            case UP: return "up";
            case DOWN: return "down";
            case LEFT: return "left";
            case RIGHT: return "right";
            case OK: return "enter";
            case BACK: return "back";
            case HOME: return "home";
            case MENU: return "menu";
            default: return null;
        }
    }

    private void call(String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(4000);
        c.setReadTimeout(4000);
        int status = c.getResponseCode();
        c.disconnect();
        if (status >= 300) throw new IOException("La tele respondió " + status);
    }

    public void connect() throws IOException {
        call("request?action=isalive");
    }

    public void send(Key key) throws IOException {
        String code = code(key);
        if (code == null) throw new UnsupportedOperationException("Esta tele Xiaomi no admite ese botón");
        call("controller?action=keyevent&keycode=" + code);
    }

    public void close() { }
}
