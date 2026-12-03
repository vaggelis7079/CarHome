package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.widget.TextView;

/** Κουμπί player που ζωγραφίζει το σύμβολο (⏮ ▶ ⏸ ⏭ ◀◀ ▶▶) αντί για γραμματοσειρά — δεν «σπάει» σε καμία οθόνη. */
public class MediaIcon extends TextView {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public MediaIcon(Context c) { super(c); }

    @Override protected void onDraw(Canvas c) {
        String s = getText() != null ? getText().toString() : "";
        float w = getWidth(), h = getHeight();
        float sz = Math.min(w * 0.62f, h * 0.42f) * Math.max(0.7f, Math.min(1.6f, Ui.SCALE));
        float cx = w / 2f, cy = h / 2f;
        p.setColor(getCurrentTextColor());
        p.setStyle(Paint.Style.FILL);
        p.setShadowLayer(sz * 0.08f, 0, 0, 0xAA000000);
        float t = sz / 2f;            // μισό ύψος τριγώνου
        float bar = sz * 0.14f;
        switch (s) {
            case "⏸":
                c.drawRect(cx - t * 0.75f, cy - t, cx - t * 0.75f + bar * 1.6f, cy + t, p);
                c.drawRect(cx + t * 0.75f - bar * 1.6f, cy - t, cx + t * 0.75f, cy + t, p);
                break;
            case "⏮":
                c.drawRect(cx - t, cy - t, cx - t + bar, cy + t, p);
                tri(c, cx - t + bar, cx + t, cy, t, false);
                break;
            case "⏭":
                tri(c, cx - t, cx + t - bar, cy, t, true);
                c.drawRect(cx + t - bar, cy - t, cx + t, cy + t, p);
                break;
            case "◀◀":
                tri(c, cx - t * 1.1f, cx, cy, t * 0.8f, false);
                tri(c, cx, cx + t * 1.1f, cy, t * 0.8f, false);
                break;
            case "▶▶":
                tri(c, cx - t * 1.1f, cx, cy, t * 0.8f, true);
                tri(c, cx, cx + t * 1.1f, cy, t * 0.8f, true);
                break;
            default:   // ▶
                tri(c, cx - t * 0.75f, cx + t * 0.95f, cy, t, true);
        }
    }

    private void tri(Canvas c, float x0, float x1, float cy, float hh, boolean right) {
        path.reset();
        if (right) { path.moveTo(x0, cy - hh); path.lineTo(x1, cy); path.lineTo(x0, cy + hh); }
        else { path.moveTo(x1, cy - hh); path.lineTo(x0, cy); path.lineTo(x1, cy + hh); }
        path.close();
        c.drawPath(path, p);
    }
}
