package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Widget διαδρομής με τιμές της επιλογής σου, στη σειρά που θέλεις, ως κείμενο, μπάρα ή κύκλος. */
public class TripView extends View {
    public static final String[] KEYS = {"km", "time", "avg", "max", "liters", "cost", "cons", "range", "tall", "tkm", "tl", "tcost", "tcons", "hist"};
    public static final String[] NAMES = {"Χιλιόμετρα", "Διάρκεια", "Μέση ταχύτητα", "Μέγιστη ταχύτητα", "Λίτρα", "Κόστος", "Κατανάλωση", "Αυτονομία (υπόλοιπα χιλιόμετρα)", "ΣΥΝΟΛΟ από γέμισμα (όλα μαζί)", "ΣΥΝΟΛΟ από γέμισμα: χιλιόμετρα", "ΣΥΝΟΛΟ από γέμισμα: λίτρα", "Από γέμισμα: κόστος", "Από γέμισμα: μ.ο. κατανάλωση", "Ιστορικό διαδρομών (μπάρες)"};
    public static final String[] STYLES = {"Κείμενο", "Μπάρα", "Κύκλος"};   // t, b, c
    public static final String DEFAULT = "km:t,avg:t,time:t,liters:t,cost:t,cons:t,tcost:t,tcons:t";

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private double[] t = {0, 0, 0, 0, 0, -1, 1, 0, 0};
    private double[] bars = new double[0];
    private double[] tk = {0, 0, 0, 0, 0};
    private String items = DEFAULT;
    private boolean head = true;

    public TripView(Context c) {
        super(c);
        setBackground(Ui.card(c, Ui.CARD, Ui.LINE, 14));
    }

    public TripView config(String items, boolean head) {
        this.items = (items == null || items.trim().length() == 0) ? DEFAULT : items;
        this.head = head;
        return this;
    }

    public static List<String[]> parse(String s) {
        List<String[]> out = new ArrayList<String[]>();
        if (s == null || s.trim().length() == 0) s = DEFAULT;
        for (String part : s.split(",")) {
            String[] kv = part.trim().split(":");
            if (kv[0].length() == 0 || idx(kv[0]) < 0) continue;
            out.add(new String[]{kv[0], kv.length > 1 ? kv[1] : "t"});
        }
        return out;
    }

    public static String join(List<String[]> l) {
        StringBuilder b = new StringBuilder();
        for (String[] x : l) { if (b.length() > 0) b.append(','); b.append(x[0]).append(':').append(x[1]); }
        return b.length() == 0 ? "-" : b.toString();   // "-" = κενό (όχι προεπιλογή)
    }

