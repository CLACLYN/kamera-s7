package pl.kamera.domowa;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.MediaRecorder;
import java.nio.ByteBuffer;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera1Enumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.CapturerObserver;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.SoftwareVideoDecoderFactory;
import org.webrtc.SoftwareVideoEncoderFactory;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoCodecInfo;
import org.webrtc.VideoEncoder;
import org.webrtc.VideoEncoderFactory;
import org.webrtc.VideoFrame;
import org.webrtc.VideoSink;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import org.webrtc.audio.AudioDeviceModule;
import org.webrtc.audio.JavaAudioDeviceModule;

/** Aparat i kodowanie obrazu. Mały obraz, kodowany programowo, bo sprzętowe kodery starych telefonów bywają zepsute. */
class Aparat implements Nadajnik.Fabryka {
    interface Sluchacz { void obraz(boolean jest, String opis); void podglad(Bitmap b); void dziennik(String t); }
    private static final int SZER = 640, WYS = 480, KLATEK = 20;

    private final Context c;
    private final Sluchacz s;
    private final ScheduledExecutorService w = Executors.newSingleThreadScheduledExecutor();
    private final PeerConnectionFactory fabryka;
    private final VideoSource zrodlo;
    private final VideoTrack tor;
    private CameraVideoCapturer aparat;
    private SurfaceTextureHelper pomoc;
    private boolean koniec;
    private volatile long ostatniaKlatka;
    private volatile boolean przod, pokazuj, bylObraz;

    private final AudioSource zrodloDzwieku;
    private final AudioTrack torDzwieku;
    private volatile boolean mikrofon;

