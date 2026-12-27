package pl.kamera.domowa;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import org.json.JSONObject;

/** Trzyma kamerę przy życiu niezależnie od ekranu. Ekran tylko pokazuje jej stan. */
public class Usluga extends Service {
    interface Widok { void odswiez(); void podglad(Bitmap b); }

    private static final String STOP = "pl.kamera.domowa.STOP", KANAL = "kamera", LOG = "KameraDomowa";
    private static final Handler glowny = new Handler(Looper.getMainLooper());
    static Usluga ta;
    static Widok widok;
    private static Kod doPrzeniesienia;

    private PowerManager.WakeLock procesor;
    private WifiManager.WifiLock wifi;
    private Aparat aparat;
    private Nadajnik nadajnik;
    private WebView stare;
    private final ArrayDeque<String> dziennik = new ArrayDeque<>();
    private volatile String siec = "Uruchamiam…", bladObrazu = "Włączam aparat…";
    private volatile boolean siecDobra;
    volatile int przekaznik = Nadajnik.BRAK;
    Kod kod;

    static SharedPreferences pamiec(Context c) { return c.getSharedPreferences("kamera", MODE_PRIVATE); }
    static boolean maNadawac(Context c) { return pamiec(c).getBoolean("nadawaj", false); }
    static void ustawNadawanie(Context c, boolean w) { pamiec(c).edit().putBoolean("nadawaj", w).apply(); }
    static boolean maZgode(Context c) { return Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED; }

