package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.View;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;

/**
 * Skoda Yeti (ακολουθία εικόνων, χωρίς internet). Δεν γυρίζει μόνο του:
 * το γυρίζεις με το δάχτυλο, ή όταν υπάρχει βλάβη γυρίζει μόνο του προς το σημείο και το κοκκινίζει.
 */
public class YetiView extends View {
    private static final int N = 42;      // στήλες περιστροφής (~8.6°)
    private static final int W = 560;     // πλάτος καρέ (για καθρέφτισμα)
    private static final long BLINK_MS = 450;
    private static final long STEP_MS = 70;          // ταχύτητα περιστροφής προς τη βλάβη
    private static final long CYCLE_MS = 6000;       // εναλλαγή όταν υπάρχουν πολλές βλάβες

    public static final String[] ZONES = {"wheel_fl", "wheel_fr", "wheel_rl", "wheel_rr",
            "head_l", "head_r", "fog_l", "fog_r", "tail", "engine", "spare", "fog_rear"};
    public static final String[] LABELS = {"Ελαστικό εμπρός αριστερά", "Ελαστικό εμπρός δεξιά", "Ελαστικό πίσω αριστερά",
            "Ελαστικό πίσω δεξιά", "Φως εμπρός αριστερά", "Φως εμπρός δεξιά", "Προβολάκι (ομίχλης) αριστερά",
            "Προβολάκι (ομίχλης) δεξιά", "Πίσω φώτα", "Κινητήρας (καπό)", "Ρεζέρβα (πίσω πόρτα)", "Πίσω ομίχλης"};

    /** {ζώνη, καρέ, κέντρο x, κέντρο y, ακτίνα x, ακτίνα y} στις συντεταγμένες του καρέ (560x330) — φορτώνονται από yeti/spots.txt. */
    private int[][] spots = new int[0][];

