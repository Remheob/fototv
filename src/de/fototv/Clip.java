package de.fototv;

import android.content.Context;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/** Spielt Videos in der Diashow, liegt über den Fotos. */
final class Clip extends SurfaceView implements SurfaceHolder.Callback {
    interface Listener {
        /** Das erste Bild ist zu sehen. */
        void onClipStart();
        void onClipEnd();
        void onClipError();
    }

    /** So lange darf ein Video zum Starten brauchen. */
    private static final int PATIENCE_MS = 15000;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private MediaPlayer player;
    private File file;
    private boolean ready, prepared, started, playing, sound;

    private final Runnable late = new Runnable() {
        @Override public void run() { fail(); }
    };

    Clip(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        getHolder().addCallback(this);
        setVisibility(GONE);
    }

    /** Läuft gerade ein Video oder wird eines geladen? */
    boolean active() { return file != null; }

    void play(File f, boolean sound, boolean playing) {
        release();
        file = f;
        this.sound = sound;
        this.playing = playing;
        setVisibility(VISIBLE);
        ui.postDelayed(late, PATIENCE_MS);
        if (ready && player == null) open(); // meist hat surfaceCreated das eben schon getan
    }

    void setPlaying(boolean on) {
        playing = on;
        if (!prepared) return;
        if (on) player.start(); else if (player.isPlaying()) player.pause();
    }

    void setSound(boolean on) {
        sound = on;
        if (player != null) player.setVolume(on ? 1 : 0, on ? 1 : 0);
    }

    void restart() {
        if (!prepared) return;
        player.seekTo(0);
        setPlaying(true);
    }

    void stop() {
        release();
        file = null;
        setVisibility(GONE);
    }

    private void release() {
        ui.removeCallbacks(late);
        prepared = started = false;
        if (player != null) player.release();
        player = null;
    }

    private void fail() {
        if (file == null) return;
        stop();
        listener.onClipError();
    }

    private void open() {
        final MediaPlayer p = player = new MediaPlayer();
        p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer m) {
                if (m != player) return;
                prepared = true;
                m.setVolume(sound ? 1 : 0, sound ? 1 : 0);
                m.start(); // auch bei Pause, sonst fehlt das erste Bild
            }
        });
        p.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
            @Override public void onVideoSizeChanged(MediaPlayer m, int w, int h) { if (m == player && w > 0 && h > 0) size(w, h); }
        });
        p.setOnInfoListener(new MediaPlayer.OnInfoListener() {
            @Override public boolean onInfo(MediaPlayer m, int what, int extra) {
                if (m != player || what != MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START || started) return false;
                started = true;
                ui.removeCallbacks(late);
                if (!playing) m.pause();
                listener.onClipStart();
                return true;
            }
        });
        p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override public void onCompletion(MediaPlayer m) {
                if (m != player) return;
                if (started) listener.onClipEnd(); else fail();
            }
        });
        p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer m, int what, int extra) {
                if (m == player) {
                    Trace.add("Video: Fehler " + what + ", " + extra);
                    fail();
                }
                return true;
            }
        });
        try {
            FileInputStream in = new FileInputStream(file);
            try {
                p.setDataSource(in.getFD());
            } finally {
                in.close();
            }
            p.setDisplay(getHolder());
            p.prepareAsync();
        } catch (IOException e) {
            failLater();
        } catch (RuntimeException e) {
            failLater();
        }
    }

    /** Nicht sofort, der Aufrufer ist noch beim Wechseln. */
    private void failLater() {
        ui.removeCallbacks(late);
        ui.post(late);
    }

    private void size(int w, int h) {
        View root = (View) getParent();
        if (root.getWidth() == 0) return;
        float f = Math.min(root.getWidth() / (float) w, root.getHeight() / (float) h);
        ViewGroup.LayoutParams p = getLayoutParams();
        p.width = Math.round(w * f);
        p.height = Math.round(h * f);
        setLayoutParams(p);
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        ready = true;
        if (file != null && player == null) open();
    }

    @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) { }

    @Override public void surfaceDestroyed(SurfaceHolder h) {
        ready = false;
        release();
    }
}
