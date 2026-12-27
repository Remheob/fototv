package de.fototv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.media.MediaMetadataRetriever;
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

/** Inhalt eines Albums oder USB-Sticks: erst Ordner, dann Fotos als Kacheln. */
final class Browser extends LinearLayout {
    interface Listener {
        void onFolder(File dir);
        void onPhoto(List<File> photos, int index);
        void onPlay(File dir);
        void onSettings();
        /** Album oder einzelnes Foto, nur im Speicher des Fernsehers. */
        void onDelete(File f);
    }

    private static final int COLUMNS = 5;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final LruCache<File, Bitmap> cache = new LruCache<File, Bitmap>(48 * 1024 * 1024) {
        @Override protected int sizeOf(File f, Bitmap b) { return b.getByteCount(); }
    };
    private final Store store;
    private final TextView title, info, play, delete;
    final GridView grid;
    private final Tiles tiles = new Tiles();
    private List<File> folders = new ArrayList<File>();
    private List<File> photos = new ArrayList<File>();
    File dir;

    Browser(Context c, Store store, final Listener listener) {
        super(c);
        this.store = store;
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
        delete = Ui.button(c, "Album löschen");
        delete.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { if (dir != null) listener.onDelete(dir); }
        });
        head.addView(delete, Ui.wrap(c, 12));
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
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int i, long id) {
                if (!stored()) return false;
                listener.onDelete(photos.get(i));
                return true;
            }
        });
        addView(grid, new LayoutParams(-1, 0, 1));
    }

    private boolean stored() { return dir != null && store.owns(dir); }

    void loading(String name, File dir) {
        this.dir = dir;
        title.setText(name);
        info.setText("Wird gelesen …");
        folders = new ArrayList<File>();
        photos = new ArrayList<File>();
        tiles.notifyDataSetChanged();
        play.setVisibility(INVISIBLE);
        delete.setVisibility(GONE);
    }

    void progress(int done, int total) {
        info.setText("Aufnahmedaten werden gelesen: " + done + " von " + total);
    }

    void show(List<File> folders, List<File> photos, File select) {
        this.folders = folders;
        this.photos = photos;
        tiles.notifyDataSetChanged();
        String f = folders.size() == 1 ? "1 Ordner" : folders.size() + " Ordner";
        String p = Photos.count(photos);
        delete.setVisibility(stored() && !photos.isEmpty() ? VISIBLE : GONE);
        if (stored() && !photos.isEmpty()) info.setText(p + ", " + Ui.bytes(Store.size(photos)) + ". Einzeln löschen: OK gedrückt halten.");
        else if (folders.isEmpty() && photos.isEmpty()) info.setText("Hier sind keine Fotos.");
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

    /** Nach dem Löschen bleibt die Auswahl an derselben Stelle. */
    File neighbour() {
        int i = grid.getSelectedItemPosition() - folders.size();
        for (int k = i + 1; k < photos.size(); k++) if (photos.get(k).isFile()) return photos.get(k);
        for (int k = Math.min(i, photos.size() - 1); k >= 0; k--) if (photos.get(k).isFile()) return photos.get(k);
        return null;
    }

    void focus() {
        // Im Album genügt ein zweites OK für die Diashow
        if (stored() && grid.getSelectedItemPosition() <= 0 && play.getVisibility() == VISIBLE) play.requestFocus();
        else if (tiles.getCount() > 0) grid.requestFocus();
        else play.requestFocus();
    }

    void close() {
        dir = null;
        cache.evictAll();
    }

    void destroy() { pool.shutdownNow(); }

    /** Standbild kurz nach dem Anfang, das erste Bild ist oft schwarz oder verwackelt. */
    private static Bitmap still(File f) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getPath());
            return r.getScaledFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 480);
        } catch (RuntimeException e) {
            return null;
        } finally {
            Photos.close(r);
        }
    }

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
            boolean video = !folder && Photos.isVideo(f);
            n.setVisibility(folder || video ? VISIBLE : GONE);
            n.setText(folder ? "Ordner: " + f.getName() : video ? "Video" : "");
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
                final Bitmap made;
                if (photo != null && store.owns(photo.getParentFile())) {
                    File small = store.thumb(photo);
                    made = small == null ? null : BitmapFactory.decodeFile(small.getPath());
                } else {
                    made = photo == null ? null : thumb(photo);
                }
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
        if (Photos.isVideo(f)) return still(f);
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
