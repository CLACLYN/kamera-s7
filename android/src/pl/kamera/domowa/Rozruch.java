package pl.kamera.domowa;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

/** Włącza kamerę po uruchomieniu telefonu i po aktualizacji aplikacji. */
public class Rozruch extends BroadcastReceiver {
    private static final String BUDZIK = "pl.kamera.domowa.BUDZIK";

    /** Co kwadrans sprawdza, czy kamera działa, i w razie czego ją włącza. */
    static void nastawBudzik(Context c) {
        PendingIntent p = PendingIntent.getBroadcast(c, 2, new Intent(c, Rozruch.class).setAction(BUDZIK), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 900000, 900000, p);
    }

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (BUDZIK.equals(a)) { if (Usluga.maNadawac(c) && Usluga.maZgode(c)) Usluga.uruchom(c); return; }
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        if (!Usluga.maNadawac(c) || !Usluga.maZgode(c)) return;
        /* Od Androida 11 usługa włączona z tła nie dostaje aparatu, więc trzeba na chwilę pokazać ekran aplikacji. */
        if (Build.VERSION.SDK_INT >= 30 && Settings.canDrawOverlays(c)) {
            c.startActivity(new Intent(c, Ekran.class).putExtra("rozruch", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        Usluga.uruchom(c);
    }
}
