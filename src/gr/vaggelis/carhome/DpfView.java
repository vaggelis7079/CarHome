package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Κάθετο φίλτρο σωματιδίων (DPF): το σώμα αλλάζει χρώμα με τη θερμοκρασία (γκρι → κεχριμπαρί → πορτοκαλί → κόκκινο),
 * η αιθάλη γεμίζει από κάτω προς τα πάνω, και όταν γίνεται αναγέννηση ανάβει.
 */
public class DpfView extends View {
    public boolean regen = false;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF r = new RectF();

    private static Bitmap photo, mask;
    private static float mcx = 0.5f, mcy = 0.3f;
    private static boolean tried = false;
    private final Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    public DpfView(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        if (!tried) {
            tried = true;
            try {
                java.io.InputStream a = c.getAssets().open("dpf_photo.png");
                photo = BitmapFactory.decodeStream(a); a.close();
                java.io.InputStream b = c.getAssets().open("dpf_mask.png");
                mask = BitmapFactory.decodeStream(b); b.close();
                // κέντρο του κεραμικού (για να γράφεται εκεί η θερμοκρασία)
                long sx = 0, sy = 0, n = 0;
                for (int y = 0; y < mask.getHeight(); y += 2) for (int x = 0; x < mask.getWidth(); x += 2)
                    if ((mask.getPixel(x, y) >>> 24) > 128) { sx += x; sy += y; n++; }
                if (n > 0) { mcx = sx / (float) n / mask.getWidth(); mcy = sy / (float) n / mask.getHeight(); }
            } catch (Throwable t) { photo = null; mask = null; }
        }
    }

    // ---- ρεαλιστική απόδοση: προϋπολογισμένα δεδομένα της φωτογραφίας
    private static int PW, PH;
    private static float[] pr, pg, pb, pa, pm, pl;
    private static Bitmap outBmp, haloBmp;
    private static int lastKey = -1;
    private static final float[][] LUT = new float[256][];
    private static final int PAD = 10, DS = 4;

    private static float cl(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }

    private static float[] glow(float x) {
        float[][] c = {{0, 0, 0}, {.30f, .03f, .01f}, {.70f, .10f, .03f}, {.95f, .22f, .05f}, {1f, .38f, .10f}};
        float[] t = {0f, .3f, .6f, .85f, 1f};
        for (int i = 0; i < 4; i++) if (x <= t[i + 1]) {
            float k = (x - t[i]) / (t[i + 1] - t[i]);
            return new float[]{c[i][0] + (c[i + 1][0] - c[i][0]) * k, c[i][1] + (c[i + 1][1] - c[i][1]) * k, c[i][2] + (c[i + 1][2] - c[i][2]) * k};
        }
        return c[4];
    }

    private static void prep() {
        PW = photo.getWidth(); PH = photo.getHeight();
        Bitmap mk = mask.getWidth() == PW && mask.getHeight() == PH ? mask : Bitmap.createScaledBitmap(mask, PW, PH, true);
        int n = PW * PH;
        int[] px = new int[n], mx = new int[n];
        photo.getPixels(px, 0, PW, 0, 0, PW, PH);
        mk.getPixels(mx, 0, PW, 0, 0, PW, PH);
        pr = new float[n]; pg = new float[n]; pb = new float[n]; pa = new float[n]; pm = new float[n]; pl = new float[n];
        for (int i = 0; i < n; i++) {
            pr[i] = (px[i] >> 16 & 255) / 255f; pg[i] = (px[i] >> 8 & 255) / 255f; pb[i] = (px[i] & 255) / 255f;
            pa[i] = (px[i] >>> 24) / 255f; pm[i] = (mx[i] >>> 24) / 255f;
            pl[i] = .299f * pr[i] + .587f * pg[i] + .114f * pb[i];
        }
        for (int i = 0; i < 256; i++) LUT[i] = glow(i / 255f);
        outBmp = Bitmap.createBitmap(PW, PH, Bitmap.Config.ARGB_8888);
        haloBmp = Bitmap.createBitmap(PW / DS + PAD * 2, PH / DS + PAD * 2, Bitmap.Config.ARGB_8888);
    }

