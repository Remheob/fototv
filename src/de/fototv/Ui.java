package de.fototv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Gemeinsames Aussehen. Der Fokus ist aus der Ferne gut zu sehen. */
final class Ui {
    static final int BG = 0xFF14181F, CARD = 0xFF252C36, FOCUS = 0xFF0B63CE, MUTED = 0xFFB8C0CC;

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView button(Context c, String s) {
        TextView b = text(c, s, 18, Color.WHITE);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        b.setFocusable(true);
        b.setClickable(true);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, box(c, FOCUS, Color.WHITE));
        d.addState(new int[]{}, box(c, CARD, CARD));
        b.setBackground(d);
        return b;
    }

    private static GradientDrawable box(Context c, int fill, int line) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, 6));
        g.setStroke(dp(c, 2), line);
        return g;
    }

    static Drawable selector(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x330B63CE);
        g.setStroke(dp(c, 4), Color.WHITE);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, g);
        d.addState(new int[]{}, new GradientDrawable());
        return d;
    }

    static LinearLayout.LayoutParams wrap(Context c, int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = dp(c, left);
        return p;
    }

    static LinearLayout.LayoutParams row(Context c) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(c, 8);
        return p;
    }
}
