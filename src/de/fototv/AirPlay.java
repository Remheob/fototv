package de.fototv;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.jqssun.airplay.bridge.NativeBridge;

/**
 * Nimmt die Bildschirmsynchronisierung des iPhones an, solange FotoTV zu sehen ist.
 * Protokoll: UxPlay und jqssun/android-airplay-server (GPL-3.0).
 * Die öffentlichen on-Methoden ruft der native Teil aus eigenen Threads auf.
 */
public class AirPlay {
    /** Unter diesem Namen steht der Fernseher am iPhone, solange auf der Handy-Seite kein anderer eingetragen ist. */
    private static final String NAME = "FotoTV";
    private static final String TAG = "FotoTV";
    /** Ist der übliche Anschluss belegt, etwa durch eine andere AirPlay-App, geht auch ein anderer. Das iPhone erfährt ihn übers Netz. */
    private static final int PORT = 7000, PORTS = 10;
    private static final int[] RETRY_MS = {3000, 10000, 30000, 60000};

    /** Läuft im UI-Thread. */
    interface Listener {
        void onMirror(boolean on);
        void onMirrorSize(int w, int h);
        /** problem ist null, wenn der Empfang bereit ist. */
        void onReady(String problem);
    }

    private final Context context;
    private final Listener listener;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Video video = new Video(new Runnable() { @Override public void run() { onNoDecoder(); } });
    private final List<NsdManager.RegistrationListener> services = new ArrayList<NsdManager.RegistrationListener>();
    private WifiManager.MulticastLock multicast;
    private volatile long handle;
    private volatile float volume;
    private int connections;
    private long connectedAt;
    private volatile boolean mirroring;
    private final boolean panel4k;
    /** Dem iPhone wird 4K in H.265 angeboten. */
    private volatile boolean uhd;

    AirPlay(Context c, boolean panel4k, Listener l) {
        this.panel4k = panel4k;
        context = c.getApplicationContext();
        listener = l;
        prefs = c.getSharedPreferences("airplay", Context.MODE_PRIVATE);
    }

    String name() { return prefs.getString("name", NAME); }

    /** Ein leerer Name stellt den üblichen wieder her. */
    void rename(String s) {
        String n = Store.clean(s, NAME);
        // Netznamen dürfen 63 Bytes lang sein, 13 davon braucht die Adresse des Geräts
        while (n.getBytes(StandardCharsets.UTF_8).length > 48) n = n.substring(0, n.length() - 1);
        n = n.trim();
        if (n.equals(name())) return;
        prefs.edit().putString("name", n).apply();
        if (wanted) restart();
    }

    void setSurface(final Surface s) { video.setSurface(s); }

    private volatile boolean wanted;
    private int failures;
    private final Runnable retry = new Runnable() { @Override public void run() { if (wanted && !mirroring) restart(); } };

    void start() {
        wanted = true;
        run(new Runnable() { @Override public void run() { open(); } });
    }

    /** Von Hand neu versuchen, auch nach Abstürzen. */
    void again() {
        if (handle != 0 && failures == 0) return;
        prefs.edit().remove("attempts" + version()).apply();
        failures = 0;
        restart();
    }

    void stop() {
        wanted = false;
        ui.removeCallbacks(retry);
        run(new Runnable() { @Override public void run() { close(); } });
    }

    /** Trennt das iPhone und wartet auf die nächste Verbindung. */
    void restart() {
        run(new Runnable() { @Override public void run() { close(); open(); } });
    }

    /** Prüft den Decoder. Wahr, wenn ein iPhone seit einigen Sekunden verbunden ist, aber kein Bild zu sehen ist. */
    boolean stuck() {
        run(new Runnable() { @Override public void run() { video.check(); } });
        synchronized (this) {
            return connections > 0 && video.shown() == 0 && SystemClock.elapsedRealtime() - connectedAt > 4000;
        }
    }

    void destroy() {
        stop();
        worker.shutdown();
    }

    private void run(final Runnable r) {
        worker.execute(new Runnable() {
            @Override public void run() {
                // UnsatisfiedLinkError: Prozessor ohne passende Bibliothek. Der Rest der App läuft weiter.
                try { r.run(); } catch (Exception | LinkageError e) { Trace.add("AirPlay", e); problem(e instanceof LinkageError ? null : e instanceof IllegalStateException ? e.getMessage() : "Startet nicht"); }
            }
        });
    }

    private void ready(final String problem) {
        ui.post(new Runnable() { @Override public void run() { listener.onReady(problem); } });
    }

