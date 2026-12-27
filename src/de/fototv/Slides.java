package de.fototv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Size;
import android.view.Choreographer;
import android.view.Display;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;

/** Zeichnet die Fotos in Panelauflösung, mit Übergang vom alten zum neuen. */
final class Slides extends SurfaceView implements SurfaceHolder.Callback, Choreographer.FrameCallback {
    private Bitmap from, to;
    private int effect, direction;
    private long start, duration;
    private boolean fill, ready, running;
    private Runnable done;

    Slides(Context c, int w, int h) {
        super(c);
        getHolder().setFixedSize(w, h);
        getHolder().addCallback(this);
    }

    /** Auflösung, in der die Fotos gezeichnet werden. */
    static int[] panel(Context c, Display display) {
        Display.Mode m = best(display);
        // Sony meldet 4K-Panels über dieses Merkmal, auch wenn der Modus 1080p nennt
        if (m.getPhysicalWidth() < 3840 && c.getPackageManager().hasSystemFeature("com.sony.dtv.hardware.panel.qfhd"))
            return new int[]{3840, 2160};
        return new int[]{m.getPhysicalWidth(), m.getPhysicalHeight()};
    }

    static Display.Mode best(Display display) {
        Display.Mode now = display.getMode(), best = now;
        for (Display.Mode m : display.getSupportedModes()) {
            if (m.getPhysicalWidth() > best.getPhysicalWidth()
                    && Math.abs(m.getRefreshRate() - now.getRefreshRate()) < 1) best = m;
        }
        return best;
    }

    /** Liest das Original und verkleinert höchstens auf die Auflösung des Bildschirms. */
    static Bitmap decode(File file, final int w, final int h, final boolean fill) {
        try {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file),
                    new ImageDecoder.OnHeaderDecodedListener() {
                        @Override public void onHeaderDecoded(ImageDecoder d, ImageDecoder.ImageInfo info,
                                ImageDecoder.Source src) {
                            Size s = info.getSize();
                            float f = Math.min(1f, scale(s.getWidth(), s.getHeight(), w, h, fill));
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

    /** Datum und Ort klein unten rechts, ohne Kasten. */
    static TextView caption(Context c) {
        TextView t = Ui.text(c, "", 18, 0xFFF2F4F7);
        t.setGravity(Gravity.END);
        t.setShadowLayer(Ui.dp(c, 4), 0, Ui.dp(c, 1), 0xFF000000);
        t.setPadding(Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8));
        return t;
    }

    static FrameLayout.LayoutParams captionPlace(Context c) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        p.setMargins(0, 0, Ui.dp(c, 40), Ui.dp(c, 24));
        return p;
    }

    static void write(TextView caption, String text) {
        caption.setText(text);
        caption.setVisibility(text == null || text.isEmpty() ? GONE : VISIBLE);
    }

    Bitmap current() { return to; }

    /** Leerer Hintergrund für ein Video. */
    void black() {
        clear();
        if (!ready) return;
        Canvas c = getHolder().lockHardwareCanvas();
        if (c == null) return;
        c.drawColor(Color.BLACK);
        getHolder().unlockCanvasAndPost(c);
    }

    /** done läuft, wenn der Übergang fertig ist. */
    void show(Bitmap b, int effect, long ms, int direction, boolean fill, Runnable done) {
        stop();
        from = to;
        to = b;
        this.effect = effect;
        this.direction = direction;
        this.fill = fill;
        this.done = done;
        duration = ms;
        if (!ready || from == null || effect == Settings.EFFECT_NONE || ms <= 0) {
            finish();
            return;
        }
        running = true;
        start = SystemClock.uptimeMillis();
        Choreographer.getInstance().postFrameCallback(this);
    }

    void setFill(boolean f) {
        fill = f;
        if (!running) draw(1);
    }

    void clear() {
        stop();
        from = null;
        to = null;
        done = null;
    }

    private void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    private void finish() {
        stop();
        from = null;
        draw(1);
        Runnable r = done;
        done = null;
        if (r != null) r.run();
    }

    @Override public void doFrame(long nanos) {
        if (!running) return;
        float p = (SystemClock.uptimeMillis() - start) / (float) duration;
        if (p >= 1 || !ready) {
            finish();
            return;
        }
        draw(p);
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void draw(float p) {
        if (!ready || to == null) return;
        Canvas c = getHolder().lockHardwareCanvas();
        if (c == null) return;
        try {
            render(c, c.getWidth(), c.getHeight(), from, to, effect, p, direction, fill);
        } finally {
            getHolder().unlockCanvasAndPost(c);
        }
    }

    static void render(Canvas c, int w, int h, Bitmap from, Bitmap to, int effect, float p, int direction, boolean fill) {
        c.drawColor(Color.BLACK);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        if (from == null || p >= 1) {
            c.drawBitmap(to, null, place(to.getWidth(), to.getHeight(), w, h, fill), paint);
            return;
        }
        float e = p * p * (3 - 2 * p); // sanft an- und auslaufen
        Rect a = place(from.getWidth(), from.getHeight(), w, h, fill);
        Rect b = place(to.getWidth(), to.getHeight(), w, h, fill);
        if (effect == Settings.EFFECT_SLIDE) {
            int x = Math.round(w * e) * direction;
            a.offset(-x, 0);
            b.offset(w * direction - x, 0);
            c.drawBitmap(from, null, a, paint);
            c.drawBitmap(to, null, b, paint);
        } else if (effect == Settings.EFFECT_BLACK) {
            boolean first = p < 0.5f;
            paint.setAlpha(Math.round(255 * Math.abs(1 - 2 * p)));
            c.drawBitmap(first ? from : to, null, first ? a : b, paint);
        } else {
            // Anteile addieren, damit das Bild in der Mitte nicht dunkler wird
            int alpha = Math.round(255 * e);
            paint.setAlpha(255 - alpha);
            c.drawBitmap(from, null, a, paint);
            paint.setAlpha(alpha);
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            c.drawBitmap(to, null, b, paint);
        }
    }

    /** Hochformat bleibt immer ganz sichtbar. */
    static float scale(int bw, int bh, int w, int h, boolean fill) {
        float x = w / (float) bw, y = h / (float) bh;
        return fill && bw > bh ? Math.max(x, y) : Math.min(x, y);
    }

    static Rect place(int bw, int bh, int w, int h, boolean fill) {
        float f = scale(bw, bh, w, h, fill);
        int dw = Math.round(bw * f), dh = Math.round(bh * f);
        int x = (w - dw) / 2, y = (h - dh) / 2;
        return new Rect(x, y, x + dw, y + dh);
    }

    @Override public void surfaceCreated(SurfaceHolder h) { ready = true; }
    @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) { if (!running) draw(1); }
    @Override public void surfaceDestroyed(SurfaceHolder h) { ready = false; }
}
