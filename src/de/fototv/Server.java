package de.fototv;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Kleiner HTTP-Server für das Heimnetz. */
final class Server {
    interface Listener {
        void onPhoto(String album);
        /** file ist der Dateiname eines Fotos im Album oder null. */
        void onCommand(String command, String album, String file);
        String nowShowing();
        /** Name in der Liste am iPhone. */
        String tvName();
        void onName(String name);
    }

    static final int PORT = 8080;
    private final Store store;
    private final byte[] page;
    private final Listener listener;
    private final ServerSocket socket;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);

    Server(Store store, byte[] page, int port, Listener listener) throws IOException {
        this.store = store;
        this.page = page;
        this.listener = listener;
        socket = new ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(port));
        Thread t = new Thread(new Runnable() {
            @Override public void run() { accept(); }
        }, "http");
        t.setDaemon(true);
        t.start();
    }

    int port() { return socket.getLocalPort(); }

    void close() {
        try { socket.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    private void accept() {
        while (!socket.isClosed()) {
            try {
                final Socket s = socket.accept();
                pool.execute(new Runnable() {
                    @Override public void run() { handle(s); }
                });
            } catch (IOException e) {
                if (socket.isClosed()) return;
            } catch (java.util.concurrent.RejectedExecutionException e) {
                return;
            }
        }
    }

    /** Nur Geräte aus dem Heimnetz. */
    static boolean local(InetAddress a) {
        return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress();
    }

    private void handle(Socket s) {
        try {
            if (!local(s.getInetAddress())) return;
            s.setSoTimeout(30000);
            InputStream in = new BufferedInputStream(s.getInputStream(), 65536);
            OutputStream out = s.getOutputStream();
            try {
                request(in, out);
            } catch (IOException e) {
                reply(out, 500, "text/plain", String.valueOf(e.getMessage()).getBytes("UTF-8"));
                drain(in);
            }
        } catch (Exception ignored) {
            // Verbindung ist weg, der Browser versucht es erneut
        } finally {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    /** Rest lesen, damit der Browser die Fehlermeldung noch bekommt. */
    private static void drain(InputStream in) throws IOException {
        byte[] buf = new byte[65536];
        long max = 100L * 1024 * 1024;
        int n;
        while (max > 0 && in.available() > 0 && (n = in.read(buf)) > 0) max -= n;
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0 && c != '\n') {
            if (c != '\r') b.write(c);
            if (b.size() > 16384) throw new IOException("Anfrage zu lang");
        }
        return b.toString("UTF-8");
    }

    private void request(InputStream in, OutputStream out) throws IOException {
        String[] first = line(in).split(" ");
        if (first.length < 2) return;
        Map<String, String> head = new HashMap<String, String>();
        String l;
        while (!(l = line(in)).isEmpty()) {
            int i = l.indexOf(':');
            if (i > 0) head.put(l.substring(0, i).trim().toLowerCase(Locale.ROOT), l.substring(i + 1).trim());
        }
        String path = first[1];
        Map<String, String> q = new HashMap<String, String>();
        int mark = path.indexOf('?');
        if (mark >= 0) {
            for (String kv : path.substring(mark + 1).split("&")) {
                int e = kv.indexOf('=');
                if (e > 0) {
                    try {
                        q.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
                    } catch (IllegalArgumentException bad) {
                        reply(out, 400, "text/plain", "Ungültige Adresse".getBytes("UTF-8"));
                        return;
                    }
                }
            }
            path = path.substring(0, mark);
        }

        if (first[0].equals("GET")) {
            if (path.equals("/")) reply(out, 200, "text/html; charset=utf-8", page);
            else if (path.equals("/protokoll")) reply(out, 200, "text/plain; charset=utf-8", Trace.full().getBytes("UTF-8"));
            else if (path.equals("/status")) reply(out, 200, "application/json", status().getBytes("UTF-8"));
            else if (path.equals("/photos")) reply(out, 200, "application/json", photos(q.get("album")).getBytes("UTF-8"));
            else if (path.equals("/thumb")) {
                File photo = store.photo(q.get("album"), q.get("file"));
                File small = photo == null ? null : store.thumb(photo);
                if (small == null) reply(out, 404, "text/plain", new byte[0]);
                else reply(out, 200, "image/jpeg", "max-age=86400", Files.readAllBytes(small.toPath()));
            } else reply(out, 404, "text/plain", new byte[0]);
            return;
        }
        if (!first[0].equals("POST")) {
            reply(out, 405, "text/plain", new byte[0]);
            return;
        }
        // Fremde Webseiten dürfen den Fernseher nicht steuern
        String origin = head.get("origin");
        if (origin != null && !origin.equals("http://" + head.get("host"))) {
            reply(out, 403, "text/plain", "Fremde Herkunft".getBytes("UTF-8"));
            return;
        }
        String album = Store.clean(q.get("album"), "Fotos");
        if (path.equals("/upload")) {
            long length = -1;
            try {
                if (!"chunked".equalsIgnoreCase(head.get("transfer-encoding"))) length = Long.parseLong(head.get("content-length"));
                else in = new Chunks(in);
            } catch (NumberFormatException e) {
                reply(out, 411, "text/plain", "Dateigröße fehlt".getBytes("UTF-8"));
                return;
            }
            if (length < 0 ? !(in instanceof Chunks) : length == 0) {
                reply(out, 400, "text/plain", "Leere Datei".getBytes("UTF-8"));
                return;
            }
            if ("100-continue".equalsIgnoreCase(head.get("expect"))) {
                out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("UTF-8"));
                out.flush();
            }
            store.save(album, q.get("name"), in, length);
            listener.onPhoto(album);
            reply(out, 200, "text/plain", "ok".getBytes("UTF-8"));
        } else if (path.equals("/missing")) {
            reply(out, 200, "application/json", missing(album, in, head.get("content-length")).getBytes("UTF-8"));
        } else if (path.equals("/delete")) {
            String file = q.get("file");
            if (file == null) {
                store.delete(album);
            } else {
                File photo = store.photo(album, file);
                if (photo != null) store.delete(photo);
            }
            listener.onCommand("deleted", album, file);
            reply(out, 200, "text/plain", "ok".getBytes("UTF-8"));
        } else if (path.equals("/name")) {
            listener.onName(q.get("name"));
            reply(out, 200, "text/plain", "ok".getBytes("UTF-8"));
        } else if (path.equals("/tv")) {
            listener.onCommand(String.valueOf(q.get("do")), album, q.get("file"));
            reply(out, 200, "text/plain", "ok".getBytes("UTF-8"));
        } else {
            reply(out, 404, "text/plain", new byte[0]);
        }
    }

    /** Inhalt in Stücken, deren Größe jeweils davor steht. So schicken Apps Dateien unbekannter Größe. */
    static final class Chunks extends InputStream {
        private final InputStream in;
        private long left;
        private boolean first = true, end;

        Chunks(InputStream in) { this.in = in; }

        @Override public int read() throws IOException {
            byte[] b = new byte[1];
            return read(b, 0, 1) < 0 ? -1 : b[0] & 0xFF;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (left == 0 && !end) {
                if (!first) line(in);
                first = false;
                try {
                    left = Long.parseLong(line(in).split(";")[0].trim(), 16);
                } catch (NumberFormatException e) {
                    throw new IOException("Übertragung abgebrochen");
                }
                if (left < 0) throw new IOException("Übertragung abgebrochen");
                if (left == 0) {
                    end = true;
                    while (!line(in).isEmpty()) { }
                }
            }
            if (end) return -1;
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n < 0) throw new IOException("Übertragung abgebrochen");
            left -= n;
            return n;
        }
    }

    /** Das Handy schickt je Zeile Größe und Name und bekommt die Nummern der Fotos, die noch fehlen. */
    private String missing(String album, InputStream in, String length) throws IOException {
        int left;
        try {
            left = Integer.parseInt(length);
        } catch (NumberFormatException e) {
            throw new IOException("Dateigröße fehlt");
        }
        if (left < 0 || left > 4 * 1024 * 1024) throw new IOException("Anfrage zu lang");
        byte[] body = new byte[left];
        new DataInputStream(in).readFully(body);
        List<File> have = store.photos(album);
        StringBuilder b = new StringBuilder("[");
        String[] lines = new String(body, "UTF-8").split("\n");
        for (int i = 0; i < lines.length; i++) {
            int gap = lines[i].indexOf(' ');
            boolean known;
            try {
                known = gap > 0 && Store.has(have, lines[i].substring(gap + 1), Long.parseLong(lines[i].substring(0, gap)));
            } catch (NumberFormatException e) {
                known = false;
            }
            if (!known) b.append(b.length() > 1 ? "," : "").append(i);
        }
        return b.append(']').toString();
    }

    private String photos(String album) {
        StringBuilder b = new StringBuilder("[");
        for (File f : store.photos(album))
            b.append(b.length() > 1 ? "," : "").append("{\"file\":").append(json(f.getName()))
                    .append(",\"name\":").append(json(Photos.name(f))).append(",\"size\":").append(f.length())
                    .append(Photos.isVideo(f) ? ",\"video\":true}" : "}");
        return b.append(']').toString();
    }

    private String status() {
        StringBuilder b = new StringBuilder("{\"free\":").append(store.free()).append(",\"showing\":");
        String now = listener.nowShowing();
        b.append(now == null ? "null" : json(now)).append(",\"tv\":").append(json(listener.tvName())).append(",\"albums\":[");
        List<File> albums = store.albums();
        for (int i = 0; i < albums.size(); i++) {
            String name = albums.get(i).getName();
            List<File> photos = store.photos(name);
            if (i > 0) b.append(',');
            b.append("{\"name\":").append(json(name)).append(",\"count\":").append(photos.size())
                    .append(",\"size\":").append(Store.size(photos))
                    .append(",\"text\":").append(json(Photos.count(photos))).append('}');
        }
        return b.append("]}").toString();
    }

    private static String json(String s) {
        return "\"" + s.replaceAll("\\p{Cntrl}", " ").replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static void reply(OutputStream out, int code, String type, byte[] body) throws IOException {
        reply(out, code, type, "no-store", body);
    }

    private static void reply(OutputStream out, int code, String type, String cache, byte[] body) throws IOException {
        String h = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + body.length + "\r\nCache-Control: " + cache + "\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }
}
