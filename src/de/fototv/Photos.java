package de.fototv;

import android.content.Context;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Findet Fotos, liest ihr Aufnahmedatum und sortiert sie. */
final class Photos {
    interface Progress {
        /** Liefert false, wenn abgebrochen werden soll. */
        boolean on(int done, int total);
    }

    private static final int MAX_DEPTH = 12;
    private static final int MAX_CACHE = 60000;
    private final File cacheFile;
    private final Map<String, Long> dates = new HashMap<String, Long>();
    private boolean dirty;

    Photos(File cacheFile) {
        this.cacheFile = cacheFile;
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(cacheFile), "UTF-8"));
            try {
                String l;
                while ((l = r.readLine()) != null) {
                    int i = l.indexOf(' ');
                    if (i > 0) dates.put(l.substring(i + 1), Long.parseLong(l.substring(0, i)));
                }
            } finally {
                r.close();
            }
        } catch (IOException ignored) {
            // erster Start
        } catch (NumberFormatException e) {
            dates.clear();
        }
    }

    static boolean isPhoto(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.startsWith(".")) return false; // auch "._"-Dateien vom Mac
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".heic")
                || n.endsWith(".heif") || n.endsWith(".webp") || n.endsWith(".gif") || n.endsWith(".bmp");
    }

    static boolean isVideo(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.startsWith(".")) return false;
        return n.endsWith(".mov") || n.endsWith(".mp4") || n.endsWith(".m4v") || n.endsWith(".3gp")
                || n.endsWith(".mkv") || n.endsWith(".webm");
    }

    /** Dateiendung nach dem Inhalt, leer bei Unbekanntem. */
    static String ending(File f) throws IOException {
        byte[] b = new byte[12];
        FileInputStream in = new FileInputStream(f);
        try {
            if (in.read(b) < 12) return "";
        } finally {
            in.close();
        }
        String s = new String(b, "ISO-8859-1");
        if (s.startsWith("\u00ff\u00d8\u00ff")) return ".jpg";
        if (s.startsWith("\u0089PNG")) return ".png";
        if (s.startsWith("GIF8")) return ".gif";
        if (s.startsWith("RIFF") && s.endsWith("WEBP")) return ".webp";
        if (!s.startsWith("ftyp", 4)) return "";
        String brand = s.substring(8);
        if (brand.startsWith("hei") || brand.startsWith("hev") || brand.equals("mif1") || brand.equals("msf1")) return ".heic";
        return brand.equals("qt  ") ? ".mov" : ".mp4";
    }

    /** "12 Fotos, 3 Videos" */
    static String count(List<File> files) {
        int v = 0;
        for (File f : files) if (isVideo(f)) v++;
        int n = files.size() - v;
        String videos = v == 1 ? "1 Video" : v + " Videos", photos = n == 1 ? "1 Foto" : n + " Fotos";
        return v == 0 ? photos : n == 0 ? videos : photos + ", " + videos;
    }

    /** Fotos für den Bilderrahmen, gemischt. Videos bleiben draußen. */
    static List<File> frame(Context c, Store store, Settings settings) {
        List<File> out = new ArrayList<File>();
        for (File album : store.albums()) for (File f : store.photos(album.getName())) if (!isVideo(f)) out.add(f);
        if (settings.get(Settings.FRAME) == Settings.FRAME_STICK)
            for (Usb.Volume v : Usb.find(c)) for (File f : in(v.dir, true)) if (!isVideo(f)) out.add(f);
        Collections.shuffle(out);
        return out;
    }

    private static boolean isFolder(File f) {
        String n = f.getName();
        return !n.startsWith(".") && !n.startsWith("$") && !n.equals("Android") && !n.equals("LOST.DIR")
                && !n.equals("System Volume Information") && f.isDirectory();
    }

    static List<File> folders(File dir) {
        List<File> out = new ArrayList<File>();
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) if (!isPhoto(f) && !isVideo(f) && isFolder(f)) out.add(f);
        Collections.sort(out, BY_NAME);
        return out;
    }

    static List<File> in(File dir, boolean deep) {
        List<File> out = new ArrayList<File>();
        collect(dir, deep ? MAX_DEPTH : 0, out);
        return out;
    }

    private static void collect(File dir, int depth, List<File> out) {
        File[] all = dir.listFiles();
        if (all == null) return;
        // Zu Live Photos gehört ein kurzes Video mit demselben Namen, das soll nicht extra laufen
        Set<String> live = new HashSet<String>();
        for (File f : all) if (isPhoto(f)) live.add(base(f));
        for (File f : all) {
            if (isPhoto(f) || isVideo(f)) {
                if (f.isFile() && (isPhoto(f) || !live.contains(base(f)))) out.add(f);
            } else if (depth > 0 && isFolder(f)) {
                collect(f, depth - 1, out);
            }
        }
    }

    private static String base(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.substring(0, n.lastIndexOf('.'));
    }

    /** Erstes Foto eines Ordners als Vorschaubild. */
    static File cover(File dir, int depth) {
        List<File> here = in(dir, false);
        if (!here.isEmpty()) return Collections.min(here, BY_NAME);
        if (depth > 0) for (File d : folders(dir)) {
            File c = cover(d, depth - 1);
            if (c != null) return c;
        }
        return null;
    }

    /** Sortiert eine Kopie. Liefert null, wenn abgebrochen wurde. */
    synchronized List<File> sort(List<File> files, int order, Progress progress) {
        List<File> out = new ArrayList<File>(files);
        if (order == Settings.ORDER_RANDOM) {
            Collections.shuffle(out);
            return out;
        }
        if (order == Settings.ORDER_NAME) {
            Collections.sort(out, BY_NAME);
            return out;
        }
        final Map<File, Long> when = new HashMap<File, Long>();
        for (int i = 0; i < out.size(); i++) {
            if (i % 10 == 0 && !progress.on(i, out.size())) {
                save();
                return null;
            }
            when.put(out.get(i), date(out.get(i)));
        }
        save();
        final int sign = order == Settings.ORDER_NEW ? -1 : 1;
        Collections.sort(out, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                int c = Long.compare(when.get(a), when.get(b)) * sign;
                // Bei gleicher Zeit zählt die Reihenfolge der Übertragung, sie steckt im Dateinamen
                return c != 0 ? c : natural(a.getName(), b.getName());
            }
        });
        return out;
    }

    /** Aufnahmezeit als Zahl JJJJMMTThhmmss, ersatzweise das Dateidatum. */
    private long date(File f) {
        String key = f.length() + " " + f.lastModified() + " " + f.getPath();
        Long known = dates.get(key);
        if (known != null) return known;
        long d = info(f).date; // ohne Aufnahmedaten zählt das Dateidatum
        if (d == 0) d = number(new SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT).format(new Date(f.lastModified())));
        if (dates.size() >= MAX_CACHE) dates.clear();
        dates.put(key, d);
        dirty = true;
        return d;
    }

    /** Was in der Datei selbst steht. */
    static final class Info {
        /** JJJJMMTThhmmss, 0 wenn unbekannt. */
        long date;
        boolean located;
        double lat, lon;
    }

    static Info info(File f) {
        Info i = new Info();
        try {
            if (isVideo(f)) {
                video(f, i);
                return i;
            }
            ExifInterface e = new ExifInterface(f.getPath());
            i.date = number(e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL));
            if (i.date == 0) i.date = number(e.getAttribute(ExifInterface.TAG_DATETIME));
            float[] at = new float[2];
            // 0, 0 schreiben manche Kameras ohne Empfang
            if (e.getLatLong(at) && (at[0] != 0 || at[1] != 0)) {
                i.located = true;
                i.lat = at[0];
                i.lon = at[1];
            }
        } catch (IOException ignored) {
            // nicht lesbar
        } catch (RuntimeException ignored) {
            // beschädigte Aufnahmedaten
        }
        return i;
    }

    private static final Pattern ISO6709 = Pattern.compile("^([+-]\\d+\\.?\\d*)([+-]\\d+\\.?\\d*)");

    private static void video(File f, Info i) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getPath());
            i.date = utc(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE));
            String at = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION);
            Matcher m = at == null ? null : ISO6709.matcher(at);
            if (m != null && m.find()) {
                i.lat = Double.parseDouble(m.group(1));
                i.lon = Double.parseDouble(m.group(2));
                i.located = i.lat != 0 || i.lon != 0;
            }
        } finally {
            close(r);
        }
    }

    static void close(MediaMetadataRetriever r) {
        try {
            r.release();
        } catch (Exception ignored) {
            // neuere Android-Fassungen melden hier Fehler
        }
    }

    /** Videos nennen die Weltzeit, Fotos die Ortszeit. Ohne Angabe steht dort 1904. */
    static long utc(String s) {
        long n = number(s);
        if (n < 19710101000000L) return 0;
        try {
            SimpleDateFormat p = new SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT);
            p.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = p.parse(String.valueOf(n));
            return number(new SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT).format(d));
        } catch (java.text.ParseException e) {
            return 0;
        }
    }

    static long number(String s) {
        if (s == null) return 0;
        String digits = s.replaceAll("[^0-9]", "");
        if (digits.length() < 14) return 0;
        long v = Long.parseLong(digits.substring(0, 14));
        return v >= 18000101000000L ? v : 0;
    }

    private void save() {
        if (!dirty) return;
        dirty = false;
        try {
            Writer w = new OutputStreamWriter(new FileOutputStream(cacheFile), "UTF-8");
            try {
                StringBuilder b = new StringBuilder();
                for (Map.Entry<String, Long> e : dates.entrySet())
                    if (e.getKey().indexOf('\n') < 0) b.append(e.getValue()).append(' ').append(e.getKey()).append('\n');
                w.write(b.toString());
            } finally {
                w.close();
            }
        } catch (IOException ignored) {
            // nur ein Zwischenspeicher
        }
    }

    /** Name ohne die Nummer, die FotoTV beim Übertragen voranstellt. */
    static String name(File f) { return f.getName().replaceFirst("^\\d{13}_", ""); }

    /** Zahlen zählen als Zahlen: IMG_2 kommt vor IMG_10. */
    static final Comparator<File> BY_NAME = new Comparator<File>() {
        @Override public int compare(File x, File y) {
            int c = natural(name(x).toLowerCase(Locale.ROOT), name(y).toLowerCase(Locale.ROOT));
            return c != 0 ? c : x.getPath().compareTo(y.getPath());
        }
    };

    private static boolean digit(char c) { return c >= '0' && c <= '9'; }

    static int natural(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            if (digit(a.charAt(i)) && digit(b.charAt(j))) {
                while (i < a.length() && a.charAt(i) == '0') i++;
                while (j < b.length() && b.charAt(j) == '0') j++;
                int si = i, sj = j;
                while (i < a.length() && digit(a.charAt(i))) i++;
                while (j < b.length() && digit(b.charAt(j))) j++;
                int c = Integer.compare(i - si, j - sj);
                if (c == 0) c = a.substring(si, i).compareTo(b.substring(sj, j));
                if (c != 0) return c;
            } else {
                int c = Character.compare(a.charAt(i), b.charAt(j));
                if (c != 0) return c;
                i++;
                j++;
            }
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }
}