    private void loadSpots(Context c) {
        try {
            java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(c.getAssets().open("yeti/spots.txt")));
            ArrayList<int[]> l = new ArrayList<int[]>();
            String ln;
            while ((ln = br.readLine()) != null) {
                String[] p = ln.trim().split(" ");
                if (p.length < 6) continue;
                int[] v = new int[6];
                for (int i = 0; i < 6; i++) v[i] = Integer.parseInt(p[i]);
                l.add(v);
            }
            br.close();
            spots = l.toArray(new int[0][]);
        } catch (Throwable ignored) {}
    }

    /** [γραμμή 0=χαμηλή κάμερα, 1=ψηλή][στήλη] -> καρέ (+100 αν καθρεφτισμένο), -1 = δεν υπάρχει. */
    private static final int[][] GRID = {
        {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 115, 114, 113, 112, 111, 110, 109, 108, 107, 106, 105, 104, 103, 102, 101, 100, -1, -1, -1, -1, -1, -1, -1, -1, -1, 0},
        {130, 129, 128, 127, 126, 125, 124, 123, 122, 121, 120, 120, -1, -1, -1, -1, -1, -1, -1, 20, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 135, 134, 133, 132, 131}
    };
    private static final int[] SWAP = {1, 0, 3, 2, 5, 4, 7, 6, 8, 9, 10, 11};

    private final LruCache<Integer, Bitmap> frames = new LruCache<Integer, Bitmap>(14);
    private final LruCache<Integer, Bitmap> glows = new LruCache<Integer, Bitmap>(8);
    private Bitmap spareBmp;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LinkedHashSet<Integer> active = new LinkedHashSet<Integer>();
    /** Θέση που άφησε ο χρήστης· μετά την αποκατάσταση όλων των βλαβών το αμάξι γυρίζει εδώ. */
    private int homeCol = -1, homeRow = 0;
    private final Rect src = new Rect();
    private final RectF dst = new RectF();

    private int col = 15, row = 0;        // τρέχουσα θέση στο πλέγμα
    private int wantRow = 0;              // γραμμή που θέλει ο χρήστης (αν λείπει το καρέ, φαίνεται η άλλη)
    private int tCol = -1, tRow = 0;      // προορισμός προς βλάβη (-1 = κανένας)
    private float downY;
    private int startCol;
    private long nextStep = 0;
    private long lastCycle = 0;
    private long touchUpAt = 0;
    private static final long RETURN_MS = 10000;
    private int focusIdx = 0;
    private boolean userTouched = false;

    private float tiltPitch = 0, tiltRoll = 0, tiltShown = 0;
    private boolean tiltLive = false;
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Κλίση αμαξιού σε μοίρες: pitch + = ανηφόρα, roll + = δεξιά πλευρά χαμηλά. live=false → χωρίς ένδειξη. */
    public void setTilt(boolean live, float pitch, float roll) {
        boolean ch = live != tiltLive || Math.abs(pitch - tiltPitch) > 0.05f || Math.abs(roll - tiltRoll) > 0.05f;
        tiltLive = live; tiltPitch = pitch; tiltRoll = roll;
        if (ch) invalidate();
    }

    private float downX;
    private boolean dragging = false;
    private boolean running = false;
    private float scale = 1f, offX = 0f, offY = 0f;

    public YetiView(Context c) {
        super(c);
        setWillNotDraw(false);
        loadSpots(c);
        try {   // θυμάται τη θέση που άφησες το αμάξι (μένει και μετά από επανεκκίνηση)
            int sc = Prefs.i(c, "yeti_col", -1), sr = Prefs.i(c, "yeti_row", -1);
            if (sc >= 0 && sc < N && (sr == 0 || sr == 1) && code(sr, sc) >= 0) { col = sc; row = sr; }
        } catch (Throwable ignored) {}
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(3f * c.getResources().getDisplayMetrics().density);
        stroke.setColor(0xFFFF2A2A);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0x99FF1010);
    }

    private Bitmap spare() {
        if (spareBmp == null) {
            try {
                InputStream is = getContext().getAssets().open("yeti/s36.webp");
                spareBmp = BitmapFactory.decodeStream(is);
                is.close();
            } catch (Throwable t) { /* χωρίς καρέ */ }
        }
        return spareBmp;
    }

    private Bitmap load(LruCache<Integer, Bitmap> cache, String pattern, int i) {
        Bitmap b = cache.get(i);
        if (b != null) return b;
        try {
            InputStream is = getContext().getAssets().open(String.format(pattern, i));
            b = BitmapFactory.decodeStream(is);
            is.close();
            if (b != null) cache.put(i, b);
        } catch (Throwable t) { /* χωρίς καρέ */ }
        return b;
    }

    public static int zoneIndex(String name) {
        if (name == null) return -1;
        for (int i = 0; i < ZONES.length; i++) if (ZONES[i].equals(name)) return i;
        String p = name.toLowerCase();
        if (p.contains("tail") || p.contains("rear") || p.contains("brake") || p.contains("πίσω")) return 8;
        return -1;
    }

    /** Ανάβει/σβήνει βλάβη σε μια ζώνη (ονόματα στο ZONES). */
    public void setFault(String zone, boolean on) {
        int z = zoneIndex(zone);
        if (z < 0) return;
        if (on) {
            if (active.isEmpty() && !dragging) { homeCol = col; homeRow = row; }
            if (active.add(z)) {
                focusIdx = active.size() - 1;
                userTouched = false;
                lastCycle = System.currentTimeMillis();
                aimAt(z);
            }
        } else if (active.remove(z)) {
            focusIdx = 0;
            if (!active.isEmpty()) aimAt(new ArrayList<Integer>(active).get(0));
            else returnHome();
        }
        invalidate();
    }

    public void setBlink(String part, boolean on) { setFault(part, on); }

    public boolean isBlinking() { return !active.isEmpty(); }

    public boolean isActive(String zone) { return active.contains(zoneIndex(zone)); }

    public void clearFaults() { active.clear(); returnHome(); invalidate(); }

    /** Γυρίζει το αμάξι στη θέση που είχε πριν τη βλάβη (ή που άφησε ο χρήστης). */
    private void returnHome() {
        if (homeCol >= 0 && !dragging && (col != homeCol || row != homeRow)) {
            tCol = homeCol; tRow = homeRow; nextStep = 0;
        } else {
            tCol = -1;
        }
    }

    private int code(int r, int c) { return GRID[r][((c % N) + N) % N]; }

    /** Καρέ που φαίνεται στη στήλη c: προτιμά τη γραμμή r, αλλιώς την άλλη. */
    private int cellRow(int r, int c) { return code(r, c) >= 0 ? r : 1 - r; }

    /** Επιλέγει το πιο κοντινό κελί (στήλη/γραμμή) που δείχνει τη ζώνη. */
    private void aimAt(int zone) {
        int bestC = -1, bestR = 0, bd = 999;
        for (int r = 0; r < 2; r++) {
            for (int c = 0; c < N; c++) {
                int cd = GRID[r][c];
                if (cd < 0) continue;
                boolean has = false;
                boolean mir = cd >= 100; int f = cd % 100;
                for (int[] s : spots) {
                    if (s[1] != f) continue;
                    int z = mir ? SWAP[s[0]] : s[0];
                    if (z == zone) { has = true; break; }
                }
                if (!has) continue;
                int d = dist(col, c) * 2 + (r == row ? 0 : 1);
                if (d < bd) { bd = d; bestC = c; bestR = r; }
            }
        }
        tCol = bestC; tRow = bestR;
        nextStep = 0;
    }

    private static int dist(int a, int b) {
        int d = Math.abs(a - b) % N;
        return Math.min(d, N - d);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        postInvalidateOnAnimation();
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View v, int vis) {
        super.onVisibilityChanged(v, vis);
        running = vis == VISIBLE && isAttachedToWindow();
        if (running) postInvalidateOnAnimation();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); startCol = col; dragging = true; tCol = -1; userTouched = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging && getWidth() > 0) {
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    int d = Math.round(-dx / (getWidth() / (float) N) * 0.9f);
                    col = ((startCol + d) % N + N) % N;
                    float th = getResources().getDisplayMetrics().density * 45f;
                    // προς τα κάτω = κάμερα από ψηλά, προς τα πάνω = χαμηλά
                    if (dy > th && wantRow == 0 && code(1, col) >= 0) { wantRow = 1; downY = e.getY(); }
                    else if (dy < -th && wantRow == 1 && code(0, col) >= 0) { wantRow = 0; downY = e.getY(); }
                    row = cellRow(wantRow, col);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    homeCol = col; homeRow = row;
                    try { Prefs.put(getContext(), "yeti_col", col); Prefs.put(getContext(), "yeti_row", row); } catch (Throwable ignored) {}
                }
                dragging = false;
                touchUpAt = System.currentTimeMillis();
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void drawBmp(Canvas c, Bitmap b, int alpha, boolean flip) {
        if (b == null) return;
        int w = getWidth(), h = getHeight();
        float s = Math.min(w / (float) b.getWidth(), h / (float) b.getHeight());
        float bw = b.getWidth() * s, bh = b.getHeight() * s;
        scale = s; offX = (w - bw) / 2f; offY = (h - bh) / 2f;
        dst.set(offX, offY, offX + bw, offY + bh);
        src.set(0, 0, b.getWidth(), b.getHeight());
        paint.setAlpha(alpha);
        if (flip) { c.save(); c.scale(-1f, 1f, (dst.left + dst.right) / 2f, 0f); }
        c.drawBitmap(b, src, dst, paint);
        if (flip) c.restore();
    }

    @Override protected void onDraw(Canvas c) {
        long now = System.currentTimeMillis();

        // περιστροφή προς τη βλάβη
        if (tCol >= 0 && !dragging && (col != tCol || row != tRow)) {
            if (now >= nextStep) {
                if (col != tCol) {
                    int fwd = ((tCol - col) % N + N) % N;
                    col = fwd <= N / 2 ? (col + 1) % N : (col - 1 + N) % N;
                    row = cellRow(tRow, col);
                } else {
                    row = tRow;
                }
                wantRow = row;
                nextStep = now + STEP_MS;
            }
        }
        if (!active.isEmpty() && userTouched && !dragging && touchUpAt > 0 && now - touchUpAt > RETURN_MS) {
            userTouched = false; touchUpAt = 0; lastCycle = now;
            aimAt(new ArrayList<Integer>(active).get(Math.min(focusIdx, active.size() - 1)));
        }
        // πολλές βλάβες: εναλλαγή (μόνο αν δεν έχει πειράξει ο χρήστης το αμάξι)
        if (active.size() > 1 && !userTouched && !dragging && now - lastCycle > CYCLE_MS) {
            lastCycle = now;
            focusIdx = (focusIdx + 1) % active.size();
            aimAt(new ArrayList<Integer>(active).get(focusIdx));
        }

        int cd = code(row, col);
        if (cd < 0) { row = 1 - row; cd = code(row, col); }
        boolean mir = cd >= 100;
        int f = cd % 100;
        // το εικονίδιο γέρνει όπως το αμάξι: η κλίση στο επίπεδο της εικόνας εξαρτάται από τη γωνία θέασης
        double azr = Math.toRadians(-135.0 + 360.0 / N * col);
        float target = 0f;   // το Yeti με τις φωτογραφίες δεν γέρνει πια με το γυροσκόπιο (υπάρχει το widget «Κλίση αμαξιού»)
        tiltShown += (target - tiltShown) * 0.25f;
        boolean tilting = Math.abs(target - tiltShown) > 0.05f;   // μόνο όσο προσεγγίζει τη στόχο γωνία (πριν: συνεχής ζωγραφική 60fps όσο το αμάξι γέρνει)
        c.save();
        c.rotate(tiltShown, getWidth() / 2f, getHeight() * 0.88f);
        drawBmp(c, f == 36 && active.contains(10) ? spare() : load(frames, "yeti/f%02d.webp", f), 255, mir);
        c.restore();

        boolean on = (now / BLINK_MS) % 2 == 0;
        if (!active.isEmpty() && on) {
            if (active.contains(8)) {
                drawBmp(c, load(glows, "yeti/g%02d.png", f), 255, mir);
                drawBmp(c, load(glows, "yeti/g%02d.png", f), 200, mir);
            }
            for (int[] s : spots) {
                if (s[1] != f || s[2] == 0) continue;
                int z = mir ? SWAP[s[0]] : s[0];
                if (!active.contains(z)) continue;
                int sx = mir ? W - s[2] : s[2];
                float cx = offX + sx * scale, cy = offY + s[3] * scale;
                float rx = s[4] * scale, ry = s[5] * scale;
                dst.set(cx - rx, cy - ry, cx + rx, cy + ry);
                c.drawOval(dst, fill);
                c.drawOval(dst, stroke);
            }
        }
        if (false && tiltLive) {
            float d = getResources().getDisplayMetrics().density;
            txt.setTextSize(15f * d);
            txt.setColor(0xFFEEEEEE);
            txt.setShadowLayer(3f * d, 0, 0, 0xFF000000);
            String a = Math.abs(tiltPitch) < 0.5f ? "επίπεδο" : (tiltPitch > 0 ? "ανηφόρα " : "κατηφόρα ") + String.format(java.util.Locale.US, "%.0f°", Math.abs(tiltPitch));
            String b = Math.abs(tiltRoll) < 0.5f ? "ίσιο" : (tiltRoll > 0 ? "δεξιά χαμηλά " : "αριστερά χαμηλά ") + String.format(java.util.Locale.US, "%.0f°", Math.abs(tiltRoll));
            c.drawText(a, 8f * d, 22f * d, txt);
            c.drawText(b, 8f * d, 42f * d, txt);
        }
        {
            float d = getResources().getDisplayMetrics().density;
            txt.setTextSize(16f * d);
            txt.setShadowLayer(3f * d, 0, 0, 0xFF000000);
            String ft; int fc;
            if (TwBus.fogAt == 0) { ft = "Ομίχλη: — (αναμονή)"; fc = 0xFF9E9E9E; }
            else if (TwBus.fogOn) { ft = "Ομίχλη: ΑΝΑΜΜΕΝΗ"; fc = 0xFFFFC107; }
            else { ft = "Ομίχλη: σβηστή"; fc = 0xFFEEEEEE; }
            txt.setColor(fc);
            c.drawText(ft, 8f * d, getHeight() - 10f * d, txt);
        }
        if (running && (tCol >= 0 || !active.isEmpty() || dragging || tilting)) postInvalidateOnAnimation();
        else if (running) postInvalidateDelayed(500);
    }
}
