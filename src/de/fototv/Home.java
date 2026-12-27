package de.fototv;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Startseite: oben die drei Wege, auf denen Fotos auf den Fernseher kommen, darunter alles, was schon da ist. */
final class Home extends LinearLayout {
    interface Listener {
        void onStick(Usb.Volume v);
        void onAlbum(String name);
        void onSettings();
        void onHelp(int topic);
        void onUpdate();
    }

    private final Listener listener;
    private final Store store;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> covers = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private final View live;
    private final TextView liveState, address, stickText, stickState, empty;
    private final ImageView qr;
    private final TextView pick, used, free, update;
    private final ProgressBar bar;
    private final LinearLayout tiles;
    private Usb.Volume stick;
    private String state = "";
    private Object last;

    Home(Context c, Store store, final Listener listener) {
        super(c);
        this.store = store;
        this.listener = listener;
        setOrientation(VERTICAL);
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF1B2A44, 0xFF10151E, 0xFF0C1017}));
        setPadding(0, dp(26), 0, 0);
        // Das gewählte Feld wird größer und ragt über seinen Rand
        setClipChildren(false);

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(48), 0, dp(48), 0);
        ImageView logo = new ImageView(c);
        logo.setImageDrawable(new Icon(c, Icon.LOGO, 48, 0));
        head.addView(logo);
        LinearLayout names = new LinearLayout(c);
        names.setOrientation(VERTICAL);
        names.addView(Ui.title(c, "FotoTV", 26));
        TextView sub = Ui.text(c, "Drei Wege, deine Fotos groß zu sehen:", 17, Ui.MUTED);
        sub.setSingleLine();
        names.addView(sub);
        LayoutParams np = new LayoutParams(0, -2, 1);
        np.leftMargin = dp(16);
        head.addView(names, np);
        update = Ui.button(c, "");
        update.setVisibility(GONE);
        update.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { listener.onUpdate(); }
        });
        head.addView(update, Ui.wrap(c, 12));
        TextView options = Ui.button(c, "Einstellungen");
        options.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { listener.onSettings(); }
        });
        head.addView(options, Ui.wrap(c, 12));
        TextView help = Ui.button(c, "Hilfe");
        help.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { listener.onHelp(Help.ABOUT); }
        });
        head.addView(help, Ui.wrap(c, 12));
        addView(head);

        LinearLayout ways = new LinearLayout(c);
        ways.setClipChildren(false);
        ways.setClipToPadding(false);
        ways.setPadding(dp(48), dp(18), dp(48), 0);

        LinearLayout a = card(Icon.MIRROR, "Live vom iPhone");
        a.addView(Ui.text(c, "Der Fernseher zeigt, was du auf dem iPhone siehst. Ohne Hochladen.", 15, Ui.MUTED));
        a.addView(step("1", "Kontrollzentrum öffnen"), gap(10));
        a.addView(step("2", "Bildschirm\u00ADsynchronisierung"), gap(4));
        View third = step("3", "");
        pick = (TextView) ((LinearLayout) third).getChildAt(1);
        pick.setSingleLine();
        pick.setEllipsize(TextUtils.TruncateAt.END);
        a.addView(third, gap(4));
        liveState = state(a, "Startet …");
        click(a, new Runnable() { @Override public void run() { listener.onHelp(Help.LIVE); } });
        live = a;
        ways.addView(a, new LayoutParams(0, dp(244), 10));

        LinearLayout b = card(Icon.SEND, "Fotos schicken");
        LinearLayout row = new LinearLayout(c);
        qr = new ImageView(c);
        qr.setContentDescription("QR-Code mit der Adresse dieses Fernsehers");
        row.addView(qr, new LayoutParams(dp(158), dp(158)));
        LinearLayout side = new LinearLayout(c);
        side.setOrientation(VERTICAL);
        side.addView(Ui.text(c, "QR-Code mit der Handy-Kamera scannen und Fotos auswählen.", 15, Color.WHITE));
        side.addView(Ui.text(c, "Sie bleiben in voller Qualität auf dem Fernseher.", 15, Ui.MUTED), gap(8));
        LayoutParams sp = new LayoutParams(0, -1, 1);
        sp.leftMargin = dp(14);
        row.addView(side, sp);
        b.addView(row, new LayoutParams(-1, -2));
        address = Ui.text(c, "", 14, Ui.MUTED);
        address.setSingleLine();
        address.setPadding(0, dp(3), 0, 0);
        b.addView(address);
        click(b, new Runnable() { @Override public void run() { listener.onHelp(Help.SEND); } });
        LayoutParams bp = new LayoutParams(0, dp(244), 13);
        bp.setMargins(dp(16), 0, dp(16), 0);
        ways.addView(b, bp);

        LinearLayout u = card(Icon.USB, "USB-Stick");
        stickText = Ui.text(c, "", 15, Ui.MUTED);
        u.addView(stickText);
        stickState = state(u, "");
        click(u, new Runnable() {
            @Override public void run() {
                if (stick != null) listener.onStick(stick); else listener.onHelp(Help.USB);
            }
        });
        ways.addView(u, new LayoutParams(0, dp(244), 10));
        addView(ways);

        LinearLayout yours = new LinearLayout(c);
        yours.setGravity(Gravity.CENTER_VERTICAL);
        yours.setPadding(dp(48), dp(18), dp(48), 0);
        yours.addView(Ui.title(c, "Deine Fotos", 20), new LayoutParams(0, -2, 1));
        used = Ui.text(c, "", 15, Ui.MUTED);
        yours.addView(used);
        bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF8FA3C7));
        LayoutParams bar1 = new LayoutParams(dp(150), dp(16));
        bar1.setMargins(dp(14), 0, dp(14), 0);
        yours.addView(bar, bar1);
        free = Ui.title(c, "", 15);
        yours.addView(free);
        addView(yours);
        empty = Ui.text(c, "Hier erscheinen deine Alben und dein USB-Stick, sobald es etwas zu zeigen gibt.", 16, Ui.MUTED);
        empty.setPadding(dp(48), dp(10), dp(48), 0);
        addView(empty);
        tiles = new LinearLayout(c);
        tiles.setClipChildren(false);
        tiles.setClipToPadding(false);
        tiles.setPadding(dp(48), dp(12), dp(36), dp(14));
        HorizontalScrollView scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.addView(tiles);
        addView(scroll);
    }

    private int dp(int v) { return Ui.dp(getContext(), v); }

    private LayoutParams gap(int top) {
        LayoutParams p = new LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    private LinearLayout card(int icon, String title) {
        LinearLayout l = new LinearLayout(getContext());
        l.setOrientation(VERTICAL);
        l.setPadding(dp(16), dp(12), dp(16), dp(10));
        l.setBackground(Ui.card(getContext(), Ui.CARD));
        LinearLayout h = new LinearLayout(getContext());
        h.setGravity(Gravity.CENTER_VERTICAL);
        ImageView i = new ImageView(getContext());
        i.setImageDrawable(new Icon(getContext(), icon, 24, Ui.SUN));
        h.addView(i);
        h.addView(Ui.title(getContext(), title, 20), Ui.wrap(getContext(), 10));
        h.setPadding(0, 0, 0, dp(8));
        l.addView(h);
        return l;
    }

    private View step(String n, String s) {
        LinearLayout l = new LinearLayout(getContext());
        TextView t = Ui.title(getContext(), n, 15);
        t.setTextColor(Ui.SUN);
        l.addView(t, new LayoutParams(dp(18), -2));
        l.addView(Ui.text(getContext(), s, 15, Color.WHITE));
        return l;
    }

    /** Zeile am unteren Rand einer Karte. */
    private TextView state(LinearLayout card, String s) {
        card.addView(new View(getContext()), new LayoutParams(1, 0, 1));
        TextView t = Ui.title(getContext(), s, 15);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(t);
        return t;
    }

    private void click(View v, final Runnable r) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnClickListener(new OnClickListener() { @Override public void onClick(View x) { r.run(); } });
        Ui.grow(v, 1.03f);
    }

    void name(String tv) { pick.setText(tv + " wählen"); }

    /** problem ist null, wenn der Empfang bereit ist. */
    void live(String problem) {
        liveState.setText(problem == null ? "Bereit" : problem);
        liveState.setTextColor(problem == null ? Ui.OK : Ui.SUN);
    }

    /** code ist null, wenn der Fernseher nicht erreichbar ist. Dann erklärt text, warum. */
    void address(String text, Bitmap code) {
        address.setText(text);
        address.setSingleLine(code != null);
        qr.setImageBitmap(code);
        qr.setVisibility(code == null ? GONE : VISIBLE);
    }

    /** Baut die Kacheln nur neu, wenn sich etwas geändert hat. */
    void update(List<Usb.Volume> sticks, boolean unreadable, boolean allowed) {
        List<File> albums = store.albums();
        storage(albums);
        StringBuilder key = new StringBuilder().append(unreadable).append(allowed);
        for (Usb.Volume v : sticks) key.append('\n').append(v.name).append(v.dir);
        for (File a : albums) key.append('\n').append(a.getName()).append(store.photos(a.getName()).size());
        if (key.toString().equals(state)) return;
        state = key.toString();

        stick = sticks.isEmpty() ? null : sticks.get(0);
        if (unreadable) {
            stickText.setText("Ein Stick steckt, aber der Fernseher stellt ihn Apps nicht bereit. Am besten klappt es mit FAT32 oder exFAT.");
            stickState.setText("Nicht lesbar");
        } else {
            stickText.setText("Stick am Fernseher einstecken und Ordner auswählen. Die Fotos bleiben auf dem Stick.");
            stickState.setText(stick == null ? "Kein Stick eingesteckt" : stick.name + " öffnen");
        }
        stickState.setTextColor(stick == null ? Ui.MUTED : Ui.OK);

        boolean inTiles = tiles.getFocusedChild() != null;
        tiles.removeAllViews();
        for (final Usb.Volume v : sticks) {
            View t = tile(v.name, "USB-Stick", allowed ? v.dir : null, 3, v.dir.getPath(), Icon.USB, new OnClickListener() {
                @Override public void onClick(View x) { listener.onStick(v); }
            });
            t.setTag("usb:" + v.dir);
        }
        for (final File a : albums) {
            int n = store.photos(a.getName()).size();
            View t = tile(a.getName(), n == 1 ? "1 Foto" : n + " Fotos", a, 0, a.getPath() + n, Icon.SEND, new OnClickListener() {
                @Override public void onClick(View x) { listener.onAlbum(a.getName()); }
            });
            t.setTag(a.getName());
        }
        empty.setVisibility(tiles.getChildCount() == 0 ? VISIBLE : GONE);
        if (inTiles || findFocus() == null) focus();
    }

    /** Der Balken teilt den Platz, den FotoTV nutzen kann, in belegt und frei. */
    private void storage(List<File> albums) {
        int count = 0;
        long size = 0;
        for (File a : albums) {
            List<File> photos = store.photos(a.getName());
            count += photos.size();
            size += Store.size(photos);
        }
        long left = store.free();
        boolean low = left < 300000000L;
        used.setText(count == 0 ? "Speicher für Fotos" : (count == 1 ? "1 Foto" : count + " Fotos") + " gespeichert, " + Ui.bytes(size));
        free.setText(left == 0 ? "Speicher voll" : "Noch " + Ui.bytes(left) + " frei");
        free.setTextColor(low ? Ui.SUN : Color.WHITE);
        bar.setProgressTintList(ColorStateList.valueOf(low ? Ui.SUN : 0xFF5AA2FF));
        bar.setProgress(size + left == 0 ? 0 : (int) (1000 * size / (size + left)));
    }

    /** text ist null, wenn es keine neuere Version gibt. */
    void update(String text) {
        update.setText(text);
        update.setVisibility(text == null ? GONE : VISIBLE);
    }

    /** Wählt die zuletzt benutzte Kachel, sonst die erste, ohne Fotos den ersten Weg. */
    void focus() {
        View target = last == null ? null : tiles.findViewWithTag(last);
        if (target == null) target = tiles.getChildCount() > 0 ? tiles.getChildAt(0) : live;
        target.requestFocus();
    }

    private View tile(String name, String detail, File dir, int depth, String key, int icon, OnClickListener click) {
        Context c = getContext();
        FrameLayout f = new FrameLayout(c);
        ImageView im = new ImageView(c);
        im.setScaleType(ImageView.ScaleType.CENTER);
        im.setImageDrawable(new Icon(c, icon, 36, 0xFF6F83A6));
        im.setPadding(0, 0, 0, dp(28));
        f.addView(im, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(VERTICAL);
        l.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x00000000, 0xB0000000, 0xE0000000}));
        l.setPadding(dp(12), dp(22), dp(12), dp(8));
        TextView n = Ui.title(c, name, 16);
        n.setSingleLine();
        n.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(n);
        l.addView(Ui.text(c, detail, 14, 0xFFDDE3EC));
        f.addView(l, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        f.setBackground(Ui.round(c, Ui.CARD, 10));
        f.setClipToOutline(true);
        f.setForeground(Ui.frame(c));
        f.setFocusable(true);
        f.setClickable(true);
        f.setOnClickListener(click);
        final View.OnFocusChangeListener grow = Ui.grow(f, 1.06f);
        f.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean on) {
                if (on) last = v.getTag();
                grow.onFocusChange(v, on);
            }
        });
        LayoutParams p = new LayoutParams(dp(188), dp(112));
        p.rightMargin = dp(14);
        tiles.addView(f, p);
        if (dir != null) cover(im, dir, depth, key);
        return f;
    }

    private void cover(final ImageView view, final File dir, final int depth, final String key) {
        Bitmap b = covers.get(key);
        if (b != null) {
            picture(view, b);
            return;
        }
        pool.execute(new Runnable() {
            @Override public void run() {
                File photo = Photos.cover(dir, depth);
                final Bitmap made = photo == null ? null : Browser.thumb(photo);
                if (made == null) return;
                ui.post(new Runnable() {
                    @Override public void run() {
                        covers.put(key, made);
                        picture(view, made);
                    }
                });
            }
        });
    }

    private static void picture(ImageView v, Bitmap b) {
        v.setPadding(0, 0, 0, 0);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setImageBitmap(b);
    }

    void destroy() { pool.shutdownNow(); }
}
