package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Κάτοψη αυτοκινήτου με 4 (+1) ελαστικά και τιμές πίεσης/θερμοκρασίας. */
public class CarView extends View {
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tyre = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path p = new Path();
    private boolean large = false;
    public float txt = 1f, lbl = 1f;
    public int numColor = 0, labColor = 0;

    public CarView(Context c) {
        super(c);
        body.setStyle(Paint.Style.STROKE);
        body.setColor(Ui.DIM);
        glass.setColor(0xFF15151A);
        big.setTypeface(Ui.MED);
        small.setTypeface(Ui.COND);
        mid.setTypeface(Ui.MED);
        Ui.shadow(big, small);
    }

    public void setLarge(boolean l) { large = l; invalidate(); }

    private int color(int lv) {
        switch (lv) {
            case TpmsState.LV_ALARM: return Ui.ALARM;
            case TpmsState.LV_WARN: return Ui.WARN;
            case TpmsState.LV_OK: return Ui.OK;
            case TpmsState.LV_STALE: return Ui.SUB;
            default: return Ui.DIM;
        }
    }

    private float L, T, CW, CH;
    private float X(float f) { return L + f * CW; }
    private float Y(float f) { return T + f * CH; }

    private void rr(Canvas c, float x1, float y1, float x2, float y2, float rad, int col) {
        fill.setColor(col);
        r.set(X(x1), Y(y1), X(x2), Y(y2));
        c.drawRoundRect(r, rad * CW, rad * CW, fill);
    }

    private void poly(Canvas c, int col, float... xy) {
        fill.setColor(col);
        p.reset();
        p.moveTo(X(xy[0]), Y(xy[1]));
        for (int i = 2; i < xy.length; i += 2) p.lineTo(X(xy[i]), Y(xy[i + 1]));
        p.close();
        c.drawPath(p, fill);
    }

    // ---- δική σου εικόνα αυτοκινήτου (αντί για το σχέδιο)
    private static android.graphics.Bitmap photo;
    private static String photoPath = null;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    /** Ζωγραφίζει την εικόνα του χρήστη μέσα στο σχήμα του αυτοκινήτου. Επιστρέφει false αν δεν υπάρχει. */
    private boolean drawPhoto(Canvas c) {
        String path = Prefs.s(getContext(), "car_img", "");
        if (path.length() == 0 || path.equals("draw")) return false;
        boolean bundled = path.equals("asset");
        if (!path.equals(photoPath)) {
            photoPath = path;
            try {
                if (bundled) {
                    java.io.InputStream is = getContext().getAssets().open("yeti_photo.png");
                    photo = android.graphics.BitmapFactory.decodeStream(is); is.close();
                } else photo = android.graphics.BitmapFactory.decodeFile(path);
            } catch (Throwable t) { photo = null; }
        }
        if (photo == null) return false;
        int rot = bundled ? 0 : Prefs.i(getContext(), "car_rot", 0);
        boolean side = rot == 90 || rot == 270;
        float iw = side ? photo.getHeight() : photo.getWidth();
        float ih = side ? photo.getWidth() : photo.getHeight();
        float boxW = CW * 1.15f, boxH = CH;
        float sc = Math.min(boxW / iw, boxH / ih);
        float cx = L + CW / 2, cy = T + CH / 2;
        c.save();
        c.translate(cx, cy);
        c.rotate(rot);
        float dw = photo.getWidth() * sc, dh = photo.getHeight() * sc;
        if (bundled) { dw = boxW; dh = boxH; }   // η φωτογραφία είναι οπτικά πλατιά: τη συμπιέζουμε στις πραγματικές αναλογίες
        r.set(-dw / 2, -dh / 2, dw / 2, dh / 2);
        c.drawBitmap(photo, null, r, bmp);
        c.restore();
        return true;
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2, int col, float wf) {
        body.setColor(col);
        body.setStrokeWidth(Math.max(1f, CW * wf));
        c.drawLine(X(x1), Y(y1), X(x2), Y(y2), body);
    }

