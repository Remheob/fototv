package de.fototv;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Datum und Ort eines Fotos als Text. Die Orte stehen in der App, keine Position verlässt den Fernseher. */
final class Caption {
    private static final String[] MONTHS = {"Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August",
        "September", "Oktober", "November", "Dezember"};
    /** Weiter weg als so viele Kilometer liegt kein Ort, nach dem man ein Foto benennt. */
    private static final double FAR = 30;

    private static byte[] places;

    /** Leer, wenn im Foto nichts steht oder die Anzeige aus ist. */
    static String of(Context c, File f, int mode) {
        if (mode == Settings.CAPTION_OFF) return "";
        Photos.Info i = Photos.info(f);
        String when = date(i.date);
        String where = mode == Settings.CAPTION_ALL && i.located ? place(c, i.lat, i.lon) : "";
        return when.isEmpty() || where.isEmpty() ? when + where : when + "\n" + where;
    }

    static String date(long d) {
        int month = (int) (d / 100000000L % 100), day = (int) (d / 1000000L % 100);
        if (month < 1 || month > 12 || day < 1 || day > 31) return "";
        return day + ". " + MONTHS[month - 1] + " " + d / 10000000000L;
    }

    static String place(Context c, double lat, double lon) {
        byte[] all;
        try {
            all = places(c);
        } catch (IOException e) {
            return "";
        }
        String s = nearest(all, lat, lon);
        if (s == null) return "";
        String cc = s.substring(0, 2), name = s.substring(2);
        return cc.equals("DE") ? name : name + ", " + new Locale("", cc).getDisplayCountry(Locale.GERMAN);
    }

    private static synchronized byte[] places(Context c) throws IOException {
        if (places == null) {
            InputStream in = c.getAssets().open("orte.txt");
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream(3500000);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                places = out.toByteArray();
            } finally {
                in.close();
            }
        }
        return places;
    }

    /**
     * Je Zeile: Breite als Abstand zur vorigen Zeile, Länge (beides in Tausendstel Grad), Wurzel der Einwohnerzahl,
     * Land und Name. Sortiert nach Breite. Große Städte reichen weiter, sonst gewinnt am Stadtrand das Nachbardorf.
     */
    static String nearest(byte[] all, double lat, double lon) {
        double shrink = Math.cos(Math.toRadians(lat)), best = FAR;
        int from = 0, to = 0, at = 0, y = 0;
        int[] n = new int[3];
        while (at < all.length) {
            for (int k = 0; k < 3; k++) {
                boolean minus = all[at] == '-';
                if (minus) at++;
                int v = 0;
                while (all[at] != ' ') v = v * 10 + all[at++] - '0';
                at++;
                n[k] = minus ? -v : v;
            }
            int text = at;
            while (at < all.length && all[at] != '\n') at++;
            y += n[0];
            double dy = y / 1000.0 - lat;
            if (dy > 0.5) break;
            if (dy > -0.5) {
                double dx = Math.abs(n[1] / 1000.0 - lon);
                if (dx > 180) dx = 360 - dx;
                double km = 111.2 * Math.hypot(dy, dx * shrink) - Math.min(15, 0.011 * n[2]);
                if (km < best) {
                    best = km;
                    from = text;
                    to = at;
                }
            }
            at++;
        }
        return to == 0 ? null : new String(all, from, to - from, java.nio.charset.StandardCharsets.UTF_8);
    }
}
