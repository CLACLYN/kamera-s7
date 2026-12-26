package pl.kamera.domowa;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Zapis BinaryPack, którym telefon oglądający (PeerJS) koduje wiadomości. Tylko to, czego potrzebujemy. */
final class Paczka {
    private final byte[] b;
    private int i;

    private Paczka(byte[] b) { this.b = b; }

    static Object rozpakuj(byte[] b) { return new Paczka(b).czytaj(0); }

    private int u8() { return b[i++] & 255; }
    private int u16() { return u8() << 8 | u8(); }
    private int u32() { int n = u16() << 16 | u16(); if (n < 0) throw new IllegalArgumentException(); return n; }
    private String napis(int n) { sprawdz(n); String s = new String(b, i, n, Kod.UTF8); i += n; return s; }
    private byte[] bajty(int n) { sprawdz(n); byte[] w = new byte[n]; System.arraycopy(b, i, w, 0, n); i += n; return w; }
    private void sprawdz(int n) { if (n < 0 || n > b.length - i) throw new IllegalArgumentException("Za krótka wiadomość"); }

    private Object czytaj(int glebokosc) {
        if (glebokosc > 8) throw new IllegalArgumentException();
        int t = u8();
        if (t < 128) return (long) t;
        if (t < 144) return mapa(t & 15, glebokosc);
        if (t < 160) return lista(t & 15, glebokosc);
        if (t < 176) return bajty(t & 15);
        if (t < 192) return napis(t & 15);
        if (t >= 224) return (long) (byte) t;
        switch (t) {
            case 192: case 193: return null;
            case 194: return false;
            case 195: return true;
            case 202: return (double) Float.intBitsToFloat(u16() << 16 | u16());
            case 203: i += 8; return 0d;
            case 204: return (long) u8();
            case 205: return (long) u16();
            case 206: return ((long) u16() << 16 | u16());
            case 207: case 211: i += 8; return 0L;
            case 208: return (long) (byte) u8();
            case 209: return (long) (short) u16();
            case 210: return (long) (u16() << 16 | u16());
            case 216: return napis(u16());
            case 217: return napis(u32());
            case 218: return bajty(u16());
            case 219: return bajty(u32());
            case 220: return lista(u16(), glebokosc);
            case 222: return mapa(u16(), glebokosc);
            default: throw new IllegalArgumentException("Typ " + t);
        }
    }
    private Map<String, Object> mapa(int n, int g) { Map<String, Object> m = new HashMap<>(); while (n-- > 0) { Object k = czytaj(g + 1); m.put(String.valueOf(k), czytaj(g + 1)); } return m; }
    private List<Object> lista(int n, int g) { List<Object> l = new ArrayList<>(); while (n-- > 0) l.add(czytaj(g + 1)); return l; }

    /** Napisy i mapy napisów. */
    static byte[] zapakuj(Map<String, ?> m) { ByteArrayOutputStream o = new ByteArrayOutputStream(); pisz(o, m); return o.toByteArray(); }

    private static void pisz(ByteArrayOutputStream o, Object x) {
        if (x instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) x;
            o.write(128 + m.size());
            for (Map.Entry<?, ?> e : m.entrySet()) { pisz(o, e.getKey()); pisz(o, e.getValue()); }
        } else {
            byte[] s = String.valueOf(x).getBytes(Kod.UTF8);
            if (s.length <= 15) o.write(176 + s.length); else { o.write(216); o.write(s.length >> 8); o.write(s.length); }
            o.write(s, 0, s.length);
        }
    }
}