    private static final float[] BODY_PTS = {0.06f, 0f, 0.94f, 0f, 0.99f, 0.03f, 1f, 0.10f, 1f, 0.93f, 0.98f, 0.985f,
            0.92f, 1f, 0.08f, 1f, 0.02f, 0.985f, 0f, 0.93f, 0f, 0.10f, 0.01f, 0.03f};

    // ---- σχέδιο με γραμμές (στο ύφος blueprint)
    private final Path pth = new Path();
    private boolean mir = false;
    private float mx(float x) { return X(mir ? 1f - x : x); }
    private void M(float x, float y) { pth.moveTo(mx(x), Y(y)); }
    private void Ln(float x, float y) { pth.lineTo(mx(x), Y(y)); }
    private void Q(float x1, float y1, float x2, float y2) { pth.quadTo(mx(x1), Y(y1), mx(x2), Y(y2)); }
    private void Cb(float x1, float y1, float x2, float y2, float x3, float y3) { pth.cubicTo(mx(x1), Y(y1), mx(x2), Y(y2), mx(x3), Y(y3)); }

    private void stroke(Canvas c, int col, float wf) {
        body.setColor(col);
        body.setStrokeWidth(Math.max(1f, CW * wf));
        c.drawPath(pth, body);
    }

    private void fillPath(Canvas c, int col) {
        fill.setColor(col);
        c.drawPath(pth, fill);
    }