    public static int idx(String k) { for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(k)) return i; return -1; }
    public static int styleIdx(String s) { return "b".equals(s) ? 1 : "c".equals(s) ? 2 : 0; }
    public static String styleCode(int i) { return i == 1 ? "b" : i == 2 ? "c" : "t"; }

    public void update() {
        t = Trip.live(getContext());
        tk = Trip.tank(getContext());
        try {
            JSONArray a = new JSONArray(Prefs.s(getContext(), "trips", "[]"));
            int n = Math.min(10, a.length());
            double[] b = new double[n];
            for (int i = 0; i < n; i++) { JSONObject o = a.getJSONObject(n - 1 - i); b[i] = o.getDouble("km"); }
            bars = b;
        } catch (Throwable e) { bars = new double[0]; }
        invalidate();
    }

    private String val(String k) {
        if ("range".equals(k)) { double rg = Trip.range(getContext()); return rg >= 0 ? String.format(Locale.US, "%.0f χλμ", rg) : "—"; }
        if (k.startsWith("t") && !"time".equals(k)) {
            switch (k) {
                case "tall": return String.format(Locale.US, "%.0f χλμ · %.1f L · %.2f €", tk[0], tk[1], tk[2]);
                case "tkm": return String.format(Locale.US, "%.1f χλμ", tk[0]);
                case "tl": return String.format(Locale.US, "%.1f L", tk[1]);
                case "tcost": return String.format(Locale.US, "%.2f €", tk[2]);
                case "tcons": return tk[3] > 0 ? String.format(Locale.US, "%.1f L/100", tk[3]) : "—";
            }
        }
        boolean none = t[5] < 0;
        if (none) return "—";
        long m = (long) (t[1] / 60000);
        switch (k) {
            case "km": return String.format(Locale.US, "%.1f χλμ", t[0]);
            case "time": return m >= 60 ? (m / 60) + "ω " + (m % 60) + "λ" : m + " λ";
            case "avg": return String.format(Locale.US, "%.0f χλμ/ώ", t[2]);
            case "max": return String.format(Locale.US, "%.0f χλμ/ώ", t[7]);
            case "liters": return t[6] > 0 ? "—" : String.format(Locale.US, "%.1f L", t[3]);
            case "cost": return t[6] > 0 ? "—" : String.format(Locale.US, "%.2f €", t[4]);
            case "cons": return t[8] > 0 ? String.format(Locale.US, "%.1f L/100", t[8]) : "—";
        }
        return "";
    }

    private double frac(String k) {
        double v = 0, mx = 1;
        switch (k) {
            case "km": v = t[0]; mx = 50; break;
            case "time": v = t[1] / 60000; mx = 120; break;
            case "avg": v = t[2]; mx = 130; break;
            case "max": v = t[7]; mx = 200; break;
            case "liters": v = t[3]; mx = 10; break;
            case "cost": v = t[4]; mx = 15; break;
            case "cons": v = t[8]; mx = 12; break;
            case "range": v = Math.max(0, Trip.range(getContext())); mx = 800; break;
            case "tall": case "tkm": v = tk[0]; mx = 800; break;
            case "tl": v = tk[1]; mx = 50; break;
            case "tcost": v = tk[2]; mx = 90; break;
            case "tcons": v = tk[3]; mx = 12; break;
        }
        return Math.max(0, Math.min(1, v / mx));
    }

    private float fit(String s, float size, float maxW, android.graphics.Typeface tf) {
        p.setTypeface(tf);
        p.setTextSize(size);
        float w = p.measureText(s);
        return w > maxW ? size * maxW / w : size;
    }

    private void text(Canvas c, String s, float x, float y, float size, float maxW, android.graphics.Typeface tf, int col, Paint.Align al) {
        size = fit(s, size, maxW, tf);
        p.setTypeface(tf); p.setTextSize(size); p.setColor(col); p.setTextAlign(al);
        c.drawText(s, x, y, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        Context cx = getContext();
        float pad = Math.max(Ui.dp(cx, 8), h * 0.05f);
        float top = pad;
        if (head && h > Ui.dp(cx, 64)) {
            String hd = t[5] > 0 ? "ΤΡΕΧΟΥΣΑ ΔΙΑΔΡΟΜΗ" : t[5] == 0 ? "ΤΕΛΕΥΤΑΙΑ ΔΙΑΔΡΟΜΗ" : "ΔΙΑΔΡΟΜΗ";
            float hs = Math.min(Ui.dp(cx, 13), h * 0.11f);
            text(c, hd, pad, pad + hs, hs, w - 2 * pad, Ui.MED, Ui.ACCENT, Paint.Align.LEFT);
            top = pad + hs * 1.5f;
        }
        List<String[]> l = parse("-".equals(items) ? "" : items);
        if ("-".equals(items)) l.clear();
        int n = l.size();
        if (n == 0) { text(c, "Πάτα ⚙ για να βάλεις τιμές", w / 2, h / 2, Ui.dp(cx, 15), w - 2 * pad, Ui.COND, Ui.SUB, Paint.Align.CENTER); return; }
        float aw = w - 2 * pad, ah = h - top - pad;
        int cols = 1, rows = n;
        float best = -1;
        for (int cc = 1; cc <= n; cc++) {   // διάταξη με τα πιο «τετράγωνα» κελιά
            int rr = (n + cc - 1) / cc;
            float cwid = aw / cc, chei = ah / rr;
            float sc = Math.min(cwid / 1.8f, chei);
            if (sc > best) { best = sc; cols = cc; rows = rr; }
        }
        float cw = aw / cols, ch = ah / rows;
        float g = Ui.dp(cx, 16);
        for (int i = 0; i < n; i++) {
            int col = i % cols, row = i / cols;
            float x = pad + col * cw, y = top + row * ch;
            cell(c, l.get(i), x + g / 2, y + g / 2, cw - g, ch - g);
        }
    }

    private void cell(Canvas c, String[] it, float x, float y, float cw, float ch) {
        Context cx = getContext();
        String k = it[0];
        int ki = idx(k);
        String label = NAMES[ki];
        int st = styleIdx(it[1]);
        if ("hist".equals(k)) {
            float ls = Math.min(Ui.dp(cx, 13), ch * 0.2f);
            text(c, "χλμ ανά διαδρομή", x, y + ls, ls, cw, Ui.COND, Ui.SUB, Paint.Align.LEFT);
            if (bars.length == 0) return;
            double mx = 1; for (double v : bars) mx = Math.max(mx, v);
            int n = bars.length;
            float gap = Ui.dp(cx, 3), yb = y + ch, yt = y + ls * 1.5f;
            float bw = (cw - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                float bh = Math.max((float) (bars[i] / mx) * (yb - yt), Ui.dp(cx, 3));
                float bx = x + i * (bw + gap);
                r.set(bx, yb - bh, bx + bw, yb);
                p.setColor(i == n - 1 ? Ui.ACCENT : (Ui.ACCENT & 0x00FFFFFF) | 0x66000000);
                c.drawRoundRect(r, bw * 0.25f, bw * 0.25f, p);
            }
            return;
        }
        String v = val(k);
        if (st == 0) {
            float ls = Math.max(Ui.dp(cx, 14), Math.min(ch * 0.22f, Ui.dp(cx, 24)));
            float vs = Math.min(ch * 0.38f, Ui.dp(cx, 34));
            float tw = cw * 0.94f;
            ls = fit(label, ls, tw, Ui.COND);
            vs = fit(v, vs, tw, Ui.LIGHT);
            float tot = ls * 1.3f + vs;
            float y0 = y + Math.max(0, (ch - tot) / 2f);
            text(c, label, x, y0 + ls, ls, tw, Ui.COND, Ui.SUB, Paint.Align.LEFT);
            text(c, v, x, y0 + ls * 1.3f + vs * 0.88f, vs, tw, Ui.LIGHT, Ui.TXT, Paint.Align.LEFT);
        } else if (st == 1) {
            float ls = Math.min(ch * 0.38f, Ui.dp(cx, 16));
            text(c, label, x, y + ls, ls, cw * 0.55f, Ui.COND, Ui.SUB, Paint.Align.LEFT);
            text(c, v, x + cw, y + ls, ls * 1.15f, cw * 0.45f, Ui.MED, Ui.TXT, Paint.Align.RIGHT);
            float bh = Math.max(Ui.dp(cx, 8), Math.min(ch * 0.3f, Ui.dp(cx, 18)));
            float by = y + ch - bh;
            r.set(x, by, x + cw, by + bh);
            p.setColor(0x33FFFFFF);
            c.drawRoundRect(r, bh / 2, bh / 2, p);
            r.set(x, by, x + Math.max(bh, (float) (cw * frac(k))), by + bh);
            p.setColor(Ui.ACCENT);
            c.drawRoundRect(r, bh / 2, bh / 2, p);
        } else {
            float ls = Math.min(ch * 0.18f, Ui.dp(cx, 12));
            float d = Math.min(cw, ch - ls * 1.5f);
            float cxm = x + cw / 2, cym = y + d / 2;
            float sw = Math.max(Ui.dp(cx, 5), d * 0.1f);
            r.set(cxm - d / 2 + sw / 2, cym - d / 2 + sw / 2, cxm + d / 2 - sw / 2, cym + d / 2 - sw / 2);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(sw); p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0x33FFFFFF);
            c.drawArc(r, 135, 270, false, p);
            p.setColor(Ui.ACCENT);
            float sweep = (float) (270 * frac(k));
            if (sweep > 1) c.drawArc(r, 135, sweep, false, p);
            p.setStyle(Paint.Style.FILL);
            String[] parts = v.split(" ", 2);
            String big = v.startsWith("≈ ") ? v.substring(2).split(" ")[0] : parts[0];
            text(c, big, cxm, cym + d * 0.12f, d * 0.3f, d - sw * 3, Ui.MED, Ui.TXT, Paint.Align.CENTER);
            text(c, label, cxm, y + ch - ls * 0.2f, ls, cw, Ui.COND, Ui.SUB, Paint.Align.CENTER);
        }
    }
}