    private static void box(float[] src, float[] dst, int w, int h, int rad) {
        float[] tmp = new float[w * h];
        for (int y = 0; y < h; y++) {
            float acc = 0; int cnt = 0;
            for (int x = -rad; x <= rad; x++) if (x >= 0 && x < w) { acc += src[y * w + x]; cnt++; }
            for (int x = 0; x < w; x++) {
                tmp[y * w + x] = acc / (2 * rad + 1);
                int xo = x - rad, xi = x + rad + 1;
                if (xo >= 0) acc -= src[y * w + xo];
                if (xi < w) acc += src[y * w + xi];
            }
        }
        for (int x = 0; x < w; x++) {
            float acc = 0;
            for (int y = -rad; y <= rad; y++) if (y >= 0 && y < h) acc += tmp[y * w + x];
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = acc / (2 * rad + 1);
                int yo = y - rad, yi = y + rad + 1;
                if (yo >= 0) acc -= tmp[yo * w + x];
                if (yi < h) acc += tmp[yi * w + x];
            }
        }
    }

    private static void renderPhoto(float soot, float heat) {
        int n = PW * PH;
        int[] out = new int[n];
        float[] bright = new float[n];
        float sg = (float) Math.pow(soot, 0.75);
        for (int y = 0; y < PH; y++) {
            float yy = y / (float) (PH - 1);
            float grad = cl(sg * 1.15f - cl(1f - yy * 2.2f, 0, 1) * 0.25f * (1f - soot) + (1f - cl(yy * 2f, 0, 1)) * 0.15f * soot, 0, 1);
            float g = cl(heat * (0.85f + 0.3f * yy), 0, 1);
            float[] gc = LUT[(int) (g * 255)];
            for (int x = 0; x < PW; x++) {
                int i = y * PW + x;
                float a = pa[i];
                if (a < 0.004f) { out[i] = 0; continue; }
                float r = pr[i], gr = pg[i], b = pb[i], m = pm[i], lum = pl[i];
                float tex = cl(lum * 1.9f, 0, 1.4f);
                float k1 = .45f + .75f * tex, k2 = .6f + 1.2f * tex;
                float cr = (.86f * k1) * (1 - grad) + (.045f * k2) * grad;
                float cg = (.80f * k1) * (1 - grad) + (.040f * k2) * grad;
                float cb = (.64f * k1) * (1 - grad) + (.037f * k2) * grad;
                r = r * (1 - m) + cr * m; gr = gr * (1 - m) + cg * m; b = b * (1 - m) + cb * m;
                if (heat > 0.01f) {
                    float hl = cl(lum * 1.25f, 0, 1);
                    float kk = (1 - heat * .45f), ka = .35f + .55f * hl, ki = .8f + .3f * hl;
                    float mr = r * kk + gc[0] * ka, mg = gr * .62f * kk + gc[1] * ka, mb = b * .55f * kk + gc[2] * ka;
                    float ir = r * .45f + gc[0] * ki, ig = gr * .45f + gc[1] * ki, ib = b * .45f + gc[2] * ki;
                    r = mr * (1 - m) + ir * m; gr = mg * (1 - m) + ig * m; b = mb * (1 - m) + ib * m;
                }
                r = cl(r, 0, 1); gr = cl(gr, 0, 1); b = cl(b, 0, 1);
                bright[i] = cl((r + gr + b) / 3f - 0.55f, 0, 1) * a;
                out[i] = ((int) (a * 255) << 24) | ((int) (r * 255) << 16) | ((int) (gr * 255) << 8) | (int) (b * 255);
            }
        }
        outBmp.setPixels(out, 0, PW, 0, 0, PW, PH);
        // λάμψη (bloom + φωτοστέφανο) σε μικρή ανάλυση
        int sw = PW / DS, sh = PH / DS, HW = sw + PAD * 2, HH = sh + PAD * 2;
        float[] sb = new float[HW * HH], sa = new float[HW * HH];
        for (int y = 0; y < sh; y++) for (int x = 0; x < sw; x++) {
            float bs = 0, as = 0;
            for (int dy = 0; dy < DS; dy++) for (int dx = 0; dx < DS; dx++) { int i = (y * DS + dy) * PW + x * DS + dx; bs += bright[i]; as += pa[i]; }
            sb[(y + PAD) * HW + x + PAD] = bs / (DS * DS);
            sa[(y + PAD) * HW + x + PAD] = as / (DS * DS);
        }
        float[] b1 = new float[HW * HH], b2 = new float[HW * HH], t1 = new float[HW * HH], hal = new float[HW * HH];
        box(sb, t1, HW, HH, 2); box(t1, b1, HW, HH, 2);
        box(sb, t1, HW, HH, 5); box(t1, b2, HW, HH, 5); box(b2, t1, HW, HH, 5); System.arraycopy(t1, 0, b2, 0, b2.length);
        box(sa, t1, HW, HH, 5); box(t1, hal, HW, HH, 5); box(hal, t1, HW, HH, 5); System.arraycopy(t1, 0, hal, 0, hal.length);
        int[] ho = new int[HW * HH];
        for (int i = 0; i < ho.length; i++) {
            float bl = (b1[i] * .5f + b2[i] * .8f) * heat, ha = hal[i] * heat * 1.1f;
            float r = cl(bl * 1f + ha * .55f, 0, 1), g = cl(bl * .5f + ha * .12f, 0, 1), b = cl(bl * .3f + ha * .04f, 0, 1);
            ho[i] = 0xFF000000 | ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
        }
        haloBmp.setPixels(ho, 0, HW, 0, 0, HW, HH);
    }

    /** Ρεαλιστικό φίλτρο: το κεραμικό μαυρίζει με την αιθάλη και όλο το φίλτρο πυρακτώνεται με τη θερμοκρασία. */
    private boolean drawPhoto(Canvas c, float soot, float heat, double t) {
        if (photo == null || mask == null) return false;
        if (pr == null) { try { prep(); } catch (Throwable e) { photo = null; return false; } }
        int key = Math.round(soot * 40f) * 64 + Math.round(heat * 40f);
        if (key != lastKey) { lastKey = key; renderPhoto(Math.round(soot * 40f) / 40f, Math.round(heat * 40f) / 40f); }
        float w = getWidth(), h = getHeight();
        float sc = Math.min(w / PW, h / PH) * 0.94f;
        float dw = PW * sc, dh = PH * sc;
        r.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f);
        if (heat > 0.01f) {
            float pad = PAD * DS * sc;
            RectF hr = new RectF(r.left - pad, r.top - pad, r.right + pad, r.bottom + pad);
            bp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            bp.setAlpha(regen ? 255 : 220);
            c.drawBitmap(haloBmp, null, hr, bp);
            bp.setXfermode(null);
            bp.setAlpha(255);
        }
        c.drawBitmap(outBmp, null, r, bp);
        if (!Double.isNaN(t)) {
            p.setTypeface(Ui.MED);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(dw * 0.26f * Ui.SCALE);
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(5f, 0, 0, 0xFF000000);
            c.drawText(Math.round(t) + "°", r.left + dw * mcx, r.top + dh * mcy + p.getTextSize() * 0.35f, p);
            p.clearShadowLayer();
        }
        return true;
    }

    private static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255, br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    /** Θερμοκρασία → χρώμα. */
    static int tempColor(double t) {
        if (Double.isNaN(t)) return 0xFF6C7380;
        if (t < 150) return mix(0xFF6C7380, 0xFF8A8F99, (float) (t / 150));
        if (t < 350) return mix(0xFF8A8F99, 0xFFFFB340, (float) ((t - 150) / 200));
        if (t < 550) return mix(0xFFFFB340, 0xFFFF7A1A, (float) ((t - 350) / 200));
        return mix(0xFFFF7A1A, 0xFFFF2D2D, (float) ((t - 550) / 150));
    }

    private Shader hg(float x0, float x1, int[] cols, float[] pos) {
        return new LinearGradient(x0, 0, x1, 0, cols, pos, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        double tin = Car.age("dpf_in") < 20000 ? Car.get("dpf_in") : Double.NaN;
        double tout = Car.age("dpf_out") < 20000 ? Car.get("dpf_out") : Double.NaN;
        double t = Double.isNaN(tin) ? tout : (Double.isNaN(tout) ? tin : Math.max(tin, tout));
        double sp = Car.get("soot_pct");
        boolean has = !Double.isNaN(sp) && Car.fresh("soot_calc");
        float soot = has ? (float) Math.max(0, Math.min(1, sp / 100.0)) : 0f;
        float heat = Double.isNaN(t) ? 0f : (float) Math.max(0, Math.min(1, (t - 150) / 550.0));   // 150 → 700 °C

        if (drawPhoto(c, soot, heat, t)) return;

        float cx = w / 2f;
        float bw = Math.min(w * 0.80f, h * 0.50f), pw = bw * 0.38f;
        float bt = h * 0.31f, bb = h * 0.69f, ery = bw * 0.16f * 0.5f;
        float ct = h * 0.15f, cb = h * 0.85f, pTop = h * 0.03f, pBot = h * 0.97f, pe = pw * 0.16f * 0.5f;

        int dark = mix(0xFF4A4E56, 0xFFB01212, heat);
        int mid = mix(0xFFAAAFB9, 0xFFFF2A2A, heat);
        int hi = mix(0xFFF5F7FA, 0xFFFF8E86, heat);
        Shader steel = hg(cx - bw / 2, cx + bw / 2, new int[]{dark, mid, hi, mid, dark, 0xFF2E3138}, new float[]{0f, 0.16f, 0.30f, 0.55f, 0.88f, 1f});
        Shader steelP = hg(cx - pw / 2, cx + pw / 2, new int[]{dark, hi, mid, dark}, new float[]{0f, 0.3f, 0.65f, 1f});

        final float tilt = -20f, sc = 0.88f;
        c.save();
        c.translate(cx, h / 2f);
        c.rotate(tilt);
        c.scale(sc, sc);
        c.translate(-cx, -h / 2f);
        p.setStyle(Paint.Style.FILL);
        // λάμψη θερμότητας γύρω από το σώμα
        if (heat > 0.12f) p.setShadowLayer(bw * (0.12f + 0.38f * heat) * (regen ? 1.3f : 1f), 0, 0, ((int) (heat * 200) << 24) | 0xFF3010);
        // κύριο σώμα
        p.setShader(steel);
        c.drawRect(cx - bw / 2, bt, cx + bw / 2, bb, p);
        p.clearShadowLayer();
        r.set(cx - bw / 2, bt - ery, cx + bw / 2, bt + ery); c.drawOval(r, p);
        r.set(cx - bw / 2, bb - ery, cx + bw / 2, bb + ery); c.drawOval(r, p);
        // πάνω κώνος
        clip.reset();
        clip.moveTo(cx - pw / 2, ct); clip.lineTo(cx + pw / 2, ct); clip.lineTo(cx + bw / 2, bt); clip.lineTo(cx - bw / 2, bt); clip.close();
        c.drawPath(clip, p);
        // κάτω κώνος
        clip.reset();
        clip.moveTo(cx - bw / 2, bb); clip.lineTo(cx + bw / 2, bb); clip.lineTo(cx + pw / 2, cb); clip.lineTo(cx - pw / 2, cb); clip.close();
        c.drawPath(clip, p);
        // σωλήνες
        p.setShader(steelP);
        c.drawRect(cx - pw / 2, pTop, cx + pw / 2, ct + 1, p);
        r.set(cx - pw / 2, pTop - pe, cx + pw / 2, pTop + pe); c.drawOval(r, p);
        c.drawRect(cx - pw / 2, cb - 1, cx + pw / 2, pBot, p);
        r.set(cx - pw / 2, pBot - pe, cx + pw / 2, pBot + pe); c.drawOval(r, p);
        p.setShader(null);
        // στόμια (σκούρο εσωτερικό)
        p.setColor(0xFF0E0E10);
        r.set(cx - pw * 0.41f, pTop - pe * 0.8f, cx + pw * 0.41f, pTop + pe * 0.8f); c.drawOval(r, p);
        r.set(cx - pw * 0.41f, pBot - pe * 0.8f, cx + pw * 0.41f, pBot + pe * 0.8f); c.drawOval(r, p);
        // αισθητήρας θερμοκρασίας στον κώνο
        p.setColor(mix(0xFF787D87, 0xFFDC6E46, heat * 0.5f));
        r.set(cx + pw * 0.62f, h * 0.19f, cx + pw * 0.80f, h * 0.235f);
        c.drawRoundRect(r, 4f, 4f, p);

        // ---- παράθυρο: κεραμικό εσωτερικό. Μπεζ → μαύρο με την αιθάλη, κοκκινίζει με τη θερμοκρασία
        RectF win = new RectF(cx - bw * 0.36f, bt + (bb - bt) * 0.10f, cx + bw * 0.36f, bb - (bb - bt) * 0.10f);
        float wr = win.width() * 0.22f;
        p.setColor(0xFF464A52);
        c.drawRoundRect(win.left - 4, win.top - 4, win.right + 4, win.bottom + 4, wr + 3, wr + 3, p);
        clip.reset();
        clip.addRoundRect(win, wr, wr, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        int ceramic = mix(0xFFDED4B6, 0xFF0E0C0B, soot);
        p.setColor(ceramic);
        c.drawRect(win, p);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Math.max(1f, bw * 0.012f));
        line.setColor(soot > 0.6f ? 0x38FFFFFF : 0x40403020);
        float step = win.width() / 8f;
        for (float x = win.left + step; x < win.right; x += step) c.drawLine(x, win.top, x, win.bottom, line);
        for (float y = win.top + step; y < win.bottom; y += step) c.drawLine(win.left, y, win.right, y, line);
        // κυλινδρική σκίαση
        p.setShader(hg(win.left, win.right, new int[]{0x66000000, 0x00000000, 0x00000000, 0x77000000}, new float[]{0f, 0.35f, 0.65f, 1f}));
        c.drawRect(win, p);
        // ζέστη: κοκκίνισμα (η αιθάλη φαίνεται ακόμα από κάτω)
        if (heat > 0.01f) {
            int hot = mix(mix(0xFFFF9A2E, 0xFFFF1E1E, heat), 0xFF6A0A0A, soot * 0.45f);
            int a1 = (int) (Math.min(1f, heat * 1.15f) * 0.85f * 255);
            p.setShader(new LinearGradient(0, win.top, 0, win.bottom, (a1 << 24) | (hot & 0xFFFFFF), ((int) (a1 * 0.75f) << 24) | (hot & 0xFFFFFF), Shader.TileMode.CLAMP));
            c.drawRect(win, p);
        }
        p.setShader(null);
        c.restore();

        // πράσινα βέλη ροής καυσαερίων (όταν υπάρχουν δεδομένα)
        boolean flow = Car.age("dpf_in") < 20000 || Car.age("dpf_out") < 20000;
        if (flow) {
            p.setColor(0xFF22D13A);
            p.setStyle(Paint.Style.FILL);
            float ax = cx - win.width() * 0.22f;
            for (int i = 0; i < 3; i++) {
                float ay = win.top + win.height() * (0.12f + 0.30f * i);
                float aw = win.width() * 0.10f, ah = win.height() * 0.12f;
                clip.reset();
                float xx = ax + i * win.width() * 0.22f;
                clip.moveTo(xx - aw, ay); clip.lineTo(xx + aw, ay); clip.lineTo(xx + aw, ay + ah * 0.55f);
                clip.lineTo(xx + aw * 1.8f, ay + ah * 0.55f); clip.lineTo(xx, ay + ah * 1.6f); clip.lineTo(xx - aw * 1.8f, ay + ah * 0.55f);
                clip.lineTo(xx - aw, ay + ah * 0.55f); clip.close();
                c.drawPath(clip, p);
            }
            for (int k = 0; k < 2; k++) {
                float ay = k == 0 ? h * 0.075f : h * 0.875f, aw = pw * 0.14f, ah = h * 0.05f;
                clip.reset();
                clip.moveTo(cx - aw, ay); clip.lineTo(cx + aw, ay); clip.lineTo(cx + aw, ay + ah * 0.5f);
                clip.lineTo(cx + aw * 1.9f, ay + ah * 0.5f); clip.lineTo(cx, ay + ah * 1.5f); clip.lineTo(cx - aw * 1.9f, ay + ah * 0.5f);
                clip.lineTo(cx - aw, ay + ah * 0.5f); clip.close();
                c.drawPath(clip, p);
            }
        }
        c.restore();

        // θερμοκρασία πάνω στο παράθυρο (όρθια)
        if (!Double.isNaN(t)) {
            double ang = Math.toRadians(tilt);
            float dx = 0f, dy = win.centerY() - h / 2f;
            float tx = cx + sc * (float) (dx * Math.cos(ang) - dy * Math.sin(ang));
            float ty = h / 2f + sc * (float) (dx * Math.sin(ang) + dy * Math.cos(ang));
            p.setTypeface(Ui.MED);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(win.width() * 0.34f * sc * Ui.SCALE);
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(5f, 0, 0, 0xFF000000);
            c.drawText(Math.round(t) + "°", tx, ty + p.getTextSize() * 0.35f, p);
            p.clearShadowLayer();
        }
    }
}
