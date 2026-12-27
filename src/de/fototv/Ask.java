package de.fototv;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Nachfrage vor dem Löschen, „Behalten“ ist vorgewählt. Kein AlertDialog: Öffnet er sich bei gehaltener OK-Taste,
 * bekommt sein Fenster auf Android TV 9 keinen Fokus und nimmt keine Taste mehr an.
 */
final class Ask extends FrameLayout {
    private final TextView title, text;
    final TextView no, yes;
    private Runnable then;
    private View back;

    Ask(Context c, final Runnable close) {
        super(c);
        setBackgroundColor(0xB0000000);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(c, 0xFF141B27, 10));
        box.setPadding(Ui.dp(c, 28), Ui.dp(c, 24), Ui.dp(c, 28), Ui.dp(c, 24));
        title = Ui.title(c, "", 22);
        box.addView(title);
        text = Ui.text(c, "", 17, 0xFFE4E9F1);
        text.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 22));
        box.addView(text);
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.END);
        no = Ui.button(c, "Behalten");
        no.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { close.run(); } });
        row.addView(no, Ui.wrap(c, 0));
        yes = Ui.button(c, "Löschen");
        yes.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                Runnable r = then;
                close.run();
                if (r != null) r.run();
            }
        });
        row.addView(yes, Ui.wrap(c, 12));
        box.addView(row);
        addView(box, new LayoutParams(Ui.dp(c, 480), -2, Gravity.CENTER));
        setVisibility(GONE);
    }

    void open(String title, String text, View back, Runnable then) {
        this.title.setText(title);
        this.text.setText(text);
        this.back = back;
        this.then = then;
        setVisibility(VISIBLE);
        no.requestFocus();
    }

    /** Liefert das Feld, das vorher gewählt war. */
    View close() {
        setVisibility(GONE);
        then = null;
        View v = back;
        back = null;
        return v;
    }
}
