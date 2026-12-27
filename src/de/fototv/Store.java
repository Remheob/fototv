package de.fototv;

import android.graphics.Bitmap;

import java.io.File;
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
        // Reste abgebrochener Übertragungen entfernen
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

    /** Der Zähler im Dateinamen hält die Reihenfolge der Übertragung fest. */
    File save(String album, String name, InputStream in, long length) throws IOException {
        if (length > free()) throw new IOException("Der Speicher des Fernsehers ist voll");
        File dir = new File(root, clean(album, "Fotos"));
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Album lässt sich nicht anlegen");
        long id;
        synchronized (this) { id = ++counter; }
        File target = new File(dir, id + "_" + clean(name, "foto"));
        File part = new File(dir, target.getName() + ".part");
        boolean ok = false;
        try {
            FileOutputStream out = new FileOutputStream(part);
            try {
                byte[] buf = new byte[65536];
                long left = length;
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) throw new IOException("Übertragung abgebrochen");
                    out.write(buf, 0, n);
                    left -= n;
                }
            } finally {
                out.close();
            }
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
