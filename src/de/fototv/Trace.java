package de.fototv;

import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.Locale;

/** Was beim Empfang vom iPhone passiert. Steht bei Problemen auf dem Fernseher und unter /protokoll. */
final class Trace {
    private static final int MAX = 60;
    private static final ArrayDeque<String> lines = new ArrayDeque<String>();
    private static final long start = SystemClock.elapsedRealtime();

    static void add(String s) {
        Log.i("FotoTV", s);
        synchronized (lines) {
            lines.add(String.format(Locale.GERMANY, "%.1f  %s", (SystemClock.elapsedRealtime() - start) / 1000f, s));
            if (lines.size() > MAX) lines.remove();
        }
    }

    static void add(String s, Throwable t) {
        Log.w("FotoTV", s, t);
        add(s + ": " + t);
    }

    static String last(int n) {
        StringBuilder b = new StringBuilder();
        synchronized (lines) {
            int skip = lines.size() - n;
            for (String l : lines) if (skip-- <= 0) b.append(l).append('\n');
        }
        return b.toString();
    }

    /** Eine App darf ihr eigenes Systemprotokoll ohne Erlaubnis lesen. */
    static String full() {
        StringBuilder b = new StringBuilder("FotoTV auf ").append(android.os.Build.MODEL).append(", Android ")
                .append(android.os.Build.VERSION.RELEASE).append(", ").append(android.os.Build.SUPPORTED_ABIS[0]).append("\n\n")
                .append(last(MAX)).append("\n----\n");
        try {
            Process p = new ProcessBuilder("logcat", "-d", "-t", "400").redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String l;
            while ((l = r.readLine()) != null) b.append(l).append('\n');
            r.close();
        } catch (IOException e) {
            b.append(e);
        }
        return b.toString();
    }
}
