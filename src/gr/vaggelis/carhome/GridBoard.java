package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

/**
 * Ελεύθερο πλέγμα (COLS x ROWS). Κάθε παιδί έχει tag ένα Widgets.Spec.
 * Παρατεταμένο πάτημα οπουδήποτε → επεξεργασία. Στην επεξεργασία:
 * σύρσιμο = μετακίνηση, γωνία κάτω δεξιά = αλλαγή μεγέθους.
 */
public class GridBoard extends ViewGroup {

    public interface Host {
        void onEditRequest();
        void onSelect(Widgets.Spec s);
        void onChanged();
        void onSwipe(int dir);
    }

    // σελίδες
    public int pages = 1, page = 0;
    private boolean swipeArmed = false, noSwipe = false;
    private android.graphics.Paint hint;

    /** Τα παιδιά (λίστες, κουμπιά) δεν μπορούν να μπλοκάρουν το σύρσιμο σελίδας — εκτός από τον χάρτη. */
    @Override public void requestDisallowInterceptTouchEvent(boolean d) {
        if (noSwipe || editing) super.requestDisallowInterceptTouchEvent(d);
    }

    private final Host host;
    private float cw, ch;
    private final int gap;
    private boolean editing = false;
    private Widgets.Spec selected;

    private Bitmap bg;
    private int dim = 45;
    private final Paint bgPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dimPaint = new Paint();
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();

