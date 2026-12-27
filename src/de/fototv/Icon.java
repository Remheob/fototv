package de.fototv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Gezeichnete Symbole auf einem Raster von 24 x 24. */
final class Icon extends Drawable {
    static final int LOGO = 0, MIRROR = 1, SEND = 2, USB = 3;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int kind, color, size;

    Icon(Context c, int kind, int dp, int color) {
        this.kind = kind;
        this.color = color;
        size = Ui.dp(c, dp);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }

    @Override public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        c.scale(getBounds().width() / 24f, getBounds().height() / 24f);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        switch (kind) {
            case LOGO:
                fill(0xFFFFFFFF);
                c.drawRoundRect(0, 3, 24, 21, 3, 3, paint);
                fill(Ui.SUN);
                c.drawCircle(17.8f, 7.6f, 1.9f, paint);
                fill(0xFF5AA2FF);
                c.drawPath(lines(11.5f, 18.5f, 16.8f, 12.6f, 22, 18.5f), paint);
                fill(Ui.FOCUS);
                c.drawPath(lines(2.5f, 18.5f, 9, 9, 15.3f, 18.5f), paint);
                break;
            case MIRROR: // so sieht die Taste im Kontrollzentrum aus
                c.drawRoundRect(8, 9, 22, 19, 2, 2, paint);
                c.drawPath(lines(false, 5, 15, 3.8f, 15, 2, 13.2f, 2, 6.8f, 3.8f, 5, 14.2f, 5, 16, 6.5f), paint);
                break;
            case SEND:
                c.drawRoundRect(5, 2, 15, 22, 2.2f, 2.2f, paint);
                c.drawLine(11, 12, 22, 12, paint);
                c.drawPath(lines(false, 18.5f, 8.5f, 22, 12, 18.5f, 15.5f), paint);
                break;
            default:
                c.drawRoundRect(5, 9, 19, 22, 2, 2, paint);
                c.drawPath(lines(false, 8, 9, 8, 2, 16, 2, 16, 9), paint);
                c.drawPoint(10.6f, 5.6f, paint);
                c.drawPoint(13.4f, 5.6f, paint);
        }
        c.restore();
    }

    private void fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    private static Path lines(float... p) { return lines(true, p); }

    private static Path lines(boolean closed, float... p) {
        Path path = new Path();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        if (closed) path.close();
        return path;
    }

    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
