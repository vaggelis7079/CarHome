package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Ταχύμετρο με εξωτερικό τόξο στροφών (0–5000) και μικρό αριθμό στροφών. */
public class SpeedoView extends View {
    private float speed = 0f, shown = 0f, rpm = Float.NaN, rpmShown = 0f;
    private boolean fix = false;
    public int max = 200, maxRpm = 5000, redRpm = 4000;
    public boolean showRpmArc = true, showRpmNum = true;
    public float txt = 1f, lbl = 1f;
    public int numColor = 0, labColor = 0;
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint prog = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    // λογότυπο στο κέντρο: πάτημα = εναλλαγή ταχύτητα ↔ λογότυπο
    public Bitmap logo;
    public boolean showLogo = false;
    private final Paint bmpP = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint ringP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final int C_WHITE = 0xFFF2F2F7, C_GREEN = 0xFF30D158, C_ORANGE = 0xFFFF9F0A, C_RED = 0xFFFF453A, C_BLUE = 0xFF0A84FF;
    /** Ζώνες στροφών: 0–1500 λευκό, 1500–2500 πράσινο, 2500–5000 πορτοκαλί, πάνω από 5000 κόκκινο. */
    private static final int[] ZB = {0, 1500, 2500, 5000};
    private static final int[] ZC = {C_WHITE, C_GREEN, C_ORANGE, C_RED};
    private static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
    private static int ramp(float v, float[] at, int[] cl) {
        if (v <= at[0]) return cl[0];
        for (int i = 1; i < at.length; i++) if (v <= at[i]) return lerp(cl[i - 1], cl[i], (v - at[i - 1]) / (at[i] - at[i - 1]));
        return cl[cl.length - 1];
    }
    private static final float[] RA = {0, 750, 2000, 3750, 5000};
    private static final int[] RC = {C_WHITE, C_WHITE, C_GREEN, C_ORANGE, C_RED};
    private static final float[] SA = {0, 20, 80, 100, 130};
    private static final int[] SC = {C_BLUE, C_BLUE, C_GREEN, C_ORANGE, C_RED};
    static int zoneColor(float v) { return ramp(v, RA, RC); }
    static int speedColor(float v) { return ramp(v, SA, SC); }
    /** Ψηφιακός αριθμός ταχύτητας: λευκός μέχρι 100, μετά κοκκινίζει σταδιακά (πλήρως κόκκινος στα 140). */
    static int speedNumColor(float v, int base) { return lerp(base, C_RED, (v - 100f) / 40f); }

    public SpeedoView(Context c) {
        super(c);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        prog.setStyle(Paint.Style.STROKE);
        prog.setStrokeCap(Paint.Cap.ROUND);
        tick.setTextAlign(Paint.Align.CENTER);
        tick.setTypeface(Ui.MED);
        num.setTextAlign(Paint.Align.CENTER);
        num.setTypeface(Ui.THIN);
        unit.setTextAlign(Paint.Align.CENTER);
        unit.setTypeface(Ui.COND);
        Ui.shadow(tick, num, unit);
    }

    private long testStart = 0;
    private static final long TEST_MS = 6000;

    /** Τεστ καντράν σε αργή κίνηση (όταν γυρίζει το κλειδί). */
    public void startTest() {
        testStart = android.os.SystemClock.uptimeMillis();
        invalidate();
    }

    public void setSpeed(float kmh, boolean hasFix) {
        speed = Math.max(0f, kmh);
        fix = hasFix;
        invalidate();
    }

    public void setRpm(float r) {
        rpm = r;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h * 1.12f);
        float cx = w / 2f, cy = h / 2f + size * 0.05f;
        float start = 135f, sweep = 270f;
        boolean hasRpm = showRpmArc;

