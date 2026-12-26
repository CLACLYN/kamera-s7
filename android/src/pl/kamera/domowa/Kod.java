package pl.kamera.domowa;

import android.util.Base64;
import java.nio.charset.Charset;
import java.security.SecureRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;

/** Klucz parowania, dane przekaźnika i link z kodu QR. Taki sam format jak na stronie. */
final class Kod {
    static final Charset UTF8 = Charset.forName("UTF-8");
    static final String STRONA = "https://claclyn.github.io/kamera-s7/";
    private static final Pattern WZOR = Pattern.compile("k=(kam-[0-9a-f]{32})\\.([0-9a-f]{64})(?:\\.([\\w-]+))?");

    final String id, klucz;
    final Przekaznik przekaznik;

    static final class Przekaznik {
        final String adres, login, haslo;
        Przekaznik(String a, String l, String h) { adres = a; login = l; haslo = h; }
        static Przekaznik z(String a, String l, String h) {
            if (a == null || l == null || h == null) return null;
            a = a.trim().replaceFirst("(?i)^turns?:", "");
            l = l.trim();
            h = h.trim();
            return a.matches("[A-Za-z0-9.-]+(:\\d{1,5})?") && !l.isEmpty() && !h.isEmpty() ? new Przekaznik(a, l, h) : null;
        }
    }

    Kod(String id, String klucz, Przekaznik p) { this.id = id; this.klucz = klucz; przekaznik = p; }
    static Kod nowy(Przekaznik p) { return new Kod("kam-" + losowy(16), losowy(32), p); }
    Kod zPrzekaznikiem(Przekaznik p) { return new Kod(id, klucz, p); }

    /** Odczytuje „k=…” ze starej kamery w przeglądarce. */
    static Kod odczytaj(String t) {
        Matcher m = WZOR.matcher(t == null ? "" : t);
        if (!m.matches()) return null;
        Przekaznik p = null;
        if (m.group(3) != null) try {
            JSONArray a = new JSONArray(new String(Base64.decode(m.group(3), Base64.URL_SAFE), UTF8));
            p = Przekaznik.z(a.getString(0), a.getString(1), a.getString(2));
        } catch (Exception e) { /* bez przekaźnika */ }
        return new Kod(m.group(1), m.group(2), p);
    }

    static boolean dobry(String id, String klucz) { return id != null && klucz != null && WZOR.matcher("k=" + id + "." + klucz).matches(); }

    String link() {
        String w = STRONA + "#p=" + id + "." + klucz;
        if (przekaznik == null) return w;
        String j = new JSONArray().put(przekaznik.adres).put(przekaznik.login).put(przekaznik.haslo).toString().replace("\\/", "/");
        return w + "." + Base64.encodeToString(j.getBytes(UTF8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    static String losowy(int n) { byte[] b = new byte[n]; new SecureRandom().nextBytes(b); return hex(b); }
    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16)); return s.toString(); }

    static String podpis(String klucz, String tekst) {
        try { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(klucz.getBytes(UTF8), "HmacSHA256")); return hex(m.doFinal(tekst.getBytes(UTF8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
}