    private void drawYetiLines(Canvas c) {
        int LINE = 0xFFC8CDD4, THIN = 0xFF969CA6, BODYF = 0xFF1E2025, GLASSF = 0xFF141E2A, ROOFF = 0xFF16171B,
                FOOT = 0xFF3C3F46, TAIL = 0xFFDC3C3C;
        body.setStrokeCap(Paint.Cap.ROUND);
        body.setStrokeJoin(Paint.Join.ROUND);
        mir = false;
        // περίγραμμα αμαξώματος
        pth.reset();
        M(0.5f, 0f); Cb(0.78f, 0f, 0.94f, 0.015f, 0.965f, 0.075f); Ln(0.975f, 0.15f); Q(1.03f, 0.22f, 0.985f, 0.30f);
        Ln(0.975f, 0.70f); Q(1.03f, 0.78f, 0.985f, 0.86f); Ln(0.975f, 0.955f); Cb(0.96f, 0.995f, 0.78f, 1f, 0.5f, 1f);
        Cb(0.22f, 1f, 0.04f, 0.995f, 0.025f, 0.955f); Ln(0.015f, 0.86f); Q(-0.03f, 0.78f, 0.025f, 0.70f);
        Ln(0.015f, 0.30f); Q(-0.03f, 0.22f, 0.025f, 0.15f); Ln(0.035f, 0.075f); Cb(0.06f, 0.015f, 0.22f, 0f, 0.5f, 0f);
        pth.close();
        Path outline = new Path(pth);
        fillPath(c, BODYF);
        // παρμπρίζ
        pth.reset();
        M(0.14f, 0.285f); Q(0.5f, 0.245f, 0.86f, 0.285f); Ln(0.83f, 0.40f); Q(0.5f, 0.385f, 0.17f, 0.40f); pth.close();
        fillPath(c, GLASSF); stroke(c, LINE, 0.007f);
        // πλαϊνά τζάμια
        for (int k = 0; k < 2; k++) {
            mir = k == 1;
            pth.reset();
            M(0.09f, 0.33f); Ln(0.15f, 0.40f); Ln(0.15f, 0.86f); Ln(0.09f, 0.88f); Q(0.065f, 0.6f, 0.09f, 0.33f); pth.close();
            fillPath(c, GLASSF); stroke(c, THIN, 0.005f);
        }
        mir = false;
        // οροφή + ηλιοροφή
        r.set(X(0.17f), Y(0.40f), X(0.83f), Y(0.905f));
        fill.setColor(ROOFF); c.drawRoundRect(r, CW * 0.07f, CW * 0.07f, fill);
        body.setColor(LINE); body.setStrokeWidth(Math.max(1f, CW * 0.007f)); c.drawRoundRect(r, CW * 0.07f, CW * 0.07f, body);
        r.set(X(0.27f), Y(0.45f), X(0.73f), Y(0.70f));
        fill.setColor(GLASSF); c.drawRoundRect(r, CW * 0.04f, CW * 0.04f, fill);
        c.drawRoundRect(r, CW * 0.04f, CW * 0.04f, body);
        r.set(X(0.295f), Y(0.465f), X(0.705f), Y(0.685f));
        body.setColor(THIN); body.setStrokeWidth(Math.max(1f, CW * 0.005f)); c.drawRoundRect(r, CW * 0.03f, CW * 0.03f, body);
        // μπάρες οροφής με πόδια
        for (float x : new float[]{0.115f, 0.885f}) {
            body.setColor(LINE); body.setStrokeWidth(Math.max(1.5f, CW * 0.011f));
            c.drawLine(X(x), Y(0.41f), X(x), Y(0.90f), body);
            for (float y : new float[]{0.42f, 0.65f, 0.89f}) {
                r.set(X(x - 0.025f), Y(y - 0.012f), X(x + 0.025f), Y(y + 0.012f));
                fill.setColor(FOOT); c.drawRoundRect(r, CW * 0.01f, CW * 0.01f, fill);
                body.setStrokeWidth(Math.max(1f, CW * 0.005f)); c.drawRoundRect(r, CW * 0.01f, CW * 0.01f, body);
            }
        }
        // κεραία
        body.setColor(LINE); body.setStrokeWidth(Math.max(1f, CW * 0.007f));
        c.drawLine(X(0.5f), Y(0.83f), X(0.5f), Y(0.86f), body);
        body.setStrokeWidth(Math.max(1f, CW * 0.005f));
        c.drawOval(X(0.485f), Y(0.855f), X(0.515f), Y(0.87f), body);
        // αεροτομή και πίσω πόρτα
        pth.reset(); M(0.16f, 0.925f); Q(0.5f, 0.94f, 0.84f, 0.925f); stroke(c, LINE, 0.007f);
        pth.reset(); M(0.08f, 0.96f); Q(0.5f, 0.985f, 0.92f, 0.96f); stroke(c, THIN, 0.005f);
        // καπό: ακμή, νευρώσεις σε V
        pth.reset(); M(0.10f, 0.07f); Q(0.5f, 0.02f, 0.90f, 0.07f); stroke(c, THIN, 0.005f);
        pth.reset(); M(0.31f, 0.28f); Q(0.33f, 0.12f, 0.42f, 0.035f); stroke(c, LINE, 0.005f);
        pth.reset(); M(0.69f, 0.28f); Q(0.67f, 0.12f, 0.58f, 0.035f); stroke(c, LINE, 0.005f);
        pth.reset(); M(0.42f, 0.035f); Q(0.5f, 0.025f, 0.58f, 0.035f); stroke(c, THIN, 0.005f);
        for (int k = 0; k < 2; k++) {
            mir = k == 1;
            // φανάρια
            pth.reset(); M(0.06f, 0.06f); Q(0.12f, 0.02f, 0.27f, 0.02f); Ln(0.25f, 0.05f); Q(0.12f, 0.06f, 0.07f, 0.09f);
            stroke(c, LINE, 0.005f);
            // πίσω φανάρια
            pth.reset(); M(0.03f, 0.90f); Q(0.04f, 0.96f, 0.12f, 0.985f); stroke(c, TAIL, 0.011f);
            // καθρέπτες
            pth.reset(); M(0.06f, 0.30f); Q(-0.10f, 0.29f, -0.10f, 0.325f); Q(-0.09f, 0.345f, 0.06f, 0.34f); pth.close();
            fillPath(c, BODYF); stroke(c, LINE, 0.007f);
        }
        mir = false;
        // εξωτερικό περίγραμμα τελευταίο
        body.setColor(LINE);
        body.setStrokeWidth(Math.max(1.5f, CW * 0.009f));
        c.drawPath(outline, body);
    }

