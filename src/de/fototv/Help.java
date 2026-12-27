package de.fototv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Hilfe: links die Themen, rechts die Erklärung zum gewählten Thema. */
final class Help extends LinearLayout {
    static final int ABOUT = 0, LIVE = 1, SEND = 2, USB = 3, REMOTE = 4, FRAME = 5, TROUBLE = 6;

    private static final String[] TITLES = {
        "Was ist FotoTV?", "Live vom iPhone", "Fotos schicken", "USB-Stick", "Fernbedienung", "Bilderrahmen",
        "Wenn etwas hakt"};
    private static final String[] TEXTS = {
        "FotoTV zeigt deine Fotos groß auf dem Fernseher.\n\n"
            + "Live vom iPhone: für spontanes Zeigen. Nichts wird gespeichert.\n\n"
            + "Fotos schicken: für Alben, die auf dem Fernseher bleiben sollen, in voller Qualität.\n\n"
            + "USB-Stick: für große Sammlungen.\n\n"
            + "Handy und Fernseher müssen im selben WLAN sein. Deine Fotos bleiben in deinem Netz.",
        "1.  iPhone und Fernseher ins selbe WLAN bringen.\n\n"
            + "2.  Am iPhone das Kontrollzentrum öffnen: von der rechten oberen Ecke nach unten wischen. "
            + "Bei iPhones mit Home-Taste vom unteren Rand nach oben.\n\n"
            + "3.  „Bildschirmsynchronisierung“ antippen und {TV} wählen.\n\n"
            + "4.  Ein Foto öffnen und das iPhone quer halten. Dann füllt das Bild den Fernseher am besten.\n\n"
            + "Beenden: Zurück-Taste auf der Fernbedienung.\n\n"
            + "Den Namen in der Liste änderst du auf der Handy-Seite hinter dem QR-Code.",
        "1.  Den QR-Code mit der Kamera des Handys scannen.\n\n"
            + "2.  Auf der Seite Fotos auswählen und senden.\n\n"
            + "3.  Die Diashow startet von selbst. Das Album findest du danach unter „Deine Fotos“.\n\n"
            + "Auf derselben Seite siehst du alle Fotos auf dem Fernseher und den freien Speicher. Dort löschst du Fotos und Alben. "
            + "Schon vorhandene Fotos überträgt FotoTV nicht noch einmal.",
        "1.  Den Stick in den Fernseher stecken.\n\n"
            + "2.  Auf der Startseite unter „Deine Fotos“ öffnen.\n\n"
            + "3.  Einen Ordner wählen, dann „Diashow starten“ oder ein einzelnes Foto öffnen.\n\n"
            + "Videos laufen in der Diashow mit. Am besten klappt es mit dem Format FAT32 oder exFAT.",
        "Während der Diashow:\n\n"
            + "Links, rechts:  blättern\n\n"
            + "OK:  anhalten und weiter\n\n"
            + "Hoch:  Einstellungen\n\n"
            + "Runter:  Foto oder Video löschen, nur in Alben auf dem Fernseher\n\n"
            + "Zurück:  Diashow beenden",
        "Ist FotoTV geöffnet und fünf Minuten passiert nichts, zeigt der Fernseher deine Fotos gemischt. "
            + "Jede Taste beendet das. In den Einstellungen wählst du, welche Fotos erscheinen.\n\n"
            + "Auch ohne FotoTV: Der Fernseher kann die Fotos als Bildschirmschoner zeigen.\n\n"
            + "1.  Hier OK drücken. Die Einstellungen des Fernsehers öffnen sich.\n\n"
            + "2.  Bildschirmschoner öffnen, er steht oft unter „Geräteeinstellungen“.\n\n"
            + "3.  „FotoTV Bilderrahmen“ wählen und festlegen, wann er startet.\n\n"
            + "Fehlt der Eintrag, lässt dein Fernseher keine fremden Bildschirmschoner zu.",
        "Der Fernseher fehlt in der Liste am iPhone: Beide Geräte müssen im selben WLAN sein, FotoTV muss geöffnet sein. "
            + "Ein Gast-WLAN trennt Geräte oft voneinander.\n\n"
            + "Verbunden, aber kein Bild: Verbindung am iPhone trennen und neu wählen. "
            + "Die Taste „hoch“ zeigt dabei, was gerade passiert.\n\n"
            + "Die Seite am Handy lädt nicht: WLAN am Handy prüfen und den QR-Code neu scannen.\n\n"
            + "Stick erscheint nicht: abziehen, neu einstecken oder als exFAT formatieren. Das Formatieren löscht den Stick."};

