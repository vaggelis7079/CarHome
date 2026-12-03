package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Εικονίδιο φλόγας (αναγέννηση DPF): αναμμένο όταν η αναγέννηση είναι ενεργή, αλλιώς σβηστό. */
public class FlameView extends View {
    public boolean on = false;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public FlameView(Context c) { super(c); }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h) * 0.86f, cx = w / 2f, top = (h - s) / 2f, bot = top + s;
        p.setStyle(Paint.Style.FILL);
        // εξωτερική φλόγα
        path.reset();
        path.moveTo(cx, top);
        path.cubicTo(cx + s * 0.10f, top + s * 0.30f, cx + s * 0.42f, top + s * 0.42f, cx + s * 0.38f, top + s * 0.70f);
        path.cubicTo(cx + s * 0.36f, bot - s * 0.02f, cx - s * 0.36f, bot - s * 0.02f, cx - s * 0.38f, top + s * 0.70f);
        path.cubicTo(cx - s * 0.42f, top + s * 0.48f, cx - s * 0.22f, top + s * 0.42f, cx - s * 0.12f, top + s * 0.22f);
        path.cubicTo(cx - s * 0.06f, top + s * 0.12f, cx - s * 0.02f, top + s * 0.06f, cx, top);
        path.close();
        p.setColor(on ? 0xFFFF2424 : 0xFF5A5B61);
        if (on) p.setShadowLayer(s * 0.22f, 0, 0, 0xCCFF2424); else p.clearShadowLayer();
        c.drawPath(path, p);
        // εσωτερική φλόγα
        path.reset();
        path.moveTo(cx, top + s * 0.50f);
        path.cubicTo(cx + s * 0.20f, top + s * 0.64f, cx + s * 0.22f, top + s * 0.84f, cx, bot - s * 0.08f);
        path.cubicTo(cx - s * 0.22f, top + s * 0.84f, cx - s * 0.20f, top + s * 0.64f, cx, top + s * 0.50f);
        path.close();
        p.clearShadowLayer();
        p.setColor(on ? 0xFFFFB3A6 : 0xFF3E3F44);
        c.drawPath(path, p);
    }
}
