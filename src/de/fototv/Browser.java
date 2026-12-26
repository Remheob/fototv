package de.fototv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ordneransicht des USB-Sticks: erst Ordner, dann Fotos als Kacheln. */
final class Browser extends LinearLayout {
    interface Listener {
        void onFolder(File dir);
        void onPhoto(List<File> photos, int index);
        void onPlay(File dir);
        void onSettings();
    }

    private static final int COLUMNS = 5;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final LruCache<File, Bitmap> cache = new LruCache<File, Bitmap>(48 * 1024 * 1024) {
        @Override protected int sizeOf(File f, Bitmap b) { return b.getByteCount(); }
    };
    private final TextView title, info, play;
    final GridView grid;
    private final Tiles tiles = new Tiles();
    private List<File> folders = new ArrayList<File>();
    private List<File> photos = new ArrayList<File>();
    File dir;

    Browser(Context c, final Listener listener) {
        super(c);
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.BG);
        setPadding(Ui.dp(c, 40), Ui.dp(c, 28), Ui.dp(c, 40), 0);

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout names = new LinearLayout(c);
        names.setOrientation(VERTICAL);
        title = Ui.text(c, "", 26, Color.WHITE);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        names.addView(title);
        info = Ui.text(c, "", 15, Ui.MUTED);
        names.addView(info);
        head.addView(names, new LayoutParams(0, -2, 1));
        play = Ui.button(c, "Diashow starten");
        play.setId(View.generateViewId());
        play.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { if (dir != null) listener.onPlay(dir); }
        });
        head.addView(play, Ui.wrap(c, 12));
        TextView options = Ui.button(c, "Einstellungen");
        options.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { listener.onSettings(); }
        });
        head.addView(options, Ui.wrap(c, 12));
        addView(head);

        grid = new GridView(c);
        grid.setNumColumns(COLUMNS);
        grid.setHorizontalSpacing(Ui.dp(c, 6));
        grid.setVerticalSpacing(Ui.dp(c, 6));
        grid.setPadding(0, Ui.dp(c, 14), 0, Ui.dp(c, 28));
        grid.setClipToPadding(false);
        grid.setSelector(Ui.selector(c));
        grid.setDrawSelectorOnTop(true);
        grid.setAdapter(tiles);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int i, long id) {
                if (i < folders.size()) listener.onFolder(folders.get(i));
                else listener.onPhoto(photos, i - folders.size());
            }
        });
        addView(grid, new LayoutParams(-1, 0, 1));
    }

    void loading(String name, File dir) {
        this.dir = dir;
        title.setText(name);
        info.setText("Wird gelesen …");
        folders = new ArrayList<File>();
        photos = new ArrayList<File>();
        tiles.notifyDataSetChanged();
        play.setVisibility(INVISIBLE);
    }

    void progress(int done, int total) {
        info.setText("Aufnahmedaten werden gelesen: " + done + " von " + total);
    }

    void show(List<File> folders, List<File> photos, File select) {
        this.folders = folders;
        this.photos = photos;
        tiles.notifyDataSetChanged();
        String f = folders.size() == 1 ? "1 Ordner" : folders.size() + " Ordner";
        String p = photos.size() == 1 ? "1 Foto" : photos.size() + " Fotos";
        if (folders.isEmpty() && photos.isEmpty()) info.setText("Hier sind keine Fotos.");
        else if (folders.isEmpty()) info.setText(p);
        else info.setText(photos.isEmpty() ? f : f + ", " + p);
        play.setVisibility(folders.isEmpty() && photos.isEmpty() ? INVISIBLE : VISIBLE);
        int at = folders.indexOf(select);
        if (at < 0) {
            int i = photos.indexOf(select);
            at = i < 0 ? 0 : folders.size() + i;
        }
        grid.setSelection(at);
        focus();
    }

    void focus() {
        if (tiles.getCount() > 0) grid.requestFocus();
        else play.requestFocus();
    }

    void close() {
        dir = null;
        cache.evictAll();
    }

    void destroy() { pool.shutdownNow(); }

    private final class Tiles extends BaseAdapter {
        @Override public int getCount() { return folders.size() + photos.size(); }
        @Override public Object getItem(int i) {
            return i < folders.size() ? folders.get(i) : photos.get(i - folders.size());
        }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View old, ViewGroup parent) {
            Context c = getContext();
            FrameLayout t = (FrameLayout) old;
            if (t == null) {
                t = new FrameLayout(c);
                t.setBackgroundColor(Ui.CARD);
                t.setLayoutParams(new AbsListView.LayoutParams(-1, Ui.dp(c, 112)));
                ImageView im = new ImageView(c);
                im.setScaleType(ImageView.ScaleType.CENTER_CROP);
                t.addView(im, new FrameLayout.LayoutParams(-1, -1));
                TextView n = Ui.text(c, "", 15, Color.WHITE);
                n.setSingleLine();
                n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                n.setBackgroundColor(0xCC14181F);
                n.setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 8), Ui.dp(c, 5));
                t.addView(n, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            }
            File f = (File) getItem(i);
            boolean folder = i < folders.size();
            TextView n = (TextView) t.getChildAt(1);
            n.setVisibility(folder ? VISIBLE : GONE);
            n.setText(folder ? "Ordner: " + f.getName() : "");
            t.setContentDescription(f.getName());
            load((ImageView) t.getChildAt(0), f, folder);
            return t;
        }
    }

    private void load(final ImageView view, final File f, final boolean folder) {
        view.setTag(f);
        Bitmap b = cache.get(f);
        view.setImageBitmap(b);
        if (b != null) return;
        pool.execute(new Runnable() {
            @Override public void run() {
                if (view.getTag() != f) return; // Kachel ist schon weitergescrollt
                File photo = folder ? Photos.cover(f, 3) : f;
                final Bitmap made = photo == null ? null : thumb(photo);
                if (made == null) return;
                ui.post(new Runnable() {
                    @Override public void run() {
                        cache.put(f, made);
                        if (view.getTag() == f) view.setImageBitmap(made);
                    }
                });
            }
        });
    }

    static Bitmap thumb(File f) {
        try {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), new ImageDecoder.OnHeaderDecodedListener() {
                @Override public void onHeaderDecoded(ImageDecoder d, ImageDecoder.ImageInfo info, ImageDecoder.Source s) {
                    Size z = info.getSize();
                    d.setTargetSampleSize(Math.max(1, Math.min(z.getWidth(), z.getHeight()) / 240));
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
}
