package com.bruno.tv.net;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;

/** Roku (ECP), puerto 8060. */
public final class RokuTv implements Tv {
    private final String base;

    public RokuTv(String host) {
        this(host, 8060);
    }

    public RokuTv(String host, int port) {
        base = "http://" + host + ":" + port + "/";
    }

    static String code(Key k) {
        switch (k) {
            case POWER: return "Power";
            case VOL_UP: return "VolumeUp";
            case VOL_DOWN: return "VolumeDown";
            case MUTE: return "VolumeMute";
            case CH_UP: return "ChannelUp";
            case CH_DOWN: return "ChannelDown";
            case UP: return "Up";
            case DOWN: return "Down";
            case LEFT: return "Left";
            case RIGHT: return "Right";
            case OK: return "Select";
            case BACK: return "Back";
            case HOME: return "Home";
            case MENU: return "Info";
            case REWIND: return "Rev";
            case FORWARD: return "Fwd";
            case PLAY:
            case PAUSE: return "Play";
            default: return "Lit_" + k.name().substring(1);
        }
    }

    private void call(String path, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(4000);
        c.setReadTimeout(4000);
        c.setRequestMethod(method);
        if (method.equals("POST")) {
            c.setDoOutput(true);
            c.getOutputStream().close();
        }
        int status = c.getResponseCode();
        c.disconnect();
        if (status == 403) {
            throw new IOException("Activa en el Roku: Ajustes > Sistema > Ajustes avanzados > Control por apps móviles");
        }
        if (status >= 300) throw new IOException("El Roku respondió " + status);
    }

    public void connect() throws IOException {
        call("query/device-info", "GET");
    }

    public void send(Key key) throws IOException {
        call("keypress/" + code(key), "POST");
    }

    public void close() { }
}
