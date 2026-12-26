package de.fototv;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Dekodiert den Bildstrom des iPhones direkt auf eine Surface, damit 4K nicht über die Oberfläche läuft. */
final class Video {
    static final String AVC = "video/avc", HEVC = "video/hevc";
    private static final String TAG = "FotoTV";
    /** Das iPhone schickt nur beim Verbinden ein Keyframe. Bis die Surface steht, werden Bilder deshalb aufgehoben. */
    private static final int MAX_PENDING = 240;

    interface Listener { void onDecoderFailed(); }

    private final Listener listener;
    private final List<byte[]> pending = new ArrayList<byte[]>();
    private Surface surface;
    private MediaCodec codec;
    private Thread output;
    private boolean h265;
    private int width, height;
    private int failures;
    volatile long frames;

    Video(Listener l) { listener = l; }

    static MediaCodecInfo decoder(String mime) {
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            String n = i.getName().toLowerCase();
            if (i.isEncoder() || n.startsWith("omx.google") || n.startsWith("omx.ffmpeg") || n.contains(".secure")) continue;
            for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime)) return i;
        }
        return null;
    }

    static boolean supports(MediaCodecInfo i, String mime, int w, int h, int fps) {
        try {
            return i != null && i.getCapabilitiesForType(mime).getVideoCapabilities().areSizeAndRateSupported(w, h, fps);
        } catch (RuntimeException e) {
            return false;
        }
    }

    synchronized void setSurface(Surface s) {
        if (s == surface) return;
        stop();
        surface = s;
    }

    synchronized void setSize(int w, int h) {
        if (w == width && h == height) return;
        width = w;
        height = h;
        stop();
        pending.clear();
    }

    synchronized void end() {
        stop();
        pending.clear();
        width = height = 0;
        failures = 0;
        frames = 0;
    }

    synchronized void frame(byte[] data, long ns, boolean hevc) {
        if (width == 0) return;
        if (codec != null && hevc != h265) {
            stop();
            pending.clear();
        }
        try {
            if (codec == null) {
                if (key(data, hevc)) pending.clear();
                else if (pending.isEmpty()) return;
                if (pending.size() < MAX_PENDING) pending.add(data);
                if (surface == null || !surface.isValid()) return;
                h265 = hevc;
                start();
                for (byte[] b : pending) feed(b, ns / 1000);
                pending.clear();
            } else {
                feed(data, ns / 1000);
            }
        } catch (Exception e) {
            Log.w(TAG, "Decoder " + width + "x" + height, e);
            stop();
            pending.clear();
            if (++failures == 2) listener.onDecoderFailed();
        }
    }

    private void start() throws Exception {
        String mime = h265 ? HEVC : AVC;
        MediaCodecInfo info = decoder(mime);
        if (info == null) throw new IllegalStateException("Kein Decoder für " + mime);
        Exception last = null;
        // Erst mit Schaltern gegen Verzögerung, dann ohne, falls der Decoder sie ablehnt
        for (int attempt = 0; attempt < 2; attempt++) {
            MediaFormat f = MediaFormat.createVideoFormat(mime, width, height);
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(width * height * 3 / 4, 1 << 20));
            if (attempt == 0) {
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
                last = e;
                continue;
            }
            codec = c;
            Log.i(TAG, "AirPlay " + width + "x" + height + " " + info.getName());
            drain(c);
            return;
        }
        throw last;
    }

    private void feed(byte[] data, long us) {
        for (int i = 0; i < 25; i++) {
            int n = codec.dequeueInputBuffer(20000);
            if (n < 0) continue;
            ByteBuffer b = codec.getInputBuffer(n);
            b.clear();
            b.put(data);
            codec.queueInputBuffer(n, 0, data.length, us, 0);
            return;
        }
        throw new IllegalStateException("Decoder nimmt nichts an");
    }

    /** Eigener Thread: Bei stehendem Foto kommt kein weiteres Bild, das die Ausgabe des letzten anstoßen würde. */
    private void drain(final MediaCodec c) {
        output = new Thread("AirPlay-Bild") {
            @Override public void run() {
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                try {
                    while (!isInterrupted()) {
                        int n = c.dequeueOutputBuffer(info, 50000);
                        if (n < 0) continue;
                        c.releaseOutputBuffer(n, true);
                        frames++;
                    }
                } catch (IllegalStateException e) {
                    if (!isInterrupted()) Log.w(TAG, "Bildausgabe beendet", e);
                }
            }
        };
        output.start();
    }

    private void stop() {
        if (codec == null) return;
        output.interrupt();
        try { output.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        try { codec.stop(); } catch (IllegalStateException e) { Log.w(TAG, "Decoder-Stopp", e); }
        codec.release();
        codec = null;
        output = null;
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