    static void uruchom(Context c) {
        Intent i = new Intent(c, Usluga.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) Context.class.getMethod("startForegroundService", Intent.class).invoke(c, i);
            else c.startService(i);
        } catch (Exception e) { Log.e(LOG, "Nie udało się włączyć usługi", e); }
    }
    static void przenies(Context c, Kod k) { if (ta != null && ta.kod != null) ta.ustawKod(k); else { doPrzeniesienia = k; if (maZgode(c)) uruchom(c); } }

    @Override public IBinder onBind(Intent i) { return null; }

    @SuppressLint("WakelockTimeout")
    @Override public void onCreate() {
        super.onCreate();
        ta = this;
        startForeground(1, powiadomienie());
        procesor = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KameraDomowa:nadaje");
        procesor.acquire();
        wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "KameraDomowa:nadaje");
        wifi.acquire();
        Rozruch.nastawBudzik(this);
        glowny.postDelayed(szukajNowszej, 60000);
        zapisz("Start, " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ", wersja " + wersja(this));
        SharedPreferences p = pamiec(this);
        String id = p.getString("id", null), klucz = p.getString("klucz", null);
        if (doPrzeniesienia != null) { zapamietaj(doPrzeniesienia); doPrzeniesienia = null; ruszaj(); }
        else if (Kod.dobry(id, klucz)) { kod = new Kod(id, klucz, Kod.Przekaznik.z(p.getString("adres", null), p.getString("login", null), p.getString("haslo", null))); ruszaj(); }
        else zeStarejWersji();
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && STOP.equals(i.getAction())) { ustawNadawanie(this, false); stopSelf(); return START_NOT_STICKY; }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        ta = null;
        glowny.removeCallbacks(szukajNowszej);
        if (stare != null) { stare.destroy(); stare = null; }
        if (nadajnik != null) nadajnik.zamknij();
        final Aparat a = aparat;
        if (a != null) glowny.postDelayed(new Runnable() { @Override public void run() { a.zamknij(); } }, 1500);
        if (procesor.isHeld()) procesor.release();
        if (wifi.isHeld()) wifi.release();
        odswiez();
        super.onDestroy();
    }

    /** Biblioteka wideo wczytuje się w tle, żeby ekran od razu działał. */
    private void ruszaj() {
        odswiez();
        final Kod k = kod;
        final boolean przod = pamiec(this).getBoolean("przod", false);
        String z = pamiec(this).getString("zeton", null);
        if (z == null) { z = Kod.losowy(8); pamiec(this).edit().putString("zeton", z).apply(); }
        final String zeton = z;
        new Thread(new Runnable() { @Override public void run() {
            try {
                final Aparat a = new Aparat(getApplicationContext(), przod, maMikrofon(Usluga.this), new Aparat.Sluchacz() {
                    @Override public void obraz(boolean jest, String opis) { String n = jest ? "" : opis; if (!n.equals(bladObrazu)) { bladObrazu = n; odswiez(); } }
                    @Override public void podglad(final Bitmap b) { glowny.post(new Runnable() { @Override public void run() { if (widok != null) widok.podglad(b); if (aparat != null) aparat.pokazane(); } }); }
                    @Override public void dziennik(String t) { zapisz(t); }
                });
                glowny.post(new Runnable() { @Override public void run() {
                    if (ta != Usluga.this) { a.zamknij(); return; }
                    aparat = a;
                    a.glosnik(pamiec(Usluga.this).getBoolean("glosnik", false));
                    nadajnik = new Nadajnik(a, kod == null ? k : kod, zeton, new Nadajnik.Sluchacz() {
                        @Override public void stan(String t, boolean d) { if (!t.equals(siec)) { siec = t; siecDobra = d; odswiez(); } }
                        @Override public void przekaznik(int x) { przekaznik = x; odswiez(); }
                        @Override public void dziennik(String t) { zapisz(t); }
                        @Override public void zmienObiektyw() { glowny.post(new Runnable() { @Override public void run() { if (ta == Usluga.this) Usluga.this.zmienObiektyw(); } }); }
                        @Override public void mowi(final boolean x) { glowny.post(new Runnable() { @Override public void run() { if (x && !ktosMowi) poglosnij(); if (x != ktosMowi) { ktosMowi = x; odswiez(); } } }); }
                    });
                    odswiez();
                } });
            } catch (Throwable t) { zapisz("Biblioteka wideo: " + t); siec = "Ten telefon nie obsługuje kamery"; odswiez(); }
        } }, "start").start();
    }

    /* ---- polecenia z ekranu ---- */
    void ustawKod(Kod k) { zapamietaj(k); if (nadajnik != null) nadajnik.zmien(k); odswiez(); }
    void ustawPrzekaznik(Kod.Przekaznik p) { if (kod != null) ustawKod(kod.zPrzekaznikiem(p)); }
    void odlaczWszystkich() { if (kod != null) ustawKod(Kod.nowy(kod.przekaznik)); }
    void zmienObiektyw() { boolean n = !pamiec(this).getBoolean("przod", false); pamiec(this).edit().putBoolean("przod", n).apply(); if (aparat != null) aparat.zmienObiektyw(n); }
    void ustawMikrofon(boolean x) {
        pamiec(this).edit().putBoolean("mikrofon", x).apply();
        zapisz("Mikrofon " + (x ? "włączony" : "wyłączony"));
        if (aparat != null) aparat.mikrofon(x && zgodaMikrofon(this));
        if (nadajnik != null) nadajnik.odnowPolaczenia();
        odswiez();
    }
    boolean ktosMowi;
    void ustawGlosnik(boolean x) {
        pamiec(this).edit().putBoolean("glosnik", x).apply();
        zapisz("Mówienie przez ten telefon " + (x ? "włączone" : "wyłączone"));
        if (aparat != null) aparat.glosnik(x);
        if (nadajnik != null) nadajnik.odnowPolaczenia();
        odswiez();
    }
    static boolean maGlosnik(Context c) { return pamiec(c).getBoolean("glosnik", false); }
    /** Nikogo nie ma przy telefonie, żeby podgłosić, więc zbyt cichy głośnik podnosimy do 70%. */
    private void poglosnij() {
        try {
            AudioManager a = (AudioManager) getSystemService(AUDIO_SERVICE);
            int cel = Math.round(a.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 0.7f);
            if (a.getStreamVolume(AudioManager.STREAM_MUSIC) < cel) a.setStreamVolume(AudioManager.STREAM_MUSIC, cel, 0);
        } catch (RuntimeException e) { zapisz("Głośność: " + e.getClass().getSimpleName()); }
    }
    static boolean zgodaMikrofon(Context c) { return Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
    static boolean maMikrofon(Context c) { return pamiec(c).getBoolean("mikrofon", false) && zgodaMikrofon(c); }

    /** Raz na 6 godzin pyta stronę kamery, czy jest nowsza aplikacja. Instalację zawsze potwierdza człowiek. */
    volatile boolean jestNowsza;
    private final Runnable szukajNowszej = new Runnable() { @Override public void run() {
        glowny.postDelayed(this, 6 * 3600000L);
        new Thread(new Runnable() { @Override public void run() {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(Kod.STRONA + "wersja.json?t=" + System.currentTimeMillis()).openConnection();
                h.setConnectTimeout(20000); h.setReadTimeout(20000);
                try {
                    if (h.getResponseCode() != 200) return;
                    byte[] b = new byte[2000];
                    int n = 0;
                    InputStream w = h.getInputStream();
                    for (int k; n < b.length && (k = w.read(b, n, b.length - n)) > 0; ) n += k;
                    jestNowsza = new JSONObject(new String(b, 0, n, Kod.UTF8)).getInt("apk") > wersja(Usluga.this);
                    odswiez();
                } finally { h.disconnect(); }
            } catch (Exception e) { zapisz("Sprawdzanie wersji: " + e.getClass().getSimpleName()); }
        } }).start();
    } };
    void pokazuj(boolean x) { if (aparat != null) aparat.pokazuj(x); }
    String stan() { return siecDobra && !bladObrazu.isEmpty() ? bladObrazu : siec; }
    boolean dobrze() { return siecDobra && bladObrazu.isEmpty(); }

    private void zapamietaj(Kod k) {
        kod = k;
        SharedPreferences.Editor e = pamiec(this).edit().putString("id", k.id).putString("klucz", k.klucz);
        if (k.przekaznik == null) e.remove("adres").remove("login").remove("haslo");
        else e.putString("adres", k.przekaznik.adres).putString("login", k.przekaznik.login).putString("haslo", k.przekaznik.haslo);
        e.apply();
    }

    static void odswiez() { glowny.post(new Runnable() { @Override public void run() { if (widok != null) widok.odswiez(); } }); }

    /** Opis zdarzeń do pomocy. Bez kluczy, haseł i adresów w sieci. */
    void zapisz(String t) {
        Log.i(LOG, t);
        t = t.replaceAll("kam-[0-9a-f]+", "kam-…").replaceAll("[0-9a-f]{24,}", "…").replaceAll("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b", "x.x.x.x");
        synchronized (dziennik) { dziennik.add(new SimpleDateFormat("HH:mm:ss ", Locale.US).format(new Date()) + t); while (dziennik.size() > 300) dziennik.poll(); }
    }
    String dziennik() { StringBuilder s = new StringBuilder(); synchronized (dziennik) { for (String x : dziennik) s.append(x).append('\n'); } return s.toString(); }
    static int wersja(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (PackageManager.NameNotFoundException e) { return 0; } }

    /** Wersje 1–5 trzymały kod i przekaźnik w pamięci strony. Odczytujemy je raz, żeby nic nie wpisywać ponownie. */
    @SuppressLint({ "SetJavaScriptEnabled", "AddJavascriptInterface" })
    private void zeStarejWersji() {
        siec = "Przenoszę ustawienia…";
        try {
            stare = new WebView(this);
            stare.getSettings().setJavaScriptEnabled(true);
            stare.getSettings().setDomStorageEnabled(true);
            stare.addJavascriptInterface(new Object() {
                @JavascriptInterface public void daj(final String para, final String prz) { glowny.post(new Runnable() { @Override public void run() { przeniesione(para, prz); } }); }
            }, "Most");
            stare.setWebViewClient(new WebViewClient() {
                public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
                @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                    return new WebResourceResponse("text/html", "utf-8", new ByteArrayInputStream("<script>Most.daj(localStorage.getItem('kamera-para'),localStorage.getItem('kamera-przekaznik'))</script>".getBytes(Kod.UTF8)));
                }
            });
            stare.loadUrl(Kod.STRONA + "przenies.html");
        } catch (RuntimeException e) { zapisz("Przenoszenie: " + e); przeniesione(null, null); return; }
        glowny.postDelayed(new Runnable() { @Override public void run() { przeniesione(null, null); } }, 20000);
    }
    private void przeniesione(String para, String prz) {
        if (ta != this || kod != null) return;
        Kod.Przekaznik p = null;
        try { if (prz != null) { JSONObject o = new JSONObject(prz); p = Kod.Przekaznik.z(o.optString("adres"), o.optString("login"), o.optString("haslo")); } } catch (org.json.JSONException e) { zapisz("Stary przekaźnik nieczytelny"); }
        Kod k = null;
        try { if (para != null) { JSONObject o = new JSONObject(para); if (Kod.dobry(o.optString("id"), o.optString("klucz"))) k = new Kod(o.getString("id"), o.getString("klucz"), p); } } catch (org.json.JSONException e) { zapisz("Stary kod nieczytelny"); }
        zapisz("Ustawienia ze starej wersji: kod " + (k != null) + ", przekaźnik " + (p != null));
        zapamietaj(k != null ? k : Kod.nowy(p));
        if (stare != null) { stare.destroy(); stare = null; }
        ruszaj();
    }

    private Notification powiadomienie() {
        Notification.Builder b = new Notification.Builder(this);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Class<?> k = Class.forName("android.app.NotificationChannel");
                Object kanal = k.getConstructor(String.class, CharSequence.class, int.class).newInstance(KANAL, "Kamera nadaje", 2);
                NotificationManager.class.getMethod("createNotificationChannel", k).invoke(getSystemService(NOTIFICATION_SERVICE), kanal);
                b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(this, KANAL);
            } catch (Exception e) { Log.e(LOG, "Kanał powiadomień", e); }
        }
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return b.setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Kamera nadaje").setContentText("Działa także przy zgaszonym ekranie")
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Ekran.class), fl))
            .addAction(new Notification.Action.Builder(0, "Wyłącz kamerę", PendingIntent.getService(this, 1, new Intent(this, Usluga.class).setAction(STOP), fl)).build())
            .setOngoing(true).build();
    }
}
