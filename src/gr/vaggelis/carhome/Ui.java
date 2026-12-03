package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Μαύρο, μινιμαλιστικό θέμα και βοηθητικά για UI χωρίς XML. */
public final class Ui {
    private Ui() {}

    public static int BG = 0xFF000000;
    public static int CARD = 0xFF0C0C0E;
    public static int LINE = 0xFF1E1E22;
    public static int TXT = 0xFFF2F2F2;
    public static int SUB = 0xFF8A8A92;
    public static int DIM = 0xFF4A4A50;
    /** Κάρτα widget (ημιδιάφανη πάνω στο φόντο). */
    public static int TILE = 0xD80C0C0E;
    public static boolean BRIGHT = true;
    /** 0 κάρτες με περίγραμμα, 1 κάρτες χωρίς περίγραμμα, 2 καθόλου πλαίσια. */
    public static int FRAME_MODE = 0;
    public static int ACCENT = 0xFF5AC8FA;
    public static float SCALE = 1f;

    public static final int[] ACCENTS = {0xFF5AC8FA, 0xFF4CD08A, 0xFFFF9F0A, 0xFFFF453A,
            0xFFBF5AF2, 0xFFFFD60A, 0xFFF2F2F2, 0xFF64D2FF};
    public static final String[] ACCENT_NAMES = {"Γαλάζιο", "Πράσινο", "Πορτοκαλί", "Κόκκινο",
            "Μωβ", "Κίτρινο", "Λευκό", "Τιρκουάζ"};

    /** Φορτώνει χρώμα έμφασης και μέγεθος γραμμάτων από τις ρυθμίσεις. */
    public static void load(Context c) {
        int i = Prefs.i(c, Prefs.ACCENT, 0);
        ACCENT = ACCENTS[Math.max(0, Math.min(ACCENTS.length - 1, i))];
        SCALE = Prefs.f(c, Prefs.FONT, 1f);
        BRIGHT = Prefs.i(c, Prefs.THEME, 1) == 1;
        FRAME_MODE = Prefs.i(c, "frame_mode", 0);
        OK = pal(Prefs.i(c, "col_ok", -1), 0xFF4CD08A);
        WARN = pal(Prefs.i(c, "col_warn", -1), 0xFFFFB340);
        ALARM = pal(Prefs.i(c, "col_alarm", -1), 0xFFFF453A);
        if (BRIGHT) {
            // Φωτεινό: σαν το Car Launcher — λευκά έντονα γράμματα, μπλε-γκρι κάρτες
            CARD = 0xFF1C2433; LINE = 0xFF3B4860; TXT = 0xFFFFFFFF; SUB = 0xFFE6EBF3; DIM = 0xFFA4ADBF;
            TILE = 0xB8182234;
            LIGHT = Typeface.create("sans-serif", Typeface.BOLD);
            THIN = Typeface.create("sans-serif-medium", Typeface.NORMAL);
            MED = Typeface.create("sans-serif", Typeface.BOLD);
            COND = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        } else {
            // Σκοτεινό φόντο, αλλά πάντα λευκά έντονα γράμματα με σκιά
            CARD = 0xFF0C0C0E; LINE = 0xFF2A2A30; TXT = 0xFFFFFFFF; SUB = 0xFFEEF1F6; DIM = 0xFFB4BCCB;
            TILE = 0xD80C0C0E;
            LIGHT = Typeface.create("sans-serif", Typeface.BOLD);
            THIN = Typeface.create("sans-serif-medium", Typeface.NORMAL);
            MED = Typeface.create("sans-serif", Typeface.BOLD);
            COND = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        }
    }
    public static int OK = 0xFF4CD08A;
    public static int WARN = 0xFFFFB340;
    public static int ALARM = 0xFFFF453A;

    /** Παλέτα για αριθμούς, περιγραφές, εικονίδια και ζώνες. */
    public static final int[] PAL = {0xFFFFFFFF, 0xFFD2D8E4, 0xFF5AC8FA, 0xFF64D2FF, 0xFF4CD08A, 0xFFB5F04C,
            0xFFFFD60A, 0xFFFFB340, 0xFFFF9F0A, 0xFFFF453A, 0xFFFF6FB5, 0xFFBF5AF2};
    public static final String[] PAL_NAMES = {"Λευκό", "Ανοιχτό γκρι", "Γαλάζιο", "Τιρκουάζ", "Πράσινο", "Λαχανί",
            "Κίτρινο", "Πορτοκαλί ανοιχτό", "Πορτοκαλί", "Κόκκινο", "Ροζ", "Μωβ"};
    public static int pal(int i, int def) { return i >= 0 && i < PAL.length ? PAL[i] : def; }

    public static Typeface LIGHT = Typeface.create("sans-serif", Typeface.NORMAL);
    public static Typeface THIN = Typeface.create("sans-serif", Typeface.NORMAL);
    public static Typeface MED = Typeface.create("sans-serif", Typeface.BOLD);
    public static Typeface COND = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    /** Σκιά στα γράμματα (μόνο φωτεινό θέμα) για ανάγνωση πάνω στο φόντο. */
    public static void shadow(android.graphics.Paint... ps) {
        for (android.graphics.Paint p : ps) {
            p.setShadowLayer(3f, 0f, 1f, 0xCC000000);
        }
    }

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static TextView text(Context c, String s, float sp, int color, Typeface tf) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * SCALE);
        t.setTextColor(color);
        if (tf != null) t.setTypeface(tf);
        t.setShadowLayer(4, 0, 1, 0xCC000000);
        t.setIncludeFontPadding(false);
        return t;
    }

    public static GradientDrawable card(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0 && !(FRAME_MODE > 0 && stroke == LINE)) g.setStroke(Math.max(1, dp(c, 1)), stroke);
        return g;
    }

    public static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Κουμπί-«πλακίδιο» με μαύρο φόντο και λεπτό περίγραμμα. */
    public static TextView pill(Context c, String s, View.OnClickListener l) {
        TextView t = text(c, s, 16, TXT, MED);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        t.setBackground(card(c, CARD, LINE, 12));
        t.setMinHeight(dp(c, 52));
        t.setClickable(true);
        t.setOnClickListener(l);
        return t;
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }
}
