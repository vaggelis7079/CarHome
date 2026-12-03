package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Μικρά widgets που ζωγραφίζονται μόνα τους και κλιμακώνονται σε οποιοδήποτε μέγεθος. */
final class Tiles {
    private Tiles() {}

    static String fit(TextPaint p, String s, float w) {
        return TextUtils.ellipsize(s, p, w, TextUtils.TruncateAt.END).toString();
    }

    /** Μία τιμή: ετικέτα, μεγάλος αριθμός, μονάδα. Στυλ 0 = αριθμός, 1 = τόξο, 2 = μπάρα. */
    static class ValueView extends View {
        float txt = 1f, lbl = 1f;   // κλίμακα αριθμών / περιγραφών
        int numColor = 0, labColor = 0, tint = 0;  // 0 = προεπιλογή θέματος
        String key;
        String label;
        int style;
        private final TextPaint lab = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint val = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint un = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        ValueView(Context c, String key, String label, int style) {
            super(c);
            this.key = key; this.label = label; this.style = style;
            lab.setTypeface(Ui.MED);
            val.setTypeface(Ui.LIGHT);
            un.setTypeface(Ui.COND);
            Ui.shadow(lab, val, un);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeCap(Paint.Cap.ROUND);
        }

        /** Σύντομο όνομα κάτω από την τιμή. */
        static String shortName(String k, Car.Def d) {
            if ("soot_calc".equals(k)) return "αιθάλη";
            if ("soot_meas".equals(k)) return "αιθάλη μετρ.";
            if ("dist_regen".equals(k)) return "χιλιόμετρα";
            if ("dpf_in".equals(k)) return "θερμ. εισόδου";
            if ("dpf_out".equals(k)) return "θερμ. εξόδου";
            return d != null ? d.label : k;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            Car.Def d = Car.def(key);
            String title = label != null && label.length() > 0 ? label : (d != null ? d.label : key);
            if ("fuel_l".equals(key) && Double.isNaN(Car.get(key))) title = CarService.clusterStatus;
            String u = d != null ? d.unit : "";
            String v = Car.fmt(key);
            int lv = Car.level(key);
            int col = lv == 2 ? Ui.ALARM : lv == 1 ? Ui.WARN : (numColor != 0 ? numColor : Ui.TXT);
            float pad = Math.min(w, h) * 0.08f;
            float s = Ui.SCALE;

            if (style == 4) {
                // συμπαγής τιμή: μεγάλος αριθμός και από κάτω μία σύντομη ένδειξη
                String sl = label != null && label.length() > 0 ? label : shortName(key, d);
                float labS = Math.max(Math.min(h * 0.24f, w * 0.17f), Ui.dp(getContext(), 13)) * s * lbl;
                float vs = Math.min((h - pad * 2 - labS * 1.25f) * 0.92f, w * 0.40f) * s * txt;
                val.setTextSize(vs); un.setTextSize(vs * 0.42f * lbl);
                String us = u.length() > 0 ? u : "";
                float vw = val.measureText(v), uw = un.measureText(us);
                while (vw + uw > w - pad * 2 && vs > 8) {
                    vs *= 0.92f; val.setTextSize(vs); un.setTextSize(vs * 0.42f * lbl);
                    vw = val.measureText(v); uw = un.measureText(us);
                }
                float x0 = (w - vw - uw) / 2f;
                float base = pad + (h - pad * 2 - labS * 1.25f) / 2f + vs * 0.36f;
                val.setTextAlign(Paint.Align.LEFT); val.setColor(col);
                c.drawText(v, x0, base, val);
                un.setTextAlign(Paint.Align.LEFT); un.setColor((labColor != 0 ? labColor : Ui.SUB));
                c.drawText(us, x0 + vw + vs * 0.04f, base, un);
                lab.setTextAlign(Paint.Align.CENTER);
                lab.setColor((labColor != 0 ? labColor : Ui.SUB));
                lab.setTextSize(labS);
                c.drawText(fit(lab, sl, w - pad * 2), w / 2f, h - pad * 0.8f, lab);
                return;
            }

            if (style == 1 && d != null) {
                float size = Math.min(w, h * 1.15f) - pad * 2;
                float sw = size * 0.07f;
                float cx = w / 2, cy = h / 2 + size * 0.06f, rad = size / 2 - sw;
                r.set(cx - rad, cy - rad, cx + rad, cy + rad);
                arc.setStrokeWidth(sw);
                arc.setColor(Ui.LINE);
                c.drawArc(r, 135, 270, false, arc);
                double x = Car.get(key);
                if (!Double.isNaN(x) && Car.fresh(key)) {
                    float f = (float) Math.max(0, Math.min(1, (x - d.min) / (d.max - d.min)));
                    arc.setColor(lv == 0 ? Ui.ACCENT : col);
                    if (f > 0.003f) c.drawArc(r, 135, 270 * f, false, arc);
                }
                val.setTextAlign(Paint.Align.CENTER);
                val.setColor(col);
                val.setTextSize(size * 0.28f * s * txt);
                c.drawText(v, cx, cy + val.getTextSize() * 0.35f, val);
                un.setTextAlign(Paint.Align.CENTER);
                un.setColor((labColor != 0 ? labColor : Ui.SUB));
                un.setTextSize(size * 0.10f * s * lbl);
                c.drawText(u, cx, cy + size * 0.30f, un);
                lab.setTextAlign(Paint.Align.CENTER);
                lab.setColor((labColor != 0 ? labColor : Ui.SUB));
                lab.setTextSize(Math.min(size * 0.10f, h * 0.12f) * s * lbl);
                c.drawText(fit(lab, title, w - pad * 2), cx, h - pad * 0.6f, lab);
                return;
            }

            if (style == 3 || (style == 0 && w > h * 2.4f)) {
                // περιγραφή αριστερά στη μέση του ύψους, τιμή δεξιά στην ίδια γραμμή
                float vs2 = Math.min(h * 0.62f, w * 0.30f) * s * txt;
                val.setTextSize(vs2);
                un.setTextSize(vs2 * 0.60f * lbl);
                lab.setTextSize(Math.min(h * 0.40f, vs2 * 0.70f) * lbl);
                lab.setTextAlign(Paint.Align.LEFT);
                lab.setColor((labColor != 0 ? labColor : Ui.SUB));
                val.setTextAlign(Paint.Align.LEFT);
                val.setColor(col);
                un.setTextAlign(Paint.Align.LEFT);
                un.setColor((labColor != 0 ? labColor : Ui.SUB));
                String us = u.length() > 0 ? " " + u : "";
                float vw2 = val.measureText(v), uw2 = un.measureText(us);
                float cy = h / 2f;
                float vx = w - pad - vw2 - uw2;
                c.drawText(v, vx, cy + val.getTextSize() * 0.36f, val);
                c.drawText(us, vx + vw2, cy + val.getTextSize() * 0.36f, un);
                c.drawText(fit(lab, title.toUpperCase(new Locale("el")), Math.max(10, vx - pad * 2)), pad, cy + lab.getTextSize() * 0.36f, lab);
                return;
            }
            lab.setTextAlign(Paint.Align.LEFT);
            lab.setColor((labColor != 0 ? labColor : Ui.SUB));
            float lh = Math.max(Math.min(h * 0.34f, w * 0.20f), Ui.dp(getContext(), 18)) * s * lbl;
            lab.setTextSize(lh);
            c.drawText(fit(lab, title.toUpperCase(new Locale("el")), w - pad * 2), pad, pad + lh, lab);

            float area = h - pad * 2 - lh * 1.2f;
            val.setTextAlign(Paint.Align.LEFT);
            val.setColor(col);
            float vs = Math.min(area * 0.85f, w * 0.42f) * s * txt;
            val.setTextSize(vs);
            un.setTextSize(vs * 0.55f * lbl);
            float vw = val.measureText(v), uw = un.measureText(" " + u);
            while (vw + uw > w - pad * 2 && vs > 8) {
                vs *= 0.9f; val.setTextSize(vs); un.setTextSize(vs * 0.55f * lbl);
                vw = val.measureText(v); uw = un.measureText(" " + u);
            }
            float base = h - pad - (style == 2 ? h * 0.12f : 0);
            c.drawText(v, pad, base, val);
            un.setTextAlign(Paint.Align.LEFT);
            un.setColor((labColor != 0 ? labColor : Ui.SUB));
            c.drawText(" " + u, pad + vw, base, un);

            if (style == 2 && d != null) {
                double x = Car.get(key);
                float bh = Math.max(4, h * 0.06f);
                r.set(pad, h - pad * 0.7f - bh, w - pad, h - pad * 0.7f);
                arc.setStyle(Paint.Style.FILL);
                arc.setColor(Ui.LINE);
                c.drawRoundRect(r, bh / 2, bh / 2, arc);
                if (!Double.isNaN(x) && Car.fresh(key)) {
                    float f = (float) Math.max(0, Math.min(1, (x - d.min) / (d.max - d.min)));
                    arc.setColor(lv == 0 ? Ui.ACCENT : col);
                    r.right = r.left + (r.width()) * f;
                    c.drawRoundRect(r, bh / 2, bh / 2, arc);
                }
                arc.setStyle(Paint.Style.STROKE);
            }
        }
    }

