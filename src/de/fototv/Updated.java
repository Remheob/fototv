package de.fototv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Android beendet die App beim Aktualisieren. Danach startet sie hier neu. */
public final class Updated extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction()) && Update.byApp(c))
            c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
