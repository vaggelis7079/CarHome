package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Τετράγωνο μόνο με τις τιμές των ελαστικών (4 + εφεδρικό), χωρίς εικόνα αυτοκινήτου. */
public class TyreValuesView extends View {
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private static final String[] SHORT = {"ΕΜΠΡΟΣ ΑΡ.", "ΕΜΠΡΟΣ ΔΕΞ.", "ΠΙΣΩ ΑΡ.", "ΠΙΣΩ ΔΕΞ.", "ΕΦΕΔΡΙΚΟ"};

    public TyreValuesView(Context c) {
        super(c);
        big.setTypeface(Ui.MED);
        small.setTypeface(Ui.COND);
        big.setTextAlign(Paint.Align.CENTER);
        small.setTextAlign(Paint.Align.CENTER);
    }

    private static int color(int lv) {
        switch (lv) {
            case TpmsState.LV_ALARM: return Ui.ALARM;
            case TpmsState.LV_WARN: return Ui.WARN;
            case TpmsState.LV_OK: return Ui.OK;
            default: return Ui.DIM;
        }
    }

    @Override protected void onDraw(Canvas c) {
        Context ctx = getContext();
        boolean spare = Prefs.b(ctx, Prefs.SPARE, true);
        int rows = spare ? 3 : 2;
        float w = getWidth(), h = getHeight(), pad = Math.min(w, h) * 0.03f;
        float cw = (w - pad * 3) / 2f, ch = (h - pad * (rows + 1)) / rows;
        String u = Prefs.unitName(ctx);
        for (int i = 0; i < (spare ? 5 : 4); i++) {
            float x, y, bw = cw;
            if (i < 4) { x = pad + (i % 2) * (cw + pad); y = pad + (i / 2) * (ch + pad); }
            else { bw = cw; x = (w - cw) / 2f; y = pad + 2 * (ch + pad); }
            int lv = TpmsState.level(ctx, i);
            int col = color(lv);
            r.set(x, y, x + bw, y + ch);
            small.setColor(Ui.LINE);
            small.setStyle(Paint.Style.FILL);
            small.setAlpha(120);
            c.drawRoundRect(r, ch * 0.12f, ch * 0.12f, small);
            small.setAlpha(255);
            small.setStyle(Paint.Style.STROKE);
            small.setStrokeWidth(Math.max(2f, ch * 0.025f));
            small.setColor(lv == TpmsState.LV_ALARM || lv == TpmsState.LV_WARN || lv == TpmsState.LV_OK ? col : Ui.LINE);
            c.drawRoundRect(r, ch * 0.12f, ch * 0.12f, small);
            small.setStyle(Paint.Style.FILL);

            float cx = x + bw / 2f;
            small.setColor(Ui.SUB);
            small.setTextSize(ch * 0.15f);
            c.drawText(SHORT[i], cx, y + ch * 0.22f, small);

            TpmsState.Tyre t = TpmsState.T[i];
            String pv = Float.isNaN(t.kpa) ? "—" : Prefs.fmtPressure(ctx, Car.testing() ? Car.testFrac() * 689.5f : t.kpa);
            big.setTextSize(ch * 0.42f);
            big.setColor(lv == TpmsState.LV_NONE ? Ui.DIM : (lv == TpmsState.LV_OK || lv == TpmsState.LV_STALE ? Ui.TXT : col));
            float pw = big.measureText(pv);
            small.setTextSize(ch * 0.16f);
            small.setColor(Ui.SUB);
            float uw = small.measureText(u);
            float bx = cx - (uw + ch * 0.05f) / 2f;
            c.drawText(pv, bx, y + ch * 0.64f, big);
            c.drawText(u, bx + pw / 2f + uw / 2f + ch * 0.05f, y + ch * 0.64f, small);

            small.setTextSize(ch * 0.17f);
            small.setColor(t.temp != Integer.MIN_VALUE ? (lv == TpmsState.LV_ALARM ? col : Ui.SUB) : Ui.DIM);
            c.drawText(t.temp != Integer.MIN_VALUE ? t.temp + "°C" : "—", cx, y + ch * 0.88f, small);
        }
    }
}
