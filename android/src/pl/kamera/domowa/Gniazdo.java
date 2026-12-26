package pl.kamera.domowa;

import android.util.Base64;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Mały klient WebSocket. Czyta i pisze w swoich wątkach, więc nikogo nie zatrzymuje. */
final class Gniazdo {
    interface Sluchacz { void otwarte(); void wiadomosc(String t); void zamkniete(String powod); }

    private final Sluchacz s;
    private final ExecutorService pisarz = Executors.newSingleThreadExecutor();
    private final SecureRandom los = new SecureRandom();
    private volatile Socket gn;
    private volatile OutputStream wy;
    private volatile boolean koniec;

    Gniazdo(final URI u, Sluchacz s) {
        this.s = s;
        Thread t = new Thread(new Runnable() { @Override public void run() {
            String powod = "koniec";
            try { czytaj(u); } catch (Exception e) { powod = e.getClass().getSimpleName() + ": " + e.getMessage(); }
            boolean sam = koniec;
            zamknij();
            if (!sam) Gniazdo.this.s.zamkniete(powod);
        } }, "gniazdo");
        t.setDaemon(true);
        t.start();
    }

    private void czytaj(URI u) throws Exception {
        boolean tls = "wss".equals(u.getScheme());
        int port = u.getPort() > 0 ? u.getPort() : tls ? 443 : 80;
        Socket zwykle = polacz(u.getHost(), port);
        zwykle.setSoTimeout(60000);
        zwykle.setTcpNoDelay(true);
        if (tls) {
            SSLSocket x = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(zwykle, u.getHost(), port, true);
            gn = x;
            x.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(u.getHost(), x.getSession())) throw new IOException("Zły certyfikat");
        }
        byte[] k = new byte[16];
        los.nextBytes(k);
        OutputStream o = gn.getOutputStream();
        o.write(("GET " + u.getRawPath() + "?" + u.getRawQuery() + " HTTP/1.1\r\nHost: " + u.getHost() + (u.getPort() > 0 ? ":" + port : "") + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: "
            + Base64.encodeToString(k, Base64.NO_WRAP) + "\r\nOrigin: https://claclyn.github.io\r\n\r\n").getBytes("US-ASCII"));
        o.flush();
        DataInputStream w = new DataInputStream(new BufferedInputStream(gn.getInputStream()));
        String pierwsza = linia(w);
        while (!linia(w).isEmpty()) { /* nagłówki */ }
        if (!pierwsza.contains(" 101")) throw new IOException(pierwsza);
        wy = o;
        s.otwarte();
        ByteArrayOutputStream calosc = new ByteArrayOutputStream();
        while (!koniec) {
            int a = w.readUnsignedByte(), b = w.readUnsignedByte(), kod = a & 15;
            long n = b & 127;
            if (n == 126) n = w.readUnsignedShort(); else if (n == 127) n = w.readLong();
            if (n < 0 || n > 1 << 20 || calosc.size() > 1 << 20) throw new IOException("Za duża wiadomość");
            byte[] m = new byte[4];
            if ((b & 128) != 0) w.readFully(m);
            byte[] d = new byte[(int) n];
            w.readFully(d);
            if ((b & 128) != 0) for (int i = 0; i < d.length; i++) d[i] ^= m[i & 3];
            if (kod == 8) throw new IOException("Serwer zamknął połączenie");
            else if (kod == 9) ramka(10, d);
            else if (kod < 3) {
                calosc.write(d);
                if ((a & 128) != 0) { String t = calosc.toString("UTF-8"); calosc.reset(); s.wiadomosc(t); }
            }
        }
    }

    /** Najpierw IPv4: w części sieci IPv6 jest zgłaszane, ale nie działa, i każda próba kosztowałaby kilkanaście sekund. */
    private Socket polacz(String host, int port) throws IOException {
        IOException blad = new IOException("Brak adresu");
        InetAddress[] adresy = InetAddress.getAllByName(host);
        for (int v6 = 0; v6 < 2; v6++) for (InetAddress a : adresy) {
            if ((a instanceof Inet6Address) != (v6 == 1) || koniec) continue;
            Socket g = new Socket();
            gn = g;
            try { g.connect(new InetSocketAddress(a, port), 6000); return g; } catch (IOException e) { blad = e; g.close(); }
        }
        throw blad;
    }

    private static String linia(DataInputStream w) throws IOException {
        StringBuilder s = new StringBuilder();
        for (int c; (c = w.readUnsignedByte()) != '\n'; ) { if (c != '\r') s.append((char) c); if (s.length() > 8192) throw new IOException("Nagłówek"); }
        return s.toString();
    }

    void wyslij(String t) { ramka(1, t.getBytes(Kod.UTF8)); }
    /** Serwer musi odpowiedzieć. Brak odpowiedzi przez minutę oznacza martwe połączenie. */
    void ping() { ramka(9, new byte[0]); }

    private void ramka(final int kod, final byte[] d) {
        if (koniec) return;
        try {
            pisarz.execute(new Runnable() { @Override public void run() {
                OutputStream o = wy;
                if (o == null) return;
                byte[] m = new byte[4];
                los.nextBytes(m);
                ByteArrayOutputStream r = new ByteArrayOutputStream(d.length + 14);
                r.write(128 | kod);
                if (d.length < 126) r.write(128 | d.length);
                else if (d.length < 65536) { r.write(254); r.write(d.length >> 8); r.write(d.length); }
                else { r.write(255); for (int i = 56; i >= 0; i -= 8) r.write((int) ((long) d.length >> i)); }
                r.write(m, 0, 4);
                for (int i = 0; i < d.length; i++) r.write(d[i] ^ m[i & 3]);
                try { o.write(r.toByteArray()); o.flush(); } catch (IOException e) { zamknijGniazdo(); }
            } });
        } catch (java.util.concurrent.RejectedExecutionException e) { /* zamykamy */ }
    }

    void zamknij() { koniec = true; pisarz.shutdown(); zamknijGniazdo(); }
    private void zamknijGniazdo() {
        final Socket g = gn;
        if (g == null) return;
        /* Zamknięcie TLS pisze do sieci, a tego nie wolno robić na głównym wątku. */
        new Thread(new Runnable() { @Override public void run() { try { g.close(); } catch (Exception e) { /* trudno */ } } }).start();
    }
}