    private final TextView[] topics = new TextView[TITLES.length];
    private final TextView title, text;
    private final ImageView qr;
    private Bitmap code;
    int topic;
    /** Steht unter dem ersten Thema. */
    String version = "";
    /** Name dieses Fernsehers in der Liste am iPhone. */
    String tv = "";

    Help(Context c, final Runnable close, final Runnable screensaver) {
        super(c);
        setBackgroundColor(Ui.BG);
        setPadding(Ui.dp(c, 48), Ui.dp(c, 32), Ui.dp(c, 48), Ui.dp(c, 27));
        LinearLayout left = new LinearLayout(c);
        left.setOrientation(VERTICAL);
        TextView h = Ui.title(c, "Hilfe", 26);
        h.setPadding(0, 0, 0, Ui.dp(c, 16));
        left.addView(h);
        for (int i = 0; i < TITLES.length; i++) {
            final int n = i;
            TextView b = topics[i] = Ui.button(c, TITLES[i]);
            b.setOnFocusChangeListener(new OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean on) { if (on) select(n); }
            });
            if (n == FRAME) b.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { screensaver.run(); }
            });
            left.addView(b, Ui.row(c, 6));
        }
        TextView done = Ui.button(c, "Zur Startseite");
        done.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { close.run(); } });
        LayoutParams dp = Ui.row(c);
        dp.topMargin = Ui.dp(c, 6);
        left.addView(done, dp);
        addView(left, new LayoutParams(Ui.dp(c, 240), -1));

        LinearLayout right = new LinearLayout(c);
        right.setOrientation(VERTICAL);
        right.setPadding(Ui.dp(c, 44), 0, 0, 0);
        title = Ui.title(c, "", 26);
        right.addView(title);
        LinearLayout body = new LinearLayout(c);
        text = Ui.text(c, "", 18, 0xFFE4E9F1);
        body.addView(text, new LayoutParams(0, -2, 1));
        qr = new ImageView(c);
        LayoutParams q = new LayoutParams(Ui.dp(c, 280), Ui.dp(c, 280));
        q.leftMargin = Ui.dp(c, 28);
        q.gravity = Gravity.TOP;
        body.addView(qr, q);
        LayoutParams bp = new LayoutParams(-1, -2);
        bp.topMargin = Ui.dp(c, 18);
        right.addView(body, bp);
        addView(right, new LayoutParams(0, -1, 1));
    }

    void open(int n, Bitmap code) {
        this.code = code;
        setVisibility(VISIBLE);
        select(n);
        topics[n].requestFocus();
    }

    private void select(int n) {
        topic = n;
        for (int i = 0; i < topics.length; i++) topics[i].setSelected(i == n);
        title.setText(TITLES[n]);
        text.setText(bold((n == ABOUT ? TEXTS[n] + "\n\n" + version : TEXTS[n]).replace("{TV}", tv)));
        qr.setImageBitmap(code);
        qr.setVisibility(n == SEND && code != null ? VISIBLE : GONE);
    }

    /** Hebt in jedem Absatz das Stichwort vor dem Doppelpunkt hervor, außer in nummerierten Schritten. */
    private static CharSequence bold(String s) {
        SpannableString out = new SpannableString(s);
        for (int from = 0; from < s.length(); ) {
            int end = s.indexOf("\n\n", from);
            if (end < 0) end = s.length();
            int colon = s.indexOf(':', from);
            if (colon > 0 && colon < end && !Character.isDigit(s.charAt(from)))
                out.setSpan(new StyleSpan(Typeface.BOLD), from, colon + 1, 0);
            from = end + 2;
        }
        return out;
    }
}