    /** Μπάρα τιμής, οριζόντια ή κάθετη, με χρώματα από πράσινο σε κόκκινο κατά τα όρια της τιμής. */
    static class BarView extends View {
        float txt = 1f, lbl = 1f;   // κλίμακα αριθμών / περιγραφών
        int numColor = 0, labColor = 0, tint = 0;  // 0 = προεπιλογή θέματος
        String key, label;
        boolean vertical;
        boolean clean = false;   // μόνο ο αριθμός (ποσοστό) πάνω από τη μπάρα, χωρίς περιγραφές
        private final TextPaint lab = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint val = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final RectF f = new RectF();

        int dotColor = 0, titleColor = 0;

        BarView(Context c, String key, String label, boolean vertical) {
            super(c);
            this.key = key; this.label = label; this.vertical = vertical;
            lab.setTypeface(Ui.MED);
            val.setTypeface(Ui.LIGHT);
            Ui.shadow(lab, val);
            tick.setColor(0x66000000);
        }

        private float frac(Car.Def d, double x) {
            return (float) Math.max(0, Math.min(1, (x - d.min) / (d.max - d.min)));
        }

        private Shader shader(Car.Def d, float x0, float y0, float x1, float y1) {
            if (Float.isNaN(d.warn) || Float.isNaN(d.alarm) || d.low) {
                return new LinearGradient(x0, y0, x1, y1, Ui.ACCENT, Ui.ACCENT, Shader.TileMode.CLAMP);
            }
            float w = frac(d, d.warn), a = frac(d, d.alarm);
            return new LinearGradient(x0, y0, x1, y1,
                    new int[]{Ui.OK, Ui.OK, Ui.WARN, Ui.ALARM, Ui.ALARM},
                    new float[]{0f, Math.max(0.01f, w * 0.75f), w, Math.max(w + 0.01f, a), 1f}, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            Car.Def d = Car.def(key);
            if (d == null) return;
            String title = label != null && label.length() > 0 ? label : d.label;
            if ("fuel_l".equals(key) && Double.isNaN(Car.get(key))) title = CarService.clusterStatus;
            double x = Car.get(key);
            boolean ok = !Double.isNaN(x) && Car.fresh(key);
            String v = Car.fmt(key) + (d.unit.length() > 0 ? " " + d.unit : "");
            int lv = Car.level(key);
            int vcol = lv == 2 ? Ui.ALARM : lv == 1 ? Ui.WARN : (numColor != 0 ? numColor : Ui.TXT);
            float s = Ui.SCALE;
            float pad = Math.min(w, h) * 0.10f;
            track.setColor(Ui.LINE);
            String sub = null;
            if ("soot_pct".equals(key) && ok) {
                sub = Car.fmt("soot_calc") + " / " + Math.round(Prefs.regenG(getContext())) + " g";
            }

            if (!vertical) {
                float th = Math.max(h * 0.30f, Ui.dp(getContext(), 8));
                float ts = Math.min((h - th - pad * 2) * 0.80f, w * 0.07f) * s;
                ts = Math.max(ts, Ui.dp(getContext(), 9));
                lab.setTextSize(ts * lbl);
                val.setTextSize(ts * 1.15f * txt);
                lab.setColor(titleColor != 0 ? titleColor : (labColor != 0 ? labColor : Ui.SUB));
                val.setColor(vcol);
                lab.setTextAlign(Paint.Align.LEFT);
                val.setTextAlign(Paint.Align.RIGHT);
                float base = pad + ts;
                String right = v + (sub != null ? "   " + sub : "");
                float rw = val.measureText(right);
                float lx = pad;
                if (dotColor != 0) {
                    track.setColor(dotColor);
                    c.drawCircle(pad + ts * 0.35f, base - ts * 0.35f, ts * 0.32f, track);
                    track.setColor(Ui.LINE);
                    lx += ts * 0.95f;
                }
                c.drawText(fit(lab, title.toUpperCase(new Locale("el")), w - lx - pad * 2 - rw), lx, base, lab);
                c.drawText(right, w - pad, base, val);
                float top = Math.min(h - pad - th, base + ts * 0.45f);
                r.set(pad, top, w - pad, Math.min(h - pad * 0.5f, top + th));
                float rad = r.height() / 2;
                c.drawRoundRect(r, rad, rad, track);
                if (ok) {
                    float fr = frac(d, x);
                    fillP.setShader(shader(d, r.left, 0, r.right, 0));
                    f.set(r.left, r.top, r.left + Math.max(r.height(), r.width() * fr), r.bottom);
                    if (fr > 0.001f) c.drawRoundRect(f, rad, rad, fillP);
                }
                for (int i = 1; i < 4; i++) {
                    float tx = r.left + r.width() * i / 4f;
                    c.drawLine(tx, r.top + r.height() * 0.25f, tx, r.bottom - r.height() * 0.25f, tick);
                }
            } else {
                float ts = Math.min(w * 0.17f, h * 0.06f) * s;
                ts = Math.max(ts, Ui.dp(getContext(), 9));
                val.setTextSize(ts * (clean ? 1.9f : 1.25f) * txt);
                lab.setTextSize(ts * 0.85f * lbl);
                if (clean) sub = null;
                val.setTextAlign(Paint.Align.CENTER);
                lab.setTextAlign(Paint.Align.CENTER);
                val.setColor(vcol);
                lab.setColor((labColor != 0 ? labColor : Ui.SUB));
                c.drawText(fit(val, Car.fmt(key) + (d.unit.length() > 0 ? (d.unit.startsWith("°") ? d.unit : " " + d.unit) : ""), w - 4), w / 2, pad + val.getTextSize(), val);
                float bw = Math.min(w * 0.42f, Ui.dp(getContext(), 34));
                float top = pad + val.getTextSize() * 1.45f;
                float bottom = clean ? h - pad * 1.5f : h - pad - lab.getTextSize() * (sub != null ? 2.6f : 1.5f);
                r.set(w / 2 - bw / 2, top, w / 2 + bw / 2, Math.max(top + 4, bottom));
                float rad = r.width() / 2;
                c.drawRoundRect(r, rad, rad, track);
                if (ok) {
                    float fr = frac(d, x);
                    fillP.setShader(shader(d, 0, r.bottom, 0, r.top));
                    f.set(r.left, r.bottom - Math.max(r.width(), r.height() * fr), r.right, r.bottom);
                    if (fr > 0.001f) c.drawRoundRect(f, rad, rad, fillP);
                }
                for (int i = 1; i < 4; i++) {
                    float ty = r.bottom - r.height() * i / 4f;
                    c.drawLine(r.left + r.width() * 0.25f, ty, r.right - r.width() * 0.25f, ty, tick);
                }
                if (!clean) c.drawText(fit(lab, title, w - 4), w / 2, h - pad - (sub != null ? lab.getTextSize() * 1.2f : 0), lab);
                if (sub != null) c.drawText(fit(lab, sub, w - 4), w / 2, h - pad, lab);
            }
        }
    }

