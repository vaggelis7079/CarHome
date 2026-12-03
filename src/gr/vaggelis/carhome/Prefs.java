package gr.vaggelis.carhome;

import android.content.Context;
import android.content.SharedPreferences;

/** Όλες οι ρυθμίσεις σε ένα σημείο. */
public final class Prefs {
    private Prefs() {}

    // TPMS
    public static final String UNIT = "unit";              // 0 psi, 1 bar, 2 kPa
    public static final String LOW_KPA = "low_kpa";
    public static final String HIGH_KPA = "high_kpa";
    public static final String HIGH_TEMP = "high_temp";
    public static final String SOUND = "sound";
    public static final String SPARE = "spare_show2";
    public static final String BAUD = "baud";
    public static final String FACTOR = "factor";          // kPa ανά μονάδα byte
    public static final String OFFSET = "offset";          // kPa
    public static final String TEMP_OFF = "temp_off";      // °C που αφαιρούνται
    public static final String POSMAP = "posmap";          // 0 A, 1 B, 2 C
    public static final String DEV_KEY = "dev_key";        // vid:pid προτιμώμενης συσκευής
    public static final String POPUP = "popup";
    // Αρχική
    public static final String DOCK = "dock";
    public static final String MAP_ZOOM = "map_zoom";
    // Διάταξη (v1.1)
    public static final String ORDER = "order";            // π.χ. "speedo,tpms,map"
    public static final String PLAYER = "player";
    public static final String PLAYER_H = "player_h";
    public static final String SLOTS = "slots";
    public static final String DOCK_H = "dock_h";
    public static final String DOCK_LABELS = "dock_labels";
    public static final String ACCENT = "accent";
    public static final String FONT = "font";
    public static final String LOCKED = "locked";

    public static final String[] PANELS = {"speedo", "tpms", "map"};
    public static final String[] PANEL_NAMES = {"Ταχύμετρο", "Ελαστικά", "Χάρτης"};
    private static final float[] PANEL_W = {1.0f, 1.1f, 1.45f};

    public static String[] order(Context c) {
        String[] o = s(c, ORDER, "speedo,tpms,map").split(",");
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String x : o) for (String p : PANELS) if (p.equals(x) && !out.contains(x)) out.add(x);
        for (String p : PANELS) if (!out.contains(p)) out.add(p);
        return out.toArray(new String[0]);
    }

    public static float weight(Context c, String panel) {
        int i = java.util.Arrays.asList(PANELS).indexOf(panel);
        return f(c, "w_" + panel, i >= 0 ? PANEL_W[i] : 1f);
    }

    public static boolean visible(Context c, String panel) { return b(c, "v_" + panel, true); }

    public static String panelName(String panel) {
        int i = java.util.Arrays.asList(PANELS).indexOf(panel);
        return i >= 0 ? PANEL_NAMES[i] : panel;
    }

    public static int slots(Context c) { return i(c, SLOTS, 7); }

    // OBD / Arduino (v2)
    public static final String OBD_SRC = "obd_src";        // 0 ανενεργό, 1 ELM327 Bluetooth
    public static final String BT_ADDR = "bt_addr";
    public static final String BT_NAME = "bt_name";
    public static final String ARD_BAUD = "ard_baud";
    public static final String ARD_EOL = "ard_eol";        // 0 CR+LF, 1 LF, 2 τίποτα
    public static final String GRID = "grid_v2";
    public static final String BG = "bg";
    public static final String BG_DIM = "bg_dim";
    public static final String RPM_MAX = "rpm_max", RPM_RED = "rpm_red";
    public static final String THEME = "theme";            // 0 σκοτεινό, 1 φωτεινό
    public static final String REGEN_G = "regen_g";        // αιθάλη (g) που αντιστοιχεί στο 100%
    public static float regenG(Context c) { return f(c, REGEN_G, 24f); }
    public static final String[] EOL_NAMES = {"CR+LF", "LF", "Τίποτα"};
    public static final int[] ARD_BAUDS = {115200, 9600, 57600, 38400, 19200, 250000, 500000};

    public static SharedPreferences sp(Context c) {
        Context dc = c.createDeviceProtectedStorageContext();
        return dc.getSharedPreferences("carhome", Context.MODE_PRIVATE);
    }

    public static int i(Context c, String k, int def) { return sp(c).getInt(k, def); }
    public static float f(Context c, String k, float def) { return sp(c).getFloat(k, def); }
    public static boolean b(Context c, String k, boolean def) { return sp(c).getBoolean(k, def); }
    public static String s(Context c, String k, String def) { return sp(c).getString(k, def); }

    public static void put(Context c, String k, int v) { sp(c).edit().putInt(k, v).apply(); }
    public static void put(Context c, String k, float v) { sp(c).edit().putFloat(k, v).apply(); }
    public static void put(Context c, String k, boolean v) { sp(c).edit().putBoolean(k, v).apply(); }
    public static void put(Context c, String k, String v) { sp(c).edit().putString(k, v).apply(); }

    // προεπιλογές TPMS (όπως στις φωτογραφίες: 26.1 / 45.0 psi, 75 °C)
    public static float lowKpa(Context c) { return f(c, LOW_KPA, 180f); }
    public static float highKpa(Context c) { return f(c, HIGH_KPA, 310f); }
    public static int highTemp(Context c) { return i(c, HIGH_TEMP, 75); }
    public static int unit(Context c) { return i(c, UNIT, 0); }
    public static int baud(Context c) { return i(c, BAUD, 19200); }
    public static float factor(Context c) { return f(c, FACTOR, 3.44f); }
    public static float offset(Context c) { return f(c, OFFSET, 0f); }
    public static int tempOff(Context c) { return i(c, TEMP_OFF, 50); }
    public static int posmap(Context c) { return i(c, POSMAP, 0); }

    public static String fmtPressure(Context c, float kpa) {
        if (Float.isNaN(kpa)) return "—";
        switch (unit(c)) {
            case 1: return String.format(java.util.Locale.US, "%.2f", kpa / 100f);
            case 2: return String.format(java.util.Locale.US, "%.0f", kpa);
            default: return String.format(java.util.Locale.US, "%.1f", kpa * 0.1450377f);
        }
    }

    public static String unitName(Context c) {
        switch (unit(c)) { case 1: return "bar"; case 2: return "kPa"; default: return "psi"; }
    }
}