    /** Meldet das Problem und versucht es später noch einmal. Ohne Text passt der Prozessor nicht, dann hilft das nicht. */
    private void problem(final String text) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (!wanted) return;
                listener.onReady(text == null ? "Auf diesem Fernseher nicht verfügbar" : text);
                if (text == null) return;
                ui.removeCallbacks(retry);
                ui.postDelayed(retry, RETRY_MS[Math.min(failures++, RETRY_MS.length - 1)]);
            }
        });
    }

    private void open() {
        if (handle != 0) return;
        // Reißt der native Teil beim Start die ganze App mit, bleibt er ab dem dritten Mal aus. Ein Update versucht es neu.
        String attempts = "attempts" + version();
        int before = prefs.getInt(attempts, 0);
        if (before >= 2) {
            Trace.add("AirPlay ist aus: beim Start zweimal abgestürzt");
            ready("Startet nicht. OK versucht es neu.");
            return;
        }
        prefs.edit().putInt(attempts, before + 1).commit();
        try {
            begin();
        } finally {
            // Eine Fehlermeldung ist kein Absturz
            prefs.edit().remove(attempts).commit();
        }
    }

    private int version() {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    private void begin() {
        NativeBridge n = NativeBridge.INSTANCE;
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        n.nativeSetDefaultStreamValues(number(am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)),
                number(am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)));
        long h = n.nativeInit(this, address(), name(), new File(context.getFilesDir(), "airplay.pem").getPath(), true, false);
        if (h == 0) throw new IllegalStateException("Startet nicht");
        n.nativeServerAudioConfigure(h, 0, 95, 0, true, false, true, false, false);
        uhd = panel4k && prefs.getBoolean("uhd", true) && Video.supports(Video.decoder(Video.HEVC, false), Video.HEVC, 3840, 2160, 30);
        Trace.add(uhd ? "Angeboten: 4K in H.265" : "Angeboten: Full HD in H.264");
        n.nativeSetH265Enabled(h, uhd);
        n.nativeSetCodecs(h, false, true);
        n.nativeSetHlsEnabled(h, false);
        n.nativeSetLang(h, "de");
        n.nativeSetPlist(h, "maxFPS", uhd ? 30 : 60);
        n.nativeSetPlist(h, "overscanned", 0);
        n.nativeSetDisplaySize(h, uhd ? 3840 : 1920, uhd ? 2160 : 1080, uhd ? 30 : 60);
        int port = -1;
        for (int i = 0; port < 0 && i < PORTS; i++) port = n.nativeStart(h, PORT + i);
        if (port < 0) {
            n.nativeDestroy(h);
            throw new IllegalStateException("Anschluss belegt");
        }
        Trace.add("Anschluss " + port);
        handle = h;
        WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
        multicast = wifi.createMulticastLock("fototv");
        multicast.setReferenceCounted(false);
        multicast.acquire();
        register(n.nativeGetRaopServiceName(h), "_raop._tcp", port, n.nativeGetRaopTxtRecords(h));
        register(n.nativeGetServerName(h), "_airplay._tcp", port, n.nativeGetAirplayTxtRecords(h));
        ui.post(new Runnable() {
            @Override public void run() {
                ui.removeCallbacks(retry);
                listener.onReady(null);
            }
        });
    }

    private void close() {
        NsdManager nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        for (NsdManager.RegistrationListener l : services) {
            try { nsd.unregisterService(l); } catch (IllegalArgumentException e) { Log.w(TAG, "Abmelden", e); }
        }
        services.clear();
        if (multicast != null) multicast.release();
        multicast = null;
        long h = handle;
        handle = 0;
        if (h != 0) {
            NativeBridge.INSTANCE.nativeStop(h);
            NativeBridge.INSTANCE.nativeDestroy(h);
        }
        synchronized (this) { connections = 0; }
        mirror(false);
    }

    private void register(String name, String type, int port, Map<String, String> txt) {
        NsdServiceInfo i = new NsdServiceInfo();
        i.setServiceName(name);
        i.setServiceType(type);
        i.setPort(port);
        for (Map.Entry<String, String> e : txt.entrySet()) i.setAttribute(e.getKey(), e.getValue());
        NsdManager.RegistrationListener l = new NsdManager.RegistrationListener() {
            @Override public void onRegistrationFailed(NsdServiceInfo s, int code) {
                Trace.add("Anmeldung im Netz gescheitert: " + code);
                problem("Anmeldung im WLAN gescheitert");
            }
            @Override public void onUnregistrationFailed(NsdServiceInfo s, int code) { }
            @Override public void onServiceRegistered(NsdServiceInfo s) {
                Trace.add("Im Netz als " + s.getServiceName());
                ui.post(new Runnable() { @Override public void run() { failures = 0; } });
            }
            @Override public void onServiceUnregistered(NsdServiceInfo s) { }
        };
        ((NsdManager) context.getSystemService(Context.NSD_SERVICE)).registerService(i, NsdManager.PROTOCOL_DNS_SD, l);
        services.add(l);
    }

    private static int number(String s) {
        try { return s == null ? 0 : Integer.parseInt(s); } catch (NumberFormatException e) { return 0; }
    }

    /** Feste Zufallsadresse. Bliebe sie nicht gleich, hielte das iPhone den Fernseher jedes Mal für ein neues Gerät. */
    private byte[] address() {
        String s = prefs.getString("address", null);
        if (s != null) return Base64.decode(s, Base64.NO_WRAP);
        byte[] b = new byte[6];
        new SecureRandom().nextBytes(b);
        b[0] = (byte) (b[0] & 0xFC | 0x02);
        prefs.edit().putString("address", Base64.encodeToString(b, Base64.NO_WRAP)).apply();
        return b;
    }

    private synchronized void mirror(final boolean on) {
        if (!on) video.end();
        if (mirroring == on) return;
        mirroring = on;
        ui.post(new Runnable() { @Override public void run() { listener.onMirror(on); } });
    }

    /** Ein Fernseher, der 4K meldet und dann kein Bild zeigt, bekommt ab jetzt Full HD in H.264. */
    private void onNoDecoder() {
        if (!uhd) return;
        prefs.edit().putBoolean("uhd", false).apply();
        Trace.add("4K klappt nicht, ab jetzt Full HD. Bitte neu verbinden");
        restart();
    }

    // ---- Aufrufe aus dem nativen Teil ----

    public void onVideoData(byte[] data, long ns, boolean h265) { video.frame(data, h265); }

    public void onVideoSize(float srcW, float srcH, float w, float h) {
        final int x = Math.round(w), y = Math.round(h);
        if (x <= 0 || y <= 0) return;
        video.setSize(x, y);
        mirror(true);
        ui.post(new Runnable() { @Override public void run() { listener.onMirrorSize(x, y); } });
    }

    public void onMirrorRunning(boolean running) {
        Trace.add(running ? "iPhone startet die Übertragung" : "iPhone beendet die Übertragung");
        if (!running) mirror(false);
    }

    public void onConnectionInit() {
        synchronized (this) {
            if (connections++ == 0) connectedAt = SystemClock.elapsedRealtime();
        }
        Trace.add("iPhone verbunden");
    }

    public void onConnectionDestroy() {
        boolean last;
        synchronized (this) {
            connections = Math.max(0, connections - 1);
            last = connections == 0;
        }
        Trace.add("Verbindung getrennt");
        if (!last) return;
        mirror(false);
        long h = handle;
        if (h != 0) NativeBridge.INSTANCE.nativeServerAudioStop(h);
    }

    public void onAudioFormat(int ct, int spf, boolean usingScreen) {
        long h = handle;
        if (h == 0) return;
        Trace.add("Ton Format " + ct);
        NativeBridge.INSTANCE.nativeServerAudioStart(h);
        NativeBridge.INSTANCE.nativeServerAudioFormat(h, ct, spf);
    }

    /** -30 bis 0 dB, -144 ist stumm. */
    public void onClientVolume(float db) {
        volume = db;
        long h = handle;
        if (h != 0) NativeBridge.INSTANCE.nativeServerAudioSetClientGain(h, db <= -144 ? 0 : (float) Math.pow(10, Math.min(0, db) / 20));
    }

    public float onClientVolumeQuery() { return volume; }

    public void onLog(String msg) { Trace.add(msg); }
    public void onAudioTeardown() { }
    public void onConnectionReset(int reason) { Trace.add("Verbindung zurückgesetzt: " + reason); }
    public void onDisplayPin(String pin) { }
    public void onMetadata(byte[] data) { }
    public void onCoverArt(byte[] data) { }
    public void onProgress(long start, long now, long end) { }
    public void onDacpId(String id, String remote) { }
    public void onVideoPlay(String location, float start) { }
    public void onVideoScrub(float position) { }
    public void onVideoRate(float rate) { }
    public void onVideoStop() { }
    public void onVideoSessionPoll() { }
}
