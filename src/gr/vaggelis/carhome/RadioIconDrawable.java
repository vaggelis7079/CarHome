package gr.vaggelis.carhome;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Εικονίδιο ραδιοφώνου ζωγραφισμένο με κώδικα (όταν η εφαρμογή ράδιο δεν δίνει δικό της). */
public class RadioIconDrawable extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    @Override public void draw(Canvas c) {
        float w = getBounds().width(), h = getBounds().height(), s = Math.min(w, h);
        float x0 = getBounds().left + (w - s) / 2f, y0 = getBounds().top + (h - s) / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF2A2F3C);
        r.set(x0, y0, x0 + s, y0 + s);
        c.drawRoundRect(r, s * 0.22f, s * 0.22f, p);
        // κεραία
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(s * 0.045f);
        p.setColor(0xFFFFFFFF);
        c.drawLine(x0 + s * 0.30f, y0 + s * 0.34f, x0 + s * 0.74f, y0 + s * 0.12f, p);
        // σώμα
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFF9F2D);
        r.set(x0 + s * 0.14f, y0 + s * 0.32f, x0 + s * 0.86f, y0 + s * 0.84f);
        c.drawRoundRect(r, s * 0.10f, s * 0.10f, p);
        // μεγάφωνο
        p.setColor(0xFF2A2F3C);
        c.drawCircle(x0 + s * 0.35f, y0 + s * 0.58f, s * 0.14f, p);
        p.setColor(0xFFFF9F2D);
        c.drawCircle(x0 + s * 0.35f, y0 + s * 0.58f, s * 0.045f, p);
        // κλίμακα σταθμών
        p.setColor(0xFF2A2F3C);
        r.set(x0 + s * 0.58f, y0 + s * 0.44f, x0 + s * 0.78f, y0 + s * 0.52f);
        c.drawRoundRect(r, s * 0.03f, s * 0.03f, p);
        c.drawCircle(x0 + s * 0.62f, y0 + s * 0.68f, s * 0.035f, p);
        c.drawCircle(x0 + s * 0.74f, y0 + s * 0.68f, s * 0.035f, p);
    }

    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