        float rt = Float.isNaN(rpm) ? 0f : rpm;
        boolean testing = false;
        if (testStart > 0) {   // τεστ εκκίνησης: οι δείκτες πάνε αργά μέχρι το τέρμα και γυρίζουν πίσω
            long el = android.os.SystemClock.uptimeMillis() - testStart;
            if (el >= TEST_MS) testStart = 0;
            else {
                float f = el < TEST_MS / 2f ? el / (TEST_MS / 2f) : 1f - (el - TEST_MS / 2f) / (TEST_MS / 2f);
                f = f * f * (3f - 2f * f);
                shown = max * f; rpmShown = maxRpm * f;
                testing = true;
                postInvalidateOnAnimation();
            }
        }
        if (!testing) {
            shown += (speed - shown) * 0.25f;
            rpmShown += (rt - rpmShown) * 0.3f;
            boolean anim = Math.abs(speed - shown) > 0.3f || Math.abs(rt - rpmShown) > 10f;
            if (anim) postInvalidateOnAnimation(); else { shown = speed; rpmShown = rt; }
        }

        // ---- εξωτερικό τόξο στροφών
        float outer = size / 2f - size * 0.03f;
        float rw = size * 0.034f;
        if (hasRpm && !showLogo) {
            r.set(cx - outer, cy - outer, cx + outer, cy + outer);
            arc.setStrokeWidth(rw);
            arc.setStrokeCap(Paint.Cap.BUTT);
            prog.setStrokeCap(Paint.Cap.BUTT);
            prog.setStrokeWidth(rw);
            float stepR = 50f;
            for (float v0 = 0; v0 < maxRpm; v0 += stepR) {
                float v1 = Math.min(maxRpm, v0 + stepR);
                float mv = (v0 + v1) / 2f;
                int cc = zoneColor(mv);
                float sa = start + sweep * v0 / maxRpm, sl = sweep * (v1 - v0) / maxRpm + 0.4f;
                arc.setColor((cc & 0x00FFFFFF) | 0x40000000);   // αχνή ζώνη
                c.drawArc(r, sa, sl, false, arc);
                if ((testStart > 0 || !Float.isNaN(rpm)) && rpmShown > v0) {
                    prog.setColor(cc);
                    float f1 = Math.min(rpmShown, v1);
                    c.drawArc(r, sa, sweep * (f1 - v0) / maxRpm + (f1 >= v1 ? 0.4f : 0f), false, prog);
                }
            }
            arc.setStrokeCap(Paint.Cap.ROUND);
            prog.setStrokeCap(Paint.Cap.ROUND);
            // νούμερα στροφών (x1000) απέξω
            tick.setTextSize(size * 0.045f * lbl * Ui.SCALE);
            for (int v = 0; v <= maxRpm; v += 1000) {
                double a = Math.toRadians(start + sweep * v / (float) maxRpm);
                float tr = outer - rw * 2.4f;
                tick.setColor(v >= 5000 ? C_RED : Ui.SUB);
                c.drawText(String.valueOf(v / 1000), cx + (float) Math.cos(a) * tr,
                        cy + (float) Math.sin(a) * tr + tick.getTextSize() / 3f, tick);
            }
        }

        // ---- τόξο ταχύτητας
        float sw = size * 0.035f;
        float rad = hasRpm ? outer - rw * 4.6f : size / 2f - sw * 2f;
        r.set(cx - rad, cy - rad, cx + rad, cy + rad);
        arc.setStrokeWidth(sw);
        arc.setColor(Ui.LINE);
        prog.setStrokeWidth(sw);
        if (!showLogo) {
            c.drawArc(r, start, sweep, false, arc);
            float frac = Math.min(1f, shown / max);
            if (frac > 0.002f) {
                prog.setStrokeCap(Paint.Cap.BUTT);
                float stepS = 4f;
                for (float v0 = 0; v0 < shown; v0 += stepS) {
                    float v1 = Math.min(shown, v0 + stepS);
                    prog.setColor(speedColor((v0 + v1) / 2f));
                    c.drawArc(r, start + sweep * v0 / max, sweep * (v1 - v0) / max + (v1 < shown ? 0.4f : 0f), false, prog);
                }
                prog.setStrokeCap(Paint.Cap.ROUND);
            }

            tick.setTextSize(size * 0.05f * lbl * Ui.SCALE);
            for (int v = 0; v <= max; v += 20) {
                double a = Math.toRadians(start + sweep * v / (float) max);
                float tr = rad - sw * 2.4f;
                tick.setColor(v <= shown ? speedColor(v) : Ui.SUB);
                c.drawText(String.valueOf(v), cx + (float) Math.cos(a) * tr,
                        cy + (float) Math.sin(a) * tr + tick.getTextSize() / 3f, tick);
            }
        }