    /** Ώρα και ημερομηνία που γεμίζουν το πλαίσιο. */
    static class ClockView extends View {
        float txt = 1f, lbl = 1f;   // κλίμακα αριθμών / περιγραφών
        int numColor = 0, labColor = 0, tint = 0;  // 0 = προεπιλογή θέματος
        boolean showDate = true;
        private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint d = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Locale EL = new Locale("el", "GR");

        ClockView(Context c) {
            super(c);
            t.setTypeface(Ui.THIN);
            d.setTypeface(Ui.COND);
            Ui.shadow(t, d);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            Date now = new Date();
            String time = new SimpleDateFormat("HH:mm", EL).format(now);
            String ds = new SimpleDateFormat("EEEE d MMMM", EL).format(now);
            ds = ds.substring(0, 1).toUpperCase(EL) + ds.substring(1);
            float pad = h * 0.08f;
            boolean wide = w > h * 3.2f;
            t.setColor((numColor != 0 ? numColor : Ui.TXT));
            d.setColor((labColor != 0 ? labColor : Ui.SUB));
            if (wide && showDate) {
                float ts = h * 0.80f * txt;
                t.setTextSize(ts);
                float tw = t.measureText(time);
                if (tw > w * 0.55f) { ts *= w * 0.55f / tw; t.setTextSize(ts); tw = t.measureText(time); }
                c.drawText(time, pad, h / 2 + ts * 0.36f, t);
                d.setTextSize(Math.min(h * 0.30f, ts * 0.38f) * lbl);
                c.drawText(fit(d, ds, w - tw - pad * 3), pad * 2 + tw, h / 2 + ts * 0.36f, d);
            } else {
                float ts = h * (showDate ? 0.58f : 0.85f) * txt;
                t.setTextSize(ts);
                float tw = t.measureText(time);
                if (tw > w - pad * 2) { ts *= (w - pad * 2) / tw; t.setTextSize(ts); }
                t.setTextAlign(Paint.Align.CENTER);
                d.setTextAlign(Paint.Align.CENTER);
                c.drawText(time, w / 2, pad + ts * 0.86f, t);
                if (showDate) {
                    d.setTextSize(h * 0.18f * lbl);
                    c.drawText(fit(d, ds, w - pad * 2), w / 2, h - pad * 1.2f, d);
                }
                t.setTextAlign(Paint.Align.LEFT);
                d.setTextAlign(Paint.Align.LEFT);
            }
        }
    }

