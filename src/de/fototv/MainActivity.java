package de.fototv;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements Server.Listener, Browser.Listener, Home.Listener,
        AirPlay.Listener, Clip.Listener {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    Store store;
    Server server;
    Settings settings;
    private Photos library;

    Home home;
    Help help;
    Ask ask;
    private View helpReturn;
    private String shownUrl;

    // USB-Stick
    Browser browser;
    private Usb.Volume volume;
    private volatile int browse;

    // Diashow
    private FrameLayout show;
    Slides slides;
    private TextView overlay, caption;
    Clip clip;
    /** Bilderrahmen: Die Diashow lief ohne Zutun an, jede Taste beendet sie. */
    boolean frame;
    private long touched = SystemClock.uptimeMillis();
    private int surfaceW, surfaceH;
    boolean showing;
    /** Name des gespeicherten Albums, null bei Fotos vom Stick. */
    String album;
    private volatile String title;
    List<File> photos = new ArrayList<File>();
    int index;
    boolean playing;
    private int request;
    private volatile int load;
    /** Das Foto, das zu sehen ist oder gerade geladen wird. */
    private File shownFile;
    private File nextFile;
    private Bitmap nextBitmap;

    // Bildschirm vom iPhone
    volatile AirPlay airplay;
    private FrameLayout front;
    private SurfaceView mirror;
    boolean mirroring;
    private TextView trace;
    private boolean traceWanted;

    private Update update;

    LinearLayout panel;
    private View panelReturn;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        chooseResolution();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        store = Store.of(this);
        store.tidy();
        settings = new Settings(getSharedPreferences("diashow", MODE_PRIVATE));
        library = new Photos(new File(getCacheDir(), "daten.txt"));
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(mirror = buildMirror(), new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        root.addView(front = new FrameLayout(this));
        front.addView(show = buildShow());
        front.addView(home = new Home(this, store, this));
        front.addView(browser = new Browser(this, store, this));
        front.addView(help = new Help(this, new Runnable() {
            @Override public void run() { closeHelp(); }
        }, new Runnable() {
            @Override public void run() { onScreensaver(); }
        }));
        front.addView(panel = buildPanel(), new FrameLayout.LayoutParams(Ui.dp(this, 440), -1, Gravity.END));
        front.addView(ask = new Ask(this, new Runnable() { @Override public void run() { closeAsk(); } }));
        trace = Ui.text(this, "", 14, Color.WHITE);
        trace.setBackgroundColor(0xCC000000);
        trace.setPadding(Ui.dp(this, 24), Ui.dp(this, 16), Ui.dp(this, 24), Ui.dp(this, 16));
        trace.setVisibility(View.GONE);
        root.addView(trace, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
        visible(false);
        browser.setVisibility(View.GONE);
        help.setVisibility(View.GONE);
        panel.setVisibility(View.GONE);
        // Eine andere App kann den Anschluss belegen, dann den nächsten nehmen
        for (int i = 0; server == null && i < 10; i++) {
            try {
                server = new Server(store, asset("index.html"), port() + i, this);
            } catch (IOException e) {
                Trace.add("Port " + (port() + i), e); // klappt keiner, steht es auf der Startseite
            }
        }
        refresh.run();
        airplay = airplay();
        named();
        update = new Update(this, new Update.Listener() {
            @Override public void onUpdate(String text) { home.update(text); }
        });
        help.version = "Version " + update.version();
        checkUpdate();
        watch.run();
    }

    void checkUpdate() { update.check(); }

    int port() { return Server.PORT; }

    AirPlay airplay() { return new AirPlay(this, surfaceW >= 3840, this); }

    List<Usb.Volume> volumes() { return Usb.find(this); }

    @Override
    protected void onDestroy() {
        airplay.destroy();
        update.destroy();
        ui.removeCallbacksAndMessages(null);
        load++;
        browse++;
        clip.stop();
        slides.clear();
        if (server != null) server.close();
        decoder.shutdownNow();
        loader.shutdownNow();
        browser.destroy();
        home.destroy();
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopped = true;
        airplay.stop();
        ui.removeCallbacks(advance);
    }

    @Override
    protected void onStart() {
        super.onStart();
        stopped = false;
        airplay.start();
        touched = SystemClock.uptimeMillis();
        if (showing && clip.active()) load(0);
        else if (showing) schedule();
    }

    // ---- 4K ----

    /** Oberfläche läuft auf vielen Fernsehern in 1080p, die Fotos sollen in Panelauflösung erscheinen. */
    private void chooseResolution() {
        Display display = getWindowManager().getDefaultDisplay();
        Display.Mode best = Slides.best(display);
        if (best != display.getMode()) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.preferredDisplayModeId = best.getModeId();
            getWindow().setAttributes(p);
        }
        int[] size = Slides.panel(this, display);
        surfaceW = size[0];
        surfaceH = size[1];
    }

    // ---- Startseite ----

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            if (volume != null && !attached(volume)) removed();
            if (home.getVisibility() == View.VISIBLE) updateHome();
            if (SystemClock.uptimeMillis() - touched > FRAME_AFTER_MS) startFrame();
            ui.postDelayed(this, 3000);
        }
    };

    private boolean attached(Usb.Volume v) {
        if (store.owns(v.dir)) return true;
        for (Usb.Volume o : volumes()) if (o.dir.equals(v.dir)) return true;
        return false;
    }

    private void removed() {
        boolean fromStick = showing && album == null;
        closeBrowser();
        if (fromStick) closeShow();
        else if (!showing) goHome();
        Toast.makeText(this, "Der USB-Stick wurde entfernt.", Toast.LENGTH_LONG).show();
    }

    private boolean allowed() {
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void updateHome() {
        String url = url();
        if (!String.valueOf(url).equals(shownUrl)) {
            shownUrl = String.valueOf(url);
            home.address(url != null ? url : server == null ? "Port " + port() + " ist belegt. Bitte den Fernseher neu starten."
                    : "Der Fernseher ist nicht mit dem WLAN verbunden.", url == null ? null : qr(url));
        }
        List<Usb.Volume> sticks = volumes();
        home.update(sticks, sticks.isEmpty() && Usb.plugged(this), allowed());
    }

    /** Adresse der Seite fürs Handy, null ohne Netz. */
    private String url() {
        String ip = server == null ? null : ip();
        return ip == null ? null : "http://" + ip + ":" + server.port();
    }

    @Override public void onStick(Usb.Volume v) { openStick(v); }

    @Override
    public void onAlbum(String name) {
        volume = new Usb.Volume(name, store.dir(name));
        openFolder(volume.dir, null);
    }

    @Override public void onUpdate() { update.install(); }

    // ---- Hilfe ----

    @Override
    public void onHelp(int topic) {
        if (topic == Help.LIVE) airplay.again();
        helpReturn = getCurrentFocus();
        String url = url();
        help.open(topic, url == null ? null : qr(url));
        home.setVisibility(View.INVISIBLE);
    }

    private void closeHelp() {
        if (help.getVisibility() != View.VISIBLE) return;
        help.setVisibility(View.GONE);
        if (showing || browser.getVisibility() == View.VISIBLE) return;
        goHome();
        if (helpReturn != null && helpReturn.isAttachedToWindow()) helpReturn.requestFocus();
    }

    private void goHome() {
        home.setVisibility(View.VISIBLE);
        updateHome();
        home.focus();
    }

    /** Adresse der aktiven Verbindung, nicht die von Wi-Fi Direct. */
    String ip() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        LinkProperties p = cm.getLinkProperties(cm.getActiveNetwork());
        if (p != null) for (LinkAddress a : p.getLinkAddresses())
            if (a.getAddress() instanceof Inet4Address) return a.getAddress().getHostAddress();
        return null;
    }

    static Bitmap qr(String url) {
        try {
            BitMatrix m = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 640, 640,
                    Collections.singletonMap(EncodeHintType.MARGIN, 2));
            int w = m.getWidth(), h = m.getHeight();
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
                px[y * w + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        } catch (com.google.zxing.WriterException e) {
            return null;
        }
    }

    private byte[] asset(String name) throws IOException {
        InputStream in = getAssets().open(name);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    // ---- Bildschirm vom iPhone ----

    /** Liegt unter allem anderen und bleibt immer bestehen, weil das iPhone sein erstes Bild sofort schickt. */
    private SurfaceView buildMirror() {
        SurfaceView v = new SurfaceView(this);
        v.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) { airplay.setSurface(h.getSurface()); }
            @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) { }
            @Override public void surfaceDestroyed(SurfaceHolder h) { airplay.setSurface(null); }
        });
        return v;
    }

    /** Zeigt den Ablauf an, wenn das iPhone verbunden ist, aber kein Bild kommt. */
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            boolean stuck = airplay.stuck();
            if (stuck || traceWanted) trace.setText((stuck ? "iPhone verbunden, aber noch kein Bild. Bitte diese Anzeige fotografieren.\n\n" : "")
                    + Trace.last(14) + (server == null ? "" : "\nAlles: http://" + ip() + ":" + server.port() + "/protokoll"));
            trace.setVisibility(stuck || traceWanted ? View.VISIBLE : View.GONE);
            ui.postDelayed(this, 700);
        }
    };

    private void named() {
        home.name(airplay.name());
        help.tv = airplay.name();
    }

    @Override public String tvName() { return airplay == null ? "" : airplay.name(); }

    @Override
    public void onName(final String name) {
        ui.post(new Runnable() {
            @Override public void run() {
                airplay.rename(name);
                named();
            }
        });
    }

    @Override
    public void onReady(String problem) {
        home.live(problem);
    }

    @Override
    public void onMirror(boolean on) {
        if (mirroring == on) return;
        mirroring = on;
        traceWanted = false;
        if (on) {
            closeAsk();
            if (showing) closeShow();
            if (panel.getVisibility() == View.VISIBLE) closePanel();
            closeHelp();
            // INVISIBLE behält das Layout, sonst fände die Fernbedienung danach kein Ziel
            front.setVisibility(View.INVISIBLE);
        } else {
            front.setVisibility(View.VISIBLE);
            if (browser.getVisibility() == View.VISIBLE) browser.requestFocus();
            else goHome();
            if (getCurrentFocus() == null) front.requestFocus();
        }
    }

    @Override
    public void onMirrorSize(int w, int h) {
        View root = (View) mirror.getParent();
        if (root.getWidth() == 0) return;
        float f = Math.min(root.getWidth() / (float) w, root.getHeight() / (float) h);
        ViewGroup.LayoutParams p = mirror.getLayoutParams();
        p.width = Math.round(w * f);
        p.height = Math.round(h * f);
        mirror.setLayoutParams(p);
    }

    // ---- USB-Stick ----

    void openStick(Usb.Volume v) {
        if (!allowed()) {
            volume = v;
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
            return;
        }
        volume = v;
        openFolder(v.dir, null);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (volume == null || browser.dir != null) return;
        if (allowed()) {
            openFolder(volume.dir, null);
        } else {
            volume = null;
            Toast.makeText(this, "Ohne die Erlaubnis kann FotoTV den Stick nicht lesen.", Toast.LENGTH_LONG).show();
        }
    }

    private void openFolder(final File dir, final File select) {
        final int id = ++browse;
        browser.loading(dir.equals(volume.dir) ? volume.name : dir.getName(), dir);
        browser.setVisibility(View.VISIBLE);
        home.setVisibility(View.GONE);
        final int chosen = settings.get(Settings.ORDER);
        final int order = chosen == Settings.ORDER_RANDOM ? Settings.ORDER_OLD : chosen;
        loader.execute(new Runnable() {
            @Override public void run() {
                if (id != browse) return;
                boolean stored = store.owns(dir);
                final List<File> folders = stored ? new ArrayList<File>() : Photos.folders(dir);
                final List<File> found = library.sort(stored ? store.photos(dir.getName()) : Photos.in(dir, false), order, new Photos.Progress() {
                    @Override public boolean on(final int done, final int total) {
                        ui.post(new Runnable() {
                            @Override public void run() { if (id == browse) browser.progress(done, total); }
                        });
                        return id == browse;
                    }
                });
                if (found == null) return;
                ui.post(new Runnable() {
                    @Override public void run() { if (id == browse) browser.show(folders, found, select); }
                });
            }
        });
    }

    private void closeBrowser() {
        browse++;
        volume = null;
        browser.close();
        browser.setVisibility(View.GONE);
    }

    @Override public void onFolder(File dir) { openFolder(dir, null); }

    @Override
    public void onPhoto(List<File> files, int at) {
        begin(store.owns(browser.dir) ? browser.dir.getName() : null, browser.dir.getName());
        started(files, files.get(at));
    }

    @Override
    public void onPlay(File dir) {
        if (store.owns(dir)) {
            open(dir.getName());
            return;
        }
        String name = dir.equals(volume.dir) ? volume.name : dir.getName();
        begin(null, name);
        loadPhotos(dir, true);
    }

    @Override public void onSettings() { openPanel(); }

    // ---- Bilderrahmen ----

    /** So lange muss die Startseite unberührt sein. */
    static final int FRAME_AFTER_MS = 5 * 60 * 1000;

    private boolean stopped;

    @Override public void onUserInteraction() { touched = SystemClock.uptimeMillis(); }

    /** Der Bildschirmschoner des Fernsehers springt nicht an, solange FotoTV offen ist und auf das iPhone wartet. */
    private void startFrame() {
        if (home.getVisibility() != View.VISIBLE || mirroring || showing || panel.getVisibility() == View.VISIBLE
                || ask.getVisibility() == View.VISIBLE || stopped || settings.get(Settings.FRAME) == Settings.FRAME_OFF) return;
        touched = SystemClock.uptimeMillis();
        loader.execute(new Runnable() {
            @Override public void run() {
                final List<File> found = Photos.frame(MainActivity.this, store, settings);
                if (!found.isEmpty()) ui.post(new Runnable() {
                    @Override public void run() {
                        if (home.getVisibility() != View.VISIBLE || mirroring || showing || stopped) return;
                        begin(null, "Bilderrahmen");
                        frame = true;
                        started(found, null);
                    }
                });
            }
        });
    }

    private void onScreensaver() {
        // Android TV nennt die Seite anders als Android am Handy, Sony baut sie teils ein drittes Mal um
        Intent[] ways = {new Intent(android.provider.Settings.ACTION_DREAM_SETTINGS),
            new Intent().setClassName("com.android.tv.settings", "com.android.tv.settings.device.display.daydream.DaydreamActivity"),
            new Intent(android.provider.Settings.ACTION_SETTINGS)};
        for (Intent i : ways) {
            try {
                startActivity(i);
                return;
            } catch (ActivityNotFoundException e) {
                // nächster Weg
            } catch (SecurityException e) {
                // nicht für andere Apps freigegeben
            }
        }
    }

    // ---- Einstellungen ----

    private LinearLayout buildPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackgroundColor(0xF014181F);
        p.setPadding(Ui.dp(this, 28), Ui.dp(this, 24), Ui.dp(this, 40), Ui.dp(this, 16));
        p.addView(Ui.title(this, "Einstellungen der Diashow", 24));
        TextView how = Ui.text(this, "Ändern mit OK oder links und rechts", 15, Ui.MUTED);
        how.setPadding(0, 0, 0, Ui.dp(this, 10));
        p.addView(how);
        for (int i = 0; i < Settings.TITLES.length; i++) {
            final int what = i;
            final TextView b = Ui.button(this, "");
            b.setTag(what);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { change(what, 1); }
            });
            b.setOnKeyListener(new View.OnKeyListener() {
                @Override public boolean onKey(View v, int code, KeyEvent e) {
                    if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                    if (e.getAction() == KeyEvent.ACTION_DOWN) change(what, code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                    return true;
                }
            });
            p.addView(slim(b), Ui.row(this, 5));
        }
        TextView close = Ui.button(this, "Fertig");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        p.addView(slim(close), Ui.row(this, 5));
        return p;
    }

    /** Niedriger, damit alle Zeilen ohne Blättern Platz haben. */
    private TextView slim(TextView b) {
        b.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 6));
        return b;
    }

    private void labels() {
        for (int i = 0; i < Settings.TITLES.length; i++)
            ((TextView) panel.findViewWithTag(i)).setText(Settings.TITLES[i] + ":  " + settings.label(i));
    }

    void openPanel() {
        panelReturn = getCurrentFocus();
        labels();
        panel.setVisibility(View.VISIBLE);
        // Der Fokus soll nicht hinter die Einstellungen wandern
        home.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        browser.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        panel.findViewWithTag(0).requestFocus();
    }

    void closePanel() {
        home.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        browser.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        panel.setVisibility(View.GONE);
        if (!showing && panelReturn != null && panelReturn.isShown()) panelReturn.requestFocus();
        panelReturn = null;
    }

    void change(int what, int by) {
        settings.change(what, by);
        labels();
        if (what == Settings.ORDER) {
            if (showing && !photos.isEmpty()) {
                final int id = ++load;
                sortInBackground(new ArrayList<File>(photos), id, false);
            } else if (browser.dir != null && !showing) {
                refreshFolder = true;
            }
        } else if (what == Settings.CAPTION) {
            if (showing) describe(shownFile);
        } else if (what == Settings.SOUND) {
            clip.setSound(settings.sound());
        } else if (what == Settings.SIZE && showing && clip.active()) {
            dropNext();
        } else if (what == Settings.SIZE && showing) {
            dropNext();
            load(0);
        } else if (showing) {
            schedule();
        }
    }

    private boolean refreshFolder;
    private File wanted;

    // ---- Diashow ----

    private FrameLayout buildShow() {
        FrameLayout f = new FrameLayout(this);
        slides = new Slides(this, surfaceW, surfaceH);
        slides.setZOrderMediaOverlay(true);
        f.addView(slides, new FrameLayout.LayoutParams(-1, -1));
        clip = new Clip(this, this);
        clip.setZOrderMediaOverlay(true);
        f.addView(clip, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        f.addView(caption = Slides.caption(this), Slides.captionPlace(this));
        overlay = Ui.text(this, "", 18, Color.WHITE);
        overlay.setBackgroundColor(0xAA000000);
        overlay.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        lp.setMargins(Ui.dp(this, 48), 0, 0, Ui.dp(this, 32));
        f.addView(overlay, lp);
        overlay.setVisibility(View.GONE);
        return f;
    }

    private void begin(String album, String title) {
        ui.removeCallbacks(advance);
        request++;
        load++;
        clip.stop();
        slides.clear();
        dropNext();
        frame = false;
        Slides.write(caption, "");
        this.album = album;
        this.title = title;
        photos = new ArrayList<File>();
        index = 0;
        shownFile = null;
        wanted = null;
        playing = true;
        showing = true;
        overlay.setVisibility(View.GONE);
        closeAsk();
        visible(true);
        closeHelp();
        home.setVisibility(View.GONE);
        browser.setVisibility(View.GONE);
    }

    void open(String name) { open(name, null); }

    /** Beginnt mit dem gewünschten Foto, bei null mit dem ersten. */
    private void open(String name, File first) {
        begin(name, name);
        wanted = first;
        loadPhotos(null, false);
    }

    /** Sucht und sortiert im Hintergrund, ein Stick mit tausenden Fotos braucht beim ersten Mal etwas. */
    private void loadPhotos(final File dir, final boolean deep) {
        final int id = ++load;
        final String name = album;
        loader.execute(new Runnable() {
            @Override public void run() {
                if (id != load) return;
                final List<File> found = dir == null ? store.photos(name) : Photos.in(dir, deep);
                ui.post(new Runnable() {
                    @Override public void run() { if (id == load) sortInBackground(found, id, true); }
                });
            }
        });
    }

    private void sortInBackground(final List<File> files, final int id, final boolean first) {
        final int order = settings.get(Settings.ORDER);
        loader.execute(new Runnable() {
            @Override public void run() {
                final long begun = SystemClock.uptimeMillis();
                final List<File> sorted = library.sort(files, order, new Photos.Progress() {
                    @Override public boolean on(final int done, final int total) {
                        if (SystemClock.uptimeMillis() - begun > 700) ui.post(new Runnable() {
                            @Override public void run() {
                                if (id == load) hint("Aufnahmedaten werden gelesen: " + done + " von " + total);
                            }
                        });
                        return id == load;
                    }
                });
                if (sorted == null) return;
                ui.post(new Runnable() {
                    @Override public void run() { if (id == load) started(sorted, first ? wanted : shownFile); }
                });
            }
        });
    }

    /** Übernimmt die Liste. Ein bereits gezeigtes Foto bleibt stehen. */
    private void started(List<File> list, File at) {
        if (list.isEmpty()) {
            closeShow();
            Toast.makeText(this, "Hier sind keine Fotos.", Toast.LENGTH_LONG).show();
            return;
        }
        photos = new ArrayList<File>(list);
        int found = photos.indexOf(at);
        // Ist das gezeigte Foto gelöscht, geht es an derselben Stelle weiter
        index = found >= 0 ? found : at == null ? 0 : Math.min(index, photos.size() - 1);
        dropNext();
        if (found >= 0 && at.equals(shownFile)) {
            preload();
            schedule();
        } else {
            load(0);
        }
    }

    /**
     * Die Fläche der Diashow verschwindet erst, wenn sie selbst ausgeblendet ist. Ihr Rahmen allein genügt nicht:
     * Sonst verdeckt das letzte Foto später den Bildschirm vom iPhone.
     */
    private void visible(boolean on) {
        slides.setVisibility(on ? View.VISIBLE : View.GONE);
        show.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    void closeShow() {
        File last = shownFile;
        showing = false;
        album = null;
        title = null;
        request++;
        load++;
        ui.removeCallbacks(advance);
        overlay.setVisibility(View.GONE);
        if (panel.getVisibility() == View.VISIBLE) closePanel();
        if (volume == null || browser.dir == null) goHome();
        else openFolder(browser.dir, last);
        clip.stop();
        frame = false;
        touched = SystemClock.uptimeMillis();
        visible(false);
        slides.clear();
        dropNext();
        shownFile = null;
        photos = new ArrayList<File>();
    }

    private final Runnable advance = new Runnable() {
        @Override public void run() {
            if (!playing) return;
            boolean last = index == photos.size() - 1;
            if (photos.size() > 1 && (!last || settings.repeat() || frame)) step(1, false);
            else if (clip.active()) { if (settings.repeat()) clip.restart(); }
            else schedule();
        }
    };

    private void step(int by, boolean byHand) {
        if (!showing || photos.isEmpty()) return;
        index = (index + by + photos.size()) % photos.size();
        load(byHand ? by * 2 : by);
    }

    private void schedule() {
        ui.removeCallbacks(advance);
        if (clip.active()) clip.setPlaying(playing); // danach geht es mit onClipEnd weiter
        else if (playing && showing) ui.postDelayed(advance, settings.slideMs());
    }

    /** move: 1 vor, -1 zurück, doppelt wenn von Hand, 0 ohne Übergang. */
    private void load(final int move) {
        ui.removeCallbacks(advance);
        if (photos.isEmpty()) return;
        final int id = ++request;
        final File file = photos.get(index);
        shownFile = file;
        if (Photos.isVideo(file)) {
            clip.play(file, settings.sound(), playing);
            return;
        }
        if (file.equals(nextFile) && nextBitmap != null) {
            Bitmap b = nextBitmap;
            dropNext();
            shown(b, move);
            return;
        }
        final boolean fill = settings.fill();
        decoder.execute(new Runnable() {
            @Override public void run() {
                if (id != request) return;
                final Bitmap b = decode(file, fill);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (id != request) return;
                        if (b != null) {
                            shown(b, move);
                        } else if (volume != null && album == null && !attached(volume)) {
                            removed();
                        } else {
                            unreadable("dieses Foto", file);
                        }
                    }
                });
            }
        });
    }

    private void unreadable(String what, File file) {
        clip.stop();
        if (!frame) hint("Der Fernseher kann " + what + " nicht lesen: " + Photos.name(file));
        schedule();
    }

    @Override
    public void onClipStart() {
        slides.black();
        Slides.write(caption, "");
        describe(shownFile);
        preload();
    }

    @Override public void onClipEnd() { advance.run(); }

    @Override
    public void onClipError() { if (showing) unreadable("dieses Video", shownFile); }

    /** Datum und Ort zum gezeigten Foto. */
    private void describe(final File file) {
        final int mode = settings.get(Settings.CAPTION);
        decoder.execute(new Runnable() {
            @Override public void run() {
                final String text = Caption.of(MainActivity.this, file, mode);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (showing && file.equals(shownFile) && mode == settings.get(Settings.CAPTION)) Slides.write(caption, text);
                    }
                });
            }
        });
    }

    private void shown(Bitmap b, int move) {
        final int id = request;
        Slides.write(caption, "");
        describe(shownFile);
        final boolean after = clip.active();
        long ms = move == 0 || after ? 0 : settings.effectMs();
        if (Math.abs(move) == 2) ms = Math.min(ms, 300); // Blättern soll sofort reagieren
        slides.show(b, settings.get(Settings.EFFECT), ms, move < 0 ? -1 : 1, settings.fill(), new Runnable() {
            @Override public void run() {
                if (after) clip.stop(); // erst jetzt, sonst blitzt der Hintergrund auf
                if (id != request) return;
                schedule();
                preload();
            }
        });
    }

    private void preload() {
        if (photos.size() < 2) return;
        final int id = request;
        final File file = photos.get((index + 1) % photos.size());
        final boolean fill = settings.fill();
        dropNext();
        if (Photos.isVideo(file)) return;
        decoder.execute(new Runnable() {
            @Override public void run() {
                if (id != request) return;
                final Bitmap b = decode(file, fill);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (id != request || fill != settings.fill()) return;
                        nextFile = file;
                        nextBitmap = b;
                    }
                });
            }
        });
    }

    private void dropNext() {
        nextFile = null;
        nextBitmap = null;
    }

    Bitmap decode(File file, boolean fill) { return Slides.decode(file, surfaceW, surfaceH, fill); }

    private final Runnable hideHint = new Runnable() {
        @Override public void run() { overlay.setVisibility(View.GONE); }
    };

    private void hint(String s) {
        overlay.setText(s);
        overlay.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideHint);
        ui.postDelayed(hideHint, 2500);
    }

    private void toggle() {
        playing = !playing;
        hint(playing ? "Diashow läuft" : "Pause");
        schedule();
    }

    private void move(int by) {
        if (photos.isEmpty()) return;
        step(by, true);
        hint((index + 1) + " von " + photos.size());
    }

    /** Wer die Diashow beendet, soll sie nicht mit dem nächsten Foto derselben Übertragung wieder sehen. */
    private void dismiss() {
        dismissed = album;
        closeShow();
    }

    private String dismissed;
    private long lastUpload = -30000;

    // ---- Fernbedienung ----

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (frame) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE)
                return super.onKeyDown(code, e);
            closeShow();
            return true;
        }
        if (mirroring) {
            if (code != KeyEvent.KEYCODE_DPAD_UP) return super.onKeyDown(code, e);
            traceWanted = !traceWanted;
            return true;
        }
        if (panel.getVisibility() != View.VISIBLE && ask.getVisibility() != View.VISIBLE) {
            if ((code == KeyEvent.KEYCODE_MENU && help.getVisibility() != View.VISIBLE) || (showing && code == KeyEvent.KEYCODE_DPAD_UP)) {
                openPanel();
                return true;
            }
            if (showing) switch (code) {
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                    move(1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    move(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    if (e.getRepeatCount() == 0) toggle();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (album == null || shownFile == null) return true;
                    if (playing) toggle();
                    onDelete(shownFile);
                    return true;
                default:
            }
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public void onBackPressed() {
        if (mirroring) {
            airplay.restart();
        } else if (ask.getVisibility() == View.VISIBLE) {
            closeAsk();
        } else if (panel.getVisibility() == View.VISIBLE) {
            closePanel();
            if (refreshFolder) {
                refreshFolder = false;
                if (browser.dir != null) openFolder(browser.dir, null);
            }
        } else if (help.getVisibility() == View.VISIBLE) {
            closeHelp();
        } else if (showing) {
            dismiss();
        } else if (browser.dir != null && volume != null && !browser.dir.equals(volume.dir)) {
            openFolder(browser.dir.getParentFile(), browser.dir);
        } else if (browser.dir != null) {
            closeBrowser();
            goHome();
        } else {
            super.onBackPressed();
        }
    }

    // ---- Löschen ----

    /** Album oder Foto aus dem Speicher des Fernsehers. Fragt immer nach. */
    @Override
    public void onDelete(final File f) {
        final boolean whole = store.owns(f);
        final String name = whole ? f.getName() : f.getParentFile().getName();
        if (ask.getVisibility() == View.VISIBLE) return;
        ask.open(whole ? "Album „" + name + "“ löschen?" : Photos.isVideo(f) ? "Dieses Video löschen?" : "Dieses Foto löschen?",
                "Vom Fernseher entfernt: " + (whole ? Photos.count(store.photos(name)) : Photos.name(f))
                        + ". Auf dem Handy ändert sich nichts.",
                getCurrentFocus(), new Runnable() {
                    @Override public void run() {
                        if (whole) store.delete(name); else store.delete(f);
                        deleted(name, store.dir(name).isDirectory());
                    }
                });
        browser.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    }

    private void closeAsk() {
        if (ask.getVisibility() != View.VISIBLE) return;
        browser.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        View back = ask.close();
        if (!showing && back != null && back.isShown()) back.requestFocus();
    }

    /** Bringt die Anzeige nach dem Löschen auf den neuen Stand. left: Das Album hat noch Fotos. */
    private void deleted(String name, boolean left) {
        closeAsk(); // das Handy kann dasselbe Foto gerade gelöscht haben
        boolean open = volume != null && store.dir(name).equals(browser.dir);
        if (!left && open) closeBrowser();
        if (showing && name.equals(album)) {
            if (left) sortInBackground(store.photos(name), ++load, false);
            else closeShow();
        } else if (open && !showing) {
            if (!left) goHome();
            else openFolder(browser.dir, browser.neighbour());
        } else if (home.getVisibility() == View.VISIBLE) {
            updateHome();
        }
    }

    // ---- Nachrichten vom Handy (kommen aus Server-Threads) ----

    @Override
    public void onPhoto(final String name) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (mirroring) return;
                long now = SystemClock.uptimeMillis();
                boolean same = name.equals(dismissed) && now - lastUpload < 30000;
                lastUpload = now;
                if (same) {
                    if (home.getVisibility() == View.VISIBLE) updateHome();
                    return;
                }
                dismissed = null;
                if (!showing || !name.equals(album)) open(name);
                else sortInBackground(store.photos(name), ++load, false);
            }
        });
    }

    @Override
    public void onCommand(final String command, final String name, final String file) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (mirroring) return;
                if (command.equals("show")) open(name, file == null ? null : store.photo(name, file));
                else if (command.equals("deleted")) {
                    deleted(name, file != null && store.dir(name).isDirectory());
                } else if (showing) {
                    if (command.equals("next")) move(1);
                    else if (command.equals("prev")) move(-1);
                    else if (command.equals("pause")) toggle();
                    else if (command.equals("home")) dismiss();
                }
            }
        });
    }

    @Override
    public String nowShowing() { return title; }
}
