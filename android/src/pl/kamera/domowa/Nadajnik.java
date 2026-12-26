package pl.kamera.domowa;

import java.net.URI;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.webrtc.DataChannel;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.RtpParameters;
import org.webrtc.RtpReceiver;
import org.webrtc.RtpSender;
import org.webrtc.RtpTransceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;

/**
 * Łączy kamerę z telefonami oglądającymi. Mówi tym samym językiem co strona (PeerJS).
 * Wszystko dzieje się w jednym własnym wątku, nigdy w wątku ekranu.
 */
class Nadajnik {
    interface Fabryka { PeerConnection polaczenie(PeerConnection.RTCConfiguration c, PeerConnection.Observer o); MediaStreamTrack tor(); MediaStreamTrack dzwiek(); boolean wolnoMowic(); }
    interface Sluchacz { void stan(String tekst, boolean dobrze); void przekaznik(int stan); void dziennik(String t); void zmienObiektyw(); void mowi(boolean ktos); }

    static final int BRAK = 0, SPRAWDZAM = 1, DZIALA = 2, NIE_DZIALA = 3;
    private static final int MAKS = 4;
    static String serwer = "wss://0.peerjs.com/peerjs";

    private final Fabryka f;
    private final Sluchacz s;
    private final String zeton;
    private final ScheduledExecutorService w = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override public Thread newThread(Runnable r) { Thread t = new Thread(r, "nadajnik"); t.setDaemon(true); return t; }
    });
    private final Map<String, Widz> widzowie = new LinkedHashMap<>();
    private Kod kod;
    private Gniazdo g;
    private boolean otwarte, zajete, koniec;
    private int proba, nrDrog;
    private long ostatniaZmiana = System.nanoTime() - 10000000000L;
    private List<String> drogi;

    private final class Widz {
        final String peer, wyzwanie = Kod.losowy(16);
        final long od = System.nanoTime();
        Lacze dane, obraz, glos;
        DataChannel kanal;
        boolean ogladaPrawda, slychac;
        Widz(String p) { peer = p; }
    }
    private final class Lacze {
        final String id, typ;
        PeerConnection pc;
        boolean zdalny;
        final List<IceCandidate> czekaja = new ArrayList<>();
        Lacze(String id, String typ) { this.id = id; this.typ = typ; }
        void dodaj(IceCandidate c) { if (zdalny) pc.addIceCandidate(c); else if (czekaja.size() < 100) czekaja.add(c); }
        void gotowe() { zdalny = true; for (IceCandidate c : czekaja) pc.addIceCandidate(c); czekaja.clear(); }
    }

    Nadajnik(Fabryka f, Kod k, String zeton, Sluchacz s) {
        this.f = f; this.s = s; this.zeton = zeton; kod = k;
        wykonaj(new Runnable() { @Override public void run() { sprawdzDrogi(); lacz(); } });
        w.scheduleWithFixedDelay(chron(new Runnable() { @Override public void run() { puls(); } }), 5, 5, TimeUnit.SECONDS);
        w.scheduleWithFixedDelay(chron(new Runnable() { @Override public void run() { if (drogi == null) sprawdzDrogi(); } }), 2, 2, TimeUnit.MINUTES);
    }

    private Runnable chron(final Runnable r) { return new Runnable() { @Override public void run() { try { r.run(); } catch (Throwable t) { s.dziennik("Błąd: " + t); } } }; }
    private void wykonaj(Runnable r) { try { w.execute(chron(r)); } catch (java.util.concurrent.RejectedExecutionException e) { /* już zamknięty */ } }
    private void zaChwile(Runnable r, long ms) { try { w.schedule(chron(r), ms, TimeUnit.MILLISECONDS); } catch (java.util.concurrent.RejectedExecutionException e) { /* już zamknięty */ } }

    void zmien(final Kod k) { wykonaj(new Runnable() { @Override public void run() {
        kod = k; rozlaczWszystkich(); proba = 0; zajete = false;
        if (g != null) g.zamknij(); g = null; otwarte = false;
        sprawdzDrogi(); lacz();
    } }); }
    /** Po zmianie mikrofonu telefony oglądające łączą się same od nowa, już z dźwiękiem albo bez. */
    void odnowPolaczenia() { wykonaj(new Runnable() { @Override public void run() { rozlaczWszystkich(); } }); }
    void zamknij() { wykonaj(new Runnable() { @Override public void run() { koniec = true; rozlaczWszystkich(); if (g != null) g.zamknij(); g = null; w.shutdown(); } }); }

    /* ---- serwer, przez który telefony się odnajdują ---- */
    private void lacz() {
        if (koniec) return;
        otwarte = false;
        stan();
        final Gniazdo[] moje = new Gniazdo[1];
        g = moje[0] = new Gniazdo(URI.create(serwer + "?key=peerjs&id=" + kod.id + "&token=" + zeton + "&version=1.5.5"), new Gniazdo.Sluchacz() {
            @Override public void otwarte() { s.dziennik("Połączono z serwerem"); }
            @Override public void wiadomosc(final String t) { wykonaj(new Runnable() { @Override public void run() { if (g == moje[0]) try { odbierz(new JSONObject(t)); } catch (org.json.JSONException e) { s.dziennik("Zła wiadomość"); } } }); }
            @Override public void zamkniete(final String p) { wykonaj(new Runnable() { @Override public void run() { if (g == moje[0]) { s.dziennik("Serwer: " + p); ponow(); } } }); }
        });
    }
    private void ponow() {
        g = null; otwarte = false; stan();
        final int nr = ++proba;
        zaChwile(new Runnable() { @Override public void run() { if (g == null && nr == proba) lacz(); } }, Math.min(15000, 2000L * nr));
    }
    private void wyslij(String typ, String do_, JSONObject tresc) {
        try { if (g != null) g.wyslij(new JSONObject().put("type", typ).put("dst", do_).put("payload", tresc).toString()); } catch (org.json.JSONException e) { s.dziennik("Błąd: " + e); }
    }
    private int ktoryPuls;
    private void puls() {
        if (g != null && otwarte) { g.wyslij("{\"type\":\"HEARTBEAT\"}"); if (++ktoryPuls % 4 == 0) g.ping(); }
        long teraz = System.nanoTime();
        for (Widz x : new ArrayList<>(widzowie.values())) if (x.obraz == null && teraz - x.od > 40e9) rozlacz(x, "nie dokończył łączenia");
        stan();
    }

    private void odbierz(JSONObject m) throws org.json.JSONException {
        String typ = m.optString("type"), od = m.optString("src");
        JSONObject p = m.optJSONObject("payload");
        if (typ.equals("OPEN")) { otwarte = true; zajete = false; proba = 0; stan(); return; }
        if (typ.equals("ID-TAKEN")) { zajete = true; s.dziennik("Ten kod jest zajęty przez inną kamerę"); Gniazdo x = g; proba = 4; ponow(); if (x != null) x.zamknij(); return; }
        if (typ.equals("ERROR") || typ.equals("INVALID-KEY")) { s.dziennik("Serwer zgłasza " + typ); return; }
        if (od.isEmpty()) return;
        if (typ.equals("LEAVE")) { Widz x = widzowie.get(od); if (x != null && x.obraz == null) rozlacz(x, "wyszedł"); return; }
        if (p == null) return;
        String id = p.optString("connectionId");
        if (typ.equals("OFFER") && p.optString("type").equals("data")) { nowyWidz(od, id, p.getJSONObject("sdp").getString("sdp")); return; }
        Widz x = widzowie.get(od);
        if (x == null) return;
        if (typ.equals("OFFER") && p.optString("type").equals("media")) { przyjmijGlos(x, id, p.getJSONObject("sdp").getString("sdp")); return; }
        final Lacze l = x.dane != null && x.dane.id.equals(id) ? x.dane : x.obraz != null && x.obraz.id.equals(id) ? x.obraz : x.glos != null && x.glos.id.equals(id) ? x.glos : null;
        if (l == null) return;
        if (typ.equals("CANDIDATE")) {
            JSONObject c = p.getJSONObject("candidate");
            if (!c.optString("candidate").isEmpty()) l.dodaj(new IceCandidate(c.optString("sdpMid"), c.optInt("sdpMLineIndex"), c.getString("candidate")));
        } else if (typ.equals("ANSWER") && l == x.obraz) {
            l.pc.setRemoteDescription(new Sdp("odpowiedź") { @Override void ustawione() { l.gotowe(); } }, new SessionDescription(SessionDescription.Type.ANSWER, p.getJSONObject("sdp").getString("sdp")));
        }
    }

    /* ---- telefon oglądający ---- */
    private void nowyWidz(final String peer, String id, String sdp) {
        if (widzowie.containsKey(peer)) return;
        /* Oglądający po każdej nieudanej próbie wraca pod nową nazwą. Najstarsza niedokończona próba ustępuje miejsca. */
        if (widzowie.size() >= MAKS) {
            Widz stary = null;
            for (Widz x : widzowie.values()) if (!x.ogladaPrawda) { stary = x; break; }
            if (stary == null) { s.dziennik("Za dużo oglądających"); return; }
            rozlacz(stary, "ustępuje miejsca");
        }
        s.dziennik("Telefon próbuje się połączyć");
        final Widz x = new Widz(peer);
        final Lacze l = x.dane = new Lacze(id, "data");
        widzowie.put(peer, x);
        l.pc = f.polaczenie(ustawienia(), new Obserwator(x, l));
        if (l.pc == null) { rozlacz(x, "brak połączenia"); return; }
        l.pc.setRemoteDescription(new Sdp("oferta") {
            @Override void ustawione() {
                l.gotowe();
                l.pc.createAnswer(new Sdp("moja odpowiedź") { @Override void utworzone(final SessionDescription d) {
                    l.pc.setLocalDescription(new Sdp("ustawienie odpowiedzi") { @Override void ustawione() { opis(x, l, "ANSWER", d); } }, d);
                } }, new MediaConstraints());
            }
        }, new SessionDescription(SessionDescription.Type.OFFER, sdp));
    }
    private void opis(Widz x, Lacze l, String typ, SessionDescription d) {
        if (widzowie.get(x.peer) != x) return;
        try { wyslij(typ, x.peer, new JSONObject().put("sdp", new JSONObject().put("type", typ.toLowerCase(java.util.Locale.ROOT)).put("sdp", d.description)).put("type", l.typ).put("connectionId", l.id)); }
        catch (org.json.JSONException e) { s.dziennik("Błąd: " + e); }
    }

    private void kanal(final Widz x, final DataChannel k) {
        if (widzowie.get(x.peer) != x || x.kanal != null) return;
        x.kanal = k;
        k.registerObserver(new DataChannel.Observer() {
            boolean przywitany;
            @Override public void onBufferedAmountChange(long n) { }
            @Override public void onStateChange() { wykonaj(new Runnable() { @Override public void run() { powitaj(); } }); }
            @Override public void onMessage(DataChannel.Buffer b) {
                if (b.data.remaining() > 65536) return;
                final byte[] d = new byte[b.data.remaining()];
                b.data.get(d);
                wykonaj(new Runnable() { @Override public void run() { powitaj(); wiadomosc(x, d); } });
            }
            void powitaj() {
                if (widzowie.get(x.peer) != x) return;
                DataChannel.State st = k.state();
                if (st == DataChannel.State.OPEN && !przywitany) { przywitany = true; dane(x, Collections.singletonMap("wyzwanie", x.wyzwanie)); }
                else if (st == DataChannel.State.CLOSED) rozlacz(x, "zamknął podgląd");
            }
        });
        if (k.state() == DataChannel.State.OPEN) dane(x, Collections.singletonMap("wyzwanie", x.wyzwanie));
    }
    private void dane(Widz x, Map<String, ?> m) { x.kanal.send(new DataChannel.Buffer(ByteBuffer.wrap(Paczka.zapakuj(m)), true)); }

    private void wiadomosc(Widz x, byte[] d) {
        if (widzowie.get(x.peer) != x) return;
        Object o = Paczka.rozpakuj(d);
        if (x.obraz != null) {
            /* Polecenia przyjmujemy tylko od telefonu, który udowodnił, że ma klucz. */
            if (o instanceof Map && "koniec-mowy".equals(((Map<?, ?>) o).get("polecenie"))) zakonczGlos(x);
            if (o instanceof Map && "obiektyw".equals(((Map<?, ?>) o).get("polecenie")) && System.nanoTime() - ostatniaZmiana > 2e9) { ostatniaZmiana = System.nanoTime(); s.dziennik("Zmiana obiektywu z drugiego telefonu"); s.zmienObiektyw(); }
            return;
        }
        Object p = o instanceof Map ? ((Map<?, ?>) o).get("podpis") : null;
        if (!(p instanceof String)) return;
        if (!java.security.MessageDigest.isEqual(((String) p).getBytes(Kod.UTF8), Kod.podpis(kod.klucz, x.wyzwanie + "|" + kod.id + "|" + x.peer).getBytes(Kod.UTF8))) { rozlacz(x, "ma zły klucz"); return; }
        if (kod.przekaznik != null) {
            Map<String, String> r = new HashMap<>();
            r.put("adres", kod.przekaznik.adres); r.put("login", kod.przekaznik.login); r.put("haslo", kod.przekaznik.haslo);
            dane(x, Collections.singletonMap("przekaznik", r));
        }
        Map<String, String> umie = new HashMap<>();
        umie.put("umie", "obiektyw"); umie.put("dzwiek", f.dzwiek() != null ? "tak" : "nie"); umie.put("glos", f.wolnoMowic() ? "tak" : "nie");
        dane(x, umie);
        nadawaj(x);
    }

    private void nadawaj(final Widz x) {
        s.dziennik("Klucz się zgadza, wysyłam obraz");
        final Lacze l = x.obraz = new Lacze("mc_" + Kod.losowy(8), "media");
        l.pc = f.polaczenie(ustawienia(), new Obserwator(x, l));
        if (l.pc == null) { rozlacz(x, "brak połączenia"); return; }
        l.pc.addTransceiver(f.tor(), new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, Collections.singletonList("kamera")));
        MediaStreamTrack dz = f.dzwiek();
        if (dz != null) l.pc.addTransceiver(dz, new RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, Collections.singletonList("kamera")));
        l.pc.createOffer(new Sdp("moja oferta") { @Override void blad() { rozlacz(x, "błąd obrazu"); } @Override void utworzone(final SessionDescription d) {
            l.pc.setLocalDescription(new Sdp("ustawienie oferty") { @Override void blad() { rozlacz(x, "błąd obrazu"); } @Override void ustawione() { ogranicz(l.pc); opis(x, l, "OFFER", d); } }, d);
        } }, new MediaConstraints());
    }
    /** Głos z drugiego telefonu. Tylko gdy ma klucz, już ogląda, a na tym telefonie ktoś na to pozwolił. */
    private void przyjmijGlos(final Widz x, String id, String sdp) {
        if (x.obraz == null || !f.wolnoMowic()) { s.dziennik("Głos odrzucony, mówienie jest wyłączone"); return; }
        zakonczGlos(x);
        final Lacze l = x.glos = new Lacze(id, "media");
        l.pc = f.polaczenie(ustawienia(), new Obserwator(x, l));
        if (l.pc == null) { x.glos = null; return; }
        l.pc.setRemoteDescription(new Sdp("głos") {
            @Override void blad() { if (x.glos == l) zakonczGlos(x); }
            @Override void ustawione() {
                if (x.glos != l) return;
                l.gotowe();
                l.pc.createAnswer(new Sdp("odpowiedź na głos") { @Override void utworzone(final SessionDescription d) {
                    if (x.glos == l) l.pc.setLocalDescription(new Sdp("ustawienie głosu") { @Override void ustawione() { if (x.glos == l) opis(x, l, "ANSWER", d); } }, d);
                } }, new MediaConstraints());
            }
        }, new SessionDescription(SessionDescription.Type.OFFER, sdp));
    }
    private void zakonczGlos(Widz x) {
        if (x.glos == null) return;
        Lacze l = x.glos;
        x.glos = null;
        try { if (l.pc != null) l.pc.dispose(); } catch (RuntimeException e) { s.dziennik("Zamykanie głosu: " + e); }
        s.dziennik("Koniec mówienia");
        ktosMowi();
    }
    private void ktosMowi() { boolean m = false; for (Widz w : widzowie.values()) if (w.glos != null && w.slychac) m = true; s.mowi(m); }
    private void ogranicz(PeerConnection pc) {
        try {
            for (RtpSender n : pc.getSenders()) {
                if (n.track() == null || !"video".equals(n.track().kind())) continue;
                RtpParameters p = n.getParameters();
                for (RtpParameters.Encoding e : p.encodings) { e.maxBitrateBps = 900000; e.maxFramerate = 20; }
                p.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE;
                n.setParameters(p);
            }
        } catch (RuntimeException e) { s.dziennik("Ograniczenie: " + e); }
    }

    private void rozlacz(Widz x, String czemu) {
        if (widzowie.remove(x.peer) == null) return;
        s.dziennik("Telefon rozłączony: " + czemu);
        for (Lacze l : Arrays.asList(x.dane, x.obraz, x.glos)) if (l != null && l.pc != null) try { l.pc.dispose(); } catch (RuntimeException e) { s.dziennik("Zamykanie: " + e); }
        ktosMowi();
        stan();
    }
    private void rozlaczWszystkich() { for (Widz x : new ArrayList<>(widzowie.values())) rozlacz(x, "odłączony"); }

    private void stan() {
        int n = 0;
        for (Widz x : widzowie.values()) if (x.ogladaPrawda) n++;
        if (koniec) return;
        if (n > 0) s.stan("Nadaję. Ogląda: " + n, true);
        else if (otwarte) s.stan("Nadaję. Nikt teraz nie ogląda", true);
        else if (zajete) s.stan("Ta kamera działa już gdzie indziej. Zamknij starą kamerę w przeglądarce.", false);
        else s.stan("Łączę z internetem…", false);
    }

    /* ---- przekaźnik ---- */
    private static List<String> glowne(Kod.Przekaznik p) { return Arrays.asList("turn:" + p.adres + "?transport=udp", "turn:" + p.adres + "?transport=tcp"); }
    private static PeerConnection.IceServer turn(Kod.Przekaznik p, List<String> u) { return PeerConnection.IceServer.builder(u).setUsername(p.login).setPassword(p.haslo).createIceServer(); }
    private PeerConnection.RTCConfiguration ustawienia() {
        List<PeerConnection.IceServer> l = new ArrayList<>();
        l.add(PeerConnection.IceServer.builder(Arrays.asList("stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302")).createIceServer());
        if (kod.przekaznik != null) l.add(turn(kod.przekaznik, drogi != null ? drogi : glowne(kod.przekaznik)));
        PeerConnection.RTCConfiguration c = new PeerConnection.RTCConfiguration(l);
        c.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        return c;
    }
    /** Szuka dróg do przekaźnika, które przepuszcza ta sieć. Porty 443 i 80 rzadko są blokowane. */
    private void sprawdzDrogi() {
        drogi = null;
        final int nr = ++nrDrog;
        final Kod.Przekaznik p = kod.przekaznik;
        if (p == null) { s.przekaznik(BRAK); return; }
        s.przekaznik(SPRAWDZAM);
        String h = p.adres.replaceFirst(":\\d+$", "");
        final List<String> lista = new ArrayList<>(glowne(p));
        for (String u : new String[] { "turns:" + h + ":443?transport=tcp", "turn:" + h + ":443?transport=tcp", "turn:" + h + ":80?transport=tcp" }) if (!lista.contains(u)) lista.add(u);
        sprawdzDroge(p, lista, 0, new ArrayList<String>(), nr);
    }
    private void sprawdzDroge(final Kod.Przekaznik p, final List<String> lista, final int i, final List<String> dobre, final int nr) {
        if (nr != nrDrog || koniec) return;
        if (i >= lista.size() || dobre.size() >= 2 || (i >= 2 && !dobre.isEmpty() && i > 3)) {
            if (!dobre.isEmpty()) drogi = dobre;
            s.przekaznik(dobre.isEmpty() ? NIE_DZIALA : DZIALA);
            s.dziennik("Przekaźnik, działające drogi: " + dobre.size() + (dobre.isEmpty() ? "" : ", pierwsza " + dobre.get(0).replaceAll("^(turns?):.*:(\\d+)\\?transport=(\\w+)$", "$1 $2 $3")));
            return;
        }
        PeerConnection.RTCConfiguration c = new PeerConnection.RTCConfiguration(Collections.singletonList(turn(p, Collections.singletonList(lista.get(i)))));
        c.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        c.iceTransportsType = PeerConnection.IceTransportsType.RELAY;
        final PeerConnection[] pc = new PeerConnection[1];
        final Runnable[] koniecProby = new Runnable[1];
        final boolean[] stan = new boolean[2];
        koniecProby[0] = new Runnable() { @Override public void run() {
            if (stan[0]) return;
            stan[0] = true;
            pc[0].dispose();
            if (stan[1]) { dobre.add(lista.get(i)); if (nr == nrDrog) s.przekaznik(DZIALA); }
            sprawdzDroge(p, lista, i + 1, dobre, nr);
        } };
        pc[0] = f.polaczenie(c, new Cichy() { @Override public void onIceCandidate(IceCandidate k) {
            if (k.sdp.contains(" typ relay")) wykonaj(new Runnable() { @Override public void run() { stan[1] = true; koniecProby[0].run(); } });
        } });
        if (pc[0] == null) { s.przekaznik(NIE_DZIALA); return; }
        pc[0].createDataChannel("test", new DataChannel.Init());
        pc[0].createOffer(new Sdp("próba") { @Override void utworzone(SessionDescription d) { if (!stan[0]) pc[0].setLocalDescription(new Sdp("próba"), d); } }, new MediaConstraints());
        zaChwile(koniecProby[0], 8000);
    }

    /* ---- odbiór zdarzeń biblioteki: zawsze przekazujemy je do swojego wątku ---- */
    private class Sdp implements SdpObserver {
        final String co;
        Sdp(String co) { this.co = co; }
        void utworzone(SessionDescription d) { }
        void ustawione() { }
        void blad() { }
        @Override public void onCreateSuccess(final SessionDescription d) { wykonaj(new Runnable() { @Override public void run() { utworzone(d); } }); }
        @Override public void onSetSuccess() { wykonaj(new Runnable() { @Override public void run() { ustawione(); } }); }
        @Override public void onCreateFailure(String e) { nieUdane(e); }
        @Override public void onSetFailure(String e) { nieUdane(e); }
        private void nieUdane(String e) { s.dziennik("Nie udało się: " + co + ", " + e); wykonaj(new Runnable() { @Override public void run() { blad(); } }); }
    }
    private static class Cichy implements PeerConnection.Observer {
        @Override public void onSignalingChange(PeerConnection.SignalingState x) { }
        @Override public void onIceConnectionChange(PeerConnection.IceConnectionState x) { }
        @Override public void onIceConnectionReceivingChange(boolean x) { }
        @Override public void onIceGatheringChange(PeerConnection.IceGatheringState x) { }
        @Override public void onIceCandidate(IceCandidate x) { }
        @Override public void onIceCandidatesRemoved(IceCandidate[] x) { }
        @Override public void onAddStream(MediaStream x) { }
        @Override public void onRemoveStream(MediaStream x) { }
        @Override public void onDataChannel(DataChannel x) { }
        @Override public void onRenegotiationNeeded() { }
        @Override public void onAddTrack(RtpReceiver r, MediaStream[] m) { }
    }
    private final class Obserwator extends Cichy {
        final Widz x;
        final Lacze l;
        Obserwator(Widz x, Lacze l) { this.x = x; this.l = l; }
        @Override public void onIceCandidate(final IceCandidate c) { wykonaj(new Runnable() { @Override public void run() {
            if (widzowie.get(x.peer) != x) return;
            try { wyslij("CANDIDATE", x.peer, new JSONObject().put("candidate", new JSONObject().put("candidate", c.sdp).put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex)).put("type", l.typ).put("connectionId", l.id)); }
            catch (org.json.JSONException e) { s.dziennik("Błąd: " + e); }
        } }); }
        @Override public void onDataChannel(final DataChannel k) { wykonaj(new Runnable() { @Override public void run() { kanal(x, k); } }); }
        @Override public void onIceConnectionChange(final PeerConnection.IceConnectionState st) { wykonaj(new Runnable() { @Override public void run() {
            if (widzowie.get(x.peer) != x) return;
            if (l != x.dane && l != x.obraz && l != x.glos) return;
            s.dziennik((l == x.obraz ? "Obraz: " : l == x.glos ? "Głos: " : "Dane: ") + st);
            if (l == x.glos) {
                x.slychac = st == PeerConnection.IceConnectionState.CONNECTED || st == PeerConnection.IceConnectionState.COMPLETED;
                if (st == PeerConnection.IceConnectionState.FAILED || st == PeerConnection.IceConnectionState.CLOSED || st == PeerConnection.IceConnectionState.DISCONNECTED) zakonczGlos(x); else ktosMowi();
                return;
            }
            if (l == x.obraz) x.ogladaPrawda = st == PeerConnection.IceConnectionState.CONNECTED || st == PeerConnection.IceConnectionState.COMPLETED;
            if (st == PeerConnection.IceConnectionState.FAILED || st == PeerConnection.IceConnectionState.CLOSED) rozlacz(x, "połączenie przerwane");
            stan();
        } }); }
    }
}
