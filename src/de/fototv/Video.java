package de.fototv;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.SystemClock;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Dekodiert den Bildstrom des iPhones direkt auf eine Surface.
 * Das iPhone schickt nur beim Verbinden und bei neuer Bildgröße ein Startbild. Deshalb bleiben alle Bilder seit dem
 * letzten Startbild gespeichert, bis eines zu sehen ist. Scheitert ein Decoder, bekommt der nächste sie noch einmal.
 */
final class Video {
    static final String AVC = "video/avc", HEVC = "video/hevc";
    private static final int MAX_FRAMES = 600, MAX_BYTES = 48 << 20;
    private static final long NO_PICTURE_MS = 2500;

    private final List<byte[]> kept = new ArrayList<byte[]>();
    private long keptBytes;
    private Surface surface;
    private MediaCodec codec;
    private Thread output;
    private boolean h265, waiting;
    private int width, height;
    /** 0: schneller Betrieb, 1: ohne Zusatzschalter, 2: Software, 3: nichts hat geklappt. */
    private int plan;
    private long fedAt, gaveUpAt;
    private int received;
    private volatile int shown;

    /** Läuft, wenn kein Decoder ein Bild zeigt. */
    private final Runnable gaveUp;

    Video(Runnable gaveUp) { this.gaveUp = gaveUp; }

    int shown() { return shown; }

