package pl.kamera.domowa;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.util.Collections;

/** Ekran kamery ze zwykłych elementów Androida. Zamknięcie go nie wyłącza kamery. */
public class Ekran extends Activity implements Usluga.Widok {
    private static final int CZERWONY = 0xffb3261e, TLO = 0xfff4f6fb, TEKST = 0xff0d1220, DRUGI = 0xff4d5870, OBW = 0xffd7deea;
    private final Handler zegar = new Handler();
    private LinearLayout lista, formularz;
    private TextView stan, kropka, zewn, wynik;
    private ImageView obraz, qr;
    private Button podglad, zgoda, mikrofon, glosnik, nowsza;
    private View reszta;
    private EditText adres, login, haslo;
    private String narysowany;
    private boolean widoczny, pytamy, sprawdzane;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getIntent().getBooleanExtra("rozruch", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        zbuduj();
        if (b == null) przyjmij(getIntent());
        if (!Usluga.maZgode(this)) zapytaj();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); przyjmij(i); }
    @Override protected void onStart() { super.onStart(); widoczny = true; Usluga.widok = this; wlacz(); pokazPodglad(true); odswiez(); }
    @Override protected void onStop() { widoczny = false; pokazPodglad(false); if (Usluga.widok == this) Usluga.widok = null; super.onStop(); }
    @Override protected void onResume() { super.onResume(); if (Usluga.maZgode(this)) ustawieniaTelefonu(); }

    private void wlacz() { if (Usluga.maZgode(this)) { Usluga.ustawNadawanie(this, true); Usluga.uruchom(this); } }

    /* ---- wygląd ---- */
    private int dp(float x) { return Math.round(x * getResources().getDisplayMetrics().density); }
    private GradientDrawable tlo(int kolor, int obw) { GradientDrawable g = new GradientDrawable(); g.setColor(kolor); g.setCornerRadius(dp(14)); if (obw != 0) g.setStroke(dp(1), obw); return g; }
    private TextView tekst(String t, float r, int kolor, boolean gruby) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextSize(r); v.setTextColor(kolor);
        if (gruby) v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return v;
    }
    private <T extends View> T dodaj(LinearLayout l, T v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = l.getChildCount() == 0 ? 0 : dp(14);
        l.addView(v, p);
        return v;
    }
    private Button przycisk(String t, boolean glowny, View.OnClickListener o) {
        Button b = new Button(this);
        b.setText(t); b.setAllCaps(false); b.setTextSize(glowny ? 20 : 18); b.setMinHeight(dp(56));
        b.setTextColor(glowny ? Color.WHITE : TEKST);
        b.setBackground(tlo(glowny ? CZERWONY : Color.WHITE, glowny ? 0 : OBW));
        b.setOnClickListener(o);
        return b;
    }
    private Button ikona(LinearLayout l, View.OnClickListener o) {
        Button b = przycisk("", false, o);
        b.setTextSize(17); b.setMinHeight(dp(92));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
        if (l.getChildCount() > 0) p.leftMargin = dp(12);
        l.addView(b, p);
        return b;
    }
    private void pokazIkone(Button b, String znak, String opis, boolean tak) {
        b.setText(znak + "\n" + opis + ": " + (tak ? "TAK" : "NIE"));
        b.setTextColor(tak ? Color.WHITE : TEKST);
        b.setBackground(tlo(tak ? 0xff1a7f37 : Color.WHITE, tak ? 0 : OBW));
    }
    private LinearLayout karta() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setBackground(tlo(Color.WHITE, OBW)); l.setPadding(dp(16), dp(16), dp(16), dp(16)); return l; }
    private EditText pole(LinearLayout l, String opis, int typ) {
        dodaj(l, tekst(opis, 16, DRUGI, false));
        EditText e = new EditText(this);
        e.setInputType(typ); e.setSingleLine(true); e.setTextSize(18); e.setTextColor(TEKST);
        l.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private void zbuduj() {
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(TLO); s.setFitsSystemWindows(true);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(16), dp(16), dp(16), dp(24));
        s.addView(lista);
        LinearLayout g = karta();
        g.setBackground(tlo(CZERWONY, 0));
        g.addView(tekst("Nadaję", 26, Color.WHITE, true));
        g.addView(tekst("Ten telefon jest kamerą", 16, Color.WHITE, false));
        dodaj(lista, g);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        kropka = tekst("●", 24, DRUGI, false);
        stan = tekst("Uruchamiam…", 20, TEKST, true);
        stan.setPadding(dp(10), 0, 0, 0);
        r.addView(kropka); r.addView(stan);
        dodaj(lista, r);
        zgoda = dodaj(lista, przycisk("Pozwól na aparat", true, new View.OnClickListener() { @Override public void onClick(View v) {
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) zapytaj();
            else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        } }));
        zgoda.setVisibility(View.GONE);
        nowsza = dodaj(lista, przycisk("Zainstaluj nową wersję aplikacji", true, new View.OnClickListener() { @Override public void onClick(View v) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Kod.STRONA + "kamera.apk"))); } catch (RuntimeException e) { /* brak przeglądarki */ }
        } }));
        nowsza.setVisibility(View.GONE);
        LinearLayout x = new LinearLayout(this);
        x.setOrientation(LinearLayout.VERTICAL);
        reszta = dodaj(lista, x);
        LinearLayout ik = dodaj(x, new LinearLayout(this));
        mikrofon = ikona(ik, new View.OnClickListener() { @Override public void onClick(View v) { przelaczMikrofon(); } });
        glosnik = ikona(ik, new View.OnClickListener() { @Override public void onClick(View v) { przelaczGlosnik(); } });
        obraz = dodaj(x, new ImageView(this));
        obraz.setAdjustViewBounds(true); obraz.setMaxHeight(dp(300)); obraz.setMinimumHeight(dp(160)); obraz.setBackground(tlo(Color.BLACK, 0));
        podglad = dodaj(x, przycisk("Pokaż podgląd na minutę", false, new View.OnClickListener() { @Override public void onClick(View v) { pokazPodglad(true); } }));
        dodaj(x, tekst("Możesz zgasić ekran, kamera dalej nadaje. Po ponownym włączeniu telefonu uruchomi się sama. Zostaw telefon pod ładowarką.", 16, DRUGI, false));

        LinearLayout k = dodaj(x, karta());
        dodaj(k, tekst("Połącz drugi telefon", 20, TEKST, true));
        dodaj(k, tekst("Na drugim telefonie otwórz stronę kamery, wybierz „Oglądam” i zeskanuj ten kod.", 16, DRUGI, false));
        qr = dodaj(k, new ImageView(this));
        qr.setAdjustViewBounds(true); qr.setMaxHeight(dp(300));
        dodaj(k, przycisk("Wyślij link", false, new View.OnClickListener() { @Override public void onClick(View v) { if (Usluga.ta != null && Usluga.ta.kod != null) wyslij(Usluga.ta.kod.link(), "Wyślij link"); } }));
        dodaj(k, tekst("Kto ma ten kod lub link, widzi obraz. Dawaj go tylko zaufanym osobom.", 16, DRUGI, false));

        LinearLayout z = dodaj(x, karta());
        zewn = dodaj(z, tekst("", 18, TEKST, true));
        zewn.setMinHeight(dp(44)); zewn.setGravity(Gravity.CENTER_VERTICAL);
        formularz = new LinearLayout(this);
        formularz.setOrientation(LinearLayout.VERTICAL); formularz.setVisibility(View.GONE);
        dodaj(z, formularz);
        zewn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { formularz.setVisibility(formularz.getVisibility() == View.GONE ? View.VISIBLE : View.GONE); } });
        int zwykly = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        adres = pole(formularz, "Adres serwera", zwykly | InputType.TYPE_TEXT_VARIATION_URI);
        login = pole(formularz, "Nazwa użytkownika", zwykly | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        haslo = pole(formularz, "Hasło", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        dodaj(formularz, przycisk("Sprawdź i zapisz", true, new View.OnClickListener() { @Override public void onClick(View v) { zapiszPrzekaznik(); } }));
        wynik = dodaj(formularz, tekst("", 16, DRUGI, false));

        dodaj(x, przycisk("🔄 Zmień obiektyw przód / tył", false, new View.OnClickListener() { @Override public void onClick(View v) { if (Usluga.ta != null) Usluga.ta.zmienObiektyw(); pokazPodglad(true); } }));
        dodaj(x, przycisk("Odłącz wszystkie telefony", false, new View.OnClickListener() { @Override public void onClick(View v) {
            new AlertDialog.Builder(Ekran.this).setMessage("Wszystkie telefony stracą podgląd i będą musiały zeskanować nowy kod. Odłączyć?").setNegativeButton("Nie", null)
                .setPositiveButton("Odłącz", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int i) { if (Usluga.ta != null) Usluga.ta.odlaczWszystkich(); } }).show();
        } }));
        dodaj(x, przycisk("Wyślij opis działania", false, new View.OnClickListener() { @Override public void onClick(View v) { if (Usluga.ta != null) wyslij(Usluga.ta.dziennik(), "Wyślij opis działania"); } }));
        dodaj(x, tekst("Wersja aplikacji " + Usluga.wersja(this), 15, DRUGI, false));
        setContentView(s);
    }

    private void wyslij(String t, String tytul) { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), tytul)); }

    /* ---- stan ---- */
    @Override public void odswiez() {
        Usluga u = Usluga.ta;
        boolean zg = Usluga.maZgode(this);
        zgoda.setVisibility(zg ? View.GONE : View.VISIBLE);
        reszta.setVisibility(zg ? View.VISIBLE : View.GONE);
        if (!zg) { stan.setText("Brak zgody na aparat"); kropka.setTextColor(CZERWONY); return; }
        if (u == null) { stan.setText(widoczny ? "Kamera wyłączona" : ""); kropka.setTextColor(DRUGI); return; }
        nowsza.setVisibility(u.jestNowsza ? View.VISIBLE : View.GONE);
        pokazIkone(mikrofon, "🎤", "Słyszą mnie", Usluga.maMikrofon(this));
        pokazIkone(glosnik, u.ktosMowi ? "🔊 Ktoś mówi" : "🔊", "Mogą mówić", Usluga.maGlosnik(this));
        stan.setText(u.stan());
        kropka.setTextColor(u.dobrze() ? 0xff1a7f37 : CZERWONY);
        if (widoczny && podglad.getVisibility() == View.GONE) u.pokazuj(true);
        int p = u.przekaznik;
        zewn.setText("Oglądanie spoza domu: " + (p == Nadajnik.DZIALA ? "✅ działa" : p == Nadajnik.SPRAWDZAM ? "sprawdzam…" : p == Nadajnik.BRAK ? "❌ niewłączone" : "❌ nie działa") + "\n(dotknij, żeby zmienić)");
        if (sprawdzane && p != Nadajnik.SPRAWDZAM) {
            sprawdzane = false;
            wynik.setText(p == Nadajnik.DZIALA ? "Działa i jest zapisane." : "Przekaźnik nie odpowiada. Sprawdź adres, nazwę, hasło i internet.");
            if (p == Nadajnik.DZIALA) haslo.setText("");
        }
        if (u.kod != null && !u.kod.link().equals(narysowany)) rysujKod(u.kod.link());
    }
    @Override public void podglad(Bitmap b) { if (widoczny && podglad.getVisibility() == View.GONE) obraz.setImageBitmap(b); }

    private final Runnable gas = new Runnable() { @Override public void run() { pokazPodglad(false); } };
    private void pokazPodglad(boolean x) {
        zegar.removeCallbacks(gas);
        obraz.setVisibility(x ? View.VISIBLE : View.GONE);
        podglad.setVisibility(x ? View.GONE : View.VISIBLE);
        if (!x) obraz.setImageDrawable(null);
        if (Usluga.ta != null) Usluga.ta.pokazuj(x);
        if (x) zegar.postDelayed(gas, 60000);
    }

    private void rysujKod(String t) {
        narysowany = t;
        try {
            BitMatrix m = new QRCodeWriter().encode(t, BarcodeFormat.QR_CODE, 0, 0, Collections.singletonMap(EncodeHintType.MARGIN, 3));
            int n = m.getWidth(), skala = Math.max(1, dp(290) / n);
            int[] p = new int[n * skala * n * skala];
            for (int y = 0; y < n * skala; y++) for (int x = 0; x < n * skala; x++) p[y * n * skala + x] = m.get(x / skala, y / skala) ? Color.BLACK : Color.WHITE;
            qr.setImageBitmap(Bitmap.createBitmap(p, n * skala, n * skala, Bitmap.Config.ARGB_8888));
        } catch (Exception e) { qr.setImageDrawable(null); }
    }

    private void zapiszPrzekaznik() {
        Kod.Przekaznik p = Kod.Przekaznik.z(adres.getText().toString(), login.getText().toString(), haslo.getText().toString());
        if (p == null) { wynik.setText("Adres jest niepełny albo brakuje nazwy lub hasła."); return; }
        if (Usluga.ta == null) return;
        wynik.setText("Sprawdzam, to może potrwać pół minuty…");
        Usluga.ta.przekaznik = Nadajnik.SPRAWDZAM;
        sprawdzane = true;
        Usluga.ta.ustawPrzekaznik(p);
    }

    /* ---- mikrofon: włącza go tylko ktoś, kto trzyma ten telefon ---- */
    private void przelaczMikrofon() {
        if (Usluga.ta == null) return;
        if (Usluga.maMikrofon(this)) { Usluga.ta.ustawMikrofon(false); return; }
        new AlertDialog.Builder(this).setTitle("Włączyć mikrofon?")
            .setMessage("Telefony połączone z kamerą będą słyszeć, co się tu dzieje. Uprzedź domowników i gości.").setNegativeButton("Nie", null)
            .setPositiveButton("Włącz", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int n) {
                if (Usluga.zgodaMikrofon(Ekran.this)) { if (Usluga.ta != null) Usluga.ta.ustawMikrofon(true); }
                else requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 2);
            } }).show();
    }

    private void przelaczGlosnik() {
        if (Usluga.ta == null) return;
        if (Usluga.maGlosnik(this)) { Usluga.ta.ustawGlosnik(false); return; }
        new AlertDialog.Builder(this).setTitle("Pozwolić mówić przez ten telefon?")
            .setMessage("Telefony połączone z kamerą będą mogły odezwać się z tego głośnika. Jeśli jest ściszony, sam się podgłośni.").setNegativeButton("Nie", null)
            .setPositiveButton("Tak", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int n) { if (Usluga.ta != null) Usluga.ta.ustawGlosnik(true); } }).show();
    }

    /* ---- zgody i przenoszenie ---- */
    private void zapytaj() { if (!pytamy && Build.VERSION.SDK_INT >= 23) { pytamy = true; requestPermissions(new String[] { Manifest.permission.CAMERA }, 1); } }
    @Override public void onRequestPermissionsResult(int kod, String[] p, int[] w) {
        if (kod == 2) {
            if (Usluga.zgodaMikrofon(this)) { if (Usluga.ta != null) Usluga.ta.ustawMikrofon(true); }
            else new AlertDialog.Builder(this).setMessage("Bez zgody mikrofon się nie włączy. Zgodę możesz dać w Ustawieniach: Aplikacje, Kamera domowa, Uprawnienia.").setPositiveButton("OK", null).show();
            return;
        }
        pytamy = false; wlacz(); odswiez(); }

    /** Bez tych zgód telefon może uśpić kamerę albo nie włączyć jej po restarcie. Pytamy raz o każdą. */
    private void ustawieniaTelefonu() {
        if (Build.VERSION.SDK_INT < 23) return;
        SharedPreferences s = Usluga.pamiec(this);
        Uri ja = Uri.parse("package:" + getPackageName());
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (!pm.isIgnoringBatteryOptimizations(getPackageName()) && !s.getBoolean("pytano-bateria", false)) {
                s.edit().putBoolean("pytano-bateria", true).apply();
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ja));
            } else if (Build.VERSION.SDK_INT >= 30 && !Settings.canDrawOverlays(this) && !s.getBoolean("pytano-start", false)) {
                s.edit().putBoolean("pytano-start", true).apply();
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, ja));
            }
        } catch (RuntimeException e) { /* Ten telefon nie ma takiego ekranu ustawień. */ }
    }

    /** Każda strona może otworzyć ten link, dlatego kamerę przenosimy dopiero po potwierdzeniu. */
    private void przyjmij(Intent i) {
        Uri u = i.getData();
        if (u == null || !"kameras7".equals(u.getScheme())) return;
        final Kod k = Kod.odczytaj(u.getEncodedQuery());
        i.setData(null);
        if (k == null) return;
        new AlertDialog.Builder(this)
            .setTitle("Przenieść kamerę do aplikacji?")
            .setMessage("Potwierdź tylko wtedy, gdy przed chwilą dotknięto przycisku „Przenieś kamerę do aplikacji” na tym telefonie. Inaczej ktoś obcy mógłby zobaczyć obraz.")
            .setNegativeButton("Nie", null)
            .setPositiveButton("Przenieś", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int n) { Usluga.przenies(Ekran.this, k); } }).show();
    }
}
