package de.fototv;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Size;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements Server.Listener, Browser.Listener, AirPlay.Listener {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    Store store;
    Server server;
    Settings settings;
    private Photos library;

    private View home;
    private ImageView qr;
    private TextView address;
    private LinearLayout list;
    private String homeState = "";

    // USB-Stick
    Browser browser;
    private Usb.Volume volume;
    private volatile int browse;

    // Diashow
    private FrameLayout show;
    Slides slides;
    private TextView overlay;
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
    AirPlay airplay;
    private FrameLayout front;
    private SurfaceView mirror;
    private TextView mirrorHint;
    boolean mirroring;
    private TextView trace;
    private boolean traceWanted;

    LinearLayout panel;
    private View panelReturn;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        chooseResolution();
        store = new Store(new File(getFilesDir(), "alben"));
        settings = new Settings(getSharedPreferences("diashow", MODE_PRIVATE));
        library = new Photos(new File(getCacheDir(), "daten.txt"));
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(mirror = buildMirror(), new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        root.addView(front = new FrameLayout(this));
        front.addView(show = buildShow());
        front.addView(home = buildHome());
        front.addView(browser = new Browser(this, this));
        front.addView(panel = buildPanel(), new FrameLayout.LayoutParams(Ui.dp(this, 440), -1, Gravity.END));
        trace = Ui.text(this, "", 14, Color.WHITE);
        trace.setBackgroundColor(0xCC000000);
        trace.setPadding(Ui.dp(this, 24), Ui.dp(this, 16), Ui.dp(this, 24), Ui.dp(this, 16));
        trace.setVisibility(View.GONE);
        root.addView(trace, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
        show.setVisibility(View.GONE);
        browser.setVisibility(View.GONE);
        panel.setVisibility(View.GONE);
        try {
            server = new Server(store, asset("index.html"), port(), this);
        } catch (IOException e) {
            address.setText("Port " + port() + " ist belegt. Bitte den Fernseher neu starten.");
        }
        refresh.run();
        airplay = airplay();
        watch.run();
    }

    int port() { return Server.PORT; }

    AirPlay airplay() { return new AirPlay(this, this); }

    List<Usb.Volume> volumes() { return Usb.find(this); }

    @Override
    protected void onDestroy() {
        airplay.destroy();
        ui.removeCallbacksAndMessages(null);
        load++;
        browse++;
        slides.clear();
        if (server != null) server.close();
        decoder.shutdownNow();
        loader.shutdownNow();
        browser.destroy();
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        super.onStop();
        airplay.stop();
        ui.removeCallbacks(advance);
    }

    @Override
    protected void onStart() {
        super.onStart();
        airplay.start();
        if (showing) schedule();
    }

    // ---- 4K ----

    /** Oberfläche läuft auf vielen Fernsehern in 1080p, die Fotos sollen in Panelauflösung erscheinen. */
    private void chooseResolution() {
        Display display = getWindowManager().getDefaultDisplay();
        Display.Mode now = display.getMode();
        Display.Mode best = now;
        for (Display.Mode m : display.getSupportedModes()) {
            if (m.getPhysicalWidth() > best.getPhysicalWidth()
                    && Math.abs(m.getRefreshRate() - now.getRefreshRate()) < 1) best = m;
        }
        surfaceW = best.getPhysicalWidth();
        surfaceH = best.getPhysicalHeight();
        if (best != now) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.preferredDisplayModeId = best.getModeId();
            getWindow().setAttributes(p);
        }
        // Sony meldet 4K-Panels über dieses Merkmal, auch wenn der Modus 1080p nennt
        if (surfaceW < 3840 && getPackageManager().hasSystemFeature("com.sony.dtv.hardware.panel.qfhd")) {
            surfaceW = 3840;
            surfaceH = 2160;
        }
    }

    // ---- Startseite ----

    private View buildHome() {
        LinearLayout row = new LinearLayout(this);
        row.setBackgroundColor(Ui.BG);
        row.setPadding(Ui.dp(this, 48), Ui.dp(this, 36), Ui.dp(this, 48), Ui.dp(this, 28));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(Ui.text(this, "Fotos schicken", 30, Color.WHITE));
        TextView how = Ui.text(this, "QR-Code mit der Handy-Kamera scannen", 17, Ui.MUTED);
        how.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 16));
        left.addView(how);
        qr = new ImageView(this);
        qr.setContentDescription("QR-Code mit der Adresse dieses Fernsehers");
        left.addView(qr, new LinearLayout.LayoutParams(Ui.dp(this, 230), Ui.dp(this, 230)));
        address = Ui.text(this, "", 19, Color.WHITE);
        address.setPadding(0, Ui.dp(this, 14), 0, 0);
        left.addView(address);
        mirrorHint = Ui.text(this, "", 16, Ui.MUTED);
        mirrorHint.setPadding(0, Ui.dp(this, 14), Ui.dp(this, 28), 0);
        left.addView(mirrorHint);
        row.addView(left, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.addView(list);
        right.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView options = Ui.button(this, "Einstellungen für die Diashow");
        options.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openPanel(); }
        });
        LinearLayout.LayoutParams lp = Ui.row(this);
        lp.topMargin = Ui.dp(this, 10);
        right.addView(options, lp);
        row.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
        return row;
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            if (volume != null && !attached(volume)) removed();
            if (home.getVisibility() == View.VISIBLE) updateHome();
            ui.postDelayed(this, 3000);
        }
    };

    private boolean attached(Usb.Volume v) {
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

    private void heading(String s) {
        TextView t = Ui.text(this, s, 22, Color.WHITE);
        t.setPadding(0, list.getChildCount() == 0 ? 0 : Ui.dp(this, 14), 0, Ui.dp(this, 10));
        list.addView(t);
    }

    private void note(String s) {
        TextView t = Ui.text(this, s, 16, Ui.MUTED);
        t.setPadding(0, 0, 0, Ui.dp(this, 8));
        list.addView(t);
    }

    private void entry(String label, String tag, View.OnClickListener click) {
        TextView b = Ui.button(this, label);
        b.setTag(tag);
        b.setOnClickListener(click);
        list.addView(b, Ui.row(this));
    }

    private void updateHome() {
        String ip = server == null ? null : ip();
        List<Usb.Volume> sticks = volumes();
        boolean plugged = sticks.isEmpty() && Usb.plugged(this);
        List<File> albums = store.albums();
        StringBuilder key = new StringBuilder().append(ip).append(plugged).append(allowed());
        for (Usb.Volume v : sticks) key.append('\n').append(v.name).append(v.dir);
        for (File a : albums) key.append('\n').append(a.getName()).append(store.photos(a.getName()).size());
        if (key.toString().equals(homeState)) return;
        homeState = key.toString();

        if (server != null) {
            if (ip == null) {
                address.setText("Der Fernseher ist nicht mit dem WLAN verbunden.");
                qr.setImageDrawable(null);
            } else {
                String url = "http://" + ip + ":" + server.port();
                address.setText(url);
                qr.setImageBitmap(qr(url));
            }
        }
        View focused = list.getFocusedChild();
        boolean elsewhere = focused == null && getCurrentFocus() != null && getCurrentFocus().isShown();
        Object keep = focused == null ? null : focused.getTag();
        list.removeAllViews();

        heading("USB-Stick");
        for (final Usb.Volume v : sticks) {
            entry(v.name, "usb:" + v.dir, new View.OnClickListener() {
                @Override public void onClick(View b) { openStick(v); }
            });
        }
        if (plugged) note("Ein Stick steckt, aber der Fernseher stellt ihn Apps nicht bereit. "
                + "Am besten klappt es mit dem Format FAT32 oder exFAT.");
        else if (sticks.isEmpty()) note("Kein Stick eingesteckt.");

        heading("Alben auf dem Fernseher");
        if (albums.isEmpty()) note("Noch keine Fotos.");
        for (final File a : albums) {
            entry(a.getName() + "  (" + store.photos(a.getName()).size() + ")", a.getName(), new View.OnClickListener() {
                @Override public void onClick(View v) { open(a.getName()); }
            });
        }
        if (elsewhere) return;
        View target = keep == null ? null : list.findViewWithTag(keep);
        for (int i = 0; target == null && i < list.getChildCount(); i++)
            if (list.getChildAt(i).isFocusable()) target = list.getChildAt(i);
        if (target != null) target.requestFocus();
    }

    private void goHome() {
        home.setVisibility(View.VISIBLE);
        homeState = "";
        updateHome();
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
            BitMatrix m = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 460, 460);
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

    @Override
    public void onReady(boolean ok) {
        mirrorHint.setText(ok ? "Oder ohne Hochladen: am iPhone im Kontrollzentrum „Bildschirmsynchronisierung“ antippen und "
                + AirPlay.NAME + " wählen." : "Die Bildschirmsynchronisierung ist auf diesem Fernseher nicht verfügbar.");
    }

    @Override
    public void onMirror(boolean on) {
        if (mirroring == on) return;
        mirroring = on;
        traceWanted = false;
        if (on) {
            if (showing) closeShow();
            if (panel.getVisibility() == View.VISIBLE) closePanel();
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
                final List<File> folders = Photos.folders(dir);
                final List<File> found = library.sort(Photos.in(dir, false), order, new Photos.Progress() {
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
        begin(null, browser.dir.getName());
        started(files, files.get(at));
    }

    @Override
    public void onPlay(File dir) {
        String name = dir.equals(volume.dir) ? volume.name : dir.getName();
        begin(null, name);
        loadPhotos(dir, true);
    }

    @Override public void onSettings() { openPanel(); }

    // ---- Einstellungen ----

    private LinearLayout buildPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackgroundColor(0xF014181F);
        p.setPadding(Ui.dp(this, 28), Ui.dp(this, 32), Ui.dp(this, 40), Ui.dp(this, 28));
        p.addView(Ui.text(this, "Diashow", 26, Color.WHITE));
        TextView how = Ui.text(this, "Ändern mit OK oder links und rechts", 15, Ui.MUTED);
        how.setPadding(0, 0, 0, Ui.dp(this, 14));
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
            p.addView(b, Ui.row(this));
        }
        TextView close = Ui.button(this, "Fertig");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        p.addView(close, Ui.row(this));
        return p;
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
        ((ViewGroup) home).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        browser.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        panel.findViewWithTag(0).requestFocus();
    }

    void closePanel() {
        ((ViewGroup) home).setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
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
        } else if (what == Settings.SIZE && showing) {
            dropNext();
            load(0);
        } else if (showing) {
            schedule();
        }
    }

    private boolean refreshFolder;

    // ---- Diashow ----

    private FrameLayout buildShow() {
        FrameLayout f = new FrameLayout(this);
        slides = new Slides(this, surfaceW, surfaceH);
        slides.setZOrderMediaOverlay(true);
        f.addView(slides, new FrameLayout.LayoutParams(-1, -1));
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
        slides.clear();
        dropNext();
        this.album = album;
        this.title = title;
        photos = new ArrayList<File>();
        index = 0;
        shownFile = null;
        playing = true;
        showing = true;
        overlay.setVisibility(View.GONE);
        show.setVisibility(View.VISIBLE);
        home.setVisibility(View.GONE);
        browser.setVisibility(View.GONE);
    }

    void open(String name) {
        begin(name, name);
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
                    @Override public void run() { if (id == load) started(sorted, first ? null : shownFile); }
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
        index = Math.max(0, photos.indexOf(at));
        dropNext();
        if (at != null && at.equals(shownFile)) {
            preload();
            schedule();
        } else {
            load(0);
        }
    }

    void closeShow() {
        boolean stick = album == null && browser.dir != null;
        File last = shownFile;
        showing = false;
        album = null;
        title = null;
        request++;
        load++;
        ui.removeCallbacks(advance);
        overlay.setVisibility(View.GONE);
        if (panel.getVisibility() == View.VISIBLE) closePanel();
        if (stick) openFolder(browser.dir, last);
        else if (volume == null || browser.dir == null) goHome();
        else openFolder(browser.dir, null);
        show.setVisibility(View.GONE);
        slides.clear();
        dropNext();
        shownFile = null;
        photos = new ArrayList<File>();
    }

    private final Runnable advance = new Runnable() {
        @Override public void run() {
            if (!playing) return;
            boolean last = index == photos.size() - 1;
            if (photos.size() > 1 && (!last || settings.repeat())) step(1, false);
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
        if (playing && showing) ui.postDelayed(advance, settings.slideMs());
    }

    /** move: 1 vor, -1 zurück, doppelt wenn von Hand, 0 ohne Übergang. */
    private void load(final int move) {
        ui.removeCallbacks(advance);
        if (photos.isEmpty()) return;
        final int id = ++request;
        final File file = photos.get(index);
        shownFile = file;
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
                            hint("Der Fernseher kann dieses Foto nicht lesen: " + Photos.name(file));
                            schedule();
                        }
                    }
                });
            }
        });
    }

    private void shown(Bitmap b, int move) {
        final int id = request;
        long ms = move == 0 ? 0 : settings.effectMs();
        if (Math.abs(move) == 2) ms = Math.min(ms, 300); // Blättern soll sofort reagieren
        slides.show(b, settings.get(Settings.EFFECT), ms, move < 0 ? -1 : 1, settings.fill(), new Runnable() {
            @Override public void run() {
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

    /** Liest das Original und verkleinert höchstens auf die Auflösung des Bildschirms. */
    Bitmap decode(File file, final boolean fill) {
        try {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file),
                    new ImageDecoder.OnHeaderDecodedListener() {
                        @Override public void onHeaderDecoded(ImageDecoder d, ImageDecoder.ImageInfo info,
                                ImageDecoder.Source src) {
                            Size s = info.getSize();
                            float f = Math.min(1f, Slides.scale(s.getWidth(), s.getHeight(), surfaceW, surfaceH, fill));
                            d.setTargetSize(Math.max(1, Math.round(s.getWidth() * f)),
                                    Math.max(1, Math.round(s.getHeight() * f)));
                            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        }
                    });
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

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

    // ---- Fernbedienung ----

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (mirroring) {
            if (code != KeyEvent.KEYCODE_DPAD_UP) return super.onKeyDown(code, e);
            traceWanted = !traceWanted;
            return true;
        }
        if (panel.getVisibility() != View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_MENU || (showing && code == KeyEvent.KEYCODE_DPAD_UP)) {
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
                default:
            }
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public void onBackPressed() {
        if (mirroring) {
            airplay.restart();
        } else if (panel.getVisibility() == View.VISIBLE) {
            closePanel();
            if (refreshFolder) {
                refreshFolder = false;
                if (browser.dir != null) openFolder(browser.dir, null);
            }
        } else if (showing) {
            closeShow();
        } else if (browser.dir != null && volume != null && !browser.dir.equals(volume.dir)) {
            openFolder(browser.dir.getParentFile(), browser.dir);
        } else if (browser.dir != null) {
            closeBrowser();
            goHome();
        } else {
            super.onBackPressed();
        }
    }

    // ---- Nachrichten vom Handy (kommen aus Server-Threads) ----

    @Override
    public void onPhoto(final String name) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (mirroring) return;
                if (!showing || !name.equals(album)) open(name);
                else sortInBackground(store.photos(name), ++load, false);
            }
        });
    }

    @Override
    public void onCommand(final String command, final String name) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (mirroring) return;
                if (command.equals("show")) open(name);
                else if (command.equals("deleted")) {
                    if (showing && name.equals(album)) closeShow();
                    else if (home.getVisibility() == View.VISIBLE) updateHome();
                } else if (showing) {
                    if (command.equals("next")) move(1);
                    else if (command.equals("prev")) move(-1);
                    else if (command.equals("pause")) toggle();
                    else if (command.equals("home")) closeShow();
                }
            }
        });
    }

    @Override
    public String nowShowing() { return title; }
}
