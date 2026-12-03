package gr.vaggelis.carhome;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Εικονίδιο MP3 (νότα) ζωγραφισμένο με κώδικα. */
public class NoteIconDrawable extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();

    @Override public void draw(Canvas c) {
        float w = getBounds().width(), h = getBounds().height(), s = Math.min(w, h);
        float x0 = getBounds().left + (w - s) / 2f, y0 = getBounds().top + (h - s) / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF2B2140);
        r.set(x0, y0, x0 + s, y0 + s);
        c.drawRoundRect(r, s * 0.22f, s * 0.22f, p);
        p.setColor(0xFFB36BFF);
        c.drawOval(x0 + s * 0.20f, y0 + s * 0.58f, x0 + s * 0.46f, y0 + s * 0.78f, p);
        c.drawOval(x0 + s * 0.52f, y0 + s * 0.50f, x0 + s * 0.78f, y0 + s * 0.70f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.055f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x0 + s * 0.44f, y0 + s * 0.66f, x0 + s * 0.44f, y0 + s * 0.24f, p);
        c.drawLine(x0 + s * 0.76f, y0 + s * 0.58f, x0 + s * 0.76f, y0 + s * 0.20f, p);
        c.drawLine(x0 + s * 0.44f, y0 + s * 0.24f, x0 + s * 0.76f, y0 + s * 0.20f, p);
    }

    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
