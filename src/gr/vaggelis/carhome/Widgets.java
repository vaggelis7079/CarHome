package gr.vaggelis.carhome;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Μοντέλο widgets του ελεύθερου πλέγματος και αποθήκευση σε JSON. */
public final class Widgets {
    private Widgets() {}

    /** Πυκνότητα πλέγματος: κάθε «παλιό» κελί = 2×2 νέα, για πιο μικρά βήματα. */
    public static final int K = 2;
    public static final int COLS = 20 * K, ROWS = 12 * K;
    private static final int GRID_VER = 2;

    public static final String SPEEDO = "speedo", TPMS = "tpms", TPMSV = "tpmsv", MAP = "map", PLAYER = "player",
            CLOCK = "clock", VALUE = "value", DPF = "dpf", APP = "app", ALLAPPS = "allapps",
            SETTINGS = "settings", STATUS = "status", BAR = "bar", REGEN_B = "regen_b", REGEN_U = "regen_u", TRIP = "trip", YETI3D = "yeti3d", TILT = "tilt";

    /** Κατάλογος για «Προσθήκη»: τύπος, όνομα, προεπιλεγμένο μέγεθος. */
    public static final Object[][] CATALOG = {
            {SPEEDO, "Ταχύμετρο + στροφές", 6, 7},
            {TPMS, "Πίεση ελαστικών", 5, 7},
            {TPMSV, "Πιέσεις ελαστικών (μόνο τιμές)", 5, 4},
            {MAP, "Χάρτης", 8, 5},
            {PLAYER, "Μουσική (player)", 8, 2},
            {CLOCK, "Ώρα & ημερομηνία", 6, 2},
            {VALUE, "Τιμή (OBD / DPF / GPS)…", 3, 2},
            {BAR, "Μπάρα (οριζόντια ή κάθετη)…", 6, 1},
            {DPF, "DPF: φίλτρο + τιμές", 6, 3},
            {REGEN_B, "Κουμπί Μπλοκ αναγέννησης", 3, 2},
            {REGEN_U, "Κουμπί Ξεμπλόκ αναγέννησης", 3, 2},
            {TRIP, "Διαδρομή: χλμ, μ.ο., κόστος", 6, 3},
            {YETI3D, "Yeti 3D (κομμάτι με βλάβη)", 7, 6},
            {TILT, "Κλίση αμαξιού (πίσω + πλάι)", 7, 4},
            {APP, "Εφαρμογή…", 2, 3},
            {ALLAPPS, "Όλες οι εφαρμογές", 2, 3},
            {SETTINGS, "Κουμπί ρυθμίσεων", 1, 2},
            {STATUS, "Κατάσταση συνδέσεων", 4, 1},
    };

    public static String name(String type) {
        for (Object[] o : CATALOG) if (o[0].equals(type)) return (String) o[1];
        return type;
    }

    public static boolean unique(String type) { return MAP.equals(type) || PLAYER.equals(type) || YETI3D.equals(type); }

    public static class Spec {
        public int id;
        public String type;
        public int x, y, w, h;
        public JSONObject cfg = new JSONObject();

        public String s(String k, String d) { return cfg.optString(k, d); }
        public int i(String k, int d) { return cfg.optInt(k, d); }
        public double f(String k, double d) { return cfg.optDouble(k, d); }
        public boolean b(String k, boolean d) { return cfg.optBoolean(k, d); }
        public void put(String k, Object v) { try { cfg.put(k, v); } catch (Throwable ignored) {} }
    }

    public static Spec make(int id, String type, int x, int y, int w, int h) {
        Spec s = new Spec();
        s.id = id; s.type = type; s.x = x; s.y = y; s.w = w; s.h = h;
        return s;
    }

