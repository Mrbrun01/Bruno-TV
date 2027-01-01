package com.bruno.tv.net;

import java.util.ArrayList;
import java.util.List;

/** Códigos de infrarrojos de las marcas habituales. */
public final class Infrared {
    public static final String[] BRANDS = {"Samsung", "LG", "Sony", "Philips"};

    public static final class Signal {
        public final int frequency;
        public final int[] pattern;

        Signal(int frequency, int[] pattern) {
            this.frequency = frequency;
            this.pattern = pattern;
        }
    }

    // En el orden de Key; -1 = ese mando no tiene el botón.
    private static final int[][] CODES = {
        {0x02, 0x07, 0x0B, 0x0F, 0x12, 0x10, 0x60, 0x61, 0x65, 0x62, 0x68, 0x58, 0x79, 0x1A,
            0x45, 0x47, 0x4A, 0x48, 0x11, 0x04, 0x05, 0x06, 0x08, 0x09, 0x0A, 0x0C, 0x0D, 0x0E},
        {0x08, 0x02, 0x03, 0x09, 0x00, 0x01, 0x40, 0x41, 0x07, 0x06, 0x44, 0x28, 0x7C, 0x43,
            0x8F, 0xB0, 0xBA, 0x8E, 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x19},
        {21, 18, 19, 20, 16, 17, 116, 117, 52, 51, 101, -1, 96, -1,
            -1, -1, -1, -1, 9, 0, 1, 2, 3, 4, 5, 6, 7, 8},
        {12, 16, 17, 13, 32, 33, 88, 89, 90, 91, 92, 10, -1, 84,
            -1, -1, -1, -1, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9},
    };

    private static boolean toggle;

    public static Signal signal(int brand, Key key) {
        int code = CODES[brand][key.ordinal()];
        if (code < 0) return null;
        switch (brand) {
            case 0: return nec(4500, 4500, 0x07, 0x07, code);
            case 1: return nec(9000, 4500, 0x04, 0xFB, code);
            case 2: return sony(code);
            default: return rc5(code);
        }
    }

    private static Signal nec(int mark, int space, int address, int second, int command) {
        int data = address | second << 8 | command << 16 | (~command & 255) << 24;
        int[] p = new int[67];
        p[0] = mark;
        p[1] = space;
        for (int i = 0; i < 32; i++) {
            p[2 + i * 2] = 560;
            p[3 + i * 2] = (data >>> i & 1) == 1 ? 1690 : 560;
        }
        p[66] = 560;
        return new Signal(38000, p);
    }

    /** SIRC de 12 bits, televisor = 1, repetido tres veces. */
    private static Signal sony(int command) {
        int data = command | 1 << 7;
        List<Integer> p = new ArrayList<>();
        for (int n = 0; n < 3; n++) {
            int used = 3000;
            p.add(2400);
            p.add(600);
            for (int i = 0; i < 12; i++) {
                int mark = (data >> i & 1) == 1 ? 1200 : 600;
                p.add(mark);
                p.add(600);
                used += mark + 600;
            }
            p.set(p.size() - 1, 45000 - used + 600);
        }
        return new Signal(40000, toArray(p));
    }

    /** RC5 (Manchester): 14 bits, dirección 0. */
    private static Signal rc5(int command) {
        toggle = !toggle;
        int data = 1 << 13 | (command < 64 ? 1 << 12 : 0) | (toggle ? 1 << 11 : 0) | (command & 63);
        List<Integer> p = new ArrayList<>();
        boolean mark = false;
        for (int i = 13; i >= 0; i--) {
            boolean one = (data >> i & 1) == 1;
            for (boolean level : new boolean[]{!one, one}) {
                if (p.isEmpty() && !level) continue;
                if (!p.isEmpty() && level == mark) {
                    p.set(p.size() - 1, p.get(p.size() - 1) + 889);
                } else {
                    p.add(889);
                    mark = level;
                }
            }
        }
        return new Signal(36000, toArray(p));
    }

    private static int[] toArray(List<Integer> list) {
        int[] a = new int[list.size()];
        for (int i = 0; i < a.length; i++) a[i] = list.get(i);
        return a;
    }
}