        if (showLogo) {
            float lr = hasRpm ? outer + rw * 0.9f : rad + sw * 0.8f;   // καλύπτει ολόκληρο το καντράν (ταχύτητα + στροφές)
            lr = Math.min(lr, Math.min(w, h) / 2f - 2f);
            float lcy = cy;
            ringP.setStyle(Paint.Style.STROKE);
            ringP.setStrokeWidth(Math.max(2f, lr * 0.06f));
            ringP.setColor(0xFFD8D8DC);
            ringP.setShadowLayer(lr * 0.05f, 0, 0, 0xFF000000);
            if (logo != null) {
                c.save();
                android.graphics.Path clip = new android.graphics.Path();
                clip.addCircle(cx, lcy, lr, android.graphics.Path.Direction.CW);
                c.clipPath(clip);
                c.drawColor(0xFFFFFFFF);
                float sc = Math.max(2 * lr / logo.getWidth(), 2 * lr / logo.getHeight());
                float dw = logo.getWidth() * sc, dh = logo.getHeight() * sc;
                r.set(cx - dw / 2, lcy - dh / 2, cx + dw / 2, lcy + dh / 2);
                c.drawBitmap(logo, null, r, bmpP);
                c.restore();
            } else {
                ringP.setPathEffect(null);
                unit.setTextSize(size * 0.045f * lbl * Ui.SCALE);
                unit.setColor(Ui.SUB);
                c.drawText("Βάλε λογότυπο: παρατεταμένο πάτημα → ρυθμίσεις", cx, lcy, unit);
            }
            c.drawCircle(cx, lcy, lr, ringP);
            // ταχύτητα πάνω σε σκούρο «χάπι» στο κάτω μέρος του λογότυπου
            num.setTextSize(size * 0.11f * txt * Ui.SCALE);
            float ty = lcy + lr * 0.80f;
            String sp = String.valueOf(Math.round(shown));
            float tw = num.measureText(sp) + size * 0.17f;
            Paint pill = ringP;
            pill.setShadowLayer(0, 0, 0, 0);
            pill.setStyle(Paint.Style.FILL);
            pill.setColor(0xB0000000);
            r.set(cx - tw / 2f, ty - size * 0.105f, cx + tw / 2f, ty + size * 0.045f);
            c.drawRoundRect(r, size * 0.05f, size * 0.05f, pill);
            num.setColor(speedNumColor(shown, 0xFFFFFFFF));
            c.drawText(sp, cx - size * 0.035f, ty + size * 0.02f, num);
            unit.setTextSize(size * 0.045f * lbl * Ui.SCALE);
            unit.setColor(0xFFCCCCCC);
            c.drawText("km/h", cx + num.measureText(sp) / 2f + size * 0.02f, ty + size * 0.02f, unit);
        } else {
            num.setTextSize(size * (hasRpm ? 0.25f : 0.30f) * txt * Ui.SCALE);
            num.setColor(fix ? speedNumColor(shown, numColor != 0 ? numColor : Ui.TXT) : Ui.DIM);
            c.drawText(String.valueOf(Math.round(shown)), cx, cy + size * 0.07f, num);
            unit.setTextSize(size * 0.055f * lbl * Ui.SCALE);
            unit.setColor(labColor != 0 ? labColor : Ui.SUB);
            c.drawText(fix ? "km/h" : "αναμονή GPS", cx, cy + size * 0.16f, unit);
        }
        if (showRpmNum && !Float.isNaN(rpm) && !showLogo) {
            unit.setTextSize(size * 0.065f * lbl * Ui.SCALE);
            unit.setColor(zoneColor(rpmShown) == C_WHITE ? Ui.TXT : zoneColor(rpmShown));
            c.drawText(Math.round(rpmShown / 10f) * 10 + " rpm", cx, cy + size * 0.27f, unit);
        }
    }
}