    /** Εικονίδιο εφαρμογής με δικό του μέγεθος (scale 0.3–1.0) και προαιρετική ετικέτα. */
    static class AppTile extends View {
        float txt = 1f, lbl = 1f;   // κλίμακα αριθμών / περιγραφών
        int numColor = 0, labColor = 0, tint = 0;  // 0 = προεπιλογή θέματος
        Drawable icon;
        String label = "";
        float scale = 0.75f;
        boolean showLabel = true;
        String glyph;  // για «Όλες», «Ρυθμίσεις»
        private final TextPaint lp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint gp = new TextPaint(Paint.ANTI_ALIAS_FLAG);

        AppTile(Context c) {
            super(c);
            lp.setTypeface(Ui.COND);
            lp.setTextAlign(Paint.Align.CENTER);
            gp.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float lh = showLabel && label.length() > 0 ? Math.min(h * 0.35f, Ui.dp(getContext(), 15) * Ui.SCALE * lbl) : 0;
            float avail = Math.min(w, h - lh * 1.4f);
            float sz = avail * scale;
            float cx = w / 2, cy = (h - lh * 1.4f) / 2 + 2;
            if (icon != null) {
                if (tint != 0) icon.setColorFilter(tint, android.graphics.PorterDuff.Mode.SRC_ATOP); else icon.clearColorFilter();
                icon.setBounds((int) (cx - sz / 2), (int) (cy - sz / 2), (int) (cx + sz / 2), (int) (cy + sz / 2));
                icon.draw(c);
            } else if (glyph != null) {
                gp.setColor(tint != 0 ? tint : (numColor != 0 ? numColor : Ui.TXT));
                gp.setTextSize(sz * 0.8f);
                c.drawText(glyph, cx, cy + gp.getTextSize() * 0.35f, gp);
            } else {
                gp.setColor(Ui.DIM);
                gp.setTextSize(sz * 0.8f);
                c.drawText("+", cx, cy + gp.getTextSize() * 0.35f, gp);
            }
            if (lh > 0) {
                lp.setColor(labColor != 0 ? labColor : Ui.TXT);
                lp.setTextSize(lh);
                lp.setShadowLayer(4, 0, 1, 0xFF000000);
                c.drawText(fit(lp, label, w - 4), cx, h - lh * 0.35f, lp);
            }
        }
    }
}
