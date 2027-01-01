package com.bruno.tv.net;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/** Samsung Tizen (2016 o posterior), puerto 8002. */
public final class SamsungTv implements Tv {
    private final String host;
    private final int port;
    private final Host app;
    private WebSocket ws;

    public SamsungTv(String host, Host app) {
        this(host, 8002, app);
    }

    public SamsungTv(String host, int port, Host app) {
        this.host = host;
        this.port = port;
        this.app = app;
    }

    static String code(Key k) {
        switch (k) {
            case POWER: return "KEY_POWER";
            case VOL_UP: return "KEY_VOLUP";
            case VOL_DOWN: return "KEY_VOLDOWN";
            case MUTE: return "KEY_MUTE";
            case CH_UP: return "KEY_CHUP";
            case CH_DOWN: return "KEY_CHDOWN";
            case OK: return "KEY_ENTER";
            case BACK: return "KEY_RETURN";
            case FORWARD: return "KEY_FF";
            case REWIND: return "KEY_REWIND";
            default:
                String n = k.name();
                return "KEY_" + (n.matches("N\\d") ? n.substring(1) : n);
        }
    }

    public void connect() throws Exception {
        String path = "/api/v2/channels/samsung.remote.control?name="
                + WebSocket.base64("Bruno TV".getBytes(StandardCharsets.UTF_8));
        String token = app.load("token:" + host);
        if (token != null) path += "&token=" + token;
        ws = new WebSocket(Tls.open(host, port, null, app, "pin:samsung:" + host), host, path);
        app.status("Acepta «Bruno TV» en la pantalla de la tele");
        ws.timeout(40000);
        while (true) {
            JSONObject m = new JSONObject(ws.read());
            String event = m.optString("event");
            if (event.equals("ms.channel.connect")) {
                JSONObject data = m.optJSONObject("data");
                String given = data == null ? "" : data.optString("token");
                if (!given.isEmpty()) app.save("token:" + host, given);
                break;
            }
            if (event.equals("ms.channel.unauthorized") || event.equals("ms.channel.timeOut")) {
                throw new IOException("La tele no dio permiso. Revisa el Administrador de dispositivos.");
            }
        }
        ws.drain();
    }

    public void send(Key key) throws IOException {
        if (ws == null || !ws.open) throw new IOException("Sin conexión");
        try {
            ws.send(new JSONObject().put("method", "ms.remote.control")
                    .put("params", new JSONObject().put("Cmd", "Click").put("DataOfCmd", code(key))
                            .put("Option", "false").put("TypeOfRemote", "SendRemoteKey"))
                    .toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    public void close() {
        if (ws != null) ws.close();
    }
}