    /** Κάτοψη Skoda Yeti (facelift): μαύρες κολώνες Α, μαύρη οροφή με πανοραμικό τζάμι και μπάρες, κάθετη πίσω πόρτα. */
    private void drawYeti(Canvas c) {
        int BODY = 0xFF4E545E, EDGE = 0xFF828A96, ROOF = 0xFF101012, GLASS = 0xFF162230, REFL = 0xFF22384A,
                RAIL = 0xFFB0B6C0, LAMP = 0xFFE1E8EE, TAIL = 0xFFBE1E1E, BLACK = 0xFF0E0E0F, CREASE = 0xFF646B78;
        // σκιά
        fill.setColor(0x66000000);
        r.set(X(-0.03f), Y(0.01f), X(1.03f), Y(1.02f));
        c.drawRoundRect(r, CW * 0.18f, CW * 0.18f, fill);
        // μαύρα πλαστικά φτερά
        rr(c, -0.035f, 0.145f, 0.085f, 0.32f, 0.05f, BLACK);
        rr(c, 0.915f, 0.145f, 1.035f, 0.32f, 0.05f, BLACK);
        rr(c, -0.035f, 0.725f, 0.085f, 0.90f, 0.05f, BLACK);
        rr(c, 0.915f, 0.725f, 1.035f, 0.90f, 0.05f, BLACK);
        // αμάξωμα
        poly(c, BODY, BODY_PTS);
        // φωτοσκίαση στο κέντρο
        fill.setShader(new android.graphics.LinearGradient(X(0.1f), 0, X(0.9f), 0,
                new int[]{0x00FFFFFF, 0x1EFFFFFF, 0x00FFFFFF}, null, android.graphics.Shader.TileMode.CLAMP));
        poly(c, 0xFFFFFFFF, BODY_PTS);
        fill.setShader(null);
        body.setColor(EDGE);
        body.setStrokeWidth(Math.max(1f, CW * 0.012f));
        c.drawPath(p, body);
        // μάσκα, σήμα, φανάρια
        poly(c, 0xFF1C1E22, 0.32f, 0.008f, 0.68f, 0.008f, 0.65f, 0.045f, 0.35f, 0.045f);
        fill.setColor(0xFFBEC6CE);
        c.drawOval(X(0.475f), Y(0.014f), X(0.525f), Y(0.036f), fill);
        poly(c, LAMP, 0.05f, 0.03f, 0.30f, 0.012f, 0.31f, 0.04f, 0.08f, 0.06f);
        poly(c, LAMP, 0.95f, 0.03f, 0.70f, 0.012f, 0.69f, 0.04f, 0.92f, 0.06f);
        // καπό
        line(c, 0.30f, 0.06f, 0.35f, 0.255f, CREASE, 0.008f);
        line(c, 0.70f, 0.06f, 0.65f, 0.255f, CREASE, 0.008f);
        line(c, 0.03f, 0.065f, 0.97f, 0.065f, 0xFF3C414A, 0.006f);
        // καθρέπτες
        poly(c, BODY, 0f, 0.285f, -0.14f, 0.30f, -0.135f, 0.335f, 0f, 0.335f);
        poly(c, BODY, 1f, 0.285f, 1.14f, 0.30f, 1.135f, 0.335f, 1f, 0.335f);
        // παρμπρίζ με αντανάκλαση
        poly(c, GLASS, 0.13f, 0.258f, 0.87f, 0.258f, 0.925f, 0.375f, 0.075f, 0.375f);
        poly(c, REFL, 0.20f, 0.265f, 0.40f, 0.265f, 0.30f, 0.37f, 0.12f, 0.37f);
        // μαύρες κολώνες Α
        poly(c, BLACK, 0.075f, 0.375f, 0.13f, 0.258f, 0.10f, 0.258f, 0.045f, 0.38f);
        poly(c, BLACK, 0.925f, 0.375f, 0.87f, 0.258f, 0.90f, 0.258f, 0.955f, 0.38f);
        // πλαϊνά τζάμια
        poly(c, GLASS, 0.03f, 0.39f, 0.075f, 0.385f, 0.075f, 0.855f, 0.03f, 0.85f);
        poly(c, GLASS, 0.97f, 0.39f, 0.925f, 0.385f, 0.925f, 0.855f, 0.97f, 0.85f);
        // μαύρη οροφή + πανοραμικό τζάμι
        rr(c, 0.08f, 0.375f, 0.92f, 0.868f, 0.035f, ROOF);
        rr(c, 0.22f, 0.43f, 0.78f, 0.62f, 0.02f, 0xFF18202A);
        poly(c, 0xFF222C3A, 0.26f, 0.44f, 0.42f, 0.44f, 0.34f, 0.60f, 0.24f, 0.60f);
        // μπάρες οροφής με πόδια
        for (float x : new float[]{0.115f, 0.845f}) {
            rr(c, x, 0.395f, x + 0.04f, 0.85f, 0.02f, RAIL);
            rr(c, x - 0.005f, 0.39f, x + 0.045f, 0.41f, 0.01f, 0xFF28282C);
            rr(c, x - 0.005f, 0.835f, x + 0.045f, 0.855f, 0.01f, 0xFF28282C);
        }
        // αεροτομή, πίσω τζάμι, πίσω φανάρια σε σχήμα C
        rr(c, 0.09f, 0.862f, 0.91f, 0.882f, 0.01f, ROOF);
        rr(c, 0.13f, 0.884f, 0.87f, 0.935f, 0.015f, GLASS);
        poly(c, TAIL, 0.02f, 0.92f, 0.13f, 0.935f, 0.14f, 0.985f, 0.05f, 0.99f);
        poly(c, TAIL, 0.98f, 0.92f, 0.87f, 0.935f, 0.86f, 0.985f, 0.95f, 0.99f);
    }

