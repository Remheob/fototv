package io.github.jqssun.airplay.bridge;

import java.util.Map;

/** Java-Fassung von NativeBridge.kt aus jqssun/android-airplay-server (GPL-3.0). Paket und Name bestimmen die JNI-Symbole. */
public final class NativeBridge {
    static { System.loadLibrary("airplay_native"); }

    public static final NativeBridge INSTANCE = new NativeBridge();

    /** Die native Seite sucht die Methoden des Empfängers über Name und Signatur, siehe android_raop_callbacks.c. */
    public native long nativeInit(Object callback, byte[] hwAddr, String name, String keyFile, boolean nohold, boolean requirePin);
    public native int nativeStart(long handle, int port);
    public native void nativeStop(long handle);
    public native void nativeDestroy(long handle);
    public native void nativeSetDisplaySize(long handle, int w, int h, int fps);
    public native void nativeSetPlist(long handle, String key, int value);
    public native void nativeSetH265Enabled(long handle, boolean enabled);
    public native void nativeSetCodecs(long handle, boolean alac, boolean aac);
    public native void nativeSetHlsEnabled(long handle, boolean enabled);
    public native void nativeSetLang(long handle, String lang);
    public native Map<String, String> nativeGetRaopTxtRecords(long handle);
    public native Map<String, String> nativeGetAirplayTxtRecords(long handle);
    public native String nativeGetRaopServiceName(long handle);
    public native String nativeGetServerName(long handle);
    public native void nativeSetDefaultStreamValues(int sampleRate, int framesPerBurst);
    public native boolean nativeServerAudioConfigure(long handle, int cushionMs, int percentilePct, int oboeBufferFrames,
            boolean forceSwAlac, boolean forceSwAac, boolean realtimePriority, boolean lowLatency, boolean benchmarkLog);
    public native boolean nativeServerAudioStart(long handle);
    public native void nativeServerAudioStop(long handle);
    public native void nativeServerAudioSetClientGain(long handle, float gain);
    public native void nativeServerAudioFormat(long handle, int ct, int spf);
}
