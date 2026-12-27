package de.fototv;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sucht beim Start auf GitHub nach einer neueren Version und installiert sie auf Wunsch.
 * Android nimmt nur eine APK mit demselben Schlüssel an.
 */
final class Update {
    interface Listener {
        /** Beschriftung der Taste, null ohne Update. */
        void onUpdate(String text);
    }

    private static final String BASE = "https://raw.githubusercontent.com/Remheob/fototv/main/";
    private static final String ACTION = "de.fototv.INSTALL";
    private static final int TIMEOUT = 15000;

    private final Activity activity;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private String label;
    private boolean busy;

    private final BroadcastReceiver result = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                // Android fragt selbst noch einmal nach
                activity.startActivity((Intent) i.getParcelableExtra(Intent.EXTRA_INTENT));
                ready();
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                ready();
                if (status != PackageInstaller.STATUS_FAILURE_ABORTED)
                    say("Das Update ließ sich nicht installieren: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            }
        }
    };

    Update(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        activity.registerReceiver(result, new IntentFilter(ACTION));
    }

    void destroy() {
        activity.unregisterReceiver(result);
        ui.removeCallbacksAndMessages(null);
        pool.shutdownNow();
    }

    private PackageInfo own() {
        try {
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    String version() { return own().versionName; }

    /** version.txt enthält die laufende Nummer und den Namen, etwa „6 1.5“. Liefert den Namen, wenn er neuer ist. */
    static String newer(String line, int own) {
        String[] p = line == null ? new String[0] : line.trim().split(" ");
        try {
            return p.length == 2 && Integer.parseInt(p[0]) > own ? p[1] : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    void check() {
        final int own = own().versionCode;
        pool.execute(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection c = open("version.txt");
                    final String name;
                    try {
                        name = newer(new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8")).readLine(), own);
                    } finally {
                        c.disconnect();
                    }
                    if (name != null) ui.post(new Runnable() {
                        @Override public void run() { listener.onUpdate(label = "Update auf " + name); }
                    });
                } catch (IOException ignored) {
                    // ohne Internet läuft alles andere weiter
                }
            }
        });
    }

    private static HttpURLConnection open(String file) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + file).openConnection();
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setRequestProperty("User-Agent", "FotoTV");
        if (c.getResponseCode() != 200) throw new IOException("Antwort " + c.getResponseCode());
        return c;
    }

    void install() {
        if (busy) return;
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            say("Erlaube FotoTV einmal, Apps zu installieren. Drück danach noch einmal auf Update.");
            try {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName())));
            } catch (ActivityNotFoundException e) {
                say("In den Einstellungen des Fernsehers unter „Sicherheit“ bei „Unbekannte Herkunft“ FotoTV einschalten.");
            }
            return;
        }
        busy = true;
        listener.onUpdate("Wird geladen …");
        prefs(activity).edit().putBoolean("running", true).apply();
        pool.execute(new Runnable() {
            @Override public void run() {
                try {
                    download();
                } catch (final IOException e) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            ready();
                            say("Das Update ließ sich nicht laden: " + e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void download() throws IOException {
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(activity.getPackageName());
        int id = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(id);
        boolean ok = false;
        try {
            HttpURLConnection c = open("tv.apk");
            try {
                InputStream in = c.getInputStream();
                OutputStream out = session.openWrite("fototv", 0, -1);
                try {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                } finally {
                    out.close();
                }
            } finally {
                c.disconnect();
            }
            session.commit(PendingIntent.getBroadcast(activity, id,
                    new Intent(ACTION).setPackage(activity.getPackageName()), PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
            ok = true;
        } finally {
            if (!ok) session.abandon();
            session.close();
        }
    }

    private void ready() {
        busy = false;
        listener.onUpdate(label);
    }

    private void say(String s) { Toast.makeText(activity, s, Toast.LENGTH_LONG).show(); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("update", Context.MODE_PRIVATE); }

    /** Nur nach einem Update aus der App heraus soll sie von selbst wieder aufgehen. */
    static boolean byApp(Context c) {
        boolean b = prefs(c).getBoolean("running", false);
        prefs(c).edit().clear().apply();
        return b;
    }
}
