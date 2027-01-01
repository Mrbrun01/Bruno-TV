package com.bruno.tv.net;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** LG webOS: puerto 3001 (seguro) o 3000 en modelos antiguos. */
public final class LgTv implements Tv {
    private final String host;
    private final int securePort;
    private final int plainPort;
    private final Host app;
    private WebSocket main;
    private WebSocket buttons;

    public LgTv(String host, Host app) {
        this(host, 3001, 3000, app);
    }

    public LgTv(String host, int securePort, int plainPort, Host app) {
        this.host = host;
        this.securePort = securePort;
        this.plainPort = plainPort;
        this.app = app;
    }

    static String button(Key k) {
        switch (k) {
            case VOL_UP: return "VOLUMEUP";
            case VOL_DOWN: return "VOLUMEDOWN";
            case CH_UP: return "CHANNELUP";
            case CH_DOWN: return "CHANNELDOWN";
            case OK: return "ENTER";
            case FORWARD: return "FASTFORWARD";
            default:
                String n = k.name();
                return n.matches("N\\d") ? n.substring(1) : n;
        }
    }

    private WebSocket open(String target, int port, boolean secure, String path) throws Exception {
        Socket s = secure ? Tls.open(target, port, null, app, "pin:lg:" + target) : Tls.plain(target, port);
        return new WebSocket(s, target, path);
    }

    public void connect() throws Exception {
        try {
            main = open(host, securePort, true, "/");
        } catch (java.net.ConnectException e) {
            main = open(host, plainPort, false, "/");
        }
        JSONArray permissions = new JSONArray();
        for (String p : new String[]{"CONTROL_POWER", "CONTROL_AUDIO", "CONTROL_INPUT_TV",
                "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_MOUSE_AND_KEYBOARD", "CONTROL_INPUT_JOYSTICK"}) {
            permissions.put(p);
        }
        JSONObject payload = new JSONObject().put("pairingType", "PROMPT")
                .put("manifest", new JSONObject().put("manifestVersion", 1).put("permissions", permissions));
        String key = app.load("token:" + host);
        if (key != null) payload.put("client-key", key);
        main.send(new JSONObject().put("type", "register").put("id", "register").put("payload", payload).toString());
        app.status("Acepta la conexión en la pantalla de la tele");
        main.timeout(40000);
        while (true) {
            JSONObject m = new JSONObject(main.read());
            if (m.optString("type").equals("registered")) {
                String given = m.getJSONObject("payload").optString("client-key");
                if (!given.isEmpty()) app.save("token:" + host, given);
                break;
            }
            if (m.optString("type").equals("error")) {
                throw new IOException("La tele no dio permiso");
            }
        }
        request("pointer", "ssap://com.webos.service.networkinput/getPointerInputSocket");
        while (true) {
            JSONObject m = new JSONObject(main.read());
            if (m.optString("id").equals("pointer")) {
                JSONObject p = m.optJSONObject("payload");
                if (p == null || p.optString("socketPath").isEmpty()) {
                    throw new IOException("La tele no permite enviar botones");
                }
                URI uri = URI.create(p.getString("socketPath"));
                // Siempre contra la misma tele, diga lo que diga la respuesta.
                buttons = open(host, uri.getPort(), "wss".equals(uri.getScheme()), uri.getRawPath());
                break;
            }
        }
        main.drain();
        buttons.drain();
    }

    private void request(String id, String uri) throws IOException, JSONException {
        main.send(new JSONObject().put("type", "request").put("id", id).put("uri", uri).toString());
    }

    public void send(Key key) throws IOException {
        if (main == null || !main.open || buttons == null || !buttons.open) {
            throw new IOException("Sin conexión");
        }
        if (key == Key.POWER) {
            try {
                request("off", "ssap://system/turnOff");
            } catch (JSONException e) {
                throw new IOException(e);
            }
        } else {
            buttons.send("type:button\nname:" + button(key) + "\n\n");
        }
    }

    public void close() {
        if (main != null) main.close();
        if (buttons != null) buttons.close();
    }
}