    static boolean supports(MediaCodecInfo i, String mime, int w, int h, int fps) {
        try {
            return i != null && i.getCapabilitiesForType(mime).getVideoCapabilities().areSizeAndRateSupported(w, h, fps);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static MediaCodecInfo decoder(String mime, boolean software) {
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            String n = i.getName().toLowerCase();
            if (i.isEncoder() || n.contains(".secure") || n.contains("tunnel")) continue;
            if ((n.startsWith("omx.google") || n.startsWith("c2.android") || n.startsWith("omx.ffmpeg")) != software) continue;
            for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime)) return i;
        }
        return null;
    }

    synchronized void setSurface(Surface s) {
        if (s == surface) return;
        stop();
        surface = s;
        Trace.add(s == null ? "Bildfläche weg" : "Bildfläche bereit");
        if (s != null) play();
    }

    synchronized void setSize(int w, int h) {
        if (w == width && h == height) return;
        Trace.add("Bildgröße " + w + "x" + h);
        stop();
        forget();
        width = w;
        height = h;
        plan = 0;
        waiting = true;
        shown = 0;
    }

    synchronized void end() {
        if (width != 0) Trace.add("Ende: " + received + " Bilder empfangen, " + shown + " gezeigt");
        stop();
        forget();
        width = height = plan = received = shown = 0;
    }

    private void forget() {
        kept.clear();
        keptBytes = 0;
    }

    synchronized void frame(byte[] data, boolean hevc) {
        if (width == 0) return;
        if (received++ == 0) Trace.add("Erstes Bild empfangen, " + data.length + " Byte, " + (hevc ? "H.265" : "H.264"));
        if (codec != null && hevc != h265) {
            stop();
            forget();
        }
        h265 = hevc;
        if (key(data, hevc)) {
            forget();
            waiting = false;
        } else if (waiting) {
            return;
        }
        if (shown == 0 || codec == null) {
            kept.add(data);
            keptBytes += data.length;
            if (kept.size() > MAX_FRAMES || keptBytes > MAX_BYTES) {
                Trace.add("Zu viele Bilder ohne Anzeige, warte auf ein neues Startbild");
                stop();
                forget();
                waiting = true;
                return;
            }
        } else if (!kept.isEmpty()) {
            forget();
        }
        if (codec == null) {
            play();
            return;
        }
        try {
            feed(data);
        } catch (RuntimeException e) {
            failed("Decoder nimmt kein Bild an", e);
        }
    }

    /** Startet den Decoder und schickt alles seit dem letzten Startbild. */
    private void play() {
        while (codec == null && plan < 3 && !kept.isEmpty() && surface != null && surface.isValid()) {
            try {
                start();
                for (byte[] b : kept) feed(b);
            } catch (Exception e) {
                stop();
                Trace.add("Versuch " + (plan + 1), e);
                plan++;
            }
        }
        if (plan >= 3 && !kept.isEmpty()) {
            gaveUpAt = SystemClock.elapsedRealtime();
            gaveUp.run();
        }
    }

    private void failed(String why, Exception e) {
        if (e == null) Trace.add(why); else Trace.add(why, e);
        stop();
        plan++;
        if (kept.isEmpty()) {
            waiting = true;
            Trace.add("Warte auf ein neues Startbild");
        } else {
            play();
        }
        if (plan >= 3) Trace.add("Kein Decoder zeigt ein Bild");
    }

    /**
     * Regelmäßig von außen aufgerufen: Nimmt der Decoder Bilder an, zeigt aber nichts, kommt der nächste dran.
     * Sind alle gescheitert, geht es nach einer Pause von vorn los.
     */
    synchronized void check() {
        if (codec != null && shown == 0 && fedAt != 0 && SystemClock.elapsedRealtime() - fedAt > NO_PICTURE_MS)
            failed("Decoder liefert nach " + NO_PICTURE_MS + " ms kein Bild", null);
        else if (codec == null && plan >= 3 && !kept.isEmpty() && SystemClock.elapsedRealtime() - gaveUpAt > NO_PICTURE_MS) {
            plan = 0;
            play();
        }
    }

    private void start() throws Exception {
        String mime = h265 ? HEVC : AVC;
        MediaCodecInfo info = decoder(mime, plan == 2);
        if (info == null) throw new IllegalStateException("kein Decoder für " + mime);
        MediaFormat f = MediaFormat.createVideoFormat(mime, width, height);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(width * height * 3 / 4, 1 << 20));
        if (plan == 0) {
            f.setInteger("low-latency", 1);
            f.setInteger("vdec-lowlatency", 1);
            f.setInteger(MediaFormat.KEY_PRIORITY, 0);
        }
        MediaCodec c = MediaCodec.createByCodecName(info.getName());
        try {
            c.configure(f, surface, null, 0);
            c.start();
        } catch (Exception e) {
            c.release();
            throw e;
        }
        codec = c;
        fedAt = 0;
        Trace.add("Decoder " + info.getName() + " gestartet, Versuch " + (plan + 1));
        drain(c);
    }

    private void feed(byte[] data) {
        // Beim Start braucht ein Decoder manchmal mehr als eine Sekunde, bis er Platz hat
        for (long t = SystemClock.elapsedRealtime(); SystemClock.elapsedRealtime() - t < NO_PICTURE_MS; ) {
            int n = codec.dequeueInputBuffer(20000);
            if (n < 0) continue;
            ByteBuffer b = codec.getInputBuffer(n);
            b.clear();
            b.put(data);
            // Ankunftszeit statt der Uhr des iPhones: immer aufsteigend, auch beim zweiten Durchlauf
            codec.queueInputBuffer(n, 0, data.length, System.nanoTime() / 1000, 0);
            if (fedAt == 0) fedAt = SystemClock.elapsedRealtime();
            return;
        }
        throw new IllegalStateException("Eingang voll");
    }

    /** Eigener Thread: Bei stehendem Foto kommt kein weiteres Bild, das die Ausgabe des letzten anstoßen würde. */
    private void drain(final MediaCodec c) {
        output = new Thread("AirPlay-Bild") {
            @Override public void run() {
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                try {
                    while (!isInterrupted()) {
                        int n = c.dequeueOutputBuffer(info, 50000);
                        if (n == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) Trace.add("Ausgabe " + c.getOutputFormat());
                        if (n < 0) continue;
                        c.releaseOutputBuffer(n, true);
                        if (shown++ == 0) Trace.add("Erstes Bild gezeigt");
                    }
                } catch (IllegalStateException e) {
                    if (!isInterrupted()) Trace.add("Bildausgabe beendet", e);
                }
            }
        };
        output.start();
    }

    private void stop() {
        if (codec == null) return;
        output.interrupt();
        try { output.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        try { codec.stop(); } catch (IllegalStateException e) { Trace.add("Decoder-Stopp", e); }
        codec.release();
        codec = null;
        output = null;
        fedAt = 0;
    }

    /** Annex-B: Startcode 00 00 00 01, danach der Typ der Einheit. */
    static boolean key(byte[] d, boolean hevc) {
        for (int i = 0; i + 4 < d.length; i++) {
            if (d[i] != 0 || d[i + 1] != 0 || d[i + 2] != 0 || d[i + 3] != 1) continue;
            int t = hevc ? (d[i + 4] >> 1) & 0x3F : d[i + 4] & 0x1F;
            if (hevc ? (t >= 19 && t <= 21) || t == 32 || t == 33 : t == 5 || t == 7) return true;
        }
        return false;
    }
}