    public static List<Spec> load(Context c) {
        String js = Prefs.s(c, Prefs.GRID, null);
        List<Spec> out = new ArrayList<Spec>();
        if (js != null) {
            try {
                JSONArray a = new JSONArray(js);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    int f = Prefs.i(c, "grid_ver", 1) < GRID_VER ? K : 1;   // μετατροπή παλιάς διάταξης
                    Spec s = make(o.getInt("id"), o.getString("t"), o.getInt("x") * f, o.getInt("y") * f, o.getInt("w") * f, o.getInt("h") * f);
                    s.cfg = o.optJSONObject("c") != null ? o.getJSONObject("c") : new JSONObject();
                    out.add(s);
                }
                return out;
            } catch (Throwable ignored) { out.clear(); }
        }
        return defaults(c);
    }

    public static void save(Context c, List<Spec> list) {
        JSONArray a = new JSONArray();
        try {
            for (Spec s : list) {
                JSONObject o = new JSONObject();
                o.put("id", s.id); o.put("t", s.type);
                o.put("x", s.x); o.put("y", s.y); o.put("w", s.w); o.put("h", s.h);
                o.put("c", s.cfg);
                a.put(o);
            }
        } catch (Throwable ignored) {}
        Prefs.put(c, Prefs.GRID, a.toString());
        Prefs.put(c, "grid_ver", GRID_VER);
    }

    /** Γεμίζει τη 2η σελίδα μία φορά, αν είναι άδεια. */
    public static boolean seedPage2(Context c, List<Spec> list) {
        if (Prefs.i(c, "p2_seeded", 0) == 1) return false;
        Prefs.put(c, "p2_seeded", 1);
        for (Spec s : list) if (s.i("pg", 0) >= 1) return false;
        int id = nextId(list);
        Spec clock = make(id++, CLOCK, 0, 0, 7 * K, 2 * K); clock.put("card", false); clock.put("pg", 1); list.add(clock);
        Spec bar = make(id++, BAR, 0, 2 * K, 20 * K, 1 * K + 1); bar.put("key", "soot_pct"); bar.put("pg", 1); list.add(bar);
        String[] keys = {"coolant", "boost", "dpf_in", "dpf_out", "dist_regen", "soot_calc", "egr_close", "volt",
                "fuel_l", "intake", "load", "ash"};
        int x = 0, y = 4 * K;
        for (String k : keys) {
            Spec v = make(id++, VALUE, x, y, 5 * K, 2 * K);
            v.put("key", k); v.put("pg", 1);
            list.add(v);
            x += 5 * K;
            if (x >= COLS) { x = 0; y += 2 * K + 1; }
        }
        Spec set = make(id++, SETTINGS, 19 * K, 0, 1 * K, 2 * K); set.put("card", false); set.put("pg", 1); list.add(set);
        save(c, list);
        return true;
    }

    /** Μία φορά: αφαιρεί τα ξεχωριστά κουμπιά Μπλοκ/Ξεμπλόκ που βρίσκονται πάνω ή δίπλα στο DPF (τα κουμπιά είναι πλέον μέσα στο DPF). */
    public static boolean undoRegen(Context c, List<Spec> list) {
        if (Prefs.i(c, "regen_undone2", 0) == 1) return false;
        Prefs.put(c, "regen_undone2", 1);
        Spec dpf = null;
        for (Spec s : list) if (DPF.equals(s.type)) { dpf = s; break; }
        if (dpf == null) return false;
        boolean ch = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            Spec s = list.get(i);
            if (!(REGEN_B.equals(s.type) || REGEN_U.equals(s.type))) continue;
            if (s.i("pg", 0) != dpf.i("pg", 0)) continue;
            boolean xo = s.x < dpf.x + dpf.w && s.x + s.w > dpf.x;
            boolean yo = s.y < dpf.y + dpf.h + 2 * K && s.y + s.h > dpf.y;
            if (xo && yo) {
                if (s.y == dpf.y + dpf.h) dpf.h += s.h;
                list.remove(i); ch = true;
            }
        }
        if (ch) save(c, list);
        return ch;
    }

    private static boolean free(List<Spec> list, int pg, int x, int y, int w, int h) {
        if (x < 0 || y < 0 || x + w > COLS || y + h > ROWS) return false;
        for (Spec s : list) {
            if (Math.min(s.i("pg", 0), 9) != pg) continue;
            if (x < s.x + s.w && x + w > s.x && y < s.y + s.h && y + h > s.y) return false;
        }
        return true;
    }

    /** Μία φορά: βάζει στην αρχική σελίδα δύο τιμές, τη μέση κατανάλωση και τα συνολικά λίτρα, όπου υπάρχει ελεύθερος χώρος. */
    public static boolean seedTrip(Context c, List<Spec> list) {
        if (Prefs.i(c, "trip_seeded", 0) == 1) return false;
        Prefs.put(c, "trip_seeded", 1);
        String[][] want = {{"trip_cons", "Μέση κατανάλωση"}, {"tank_l", "Λίτρα (σύνολο)"}};
        int id = nextId(list);
        boolean ch = false;
        for (String[] wnt : want) {
            boolean done = false;
            int[][] sizes = {{3 * K, 2 * K}, {2 * K, 2 * K}, {2 * K, K}};
            for (int[] sz : sizes) {
                for (int y = 0; y + sz[1] <= ROWS && !done; y++)
                    for (int x = 0; x + sz[0] <= COLS && !done; x++)
                        if (free(list, 0, x, y, sz[0], sz[1])) {
                            Spec v = make(id++, VALUE, x, y, sz[0], sz[1]);
                            v.put("key", wnt[0]); v.put("label", wnt[1]);
                            list.add(v); done = true; ch = true;
                        }
                if (done) break;
            }
        }
        if (ch) save(c, list);
        return ch;
    }

    /** Μία φορά: στο widget διαδρομής προσθέτει το κόστος και τον μέσο όρο κατανάλωσης από το τελευταίο γέμισμα. */
    public static boolean ensureTank(Context c, List<Spec> list) {
        if (Prefs.i(c, "trip_tank", 0) == 1) return false;
        Prefs.put(c, "trip_tank", 1);
        boolean ch = false;
        for (Spec s : list) {
            if (!TRIP.equals(s.type)) continue;
            String it = s.s("items", "");
            if (it.length() == 0) continue;   // προεπιλογή: τα έχει ήδη
            if (it.equals("-")) it = "";
            if (it.contains("tcons") || it.contains("tall")) continue;
            s.put("items", it.length() == 0 ? "tcost:t,tcons:t" : it + ",tcost:t,tcons:t"); ch = true;
        }
        if (ch) save(c, list);
        return ch;
    }

    /** Μία φορά: αν το widget διαδρομής έχει δικές του τιμές χωρίς λίτρα, τα προσθέτει. */
    public static boolean ensureLiters(Context c, List<Spec> list) {
        if (Prefs.i(c, "trip_liters", 0) == 1) return false;
        Prefs.put(c, "trip_liters", 1);
        boolean ch = false;
        for (Spec s : list) {
            if (!TRIP.equals(s.type)) continue;
            String it = s.s("items", "");
            if (it.length() == 0) continue;   // προεπιλογή: έχει ήδη λίτρα
            if (it.equals("-")) it = "";
            if (!it.contains("liters")) { s.put("items", it.length() == 0 ? "liters:t" : it + ",liters:t"); ch = true; }
        }
        if (ch) save(c, list);
        return ch;
    }

    public static int nextId(List<Spec> list) {
        int m = 0;
        for (Spec s : list) m = Math.max(m, s.id);
        return m + 1;
    }

    /** Αρχική διάταξη: παίρνει τις εφαρμογές από τη μπάρα της v1.x αν υπάρχουν. */
    public static List<Spec> defaults(Context c) {
        List<Spec> l = new ArrayList<Spec>();
        int id = 1;
        Spec clock = make(id++, CLOCK, 0, 0, 7, 2);
        clock.put("card", false);
        l.add(clock);
        Spec st = make(id++, STATUS, 9, 0, 5, 1);
        st.put("card", false);
        l.add(st);
        Spec alt = make(id++, VALUE, 14, 0, 3, 2);
        alt.put("key", "alt");
        l.add(alt);
        Spec volt = make(id++, VALUE, 17, 0, 2, 2);
        volt.put("key", "volt");
        l.add(volt);
        Spec set = make(id++, SETTINGS, 19, 0, 1, 2);
        set.put("card", false);
        l.add(set);

        l.add(make(id++, SPEEDO, 0, 2, 6, 7));
        l.add(make(id++, TPMS, 6, 2, 5, 7));
        l.add(make(id++, MAP, 11, 2, 9, 4));
        l.add(make(id++, PLAYER, 11, 6, 9, 2));

        String[] ids = Prefs.s(c, Prefs.DOCK, "").split(",", -1);
        int x = 0;
        for (int i = 0; i < ids.length && x < 12; i++) {
            if (ids[i].length() == 0) continue;
            Spec a = make(id++, APP, x, 9, 2, 3);
            a.put("app", ids[i]);
            String icon = Prefs.s(c, "icon_" + i, "");
            if (icon.length() > 0) a.put("icon", icon);
            String nm = Prefs.s(c, "name_" + i, "");
            if (nm.length() > 0) a.put("name", nm);
            a.put("card", false);
            l.add(a);
            x += 2;
        }
        Spec all = make(id++, ALLAPPS, x, 9, 2, 3);
        all.put("card", false);
        l.add(all);
        l.add(make(id++, DPF, 14, 8, 6, 4));
        for (Spec sp : l) { sp.x *= K; sp.y *= K; sp.w *= K; sp.h *= K; }
        return l;
    }
}