    Aparat(Context c, boolean przod, boolean mikrofon, Sluchacz s) {
        this.c = c; this.s = s; this.przod = przod; this.mikrofon = mikrofon;
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(c).createInitializationOptions());
        final SoftwareVideoEncoderFactory programowe = new SoftwareVideoEncoderFactory();
        /* Zwykły mikrofon zamiast trybu rozmowy, który wycisza wszystko poza głosem przy telefonie. */
        AudioDeviceModule modul = JavaAudioDeviceModule.builder(c).setAudioSource(MediaRecorder.AudioSource.MIC)
            /* Głos ma iść z głośnika, a nie ze słuchawki przy uchu. */
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
            .setAudioRecordErrorCallback(new JavaAudioDeviceModule.AudioRecordErrorCallback() {
                @Override public void onWebRtcAudioRecordInitError(String t) { Aparat.this.s.dziennik("Mikrofon: " + t); }
                @Override public void onWebRtcAudioRecordStartError(JavaAudioDeviceModule.AudioRecordStartErrorCode k, String t) { Aparat.this.s.dziennik("Mikrofon: " + k + " " + t); }
                @Override public void onWebRtcAudioRecordError(String t) { Aparat.this.s.dziennik("Mikrofon: " + t); }
            }).createAudioDeviceModule();
        fabryka = PeerConnectionFactory.builder().setAudioDeviceModule(modul).setVideoEncoderFactory(new VideoEncoderFactory() {
            @Override public VideoEncoder createEncoder(VideoCodecInfo i) { return programowe.createEncoder(i); }
            @Override public VideoCodecInfo[] getSupportedCodecs() {
                for (VideoCodecInfo i : programowe.getSupportedCodecs()) if ("VP8".equals(i.name)) return new VideoCodecInfo[] { i };
                return programowe.getSupportedCodecs();
            }
        /* Dekoder nie jest używany, ale bez niego biblioteka odrzuca każdy opis obrazu. */
        }).setVideoDecoderFactory(new SoftwareVideoDecoderFactory()).createPeerConnectionFactory();
        modul.release();
        MediaConstraints m = new MediaConstraints();
        m.mandatory.add(new MediaConstraints.KeyValuePair("googEchoCancellation", "true"));
        m.mandatory.add(new MediaConstraints.KeyValuePair("googAutoGainControl", "true"));
        m.mandatory.add(new MediaConstraints.KeyValuePair("googNoiseSuppression", "true"));
        zrodloDzwieku = fabryka.createAudioSource(m);
        torDzwieku = fabryka.createAudioTrack("dzwiek", zrodloDzwieku);
        zrodlo = fabryka.createVideoSource(false);
        zrodlo.adaptOutputFormat(SZER, WYS, KLATEK);
        tor = fabryka.createVideoTrack("obraz", zrodlo);
        tor.addSink(new Podglad());
        w.execute(new Runnable() { @Override public void run() { wlacz(); } });
        w.scheduleWithFixedDelay(new Runnable() { @Override public void run() { pilnuj(); } }, 5, 5, TimeUnit.SECONDS);
    }

    @Override public PeerConnection polaczenie(PeerConnection.RTCConfiguration k, PeerConnection.Observer o) { return fabryka.createPeerConnection(k, o); }
    @Override public MediaStreamTrack tor() { return tor; }

    /** Bez zgody na tym telefonie dźwięk w ogóle nie jest nagrywany ani wysyłany. */
    @Override public MediaStreamTrack dzwiek() { return mikrofon ? torDzwieku : null; }
    void mikrofon(boolean x) { mikrofon = x; }
    private volatile boolean glosnik;
    @Override public boolean wolnoMowic() { return glosnik; }
    void glosnik(boolean x) { glosnik = x; }

    private void wlacz() {
        if (koniec) return;
        ostatniaKlatka = System.nanoTime();
        try {
            Camera1Enumerator e = new Camera1Enumerator(false);
            String wybrany = null;
            for (String n : e.getDeviceNames()) if (wybrany == null || e.isFrontFacing(n) == przod && e.isFrontFacing(wybrany) != przod) wybrany = n;
            if (wybrany == null) { s.obraz(false, "Nie widzę aparatu w tym telefonie"); return; }
            aparat = e.createCapturer(wybrany, new CameraVideoCapturer.CameraEventsHandler() {
                @Override public void onCameraError(String t) { s.dziennik("Aparat: " + t); s.obraz(false, "Aparat się nie włączył. Zamknij inne aplikacje z aparatem."); }
                @Override public void onCameraDisconnected() { s.dziennik("Aparat zabrany przez inną aplikację"); s.obraz(false, "Inna aplikacja używa aparatu"); }
                @Override public void onCameraFreezed(String t) { s.dziennik("Aparat stanął"); }
                @Override public void onCameraOpening(String n) { }
                @Override public void onFirstFrameAvailable() { s.dziennik("Aparat działa"); }
                @Override public void onCameraClosed() { }
            });
            pomoc = SurfaceTextureHelper.create("aparat", null);
            final CapturerObserver cel = zrodlo.getCapturerObserver();
            aparat.initialize(pomoc, c, cel);
            aparat.startCapture(SZER, WYS, KLATEK);
        } catch (Throwable t) { s.dziennik("Aparat: " + t); s.obraz(false, "Aparat się nie włączył"); }
    }

    private void wylacz() {
        try { if (aparat != null) { aparat.stopCapture(); aparat.dispose(); } } catch (Throwable t) { s.dziennik("Zamykanie aparatu: " + t); }
        try { if (pomoc != null) pomoc.dispose(); } catch (Throwable t) { s.dziennik("Zamykanie aparatu: " + t); }
        aparat = null; pomoc = null;
    }

    /** Brak nowych klatek przez 15 sekund: aparat włącza się od nowa, do skutku. */
    private void pilnuj() {
        if (koniec) return;
        long cisza = System.nanoTime() - ostatniaKlatka;
        boolean jest = cisza < 5e9 && bylObraz;
        if (jest) s.obraz(true, "");
        if (cisza > 15e9) { bylObraz = false; s.dziennik("Brak obrazu, włączam aparat od nowa"); wylacz(); wlacz(); }
    }

    void zmienObiektyw(final boolean naPrzod) { w.execute(new Runnable() { @Override public void run() { przod = naPrzod; wylacz(); wlacz(); } }); }
    void pokazuj(boolean x) { pokazuj = x; }
    /** Połączenia muszą być już zamknięte. */
    void zamknij() { w.execute(new Runnable() { @Override public void run() { koniec = true; wylacz(); tor.dispose(); zrodlo.dispose(); torDzwieku.dispose(); zrodloDzwieku.dispose(); fabryka.dispose(); w.shutdown(); } }); }

    /** Podgląd na ekranie telefonu. Liczy się w osobnym wątku i gubi klatki, gdy telefon nie nadąża, więc nie opóźnia nadawania. */
    private final class Podglad implements VideoSink {
        private final ScheduledExecutorService rysownik = Executors.newSingleThreadScheduledExecutor();
        private final int[] p = new int[(SZER / 2) * (WYS / 2)];
        private final Bitmap[] zapas = new Bitmap[3];
        private int nr;
        @Override public void onFrame(final VideoFrame f) {
            ostatniaKlatka = System.nanoTime(); bylObraz = true;
            if (!pokazuj || !wolny.compareAndSet(true, false)) return;
            f.retain();
            rysownik.execute(new Runnable() { @Override public void run() {
                boolean poszlo = false;
                try {
                    VideoFrame.I420Buffer b = f.getBuffer().toI420();
                    try { Bitmap o = rysuj(b, f.getRotation()); if (o != null) { s.podglad(o); poszlo = true; } } finally { b.release(); }
                } catch (RuntimeException e) { /* sam podgląd */ } finally { f.release(); if (!poszlo) wolny.set(true); }
            } });
        }
        private Bitmap rysuj(VideoFrame.I420Buffer b, int obrot) {
            int w = b.getWidth() / 2, h = b.getHeight() / 2, sy = b.getStrideY(), su = b.getStrideU(), sv = b.getStrideV();
            if (w * h > p.length) return null;
            ByteBuffer y = b.getDataY(), u = b.getDataU(), v = b.getDataV();
            boolean bok = obrot % 180 != 0;
            int W = bok ? h : w, H = bok ? w : h, start, wBok, wDol;
            switch (obrot) {
                case 90: start = h - 1; wBok = W; wDol = -1; break;
                case 180: start = w * h - 1; wBok = -1; wDol = -W; break;
                case 270: start = (w - 1) * W; wBok = -W; wDol = 1; break;
                default: start = 0; wBok = 1; wDol = W;
            }
            byte[] ly = new byte[w * 2], lu = new byte[w], lv = new byte[w];
            for (int r = 0; r < h; r++) {
                y.position(r * 2 * sy); y.get(ly, 0, w * 2); u.position(r * su); u.get(lu, 0, w); v.position(r * sv); v.get(lv, 0, w);
                for (int k = 0, q = start + r * wDol; k < w; k++, q += wBok) {
                    int Y = 298 * ((ly[k * 2] & 255) - 16), U = (lu[k] & 255) - 128, V = (lv[k] & 255) - 128;
                    int R = Y + 409 * V + 128 >> 8, G = Y - 100 * U - 208 * V + 128 >> 8, B = Y + 516 * U + 128 >> 8;
                    p[q] = 0xff000000 | (R < 0 ? 0 : R > 255 ? 255 : R) << 16 | (G < 0 ? 0 : G > 255 ? 255 : G) << 8 | (B < 0 ? 0 : B > 255 ? 255 : B);
                }
            }
            nr = (nr + 1) % zapas.length;
            if (zapas[nr] == null || zapas[nr].getWidth() != W || zapas[nr].getHeight() != H) zapas[nr] = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            zapas[nr].setPixels(p, 0, W, 0, 0, W, H);
            return zapas[nr];
        }
    }
    private final AtomicBoolean wolny = new AtomicBoolean(true);
    /** Ekran pokazał poprzednie zdjęcie i może dostać następne. */
    void pokazane() { wolny.set(true); }
}