    // αφή
    private final int slop;
    private float downX, downY;
    private boolean longFired = false;
    private int mode = 0; // 0 τίποτα, 1 μετακίνηση, 2 μέγεθος
    private int sx, sy, sw, sh;
    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            longFired = true;
            View v = childAt(downX, downY);
            host.onEditRequest();
            if (editing && v != null) {
                Widgets.Spec s = (Widgets.Spec) v.getTag();
                select(s);
                mode = 1;            // συνέχεια κατευθείαν σε σύρσιμο
                sx = s.x; sy = s.y;
            }
            performHapticFeedback(0);
        }
    };

    public GridBoard(Context c, Host host) {
        super(c);
        this.host = host;
        gap = Ui.dp(c, 8);
        slop = ViewConfiguration.get(c).getScaledTouchSlop() * 2;
        setWillNotDraw(false);
        setClipChildren(true);
        dot.setColor(0x33FFFFFF);
        sel.setStyle(Paint.Style.STROKE);
        sel.setStrokeWidth(Ui.dp(c, 2));
        handle.setStyle(Paint.Style.FILL);
        setMotionEventSplittingEnabled(false);
    }

    public void setBackgroundImage(Bitmap b, int dimPercent) {
        bg = b;
        dim = dimPercent;
        invalidate();
    }

    public void setEditing(boolean e) {
        editing = e;
        if (!e) selected = null;
        invalidate();
    }

    public boolean isEditing() { return editing; }
    public Widgets.Spec selected() { return selected; }

    public void select(Widgets.Spec s) {
        selected = s;
        // φέρνει το επιλεγμένο μπροστά
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getTag() == s) { v.bringToFront(); break; }
        }
        host.onSelect(s);
        invalidate();
    }

    public float cellW() { return cw; }
    public float cellH() { return ch; }

    // ------------------------------------------------------------------ μέτρηση / διάταξη

    @Override protected void onMeasure(int wms, int hms) {
        int w = MeasureSpec.getSize(wms), h = MeasureSpec.getSize(hms);
        setMeasuredDimension(w, h);
        cw = w / (float) Widgets.COLS;
        ch = h / (float) Widgets.ROWS;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            Widgets.Spec s = (Widgets.Spec) v.getTag();
            if (s == null) continue;
            int ww = Math.max(1, Math.round(s.w * cw) - gap);
            int hh = Math.max(1, Math.round(s.h * ch) - gap);
            v.measure(MeasureSpec.makeMeasureSpec(ww, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(hh, MeasureSpec.EXACTLY));
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            Widgets.Spec s = (Widgets.Spec) v.getTag();
            if (s == null) continue;
            int x = Math.round(s.x * cw) + gap / 2, y = Math.round(s.y * ch) + gap / 2;
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
        }
    }

    // ------------------------------------------------------------------ σχέδιο

    @Override protected void onDraw(Canvas c) {
        c.drawColor(Ui.BG);
        if (bg != null) {
            float vw = getWidth(), vh = getHeight();
            float sc = Math.max(vw / bg.getWidth(), vh / bg.getHeight());
            float bw = vw / sc, bh = vh / sc;
            src.set((int) ((bg.getWidth() - bw) / 2), (int) ((bg.getHeight() - bh) / 2),
                    (int) ((bg.getWidth() + bw) / 2), (int) ((bg.getHeight() + bh) / 2));
            dst.set(0, 0, vw, vh);
            c.drawBitmap(bg, src, dst, bgPaint);
            dimPaint.setColor(((dim * 255 / 100) << 24));
            c.drawRect(dst, dimPaint);
        }
        if (editing) {
            float r = Ui.dp(getContext(), 1.5f);
            for (int i = 0; i <= Widgets.COLS; i += Widgets.K)
                for (int j = 0; j <= Widgets.ROWS; j += Widgets.K) c.drawCircle(i * cw, j * ch, r, dot);
        }
    }

    @Override protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (pages > 1) {
            float r = Ui.dp(getContext(), 3.5f), gapd = Ui.dp(getContext(), 14);
            float x0 = getWidth() / 2f - (pages - 1) * gapd / 2f, y = getHeight() - Ui.dp(getContext(), 6);
            for (int i = 0; i < pages; i++) {
                dot.setColor(i == page ? 0xEEFFFFFF : 0x66FFFFFF);
                c.drawCircle(x0 + i * gapd, y, i == page ? r * 1.25f : r, dot);
            }
            dot.setColor(0x33FFFFFF);
            if (getChildCount() == 0) {
                if (hint == null) { hint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); hint.setTextAlign(android.graphics.Paint.Align.CENTER); hint.setTypeface(Ui.LIGHT); }
                hint.setColor(0xDDFFFFFF);
                hint.setShadowLayer(Ui.dp(getContext(), 3), 0, 0, 0xFF000000);
                hint.setTextSize(Ui.dp(getContext(), 30));
                float cy = getHeight() / 2f;
                c.drawText("Σελίδα " + (page + 1) + " (κενή)", getWidth() / 2f, cy - Ui.dp(getContext(), 10), hint);
                hint.setTextSize(Ui.dp(getContext(), 17));
                c.drawText(editing ? "Πάτα «Προσθήκη» ή «→ Σελίδα» σε ένα widget για να το φέρεις εδώ"
                        : "Κράτα πατημένο για επεξεργασία και «Προσθήκη» widgets  ·  σύρε ◀ ▶ για αλλαγή σελίδας",
                        getWidth() / 2f, cy + Ui.dp(getContext(), 22), hint);
            }
        }
        if (editing && selected != null) {
            sel.setColor(Ui.ACCENT);
            handle.setColor(Ui.ACCENT);
            float x = selected.x * cw + gap / 4f, y = selected.y * ch + gap / 4f;
            float x2 = (selected.x + selected.w) * cw - gap / 4f, y2 = (selected.y + selected.h) * ch - gap / 4f;
            dst.set(x, y, x2, y2);
            c.drawRoundRect(dst, Ui.dp(getContext(), 16), Ui.dp(getContext(), 16), sel);
            float hs = Ui.dp(getContext(), 15);
            c.drawCircle(x2 - hs * 0.4f, y2 - hs * 0.4f, hs, handle);
            sel.setColor(0xFF000000);
            sel.setStrokeWidth(Ui.dp(getContext(), 2.5f));
            float a = hs * 0.45f, cx = x2 - hs * 0.4f, cy = y2 - hs * 0.4f;
            c.drawLine(cx - a, cy + a, cx + a, cy - a, sel);
            c.drawLine(cx + a * 0.1f, cy - a, cx + a, cy - a, sel);
            c.drawLine(cx + a, cy - a, cx + a, cy - a * 0.1f, sel);
            c.drawLine(cx - a, cy + a * 0.1f, cx - a, cy + a, sel);
            c.drawLine(cx - a, cy + a, cx - a * 0.1f, cy + a, sel);
            sel.setStrokeWidth(Ui.dp(getContext(), 2));
        }
    }

    // ------------------------------------------------------------------ αφή

    private View childAt(float x, float y) {
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View v = getChildAt(i);
            if (v.getVisibility() == VISIBLE && x >= v.getLeft() && x < v.getRight() && y >= v.getTop() && y < v.getBottom()) return v;
        }
        return null;
    }

    private void trackLong(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                longFired = false;
                swipeArmed = false;
                View dv = childAt(downX, downY);
                noSwipe = dv != null && dv.getTag() instanceof Widgets.Spec && (Widgets.MAP.equals(((Widgets.Spec) dv.getTag()).type) || Widgets.YETI3D.equals(((Widgets.Spec) dv.getTag()).type));
                removeCallbacks(longPress);
                boolean yeti = dv != null && dv.getTag() instanceof Widgets.Spec && Widgets.YETI3D.equals(((Widgets.Spec) dv.getTag()).type);
                if (!yeti) postDelayed(longPress, 700);
                break;
            case MotionEvent.ACTION_MOVE: {
                float adx = Math.abs(e.getX() - downX), ady = Math.abs(e.getY() - downY);
                if (adx > slop || ady > slop) removeCallbacks(longPress);
                if (pages > 1 && !noSwipe && adx > slop * 1.5f && adx > ady * 1.4f) swipeArmed = true;
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                removeCallbacks(longPress);
                break;
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (editing) return true;
        trackLong(e);
        return longFired || swipeArmed;
    }

    private void endSwipe(MotionEvent e) {
        if (!swipeArmed) return;
        swipeArmed = false;
        float dx = e.getX() - downX;
        if (Math.abs(dx) > getWidth() * 0.08f) host.onSwipe(dx < 0 ? 1 : -1);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!editing) {
            trackLong(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP) endSwipe(e);
            else if (a == MotionEvent.ACTION_CANCEL) swipeArmed = false;
            return true;
        }
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = x; downY = y;
                mode = 0;
                if (longFired) { longFired = false; }
                if (selected != null) {
                    float x2 = (selected.x + selected.w) * cw, y2 = (selected.y + selected.h) * ch;
                    float hr = Ui.dp(getContext(), 34);
                    if (x > x2 - hr && x < x2 + hr * 0.4f && y > y2 - hr && y < y2 + hr * 0.4f) {
                        mode = 2;
                        sw = selected.w; sh = selected.h;
                        return true;
                    }
                }
                View v = childAt(x, y);
                if (v != null) {
                    Widgets.Spec s = (Widgets.Spec) v.getTag();
                    if (s != selected) select(s);
                    mode = 1;
                    sx = s.x; sy = s.y;
                } else {
                    selected = null;
                    host.onSelect(null);
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (selected == null || mode == 0) return true;
                int dx = Math.round((x - downX) / cw), dy = Math.round((y - downY) / ch);
                if (mode == 1) {
                    int nx = Math.max(0, Math.min(Widgets.COLS - selected.w, sx + dx));
                    int ny = Math.max(0, Math.min(Widgets.ROWS - selected.h, sy + dy));
                    if (nx != selected.x || ny != selected.y) { selected.x = nx; selected.y = ny; requestLayout(); invalidate(); }
                } else {
                    int nw = Math.max(1, Math.min(Widgets.COLS - selected.x, sw + dx));
                    int nh = Math.max(1, Math.min(Widgets.ROWS - selected.y, sh + dy));
                    if (nw != selected.w || nh != selected.h) { selected.w = nw; selected.h = nh; requestLayout(); invalidate(); }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mode != 0) host.onChanged();
                if (mode != 0) host.onSelect(selected);
                mode = 0;
                return true;
        }
        return true;
    }
}
