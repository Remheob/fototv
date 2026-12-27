package de.fototv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Gemeinsames Aussehen. Der Fokus ist aus der Ferne gut zu sehen. */
final class Ui {
    static final int BG = 0xFF14181F, CARD = 0xFF22304A, FOCUS = 0xFF0B63CE, MUTED = 0xFFB8C0CC,
            SUN = 0xFFF5A623, OK = 0xFF7BD88F;

    static String bytes(long n) {
        return n < 1000000000L ? Math.round(n / 1e6) + " MB" : String.format(java.util.Locale.GERMANY, "%.1f GB", n / 1e9);
    }

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView title(Context c, String s, int sp) {
        TextView t = text(c, s, sp, Color.WHITE);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
        d.addState(new int[]{android.R.attr.state_selected}, box(c, CARD, FOCUS));
        d.addState(new int[]{}, box(c, CARD, CARD));
        b.setBackground(d);
        return b;
    }

    static GradientDrawable round(Context c, int fill, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    static Drawable card(Context c, int fill) {
        GradientDrawable on = round(c, 0xFF1A4E94, 10);
        on.setStroke(dp(c, 3), Color.WHITE);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, on);
        d.addState(new int[]{}, round(c, fill, 10));
        return d;
    }

    /** Weißer Rahmen über einem Foto. */
    static Drawable frame(Context c) {
        GradientDrawable on = round(c, 0, 10);
        on.setStroke(dp(c, 4), Color.WHITE);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, on);
        d.addState(new int[]{}, new GradientDrawable());
        return d;
    }

    static View.OnFocusChangeListener grow(View v, final float to) {
        View.OnFocusChangeListener l = new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View x, boolean on) {
                x.animate().scaleX(on ? to : 1).scaleY(on ? to : 1).setDuration(120).start();
            }
        };
        v.setOnFocusChangeListener(l);
        return l;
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

    static LinearLayout.LayoutParams row(Context c) { return row(c, 8); }

    static LinearLayout.LayoutParams row(Context c, int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(c, gap);
        return p;
    }
}
