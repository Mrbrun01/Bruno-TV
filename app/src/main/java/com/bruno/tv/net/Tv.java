package com.bruno.tv.net;

import java.io.IOException;

/** Una tele conectada por la red. */
public interface Tv {
    /** Lo que la conexión necesita de la app. */
    interface Host {
        String load(String key);
        void save(String key, String value);
        void status(String message);
        /** Pide el código que muestra la tele; null si se cancela. */
        String askCode();
    }

    void connect() throws Exception;

    void send(Key key) throws IOException;

    void close();
}
