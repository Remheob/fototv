package de.fototv;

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
    private long counter = System.currentTimeMillis();

    Store(File root) {
        this.root = root;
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
        File dir = new File(root, clean(album, "Fotos"));
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
        dir.delete();
    }
}
