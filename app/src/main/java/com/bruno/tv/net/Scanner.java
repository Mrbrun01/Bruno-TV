package com.bruno.tv.net;

import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Busca teles probando los puertos de cada marca en la red local (/24). */
public final class Scanner {
    public static final String[] TYPES = {"Android TV / Google TV", "Samsung", "LG", "Roku", "Xiaomi Mi TV (China)"};
    private static final int[][] PORTS = {{6466}, {8002}, {3001, 3000}, {8060}, {6095}};

    public static final class Found {
        public final int type;
        public final String host;

        Found(int type, String host) {
            this.type = type;
            this.host = host;
        }
    }

    public static List<Found> scan(String ownAddress) throws InterruptedException {
        String prefix = ownAddress.substring(0, ownAddress.lastIndexOf('.') + 1);
        List<Found> found = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(48);
        for (int i = 1; i < 255; i++) {
            String host = prefix + i;
            if (host.equals(ownAddress)) continue;
            pool.execute(() -> {
                for (int type = 0; type < PORTS.length; type++) {
                    for (int port : PORTS[type]) {
                        try (Socket s = new Socket()) {
                            s.connect(new java.net.InetSocketAddress(host, port), 600);
                            found.add(new Found(type, host));
                            break;
                        } catch (IOException ignored) {
                        }
                    }
                }
            });
        }
        pool.shutdown();
        pool.awaitTermination(90, TimeUnit.SECONDS);
        List<Found> result = new ArrayList<>(found);
        Collections.sort(result, (a, b) -> a.host.compareTo(b.host));
        return result;
    }
}
