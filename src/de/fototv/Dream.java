package de.fototv;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bilderrahmen als Bildschirmschoner des Fernsehers. */
public class Dream extends DreamService {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService worker;
    private Settings settings;
    private Slides slides;
    private TextView caption, note;
    private int w, h;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        settings = new Settings(getSharedPreferences("diashow", MODE_PRIVATE));
        int[] size = Slides.panel(this, getWindowManager().getDefaultDisplay());
        w = size[0];
        h = size[1];
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(slides = new Slides(this, w, h), new FrameLayout.LayoutParams(-1, -1));
        slides.setZOrderMediaOverlay(true);
        root.addView(caption = Slides.caption(this), Slides.captionPlace(this));
        note = Ui.text(this, "", 20, Ui.MUTED);
        note.setGravity(Gravity.CENTER);
        note.setVisibility(View.GONE);
        root.addView(note, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        setContentView(root);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        worker = Executors.newSingleThreadExecutor();
        worker.execute(new Runnable() {
            @Override public void run() {
                final List<File> files = Photos.frame(Dream.this, Store.of(Dream.this), settings);
                next(files, 0, 0);
            }
        });
    }

    /** Läuft im Hintergrund. failed zählt unlesbare Fotos in Folge. */
    private void next(final List<File> files, final int at, final int failed) {
        if (failed >= files.size()) {
            ui.post(new Runnable() {
                @Override public void run() {
                    slides.setVisibility(View.GONE);
                    note.setText("Noch keine Fotos in FotoTV");
                    note.setVisibility(View.VISIBLE);
                }
            });
            return;
        }
        final File f = files.get(at % files.size());
        final Bitmap b = Slides.decode(f, w, h, settings.fill());
        if (b == null) {
            next(files, at + 1, failed + 1);
            return;
        }
        final String text = Caption.of(this, f, settings.get(Settings.CAPTION));
        ui.post(new Runnable() {
            @Override public void run() {
                if (worker == null) return;
                long wait = slides.current() == null ? 0 : Math.max(0, due - android.os.SystemClock.uptimeMillis());
                ui.postDelayed(new Runnable() {
                    @Override public void run() { show(files, at, b, text); }
                }, wait);
            }
        });
    }

    private long due;

    private void show(final List<File> files, final int at, Bitmap b, String text) {
        if (worker == null) return;
        Slides.write(caption, text);
        slides.show(b, settings.get(Settings.EFFECT), settings.effectMs(), 1, settings.fill(), new Runnable() {
            @Override public void run() {
                if (worker == null) return;
                due = android.os.SystemClock.uptimeMillis() + settings.slideMs();
                worker.execute(new Runnable() {
                    @Override public void run() { next(files, at + 1, 0); }
                });
            }
        });
    }

    @Override
    public void onDreamingStopped() {
        ui.removeCallbacksAndMessages(null);
        if (worker != null) worker.shutdownNow();
        worker = null;
        slides.clear();
        super.onDreamingStopped();
    }
}
