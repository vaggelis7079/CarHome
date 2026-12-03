package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Δύο σιλουέτες Yeti: από πίσω (γέρνει δεξιά-αριστερά) και από το πλάι (μπρος-πίσω), με τις γωνίες του GY-61. */
public class TiltView extends View {
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wheel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float shownRoll = 0, shownPitch = 0;

    public TiltView(Context c) {
        super(c);
        body.setStyle(Paint.Style.FILL);
        line.setStyle(Paint.Style.STROKE);
        glass.setStyle(Paint.Style.FILL);
        wheel.setStyle(Paint.Style.FILL);
        ground.setStyle(Paint.Style.STROKE);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(Ui.MED);
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w < 10 || h < 10) return;
        boolean live = Car.tiltFresh();
        float roll = live ? (float) Car.tiltRoll : 0f, pitch = live ? (float) Car.tiltPitch : 0f;
        shownRoll += (roll - shownRoll) * 0.3f;
        shownPitch += (pitch - shownPitch) * 0.3f;
        boolean moving = Math.abs(roll - shownRoll) > 0.05f || Math.abs(pitch - shownPitch) > 0.05f;

        body.setColor(live ? Ui.ACCENT : Ui.DIM);
        glass.setColor(0xCC10161F);
        wheel.setColor(0xFF15171B);
        line.setColor(0xFFFFFFFF);
        txt.setColor(Ui.TXT);
        txt.setShadowLayer(4f, 0f, 1f, 0xCC000000);

        float hw = w / 2f;
        float cy = h * 0.58f;
        float R = Math.min(hw * 0.46f, h * 0.40f);
        txt.setTextSize(Math.max(16f, h * 0.15f));
        drawGauge(c, hw * 0.5f, cy, R, -shownRoll, live, Car.limRoll(), -Car.maxRollR, Car.maxRollL);
        drawGauge(c, hw * 1.5f, cy, R, shownPitch, live, Car.limPitch(), -Car.maxPitchD, Car.maxPitchU);
        loadBitmaps();
        int al = live ? 255 : 90;
        drawRear(c, hw * 0.5f, cy, R * 1.3f, -shownRoll, al);
        drawSide(c, hw * 1.5f, cy, R * 1.65f, shownPitch, al);

        String a = live ? String.format(java.util.Locale.US, "%.0f°", roll) : "—";
        String b2 = live ? String.format(java.util.Locale.US, "%.0f°", pitch) : "—";
        c.drawText(a, hw * 0.5f, h * 0.13f, txt);
        c.drawText(b2, hw * 1.5f, h * 0.13f, txt);
        if (moving) postInvalidateOnAnimation();
    }

    /** Δύο τόξα με γραμμές αριστερά και δεξιά· οι κόκκινες γραμμές γέρνουν μαζί με το αμάξι. */
    private void drawGauge(Canvas c, float cx, float cy, float R, float ang, boolean live, float lim, float maxA, float maxB) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int side = 0; side < 2; side++) {
            float dir = side == 0 ? 180f : 0f;
            for (int d = -50; d <= 50; d += 4) {
                boolean major = d % 20 == 0;
                float a = (float) Math.toRadians(dir + d);
                float r1 = R * (major ? 0.86f : 0.92f), r2 = R;
                p.setColor(live ? 0xFFFFFFFF : Ui.DIM);
                p.setStrokeWidth(Math.max(2f, R * (major ? 0.035f : 0.026f)));
                c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                        cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, p);
            }
            // πράσινες γραμμές = μέγιστη κλίση που έχει φτάσει, κόκκινες μακριές = όριο
            p.setStrokeWidth(Math.max(3f, R * 0.05f));
            float[] mx = {maxA, maxB};
            p.setColor(0xFF34C759);
            for (int k = 0; k < 2; k++) {
                if (mx[k] == 0f) continue;
                float ga = (float) Math.toRadians(dir + mx[k]);
                c.drawLine(cx + (float) Math.cos(ga) * R * 0.86f, cy + (float) Math.sin(ga) * R * 0.86f,
                        cx + (float) Math.cos(ga) * R * 1.0f, cy + (float) Math.sin(ga) * R * 1.0f, p);
            }
            p.setColor(0xFFFF3B30);
            float[] lm = {-lim, lim};
            for (int k = 0; k < 2; k++) {
                float la = (float) Math.toRadians(dir + lm[k]);
                c.drawLine(cx + (float) Math.cos(la) * R * 0.86f, cy + (float) Math.sin(la) * R * 0.86f,
                        cx + (float) Math.cos(la) * R * 1.0f, cy + (float) Math.sin(la) * R * 1.0f, p);
            }
            p.setColor(0xFFFFFFFF);
            float ra = (float) Math.toRadians(dir + ang);
            p.setColor(0xFFFF3B30);
            p.setStrokeWidth(Math.max(3f, R * 0.045f));
            c.drawLine(cx + (float) Math.cos(ra) * R * 0.86f, cy + (float) Math.sin(ra) * R * 0.86f,
                    cx + (float) Math.cos(ra) * R * 1.0f, cy + (float) Math.sin(ra) * R * 1.0f, p);
        }
    }

    private android.graphics.Bitmap bmFront, bmSide;
    private boolean bmTried = false;
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private void loadBitmaps() {
        if (bmTried) return;
        bmTried = true;
        try { bmFront = android.graphics.BitmapFactory.decodeStream(getContext().getAssets().open("tilt_front.png")); } catch (Throwable ignored) {}
        try { bmSide = android.graphics.BitmapFactory.decodeStream(getContext().getAssets().open("tilt_side.png")); } catch (Throwable ignored) {}
    }

    private void drawPhoto(Canvas c, android.graphics.Bitmap b, float cx, float cy, float width, float rot, int alpha) {
        if (b == null) return;
        float sc = width / b.getWidth();
        c.save();
        c.rotate(rot, cx, cy);
        c.translate(cx - b.getWidth() * sc / 2f, cy - b.getHeight() * sc / 2f);
        c.scale(sc, sc);
        bmp.setAlpha(alpha);
        c.drawBitmap(b, 0, 0, bmp);
        c.restore();
    }

    private void drawRear(Canvas c, float cx, float cy, float width, float roll, int alpha) {
        drawPhoto(c, bmFront, cx, cy, width, roll, alpha);
    }

    /** Η εικόνα δείχνει το αμάξι με τη μύτη αριστερά: ανηφόρα = μύτη πάνω = δεξιόστροφα. */
    private void drawSide(Canvas c, float cx, float cy, float len, float pitch, int alpha) {
        drawPhoto(c, bmSide, cx, cy, len, pitch, alpha);
    }
}
