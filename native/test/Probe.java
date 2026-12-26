package de.fototv;
import io.github.jqssun.airplay.bridge.NativeBridge;
import java.io.*;
/** Der echte AirPlay-Empfänger ohne Android: prüft JNI-Signaturen und schreibt den empfangenen Bildstrom auf. */
public class Probe extends AirPlay {
    static OutputStream out; static int frames, keys;
    Probe() { super(null, 0, 0, null); }
    @Override public void onVideoData(byte[] d, long ns, boolean h) {
        try { out.write(d); out.flush(); } catch (IOException e) { throw new RuntimeException(e); }
        if (Video.key(d, h)) keys++;
        System.out.println("BILD " + ++frames + " key=" + Video.key(d, h) + " h265=" + h);
    }
    @Override public void onVideoSize(float a, float b, float w, float h) { System.out.println("GROESSE " + w + "x" + h); }
    @Override public void onMirrorRunning(boolean r) { System.out.println("LAEUFT " + r); }
    @Override public void onConnectionInit() { System.out.println("VERBUNDEN"); }
    @Override public void onConnectionDestroy() { System.out.println("GETRENNT"); }
    @Override public void onAudioFormat(int c, int s, boolean u) { System.out.println("TON ct=" + c + " spf=" + s); }
    @Override public void onClientVolume(float db) { System.out.println("LAUT " + db); }
    @Override public float onClientVolumeQuery() { return -12f; }
    @Override public void onLog(String m) { System.out.println("LOG " + m); }
    public static void main(String[] a) throws Exception {
        java.lang.reflect.Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
        Object p = ((sun.misc.Unsafe) f.get(null)).allocateInstance(Probe.class);
        out = new FileOutputStream(a[0]);
        NativeBridge n = NativeBridge.INSTANCE;
        for (int round = 0; round < 2; round++) { // zweite Runde: Neustart wie nach der Zurück-Taste
            long h = n.nativeInit(p, new byte[]{0x5a, 1, 2, 3, 4, 5}, "FotoTV", a[1], true, false);
            n.nativeServerAudioConfigure(h, 0, 95, 0, true, false, true, false, false);
            n.nativeSetH265Enabled(h, true); n.nativeSetCodecs(h, false, true); n.nativeSetHlsEnabled(h, false); n.nativeSetLang(h, "de");
            n.nativeSetPlist(h, "maxFPS", 30); n.nativeSetPlist(h, "overscanned", 0); n.nativeSetDisplaySize(h, 3840, 2160, 30);
            int port = n.nativeStart(h, 7000);
            System.out.println("PORT " + port + " " + n.nativeGetRaopServiceName(h) + " " + n.nativeGetServerName(h));
            System.out.println("RAOP " + n.nativeGetRaopTxtRecords(h));
            System.out.println("AIRPLAY " + n.nativeGetAirplayTxtRecords(h));
            System.out.println("BEREIT");
            System.in.read(); // Sender fertig
            long t = System.nanoTime();
            n.nativeStop(h); n.nativeDestroy(h);
            System.out.println("STOPP " + (System.nanoTime() - t) / 1000000 + " ms");
        }
        System.exit(0);
    }
}
