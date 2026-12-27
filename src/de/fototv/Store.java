package de.fototv;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Alben als Ordner, Fotos als unveränderte Originaldateien. */
final class Store {
    private static final long RESERVE = 300L * 1024 * 1024;
    private final File root;
    /** Vorschaubilder, gleiche Ordner und Namen wie die Fotos. Das System darf sie jederzeit löschen. */
    private final File thumbs;
    private long counter = System.currentTimeMillis();

    Store(File root, File thumbs) {
        this.root = root;
        this.thumbs = thumbs;
        root.mkdirs();
    }

    /** Derselbe Speicher für App und Bildschirmschoner. */
    static Store of(Context c) {
        return new Store(new File(c.getFilesDir(), "alben"), new File(c.getCacheDir(), "vorschau"));
    }

    /** Entfernt Reste abgebrochener Übertragungen. Nur beim Start der App, sonst träfe es laufende. */
    void tidy() {
        for (File album : albums()) {
            File[] files = album.listFiles();
            if (files == null) continue;
            for (File f : files) if (f.getName().endsWith(".part")) f.delete();
        }
    }

    static String clean(String name, String fallback) {
        if (name == null) return fallback;
        String s = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        while (s.startsWith(".")) s = s.substring(1).trim();
        if (s.length() > 60) s = s.substring(0, 60).trim();
        return s.isEmpty() ? fallback : s;
    }

    List<File> albums() {
        File[] dirs = root.listFiles();
        List<File> out = new ArrayList<File>();
        if (dirs != null) for (File d : dirs) if (d.isDirectory()) out.add(d);
        java.util.Collections.sort(out, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return out;
    }

    List<File> photos(String album) {
        List<File> out = new ArrayList<File>();
        File[] files = new File(root, clean(album, "Fotos")).listFiles();
        if (files == null) return out;
        Arrays.sort(files);
        for (File f : files) if (f.isFile() && !f.getName().endsWith(".part")) out.add(f);
        return out;
    }

    File dir(String album) { return new File(root, clean(album, "Fotos")); }

    boolean owns(File dir) { return root.equals(dir.getParentFile()); }

    static long size(List<File> files) {
        long sum = 0;
        for (File f : files) sum += f.length();
        return sum;
    }

    /** Sucht das Foto in der Liste, damit kein Name aus dem Album herausführt. */
    File photo(String album, String file) {
        for (File f : photos(album)) if (f.getName().equals(file)) return f;
        return null;
    }

    /** Gleicher Name und gleiche Größe: Das Foto liegt schon im Album. */
    static boolean has(List<File> photos, String name, long size) {
        String n = clean(name, "foto");
        for (File f : photos) if (f.length() == size && Photos.name(f).equals(n)) return true;
        return false;
    }

    /** Vorschaubild als JPEG, null bei unlesbaren Fotos. Nacheinander, sonst reicht der Arbeitsspeicher nicht. */
    synchronized File thumb(File photo) {
        File dir = new File(thumbs, photo.getParentFile().getName());
        File made = new File(dir, photo.getName() + ".jpg");
        if (made.length() > 0) return made;
        Bitmap b = photo.isFile() ? Browser.thumb(photo) : null;
        if (b == null) return null;
        dir.mkdirs();
        File part = new File(dir, made.getName() + ".part");
        try {
            FileOutputStream out = new FileOutputStream(part);
            try {
                b.compress(Bitmap.CompressFormat.JPEG, 80, out);
            } finally {
                out.close();
            }
            return part.renameTo(made) ? made : null;
        } catch (IOException e) {
            part.delete();
            return null;
        }
    }

    long free() {
        return Math.max(0, root.getUsableSpace() - RESERVE);
    }

    /**
     * Der Zähler im Dateinamen hält die Reihenfolge der Übertragung fest. Ist length -1, reicht der Inhalt bis zum Ende.
     * Liegt das Foto schon im Album, bleibt es bei der vorhandenen Datei. Ohne Namen zählt dafür der Inhalt.
     */
    File save(String album, String name, InputStream in, long length) throws IOException {
        if (length > free()) throw new IOException("Der Speicher des Fernsehers ist voll");
        File dir = new File(root, clean(album, "Fotos"));
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Album lässt sich nicht anlegen");
        long id;
        synchronized (this) { id = ++counter; }
        String plain = clean(name, "foto");
        File target = new File(dir, id + "_" + plain);
        File part = new File(dir, target.getName() + ".part");
        boolean ok = false;
        try {
            FileOutputStream out = new FileOutputStream(part);
            try {
                byte[] buf = new byte[65536];
                long left = length < 0 ? free() : length;
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0 && length < 0) break;
                    if (n < 0) throw new IOException("Übertragung abgebrochen");
                    out.write(buf, 0, n);
                    left -= n;
                }
                if (length < 0 && left == 0) throw new IOException("Der Speicher des Fernsehers ist voll");
            } finally {
                out.close();
            }
            if (part.length() == 0) throw new IOException("Leere Datei");
            boolean unnamed = clean(name, null) == null;
            for (File f : photos(dir.getName()))
                if (f.length() == part.length() && (unnamed ? same(f, part) : Photos.name(f).equals(plain))) return f;
            if (!Photos.isPhoto(target) && !Photos.isVideo(target)) target = new File(target.getPath() + Photos.ending(part));
            ok = part.renameTo(target);
            if (!ok) throw new IOException("Foto lässt sich nicht speichern");
            return target;
        } finally {
            if (!ok) {
                part.delete();
                dir.delete(); // entfernt nur ein leeres Album
            }
        }
    }

    private static boolean same(File a, File b) throws IOException {
        InputStream x = new FileInputStream(a), y = new FileInputStream(b);
        try {
            byte[] p = new byte[65536], q = new byte[65536];
            int n;
            while ((n = fill(x, p)) > 0) if (fill(y, q) != n || !Arrays.equals(p, q)) return false;
            return true;
        } finally {
            x.close();
            y.close();
        }
    }

    private static int fill(InputStream in, byte[] buf) throws IOException {
        int at = 0, n;
        while (at < buf.length && (n = in.read(buf, at, buf.length - at)) > 0) at += n;
        return at;
    }

    void delete(String album) {
        File dir = dir(album);
        empty(dir);
        dir.delete();
        File small = new File(thumbs, dir.getName());
        empty(small);
        small.delete();
    }

    private static void empty(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
    }

    /** Das letzte Foto nimmt das Album mit. */
    void delete(File photo) {
        photo.delete();
        File small = new File(thumbs, photo.getParentFile().getName());
        new File(small, photo.getName() + ".jpg").delete();
        small.delete();
        photo.getParentFile().delete();
    }
}