    @Override protected void onDraw(Canvas c) {
        Context ctx = getContext();
        float w = getWidth(), h = getHeight();
        boolean spare = Prefs.b(ctx, Prefs.SPARE, true);
        float spareH = spare ? h * 0.17f : 0f;
        float ch = (h - spareH) * 0.88f;
        float cw = Math.min(w * 0.24f, ch * 0.435f);
        float cx = w / 2f, cy = (h - spareH) / 2f;
        body.setStrokeWidth(Math.max(1.5f, cw * 0.015f));
        CW = cw; CH = ch; L = cx - cw / 2; T = cy - ch / 2;
        if (!drawPhoto(c)) {
            if (Prefs.i(ctx, "car_style", 0) == 0) drawYetiLines(c); else drawYeti(c);
        }

        // τροχοί (χρώμα = κατάσταση)
        float tw = cw * 0.09f, th = ch * 0.12f;
        float[][] pos = {
                {X(-0.01f), Y(0.225f)},
                {X(1.01f), Y(0.225f)},
                {X(-0.01f), Y(0.78f)},
                {X(1.01f), Y(0.78f)}};

        float fBig = Math.min(w * (large ? 0.075f : 0.085f), h * (large ? 0.10f : 0.12f));
        big.setTextSize(fBig * txt * Ui.SCALE);
        small.setTextSize(fBig * 0.42f * lbl * Ui.SCALE);
        mid.setTextSize(fBig * 0.66f * txt * Ui.SCALE);
        mid.setShadowLayer(fBig * 0.05f, 0, 0, 0xAA000000);
        String u = Prefs.unitName(ctx);

        for (int i = 0; i < 4; i++) {
            int lv = TpmsState.level(ctx, i);
            int col = color(lv);
            tyre.setColor(col);
            float x = pos[i][0], y = pos[i][1];
            r.set(x - tw / 2, y - th / 2, x + tw / 2, y + th / 2);
            c.drawRoundRect(r, tw * 0.3f, tw * 0.3f, tyre);

            boolean left = (i % 2) == 0;
            float tx = left ? x - tw - cw * 0.12f - fBig * 0.15f : x + tw + cw * 0.12f + fBig * 0.15f;
            big.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
            small.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
            big.setColor(lv == TpmsState.LV_NONE ? Ui.DIM : (lv == TpmsState.LV_OK || lv == TpmsState.LV_STALE ? (numColor != 0 ? numColor : Ui.TXT) : col));
            TpmsState.Tyre t = TpmsState.T[i];
            String pv = Prefs.fmtPressure(ctx, Car.testing() ? Car.testFrac() * 689.5f : t.kpa);
            float gap = fBig * 0.12f;
            small.setColor(labColor != 0 ? labColor : Ui.SUB);
            float uw = small.measureText(u);
            // πίεση μεγάλη + μονάδα μικρή δίπλα της
            if (left) {
                c.drawText(u, tx, y + fBig * 0.15f, small);
                c.drawText(pv, tx - uw - gap, y + fBig * 0.15f, big);
            } else {
                c.drawText(pv, tx, y + fBig * 0.15f, big);
                float pw = big.measureText(pv);
                c.drawText(u, tx + pw + gap, y + fBig * 0.15f, small);
            }
            // θερμοκρασία σε μεγαλύτερα γράμματα στη δεύτερη γραμμή
            if (t.temp != Integer.MIN_VALUE) {
                mid.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
                mid.setColor(labColor != 0 ? labColor : Ui.SUB);
                c.drawText(t.temp + "°C", tx, y + fBig * 0.15f + mid.getTextSize() * 1.05f, mid);
            }
        }

        // ένδειξη σύνδεσης TPMS στη μέση του αυτοκινήτου
        {
            int worst = TpmsState.worst(ctx);
            int dc = !TpmsState.connected ? Ui.DIM : !TpmsState.receiving() ? Ui.WARN : worst == TpmsState.LV_ALARM ? Ui.ALARM : worst == TpmsState.LV_WARN ? Ui.WARN : Ui.OK;
            float dr = Math.max(Ui.dp(ctx, 5), fBig * 0.20f);
            dot.setColor(dc);
            dot.setStyle(TpmsState.receiving() ? Paint.Style.FILL : Paint.Style.STROKE);
            dot.setStrokeWidth(Math.max(2f, dr * 0.3f));
            if (TpmsState.receiving()) { dot.setShadowLayer(dr * 0.9f, 0, 0, dc); }
            else dot.clearShadowLayer();
            c.drawCircle(cx, cy, dr, dot);
            dot.clearShadowLayer();
        }

        if (spare) {
            int lv = TpmsState.level(ctx, TpmsState.SP);
            TpmsState.Tyre t = TpmsState.T[TpmsState.SP];
            String txtS = "" + Prefs.fmtPressure(ctx, Car.testing() ? Car.testFrac() * 689.5f : t.kpa) + " " + u
                    + (t.temp != Integer.MIN_VALUE ? "  ·  " + t.temp + "°C" : "");
            mid.setTextAlign(Paint.Align.CENTER);
            mid.setTextSize(fBig * 0.80f * txt * Ui.SCALE);
            float maxW = w * 0.96f, tw0 = mid.measureText(txtS);
            if (tw0 > maxW) mid.setTextSize(mid.getTextSize() * maxW / tw0);
            mid.setColor(lv == TpmsState.LV_ALARM ? Ui.ALARM : (numColor != 0 ? numColor : Ui.TXT));
            c.drawText(txtS, cx, h - spareH * 0.28f, mid);
        }
    }
}
