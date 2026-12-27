package de.fototv;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AppTest {
    static byte[] page;

    public static class App extends MainActivity {
        @Override int port() { return 0; }
        static List<Usb.Volume> sticks = new ArrayList<>();
        @Override List<Usb.Volume> volumes() { return sticks; }
        @Override void checkUpdate() { }
        @Override String ip() { return "192.168.178.26"; }
        @Override public android.content.res.AssetManager getAssets() { return super.getAssets(); }
    }

    ActivityController<App> c;
    App a;

    @Before public void start() {
        App.sticks = new ArrayList<>();
        shadowOf(RuntimeEnvironment.getApplication().getPackageManager())
                .setSystemFeature("com.sony.dtv.hardware.panel.qfhd", true);
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        c = Robolectric.buildActivity(App.class).setup();
        a = c.get();
        assertNotNull("Server läuft", a.server);
    }

    @After public void stop() { c.pause().stop().destroy(); }

    int post(String path, byte[] body) throws Exception {
        HttpURLConnection u = (HttpURLConnection) new URL("http://127.0.0.1:" + a.server.port() + path).openConnection();
        u.setRequestMethod("POST");
        u.setDoOutput(true);
        u.getOutputStream().write(body);
        return u.getResponseCode();
    }

    void until(java.util.concurrent.Callable<Boolean> ok) throws Exception {
        for (int i = 0; i < 300 && !ok.call(); i++) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle(); }
        assertTrue(ok.call());
    }

    void shot(String name) throws Exception {
        View v = a.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        try (OutputStream o = new FileOutputStream("/tmp/web/" + name)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    @Test public void ablauf() throws Exception {
        shot("tv-leer.png");
        byte[] noise = Files.readAllBytes(Paths.get("/tmp/web/a.jpg")), rot = Files.readAllBytes(Paths.get("/tmp/web/rot.jpg"));
        assertEquals(200, post("/upload?album=Weihnachten&name=rot.jpg", rot));
        until(() -> a.slides.current() != null);
        assertEquals("Weihnachten", a.album);
        System.out.println("BILD " + a.slides.current().getWidth() + "x" + a.slides.current().getHeight());
        assertEquals("volle 4K-Höhe", 2160, a.slides.current().getHeight());
        assertTrue("Hochkant nach EXIF", a.slides.current().getHeight() > a.slides.current().getWidth());
        // EXIF 6: linke Bildhälfte (blau) liegt nach der Drehung oben
        int px = a.slides.current().getPixel(a.slides.current().getWidth() / 2, 20);
        assertTrue((px & 0xFF) > 240 && (px >> 16 & 0xFF) < 16);
        Bitmap first = a.slides.current();

        assertEquals(200, post("/upload?album=Weihnachten&name=a.jpg", noise));
        assertEquals(200, post("/upload?album=Weihnachten&name=kaputt.heic", new byte[]{1, 2, 3}));
        until(() -> a.photos.size() == 3);
        assertEquals("läuft weiter beim ersten Foto", 0, a.index);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8000 + 10));
        until(() -> a.slides.current() != first);
        assertEquals(1, a.index);

        key(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(a.playing);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60));
        assertEquals("Pause hält", 1, a.index);
        key(KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals(0, a.index);
        key(KeyEvent.KEYCODE_DPAD_LEFT);
        assertEquals(2, a.index);
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8000 + 10));
        until(() -> a.index == 0);

        a.onBackPressed();
        assertNull(a.album);
        assertFalse(a.isFinishing());
        shadowOf(Looper.getMainLooper()).idle();
        c.visible();
        shot("tv-alben.png");
        assertEquals("Diashow verdeckt das iPhone-Bild nicht", View.GONE, a.slides.getVisibility());
        assertEquals("zuletzt gezeigtes Album ist gewählt", "Weihnachten", a.home.findFocus().getTag());

        assertEquals(200, post("/tv?do=show&album=Weihnachten", new byte[0]));
        until(() -> "Weihnachten".equals(a.album));
        assertEquals(200, post("/delete?album=Weihnachten", new byte[0]));
        until(() -> a.album == null);
        assertTrue(a.store.albums().isEmpty());
    }

    void key(int code) {
        a.onKeyDown(code, new KeyEvent(KeyEvent.ACTION_DOWN, code));
        shadowOf(Looper.getMainLooper()).idle();
    }

    List<String> names() { List<String> n = new ArrayList<>(); for (File f : a.photos) n.add(f.getName()); return n; }
    void wait(int s) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(s)); }

    @Test public void stick() throws Exception {
        File root = new File("/tmp/usb");
        App.sticks = new ArrayList<>(Arrays.asList(new Usb.Volume("SanDisk", root)));
        wait(4);
        shot("tv-start.png");
        a.openStick(App.sticks.get(0));
        assertNull("ohne Erlaubnis nichts lesen", a.browser.dir);
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE);
        a.openStick(App.sticks.get(0));
        until(() -> a.browser.grid.getAdapter().getCount() == 13);
        assertEquals("Urlaub", ((File) a.browser.grid.getAdapter().getItem(0)).getName());
        c.visible();
        for (int i = 0; i < 40; i++) { Thread.sleep(25); wait(0); }
        shot("tv-stick.png");

        a.onFolder(new File(root, "Urlaub"));
        until(() -> a.browser.grid.getAdapter().getCount() == 4);
        a.onPlay(new File(root, "Urlaub"));
        until(() -> a.slides.current() != null);
        assertEquals(Arrays.asList("IMG_3.png", "a.jpg", "IMG_10.jpg", "IMG_2.jpg"), names());
        assertEquals("Urlaub", a.nowShowing());

        key(KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(View.VISIBLE, a.panel.getVisibility());
        c.visible();
        shot("tv-optionen.png");
        a.change(Settings.ORDER, 1);
        until(() -> names().get(0).equals("IMG_2.jpg"));
        assertEquals("Foto bleibt stehen", "IMG_3.png", names().get(a.index));
        a.change(Settings.ORDER, 1);
        until(() -> names().equals(Arrays.asList("a.jpg", "IMG_2.jpg", "IMG_3.png", "IMG_10.jpg")));
        a.change(Settings.SECONDS, -2); // 3 Sekunden
        a.onBackPressed();
        assertEquals(View.GONE, a.panel.getVisibility());
        assertTrue(a.showing);
        int at = a.index;
        wait(2);
        assertEquals(at, a.index);
        wait(2);
        until(() -> a.index == at + 1);

        // ohne Wiederholen bleibt das letzte Foto stehen
        a.change(Settings.REPEAT, 1);
        for (int i = 0; i < 6; i++) { wait(4); Thread.sleep(150); wait(0); }
        assertEquals(3, a.index);

        a.onBackPressed();
        assertFalse(a.showing);
        until(() -> a.browser.grid.getAdapter().getCount() == 4);
        wait(0);
        assertEquals("zuletzt gezeigtes Foto ist gewählt", "IMG_10.jpg", ((File) a.browser.grid.getAdapter().getItem(a.browser.grid.getSelectedItemPosition())).getName());
        a.onBackPressed();
        until(() -> a.browser.grid.getAdapter().getCount() == 13);

        // Stick während der Diashow abziehen
        a.onPlay(root);
        until(() -> a.photos.size() == 16);
        App.sticks.clear();
        wait(4);
        assertFalse(a.showing);
        assertNull(a.browser.dir);
        assertEquals(View.GONE, a.browser.getVisibility());

        // Handy darf danach wieder senden
        assertEquals(200, post("/upload?album=Neu&name=x.jpg", Files.readAllBytes(Paths.get("/tmp/usb/bild1.jpg"))));
        until(() -> "Neu".equals(a.album) && a.slides.current() != null);
    }

    static Bitmap farbe(int w, int h, int c) { Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(c); return b; }

    @Test public void uebergaenge() {
        Bitmap r = farbe(160, 90, 0xFFFF0000), g = farbe(160, 90, 0xFF00FF00), hoch = farbe(90, 160, 0xFF0000FF);
        Bitmap o = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(o);
        Slides.render(k, 320, 180, r, g, Settings.EFFECT_FADE, 0.5f, 1, false);
        int p = o.getPixel(160, 90);
        assertEquals(255, (p >> 16 & 255) + (p >> 8 & 255), 3);
        Slides.render(k, 320, 180, r, g, Settings.EFFECT_SLIDE, 0.5f, 1, false);
        assertEquals(0xFFFF0000, o.getPixel(40, 90));
        assertEquals(0xFF00FF00, o.getPixel(280, 90));
        Slides.render(k, 320, 180, r, g, Settings.EFFECT_SLIDE, 0.5f, -1, false);
        assertEquals(0xFF00FF00, o.getPixel(40, 90));
        Slides.render(k, 320, 180, r, g, Settings.EFFECT_BLACK, 0.5f, 1, false);
        assertEquals(0xFF000000, o.getPixel(160, 90));
        Slides.render(k, 320, 180, r, hoch, Settings.EFFECT_FADE, 1f, 1, true);
        assertEquals("Hochformat wird nicht beschnitten", 0xFF000000, o.getPixel(5, 90));
        Slides.render(k, 320, 180, null, farbe(120, 90, 0xFFFF0000), Settings.EFFECT_FADE, 1f, 1, true);
        assertEquals("4:3 füllt", 0xFFFF0000, o.getPixel(2, 90));
    }

    @Test public void qrLesbar() throws Exception {
        Bitmap b = MainActivity.qr("http://192.168.178.26:8080");
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        String t = new com.google.zxing.qrcode.QRCodeReader().decode(new com.google.zxing.BinaryBitmap(
            new com.google.zxing.common.HybridBinarizer(new com.google.zxing.RGBLuminanceSource(b.getWidth(), b.getHeight(), px)))).getText();
        assertEquals("http://192.168.178.26:8080", t);
    }

    @Test public void bildschirmVomIphone() throws Exception {
        a.onReady(null);
        shadowOf(Looper.getMainLooper()).idle();
        shot("tv-airplay-start.png");
        for (int i = 0; i < 7; i++) { a.onHelp(i); shadowOf(Looper.getMainLooper()).idle(); shot("hilfe" + i + ".png"); }
        assertEquals(View.VISIBLE, a.help.getVisibility());
        a.onBackPressed();
        assertEquals(View.GONE, a.help.getVisibility());
        assertTrue(a.home.isShown());
        a.onHelp(Help.LIVE);
        // Hochformat: volle Höhe, schwarze Ränder
        a.onMirror(true);
        a.onMirrorSize(998, 2160);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(a.mirroring);
        assertFalse("Oberfläche verdeckt das iPhone-Bild nicht", ((View) a.panel.getParent()).isShown());
        a.onMirror(false);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(((View) a.panel.getParent()).isShown());
        assertNotNull("Fernbedienung hat wieder ein Ziel", a.getWindow().getDecorView().findFocus());
    }

    @Test public void keyframe() {
        assertTrue(Video.key(new byte[]{0, 0, 0, 1, 0x67, 1, 0, 0, 0, 1, 0x65, 9}, false));
        assertFalse(Video.key(new byte[]{0, 0, 0, 1, 0x41, 1, 2, 3}, false));
        assertTrue(Video.key(new byte[]{0, 0, 0, 1, 0x40, 1, 2}, true));
        assertFalse(Video.key(new byte[]{0, 0, 0, 1, 0x02, 1, 2}, true));
    }

    String get(String path) throws Exception {
        HttpURLConnection u = (HttpURLConnection) new URL("http://127.0.0.1:" + a.server.port() + path).openConnection();
        if (u.getResponseCode() != 200) return "" + u.getResponseCode();
        try (InputStream in = u.getInputStream()) { return new String(in.readAllBytes(), "UTF-8"); }
    }

    String ask(String album, String body) throws Exception {
        HttpURLConnection u = (HttpURLConnection) new URL("http://127.0.0.1:" + a.server.port() + "/missing?album=" + album).openConnection();
        u.setRequestMethod("POST");
        u.setDoOutput(true);
        u.getOutputStream().write(body.getBytes("UTF-8"));
        try (InputStream in = u.getInputStream()) { return new String(in.readAllBytes(), "UTF-8"); }
    }

    @Test public void speicher() throws Exception {
        byte[] noise = Files.readAllBytes(Paths.get("/tmp/web/a.jpg")), rot = Files.readAllBytes(Paths.get("/tmp/web/rot.jpg"));
        for (int i = 1; i < 5; i++) assertEquals(200, post("/upload?album=Ostsee&name=IMG_" + i + ".jpg", i % 2 == 0 ? noise : rot));
        until(() -> a.photos.size() == 4);

        // Was schon da ist, muss nicht noch einmal übertragen werden
        assertEquals("[1,2]", ask("Ostsee", rot.length + " IMG_1.jpg\n" + (rot.length + 1) + " IMG_1.jpg\n" + noise.length + " IMG_9.jpg\n" + noise.length + " IMG_2.jpg"));
        assertEquals("[0]", ask("Anderes", rot.length + " IMG_1.jpg"));
        assertTrue(get("/status"), get("/status").contains("\"count\":4,\"size\":" + 2 * (rot.length + noise.length)));
        String file = a.store.photos("Ostsee").get(1).getName();
        assertTrue(get("/photos?album=Ostsee").contains("\"file\":\"" + file + "\",\"name\":\"IMG_2.jpg\""));
        assertNotEquals("404", get("/thumb?album=Ostsee&file=" + file));
        assertEquals("404", get("/thumb?album=Ostsee&file=../../shared_prefs/diashow.xml"));

        // Beendete Diashow bleibt beendet, auch wenn weitere Fotos ankommen
        a.onBackPressed();
        assertEquals(200, post("/upload?album=Ostsee&name=IMG_5.jpg", rot));
        wait(1);
        assertFalse(a.showing);

        // Album ansehen statt sofort Diashow
        a.onAlbum("Ostsee");
        until(() -> a.browser.grid.getAdapter().getCount() == 5);
        c.visible();
        for (int i = 0; i < 40; i++) { Thread.sleep(25); wait(0); }
        shot("tv-album.png");
        assertEquals("Diashow starten", ((android.widget.TextView) a.browser.findFocus()).getText().toString());

        // Nachfragen, Behalten ist vorgewählt
        a.onDelete((File) a.browser.grid.getAdapter().getItem(0));
        assertTrue("Behalten ist vorgewählt", a.ask.no.isFocused());
        a.onBackPressed();
        assertFalse(a.ask.isShown());
        assertNotNull(a.browser.dir);
        a.onDelete((File) a.browser.grid.getAdapter().getItem(0));
        assertTrue(a.ask.no.performClick());
        wait(0);
        assertEquals(5, a.store.photos("Ostsee").size());
        a.onDelete((File) a.browser.grid.getAdapter().getItem(0));
        assertTrue(a.ask.yes.performClick());
        until(() -> a.browser.grid.getAdapter().getCount() == 4);

        // In der Diashow löschen: Sie läuft an derselben Stelle weiter
        a.onPhoto(new ArrayList<>(a.store.photos("Ostsee")), 1);
        until(() -> a.slides.current() != null);
        File gone = a.photos.get(1), next = a.photos.get(2);
        key(KeyEvent.KEYCODE_DPAD_DOWN);
        assertFalse(a.playing);
        a.ask.yes.performClick();
        until(() -> a.photos.size() == 3);
        assertFalse(gone.exists());
        assertEquals(next, a.photos.get(a.index));

        // Vom Handy: ein bestimmtes Foto zeigen, dann einzeln und ganz löschen
        String last = a.store.photos("Ostsee").get(2).getName();
        assertEquals(200, post("/tv?do=show&album=Ostsee&file=" + last, new byte[0]));
        until(() -> a.photos.size() == 3 && a.photos.get(a.index).getName().equals(last));
        a.onBackPressed();
        until(() -> a.browser.grid.getAdapter().getCount() == 3);
        assertEquals(200, post("/delete?album=Ostsee&file=" + last, new byte[0]));
        until(() -> a.browser.grid.getAdapter().getCount() == 2);
        assertEquals(200, post("/delete?album=Ostsee", new byte[0]));
        until(() -> a.browser.dir == null);
        assertTrue(a.home.isShown());
        assertTrue(a.store.albums().isEmpty());
    }

    @Test public void name() throws Exception {
        assertTrue(get("/status").contains("\"tv\":\"FotoTV\""));
        assertEquals(200, post("/name?name=" + URLEncoder.encode("TV Küche", "UTF-8"), new byte[0]));
        until(() -> a.airplay.name().equals("TV Küche"));
        assertTrue(get("/status").contains("\"tv\":\"TV Küche\""));
        a.airplay.rename("üüüüüüüüüüüüüüüüüüüüüüüüüüüüüüüüüüü");
        assertEquals(24, a.airplay.name().length());
        a.airplay.rename(" ");
        assertEquals("FotoTV", a.airplay.name());
    }

    static byte[] neu(String n) throws Exception { return Files.readAllBytes(Paths.get("/tmp/neu/" + n)); }

    @Test public void datumUndOrt() throws Exception {
        assertEquals("14. Juli 2026\nCartagena, Kolumbien", Caption.of(a, new File("/tmp/neu/IMG_0001.jpg"), Settings.CAPTION_ALL));
        assertEquals("24. Dezember 2026\nKarsdorf", Caption.of(a, new File("/tmp/neu/IMG_0002.jpg"), Settings.CAPTION_ALL));
        assertEquals("24. Dezember 2026", Caption.of(a, new File("/tmp/neu/IMG_0002.jpg"), 1));
        assertEquals("2. März 2025", Caption.of(a, new File("/tmp/neu/IMG_0003.jpg"), Settings.CAPTION_ALL));
        assertEquals("", Caption.of(a, new File("/tmp/neu/IMG_0001.jpg"), Settings.CAPTION_OFF));
        assertEquals("", Caption.of(a, new File("/tmp/web/a.jpg"), Settings.CAPTION_ALL));
        assertEquals("München", Caption.place(a, 48.17, 11.50));
        assertEquals("Rom, Italien", Caption.place(a, 41.8902, 12.4922));
        assertEquals("Weinböhla", Caption.place(a, 51.165, 13.57));
        assertEquals("mitten im Atlantik", "", Caption.place(a, 30, -40));
        assertEquals(20261224183000L + 0, Photos.utc("20261224T183000.000Z") - (TimeZone.getDefault().getRawOffset() / 3600000) * 10000L);
        assertEquals(0, Photos.utc("19040101T000000.000Z"));

        assertEquals(200, post("/upload?album=Reise&name=IMG_0001.jpg", neu("IMG_0001.jpg")));
        until(() -> a.slides.current() != null);
        android.widget.TextView t = (android.widget.TextView) ((android.view.ViewGroup) a.slides.getParent()).getChildAt(2);
        until(() -> t.getText().toString().startsWith("14. Juli"));
        c.visible();
        shot("tv-ort.png");
        a.change(Settings.CAPTION, 1);
        until(() -> t.getText().toString().equals("14. Juli 2026"));
        a.change(Settings.CAPTION, 1);
        until(() -> !t.isShown());
    }

    String raw(String request) throws Exception {
        try (Socket s = new Socket("127.0.0.1", a.server.port())) {
            s.getOutputStream().write(request.getBytes("ISO-8859-1"));
            return new String(s.getInputStream().readAllBytes(), "UTF-8").split("\r\n")[0];
        }
    }

    /** So schickt der Kurzbefehl ein Album: ohne Namen, manchmal in Stücken. */
    @Test public void kurzbefehl() throws Exception {
        for (int k = 0; k < 2; k++) for (int i = 1; i < 4; i++) assertEquals(200, post("/upload?album=Kolumbien", neu("IMG_000" + i + ".jpg")));
        List<File> all = a.store.photos("Kolumbien");
        assertEquals("beim zweiten Mal kommt nichts doppelt an", 3, all.size());
        for (File f : all) assertEquals("foto.jpg", Photos.name(f));

        String body = new String(neu("IMG_0003.jpg"), "ISO-8859-1");
        body = Integer.toHexString(1000) + "\r\n" + body.substring(0, 1000) + "\r\n" + Integer.toHexString(body.length() - 1000) + ";x=1\r\n" + body.substring(1000) + "\r\n0\r\n\r\n";
        assertEquals("HTTP/1.1 200 OK", raw("POST /upload?album=Stuecke HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n" + body));
        assertArrayEquals(neu("IMG_0003.jpg"), Files.readAllBytes(a.store.photos("Stuecke").get(0).toPath()));
        assertEquals("HTTP/1.1 500 Error", raw("POST /upload?album=Leer HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n"));
        assertFalse(a.store.dir("Leer").exists());
    }

    @Test public void videos() throws Exception {
        File d = Files.createTempDirectory("stick").toFile();
        for (String n : new String[]{"IMG_1.HEIC", "IMG_1.MOV", "IMG_2.MOV", "film.mp4", "text.txt"}) Files.write(new File(d, n).toPath(), new byte[]{1});
        List<File> found = Photos.in(d, false);
        Collections.sort(found, Photos.BY_NAME);
        List<String> names = new ArrayList<>();
        for (File f : found) names.add(f.getName());
        assertEquals("Live Photo zählt einmal", Arrays.asList("film.mp4", "IMG_1.HEIC", "IMG_2.MOV"), names);
        assertEquals("1 Foto, 2 Videos", Photos.count(found));
        a.store.save("Clips", null, new ByteArrayInputStream("\0\0\0\024ftypqt  \0\0\0\0".getBytes("ISO-8859-1")), 16);
        assertEquals("foto.mov", Photos.name(a.store.photos("Clips").get(0)));
        assertTrue(get("/status").contains("\"text\":\"1 Video\""));
    }

    @Test public void bilderrahmen() throws Exception {
        for (int i = 1; i < 4; i++) a.store.save("Reise", "IMG_" + i + ".jpg", new ByteArrayInputStream(neu("IMG_000" + i + ".jpg")), neu("IMG_000" + i + ".jpg").length);
        wait(200);
        assertFalse(a.showing);
        a.onUserInteraction();
        wait(200);
        assertFalse("Bedienung zählt neu", a.showing);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(110));
        until(() -> a.frame && a.slides.current() != null);
        assertEquals(3, a.photos.size());
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(a.showing);
        assertTrue(a.home.isShown());
        a.change(Settings.FRAME, -1);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(400));
        for (int i = 0; i < 10; i++) { Thread.sleep(20); wait(0); }
        assertFalse("ausgeschaltet", a.showing);
    }

    @Test public void version() {
        assertEquals("1.6", Update.newer("7 1.6", 6));
        assertNull(Update.newer("6 1.5", 6));
        assertNull(Update.newer("<html>", 6));
        assertNull(Update.newer(null, 6));
    }
}
