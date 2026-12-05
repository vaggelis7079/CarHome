package gr.vaggelis.carhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * Κοινή αποθήκη τιμών αυτοκινήτου (GPS, OBD, VAG DPF) και αποκωδικοποίηση.
 *
 * Τύποι VAG DPF (Skoda Yeti 1.6 TDI CAYC), επιβεβαιωμένοι με την οθόνη του VAG DPF:
 *   22 208B  αιθάλη υπολογισμένη   = raw16 * 0.02 g
 *   22 208C  αιθάλη μετρημένη      = raw16 * 0.01 g
 *   22 208D  χλμ από αναγέννηση    = raw32 / 10 km
 *   22 2089  χρόνος από αναγέννηση = raw32 * 0.01 s
 *   22 208A  τέφρα λαδιού          = raw32 * 0.02 / 65536 g
 *   22 297B  θερμ. εισόδου DPF     = raw16 / 16 - 273.15 °C
 *   22 297D  θερμ. εξόδου DPF      = raw16 / 16 - 273.15 °C
 *   22 2087  αίτημα αναγέννησης    = raw8
 *   22 F42C  εντολή EGR (OBD 2C)   → κλείσιμο EGR = 100 - raw*100/255 %
 *   22 2084 / 205F / 20C0  διαφορική πίεση / μετεγχύσεις (προς επιβεβαίωση με μηχανή αναμμένη)
 */
public final class Car {
    private Car() {}

    public static class Def {
        public final String key, label, unit;
        public final int dec;
        public final float min, max, warn, alarm;
        public final boolean low; // true: συναγερμός όταν πέφτει κάτω από τα όρια
        public final boolean keep; // κρατάει την τελευταία τιμή μετά από επανεκκίνηση
        Def(String k, String l, String u, int d, float mn, float mx, float w, float a, boolean low, boolean keep) {
            key = k; label = l; unit = u; dec = d; min = mn; max = mx; warn = w; alarm = a; this.low = low; this.keep = keep;
        }
    }

    private static final float N = Float.NaN;

    public static final Def[] DEFS = {
            // GPS
            new Def("gps_speed", "Ταχύτητα GPS", "km/h", 0, 0, 200, 110, 135, false, false),
            new Def("alt", "Υψόμετρο", "m", 0, 0, 2000, N, N, false, true),
            new Def("heading", "Πορεία", "°", 0, 0, 360, N, N, false, false),
            new Def("sats", "Δορυφόροι", "", 0, 0, 30, N, N, false, false),
            // OBD
            new Def("rpm", "Στροφές", "rpm", 0, 0, 5000, 3800, 4400, false, false),
            new Def("speed", "Ταχύτητα OBD", "km/h", 0, 0, 200, 110, 135, false, false),
            new Def("coolant", "Ψυκτικό", "°C", 0, -20, 130, 105, 112, false, false),
            new Def("oil", "Λάδι", "°C", 0, 40, 150, 125, 140, false, false),
            new Def("intake", "Αέρας εισαγωγής", "°C", 0, -20, 80, 55, 70, false, false),
            new Def("boost", "Μπουστ", "bar", 2, -0.2f, 2.0f, 1.6f, 1.9f, false, false),
            new Def("rail", "Πίεση πετρελαίου", "bar", 0, 0, 1800, N, N, false, false),
            new Def("lambda", "Λάμδα (λόγος αέρα)", "λ", 2, 0.5f, 4, N, N, false, false),
            new Def("maf", "Ροή αέρα", "g/s", 1, 0, 150, N, N, false, false),
            new Def("volt", "Τάση", "V", 1, 10, 15, 12.0f, 11.6f, true, false),
            new Def("fuel_l", "Καύσιμο", "L", 0, 0, 60, 10, 6, true, true),
            new Def("trip_km", "Διαδρομή: χιλιόμετρα", "km", 1, 0, 50, N, N, false, false),
            new Def("trip_l", "Διαδρομή: λίτρα", "L", 1, 0, 10, N, N, false, false),
            new Def("trip_cost", "Διαδρομή: κόστος", "€", 2, 0, 15, N, N, false, false),
            new Def("trip_cons", "Διαδρομή: κατανάλωση", "L/100", 1, 0, 12, N, N, false, false),
            new Def("trip_avg", "Διαδρομή: μέση ταχύτητα", "km/h", 0, 0, 130, N, N, false, false),
            new Def("range_km", "Αυτονομία (υπόλοιπα χιλιόμετρα)", "km", 0, 0, 1000, 60, 30, true, false),
            new Def("cons_inst", "Στιγμιαία κατανάλωση", "L/100", 1, 0, 25, N, N, false, false),
            new Def("tank_km", "Σύνολο από γέμισμα: χιλιόμετρα", "km", 0, 0, 800, N, N, false, false),
            new Def("tank_l", "Σύνολο από γέμισμα: λίτρα", "L", 1, 0, 50, N, N, false, false),
            new Def("tank_cost", "Σύνολο από γέμισμα: κόστος", "€", 2, 0, 90, N, N, false, false),
            new Def("tank_cons", "Σύνολο από γέμισμα: κατανάλωση", "L/100", 1, 0, 12, N, N, false, false),
            new Def("fuel_pct", "Καύσιμο %", "%", 0, 0, 100, 18, 10, true, true),
                       // VAG DPF
            new Def("soot_pct", "Αιθάλη έως αναγέννηση", "%", 0, 0, 100, 80, 95, false, true),
            new Def("soot_calc", "Αιθάλη υπολογ.", "g", 2, 0, 40, 24, 30, false, true),
            new Def("soot_meas", "Αιθάλη μετρημ.", "g", 2, 0, 40, 24, 30, false, true),
            new Def("dist_regen", "Χλμ από αναγέννηση", "km", 0, 0, 1000, 600, 900, false, true),
            new Def("ash", "Τέφρα λαδιού", "g", 2, 0, 80, 50, 65, false, true),
            new Def("regen_req", "Αίτημα αναγέννησης", "", 0, 0, 10, N, N, false, true),
            new Def("dpf_in", "Θερμ. εισόδου DPF", "°C", 0, 0, 800, 600, 700, false, false),
            new Def("dpf_out", "Θερμ. εξόδου DPF", "°C", 0, 0, 800, 650, 750, false, false),
            new Def("dpf_dp", "Διαφορ. πίεση DPF*", "hPa", 1, 0, 300, 150, 250, false, false),
               };

    public static Def def(String key) {
        if ("rpm".equals(key) && app != null) {
            int mx = Prefs.i(app, Prefs.RPM_MAX, 5000), red = Prefs.i(app, Prefs.RPM_RED, 4000);
            return new Def("rpm", "Στροφές", "rpm", 0, 0, mx, red - 500, red, false, false);
        }
        for (Def d : DEFS) {
            if (!d.key.equals(key)) continue;
            if (app != null) {
                android.content.SharedPreferences sp = Prefs.sp(app);
                if (sp.contains("tw_" + key) || sp.contains("ta_" + key)) {
                    return new Def(d.key, d.label, d.unit, d.dec, d.min, d.max,
                            sp.getFloat("tw_" + key, d.warn), sp.getFloat("ta_" + key, d.alarm), d.low, d.keep);
                }
            }
            return d;
        }
        return null;
    }

    /** Αρχικά όρια (χωρίς τις αλλαγές του χρήστη). */
    public static Def baseDef(String key) {
        for (Def d : DEFS) if (d.key.equals(key)) return d;
        return null;
    }

    private static final HashMap<String, Double> V = new HashMap<String, Double>();
    private static final HashMap<String, Long> AT = new HashMap<String, Long>();
    private static final List<TpmsState.Listener> LS = new ArrayList<TpmsState.Listener>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean posted = false, loaded = false;
    private static Context app;

    public static volatile String obdStatus = "OBD ανενεργό";
    public static volatile boolean obdLive = false;
    public static volatile String arduinoStatus = "Arduino: δεν βρέθηκε";
    public static volatile boolean arduinoLive = false;
    public static volatile String arduinoLine = "";
    public static volatile long arduinoLineAt = 0;
    public static volatile String lastCmd = "";
    public static volatile long lastCmdAt = 0;

    /** Κατάσταση αναγέννησης DPF όπως την ξέρουμε από το Arduino: 0 άγνωστη, 1 μπλοκαρισμένη, 2 επιτρέπεται. */
    public static volatile int regenState = 0;
    /** true όταν το Arduino το επιβεβαίωσε (όχι μόνο στείλαμε εντολή). */
    public static volatile boolean regenConfirmed = false;

    private static void saveRegen() {
        if (app != null) Prefs.sp(app).edit().putInt("regen_state", regenState).putBoolean("regen_conf", regenConfirmed).apply();
    }

    /** Πραγματική κατάσταση μπλοκαρίσματος από τον εγκέφαλο (UDS 22 0317): 01 = μπλοκαρισμένη, 00 = επιτρέπεται (επιβεβαιωμένο από τον χρήστη). */
    public static volatile long regenReadAt = 0;
    private static int rrLast = -1, rrCount = 0;
    public static volatile int regenReadVal = -1;
    /** Πραγματική κατάσταση από τον εγκέφαλο: 1 = μπλοκαρισμένη, 2 = ελεύθερη, 0 = άγνωστη (δεν υπάρχει πρόσφατη ανάγνωση). */
    public static int regenReal() {
        if (regenReadAt == 0) return 0;   // κρατά την τελευταία πραγματική ανάγνωση (ζητιέται μόνο στο άνοιγμα και μετά από πάτημα)
        return regenReadVal == 1 ? 1 : (regenReadVal == 0 ? 2 : 0);
    }
    public static void onRegenRead(int v) {
        if (v != 0 && v != 1) return;
        regenReadVal = v;
        regenReadAt = System.currentTimeMillis();
        int st = v == 1 ? 1 : 2;
        if (st == rrLast) rrCount++; else { rrLast = st; rrCount = 1; }
        // Η ανάγνωση δεν αλλάζει την κατάσταση που διάλεξε ο χρήστης αν δεν είναι σταθερή:
        // όχι μέσα σε 60 δευτ. από εντολή, όχι σε αναγέννηση, και μόνο μετά από 4 ίδιες διαδοχικές αναγνώσεις.
        if (st == regenState) { regenConfirmed = true; return; }
        if (System.currentTimeMillis() - lastCmdAt < 60000) return;
        if (regenActive()) return;
        if (rrCount < 4) return;
        regenState = st;
        regenConfirmed = true;
        saveRegen();
    }

    public static void onCommand(String c) {
        lastCmd = c;
        lastCmdAt = System.currentTimeMillis();
        if ("B".equals(c)) regenState = 1; else if ("U".equals(c)) regenState = 2; else return;
        regenConfirmed = true;   // η τελευταία εντολή του χρήστη είναι η κατάσταση· θυμάται και μετά από επανεκκίνηση
        saveRegen();
    }

    /** Κείμενο που στέλνει το Arduino (όχι γραμμές CAN): αναγνωρίζει επιβεβαιώσεις μπλοκ / ξεμπλόκ. */
    public static void onArduinoText(String t) {
        // Η κατάσταση αλλάζει ΜΟΝΟ από τα κουμπιά (και αποθηκεύεται)· το κείμενο του Arduino (π.χ. μήνυμα εκκίνησης) δεν τη μεταβάλλει.
    }

    /** Αναγέννηση σε εξέλιξη: αίτημα από τον εγκέφαλο ή πολύ υψηλή θερμοκρασία πριν το DPF. */
    private static long regenHoldUntil = 0;
    private static double dpfInMin = 9999;
    private static long dpfInMinAt = 0;
    private static void trackDpfIn(double v) {
        long now = System.currentTimeMillis();
        if (v <= dpfInMin || now - dpfInMinAt > 120000) { dpfInMin = v; dpfInMinAt = now; }
    }
    public static boolean regenActive() {
        long now = System.currentTimeMillis();
        double rq = get("regen_req");
        double t0 = get("dpf_in");
        // θερμοκρασία εισόδου γνωστή και χαμηλή (< 400°C): δεν γίνεται αναγέννηση, σβήνει αμέσως
        if (!Double.isNaN(t0) && age("dpf_in") < 20000 && t0 < 400) { regenHoldUntil = 0; return false; }
        if (!Double.isNaN(rq) && age("regen_req") < 20000 && rq >= 1) { regenHoldUntil = now + 30000; return true; }
        double ti = get("dpf_in"), to = get("dpf_out");
        // γρήγορη άνοδος θερμοκρασίας εισόδου = αρχή αναγέννησης (έγχυση μετά), πριν φτάσει τους 480
        boolean rising = !Double.isNaN(ti) && age("dpf_in") < 20000 && ti >= 330 && ti - dpfInMin >= 70;
        boolean hot = rising || (!Double.isNaN(ti) && age("dpf_in") < 20000 && ti >= 450) || (!Double.isNaN(to) && age("dpf_out") < 20000 && to >= 520);
        if (hot) { regenHoldUntil = now + 30000; return true; }
        return now < regenHoldUntil;   // κρατά την ένδειξη λίγο ώστε να μην αναβοσβήνει
    }
    public static volatile long lastObdData = 0;
    public static volatile long lastArduinoObd = 0;
    public static volatile long lastArduinoPid = 0;
    public static volatile long lastArduino62 = 0;   // τελευταία απάντηση DPF/UDS (0x62) από το Mega

    // ------------------------------------------------------------------ store

    public static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        app = c.getApplicationContext();
        SharedPreferences sp = Prefs.sp(c);
        regenState = sp.getInt("regen_state", 0);
        regenConfirmed = sp.getBoolean("regen_conf", false);
        maxRollR = sp.getFloat("tmax_rr", 0); maxRollL = sp.getFloat("tmax_rl", 0); maxPitchU = sp.getFloat("tmax_pu", 0); maxPitchD = sp.getFloat("tmax_pd", 0);
        for (Def d : DEFS) {
            if (!d.keep) continue;
            if (sp.contains("cv_" + d.key)) {
                V.put(d.key, (double) sp.getFloat("cv_" + d.key, 0f));
                AT.put(d.key, sp.getLong("ca_" + d.key, 0));
            }
        }
    }

    /** Στιγμή τελευταίας εκκίνησης κινητήρα (μίζα), 0 αν δεν έγινε / έχει καταναλωθεί. */
    public static volatile long engineStartAt = 0;
    private static long lastStartEvt = 0;
    public static volatile String startLog = "";

    private static void startDetect(String key, double v, Double prev, long prevAt) {
        long now = System.currentTimeMillis();
        boolean evt = false;
        if ("volt".equals(key)) {
            // η τάση ανεβαίνει ≥13.3V όταν δουλεύει η γεννήτρια, αφού πριν ήταν < 12.95V
            boolean low = prev != null && prev < 12.95 && now - prevAt < 180000;
            if (v >= 13.3 && low) evt = true;
        } else if ("rpm".equals(key)) {
            if (v >= 400 && (prev == null || prev < 100 || now - prevAt > 10000)) evt = true;
        }
        // πρώτες ενδείξεις με το κλειδί: έρχονται ξανά στροφές/ψυκτικό/χιλιόμετρα/λίτρα μετά από παύση
        if (!evt && ("coolant".equals(key) || "odo".equals(key) || "fuel_l".equals(key) || "rpm".equals(key))) {
            if (prev == null || now - prevAt > 15000) evt = true;
        }
        if (evt) startLog = key + "=" + v + " prev=" + prev + " gap=" + (prev == null ? -1 : (now - prevAt) / 1000) + "s evt=" + evt + " @" + new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date(now)) + "\n" + (startLog.length() > 400 ? "" : startLog);
        if (evt && now - lastStartEvt > 20000) { lastStartEvt = now; engineStartAt = now; }
    }

    /** Τελευταίες διαφορετικές τιμές στάθμης όπως ήρθαν (για να φανεί η ανάλυση του καντράν). */
    /** Ταχύτητα OBD όπως ήρθε και συντελεστής διόρθωσης (αυτόματα από το GPS). */
    public static volatile double speedRaw = Double.NaN;
    public static volatile double speedCal = 1.0;
    public static volatile String fuelRaw = "";
    private static double lastFuelRaw = Double.NaN;
    private static void logFuel(double v) {
        if (v == lastFuelRaw) return;
        lastFuelRaw = v;
        String[] parts = fuelRaw.length() == 0 ? new String[0] : fuelRaw.split(" ");
        StringBuilder b = new StringBuilder(String.valueOf(v));
        for (int i = 0; i < Math.min(11, parts.length); i++) b.append(' ').append(parts[i]);
        fuelRaw = b.toString();
    }

    /** Σβήνει μια τιμή (να δείχνει «—» αντί για την τελευταία). */
    public static void clearKey(String key) { synchronized (V) { V.remove(key); AT.remove(key); } }

    public static void set(String key, double v) {
        if ("fuel_l".equals(key)) logFuel(v);
        if ("dpf_in".equals(key)) trackDpfIn(v);
        if ("volt".equals(key) || "rpm".equals(key) || "coolant".equals(key) || "odo".equals(key) || "fuel_l".equals(key)) {
            Double pv; long pa;
            synchronized (V) { pv = V.get(key); Long a = AT.get(key); pa = a == null ? 0 : a; }
            try { startDetect(key, v, pv, pa); } catch (Throwable ignored) {}
        }
        synchronized (V) {
            V.put(key, v);
            AT.put(key, System.currentTimeMillis());
        }
        Def d = def(key);
        if (d != null && d.keep && app != null) {
            // αποθήκευση το πολύ κάθε 15 δευτ. ανά τιμή (πριν: σε κάθε πλαίσιο, φόρτωνε το δίσκο και καθυστερούσε τα πάντα)
            long nowMs = System.currentTimeMillis();
            Long lw = KEEP_AT.get(key);
            if (lw == null || nowMs - lw > 15000L) {
                KEEP_AT.put(key, nowMs);
                Prefs.sp(app).edit().putFloat("cv_" + key, (float) v).putLong("ca_" + key, nowMs).apply();
            }
        }
        changed();
    }
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> KEEP_AT = new java.util.concurrent.ConcurrentHashMap<String, Long>();

    // ---- τεστ εκκίνησης: όλες οι ενδείξεις πάνε αργά από το 0 στο τέρμα και πίσω
    private static long testStart = 0;
    public static final long TEST_MS = 6000;
    public static void startTest() { testStart = android.os.SystemClock.uptimeMillis(); }
    public static boolean testing() {
        if (testStart == 0) return false;
        if (android.os.SystemClock.uptimeMillis() - testStart >= TEST_MS) { testStart = 0; return false; }
        return true;
    }
    public static float testFrac() {
        long el = android.os.SystemClock.uptimeMillis() - testStart;
        float f = el < TEST_MS / 2f ? el / (TEST_MS / 2f) : 1f - (el - TEST_MS / 2f) / (TEST_MS / 2f);
        f = Math.max(0f, Math.min(1f, f));
        return f * f * (3f - 2f * f);
    }

    public static double get(String key) {
        if (testStart != 0 && testing()) {
            Def td = def(key);
            if (td != null && td.max > td.min) return td.min + (td.max - td.min) * testFrac();
        }
        if ("fuel_l".equals(key)) {
            synchronized (V) { Double d = V.get("fuel_l"); if (d != null) return d; }   // από το καντράν
            double fp = get("fuel_pct");
            return Double.isNaN(fp) ? Double.NaN : fp / 100.0 * (app != null ? Prefs.f(app, "tank_l", 55f) : 55f);
        }
        if ("soot_pct".equals(key)) {
            double sc = get("soot_calc");
            return Double.isNaN(sc) ? Double.NaN : Math.max(0, sc / (app != null ? Prefs.regenG(app) : 24f) * 100.0);
        }
        synchronized (V) { Double d = V.get(key); return d == null ? Double.NaN : d; }
    }

    /** ms από την τελευταία ενημέρωση (Long.MAX αν ποτέ). */
    public static long age(String key) {
        if ("soot_pct".equals(key)) key = "soot_calc";
        if ("fuel_l".equals(key)) synchronized (V) { if (!AT.containsKey("fuel_l")) key = "fuel_pct"; }
        synchronized (V) { Long a = AT.get(key); return a == null ? Long.MAX_VALUE : System.currentTimeMillis() - a; }
    }

    /** Τιμή που θεωρείται «ζωντανή». Οι μόνιμες δείχνονται πάντα· οι υπόλοιπες κρατούν την τελευταία τιμή (ρύθμιση, αρχικά 90 δλ), εκτός από στροφές/ταχύτητα (15 δλ). */
    public static boolean fresh(String key) {
        if (testStart != 0 && testing() && def(key) != null) return true;
        Def d = def(key);
        long a = age(key);
        if (a == Long.MAX_VALUE) return false;
        if (d != null && d.keep) return true;
        if ("rpm".equals(key) || "speed".equals(key) || "gps_speed".equals(key)) return a < 15000;   // ζωντανές: να μη δείχνουν παλιά
        int hold = app != null ? Prefs.i(app, "hold_s", 90) : 90;
        return a < hold * 1000L;
    }

    public static String fmt(String key) {
        double v = get(key);
        if (Double.isNaN(v) || !fresh(key)) return "—";
        if ("heading".equals(key)) {
            String[] dirs = {"Β", "ΒΑ", "Α", "ΝΑ", "Ν", "ΝΔ", "Δ", "ΒΔ"};
            return dirs[(int) Math.round(((v % 360) + 360) % 360 / 45.0) % 8] + " " + Math.round(v);
        }
        Def d = def(key);
        int dec = d != null ? d.dec : 1;
        if ("fuel_l".equals(key) && Math.abs(v - Math.rint(v)) > 0.05) dec = 1;   // δεκαδικό μόνο όταν το καντράν το στέλνει
        return String.format(Locale.US, "%." + dec + "f", v);
    }

    /** 0 κανονικό, 1 προειδοποίηση, 2 συναγερμός. */
    public static int level(String key) {
        Def d = def(key);
        double v = get(key);
        if (d == null || Double.isNaN(v) || !fresh(key)) return 0;
        if ("rpm".equals(key) && app != null) {
            int red = Prefs.i(app, Prefs.RPM_RED, 4000);
            return v >= red ? 2 : v >= red - 500 ? 1 : 0;
        }
        if (d.low) {
            if (!Float.isNaN(d.alarm) && v <= d.alarm) return 2;
            if (!Float.isNaN(d.warn) && v <= d.warn) return 1;
        } else {
            if (!Float.isNaN(d.alarm) && v >= d.alarm) return 2;
            if (!Float.isNaN(d.warn) && v >= d.warn) return 1;
        }
        return 0;
    }

    public static void add(TpmsState.Listener l) { synchronized (LS) { if (!LS.contains(l)) LS.add(l); } }
    public static void remove(TpmsState.Listener l) { synchronized (LS) { LS.remove(l); } }

    public static void changed() {
        synchronized (LS) { if (posted) return; posted = true; }
        MAIN.postDelayed(new Runnable() {
            @Override public void run() {
                List<TpmsState.Listener> c;
                synchronized (LS) { posted = false; c = new ArrayList<TpmsState.Listener>(LS); }
                for (TpmsState.Listener l : c) { try { l.onTpms(); } catch (Throwable ignored) {} }
            }
        }, 300);
    }

    // ------------------------------------------------------------------ αποκωδικοποίηση

    private static int u8(byte[] b, int i) { return b[i] & 0xFF; }
    private static int u16(byte[] b, int i) { return ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF); }
    private static long u32(byte[] b, int i) {
        return ((long) (b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16) | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
    }

    /** p[off] = byte υπηρεσίας (0x41 ή 0x62). n = μήκος από off. Επιστρέφει true αν αναγνωρίστηκε. */
    public static boolean decode(byte[] p, int off, int n) {
        if (n < 2) return false;
        int sid = u8(p, off);
        if (sid == 0x41) {
            int pid = u8(p, off + 1);
            int a = off + 2, len = n - 2;
            switch (pid) {
                case 0x0C: if (len >= 2) { set("rpm", u16(p, a) / 4.0); return true; } break;
                case 0x0D: if (len >= 1) { speedRaw = u8(p, a); set("speed", Math.round(speedRaw * speedCal)); return true; } break;
                case 0x5C: if (len >= 1) { double ot = u8(p, a) - 40; if (ot > -40 && ot < 200) { set("oil", ot); return true; } } break;
                case 0x05: if (len >= 1) { set("coolant", u8(p, a) - 40); return true; } break;
                case 0x0F: if (len >= 1) { set("intake", u8(p, a) - 40); return true; } break;
                case 0x04: if (len >= 1) { set("load", u8(p, a) * 100.0 / 255.0); return true; } break;
                case 0x0B:
                    if (len >= 1) {
                        double baro = get("_baro");
                        if (Double.isNaN(baro)) baro = 101;
                        set("boost", (u8(p, a) - baro) / 100.0);
                        return true;
                    }
                    break;
                case 0x33: if (len >= 1) { synchronized (V) { V.put("_baro", (double) u8(p, a)); } return true; } break;
                case 0x23: if (len >= 2) { set("rail", u16(p, a) * 10.0 / 100.0); return true; } break;
                case 0x24:
                case 0x34: if (len >= 2) { double lm = u16(p, a) / 32768.0; if (lm >= 0.5 && lm <= 12) { set("lambda", lm); return true; } } break;
                case 0x10: if (len >= 2) { set("maf", u16(p, a) / 100.0); return true; } break;
                case 0x42: if (len >= 2) { set("volt", u16(p, a) / 1000.0); return true; } break;
                case 0x2C: if (len >= 1) { set("egr_close", 100.0 - u8(p, a) * 100.0 / 255.0); return true; } break;
                case 0x2F: if (len >= 1) { set("fuel_pct", u8(p, a) * 100.0 / 255.0); return true; } break;
            }
            return false;
        }
        if (sid == 0x62 && n >= 4) {
            int did = u16(p, off + 1);
            int a = off + 3, len = n - 3;
            switch (did) {
                case 0x208B: if (len >= 2) { set("soot_calc", u16(p, a) * 0.02); return true; } break;
                case 0x208C: if (len >= 2) { set("soot_meas", u16(p, a) * 0.01); return true; } break;
                case 0x208D: if (len >= 4) { set("dist_regen", u32(p, a) / 10.0); return true; } break;
                case 0x2089: if (len >= 4) { set("time_regen", u32(p, a) * 0.01 / 60.0); return true; } break;
                case 0x208A: if (len >= 4) { set("ash", u32(p, a) * 0.02 / 65536.0); return true; } break;
                case 0x297B: if (len >= 2) { set("dpf_in", Math.floor(u16(p, a) / 16.0 - 273.15)); return true; } break;
                case 0x297D: if (len >= 2) { set("dpf_out", Math.floor(u16(p, a) / 16.0 - 273.15)); return true; } break;
                case 0x0317: if (len >= 1) { onRegenRead(u8(p, a)); return true; } break;
                case 0x2087: if (len >= 1) { set("regen_req", u8(p, a)); return true; } break;
                case 0xF42C: if (len >= 1) { set("egr_close", 100.0 - u8(p, a) * 100.0 / 255.0); return true; } break;
                case 0x2084: if (len >= 2) { set("dpf_dp", (short) u16(p, a) * 0.1); return true; } break;
                case 0x205F: if (len >= 2) { set("post2", u16(p, a)); return true; } break;
                case 0x20C0: if (len >= 2) { set("post3", u16(p, a)); return true; } break;
            }
        }
        return false;
    }

    /** Γραμμή Arduino: «…ID: 0x7e8 Data: 05 62 29 7b 12 32 aa aa». */
    // ---- κλίση αμαξιού από αισθητήρα GY-61 (ADXL335) στο Arduino: γραμμή "ACC,x_mV,y_mV,z_mV"
    public static volatile double tiltPitch = Double.NaN, tiltRoll = Double.NaN;   // ανηφόρα (+) / δεξιά πλευρά χαμηλά (+), σε μοίρες
    public static volatile long tiltAt = 0;
    public static volatile double[] tiltMv = null;
    private static double[] gF = null;

    public static boolean tiltFresh() { return tiltAt != 0 && System.currentTimeMillis() - tiltAt < 3000 && !Double.isNaN(tiltPitch); }

    private static double[] unit(double[] v) {
        double n = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return n < 1e-6 ? null : new double[]{v[0] / n, v[1] / n, v[2] / n};
    }
    private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }

    private static double lastPostPitch = Double.NaN, lastPostRoll = Double.NaN;
    // φίλτρο θορύβου: διάμεσος 5 δειγμάτων ανά άξονα (κόβει τις μεμονωμένες «σπίθες» του ADC)
    private static final double[][] medBuf = new double[3][5];
    private static int medN = 0, medI = 0;
    /** Θόρυβος αισθητήρα (τυπική απόκλιση σε mV, μέγιστη από τους 3 άξονες) — για διάγνωση στις ρυθμίσεις. */
    public static volatile double tiltNoiseMv = Double.NaN;
    private static final double[][] nzBuf = new double[3][40];
    private static int nzN = 0, nzI = 0;
    // «ακίνητο» αμάξι: η ένδειξη κρατιέται σταθερή και αλλάζει μόνο αν η κλίση αλλάξει πραγματικά
    private static double rawPitch = Double.NaN, rawRoll = Double.NaN;
    private static long devSince = 0;
    public static volatile boolean tiltParked = false;

    private static double median5(double[] b, int n) {
        double[] c = java.util.Arrays.copyOf(b, n);
        java.util.Arrays.sort(c);
        return c[n / 2];
    }

    /** Κινείται το αμάξι; (ταχύτητα από καντράν ή GPS) */
    private static boolean carMoving() {
        double sp = fresh("speed") ? get("speed") : Double.NaN;
        double gs = fresh("gps_speed") ? get("gps_speed") : Double.NaN;
        return (!Double.isNaN(sp) && sp >= 3) || (!Double.isNaN(gs) && gs >= 5);
    }

    private static boolean parseAcc(String line) {
        String[] p = line.trim().split(",");
        if (p.length < 4) return false;
        double[] mv = new double[3];
        try { for (int i = 0; i < 3; i++) mv[i] = Double.parseDouble(p[i + 1].trim()); } catch (Throwable t) { return false; }
        tiltMv = mv;
        // θόρυβος (πριν το φίλτρο, για να φαίνεται τι στέλνει ο αισθητήρας)
        for (int i = 0; i < 3; i++) nzBuf[i][nzI] = mv[i];
        nzI = (nzI + 1) % 40; if (nzN < 40) nzN++;
        if (nzN >= 10) {
            double worst = 0;
            for (int i = 0; i < 3; i++) {
                double m = 0; for (int k = 0; k < nzN; k++) m += nzBuf[i][k]; m /= nzN;
                double v = 0; for (int k = 0; k < nzN; k++) v += (nzBuf[i][k] - m) * (nzBuf[i][k] - m);
                worst = Math.max(worst, Math.sqrt(v / nzN));
            }
            tiltNoiseMv = worst;
        }
        // διάμεσος 5
        for (int i = 0; i < 3; i++) medBuf[i][medI] = mv[i];
        medI = (medI + 1) % 5; if (medN < 5) medN++;
        double[] md = new double[3];
        for (int i = 0; i < 3; i++) md[i] = median5(medBuf[i], medN);
        double[] g = {(md[0] - 1650.0) / 330.0, (md[1] - 1650.0) / 330.0, (md[2] - 1650.0) / 330.0};
        boolean moving = carMoving();
        tiltParked = !moving;
        double a = moving ? 0.08 : 0.02;   // σταματημένο: πολύ πιο αργό φίλτρο
        synchronized (V) {
            if (gF == null) gF = g.clone();
            else for (int i = 0; i < 3; i++) gF[i] = gF[i] * (1 - a) + g[i] * a;
        }
        tiltAt = System.currentTimeMillis();
        computeTilt();
        holdTilt(moving);
        trackTiltMax();
        // ξαναζωγραφίζει την οθόνη μόνο αν άλλαξε αισθητά η κλίση (αλλιώς πνίγεται το UI)
        if (Double.isNaN(tiltPitch) || Double.isNaN(lastPostPitch) || Math.abs(tiltPitch - lastPostPitch) >= 0.3 || Math.abs(tiltRoll - lastPostRoll) >= 0.3) {
            lastPostPitch = tiltPitch; lastPostRoll = tiltRoll;
            changed();
        }
        return true;
    }

    /** Η computeTilt γράφει την «ωμή» κλίση· εδώ βγαίνει αυτή που δείχνεται.
     *  Σε κίνηση: απευθείας. Σταματημένο: μένει σταθερή, αλλάζει μόνο αν η διαφορά
     *  ξεπεράσει 1,5° συνεχόμενα για 3 δλ (π.χ. μπήκε κόσμος, φόρτωμα, γρύλος). */
    private static void holdTilt(boolean moving) {
        rawPitch = tiltPitch; rawRoll = tiltRoll;
        if (Double.isNaN(rawPitch) || Double.isNaN(rawRoll)) { shownPitch = shownRoll = Double.NaN; devSince = 0; return; }
        long now = System.currentTimeMillis();
        if (moving || Double.isNaN(shownPitch) || Double.isNaN(shownRoll)) {
            shownPitch = rawPitch; shownRoll = rawRoll; devSince = 0;
        } else {
            boolean dev = Math.abs(rawPitch - shownPitch) >= 1.5 || Math.abs(rawRoll - shownRoll) >= 1.5;
            if (!dev) devSince = 0;
            else if (devSince == 0) devSince = now;
            else if (now - devSince >= 3000) { shownPitch = rawPitch; shownRoll = rawRoll; devSince = 0; }
        }
        tiltPitch = shownPitch; tiltRoll = shownRoll;
    }
    private static double shownPitch = Double.NaN, shownRoll = Double.NaN;

    /** Μέγιστες κλίσεις που έχει φτάσει το αμάξι (μοίρες, θετικές τιμές): δεξιά χαμηλά, αριστερά χαμηλά, ανηφόρα, κατηφόρα. */
    public static volatile float maxRollR = 0, maxRollL = 0, maxPitchU = 0, maxPitchD = 0;
    private static long tiltMaxSaved = 0;
    private static boolean tiltMaxDirty = false;

    private static void trackTiltMax() {
        if (Double.isNaN(tiltPitch) || Double.isNaN(tiltRoll)) return;
        float r = (float) tiltRoll, p = (float) tiltPitch;
        // αγνοούμε εξωπραγματικές τιμές (κραδασμοί, κακή βαθμονόμηση)
        if (Math.abs(r) > 60 || Math.abs(p) > 60) return;
        if (r > maxRollR) { maxRollR = r; tiltMaxDirty = true; }
        if (-r > maxRollL) { maxRollL = -r; tiltMaxDirty = true; }
        if (p > maxPitchU) { maxPitchU = p; tiltMaxDirty = true; }
        if (-p > maxPitchD) { maxPitchD = -p; tiltMaxDirty = true; }
        long now = System.currentTimeMillis();
        if (tiltMaxDirty && app != null && now - tiltMaxSaved > 10000) {
            tiltMaxSaved = now; tiltMaxDirty = false;
            Prefs.sp(app).edit().putFloat("tmax_rr", maxRollR).putFloat("tmax_rl", maxRollL).putFloat("tmax_pu", maxPitchU).putFloat("tmax_pd", maxPitchD).apply();
        }
    }

    public static void resetTiltMax() {
        maxRollR = maxRollL = maxPitchU = maxPitchD = 0;
        if (app != null) Prefs.sp(app).edit().putFloat("tmax_rr", 0).putFloat("tmax_rl", 0).putFloat("tmax_pu", 0).putFloat("tmax_pd", 0).apply();
        changed();
    }

    /** Όρια που σχεδιάζονται με κόκκινο (απλή ένδειξη, όχι επίσημο όριο της Skoda). */
    public static float limRoll() { return app == null ? 25f : 15f + 5f * Prefs.i(app, "tilt_lim_roll_i", 2); }
    public static float limPitch() { return app == null ? 20f : 15f + 5f * Prefs.i(app, "tilt_lim_pitch_i", 1); }

    private static double[] axisVec(int k) {
        switch (k) {
            case 1: return new double[]{-1, 0, 0};
            case 2: return new double[]{0, 1, 0};
            case 3: return new double[]{0, -1, 0};
            default: return new double[]{1, 0, 0};
        }
    }

    private static void computeTilt() {
        if (app == null || gF == null) return;
        android.content.SharedPreferences sp = Prefs.sp(app);
        if (!sp.contains("tilt_g0x")) { tiltPitch = Double.NaN; tiltRoll = Double.NaN; return; }
        double[] u0 = unit(new double[]{sp.getFloat("tilt_g0x", 0), sp.getFloat("tilt_g0y", 0), sp.getFloat("tilt_g0z", 1)});
        double[] gn; synchronized (V) { gn = unit(gF.clone()); }
        if (u0 == null || gn == null) return;
        double[] e = axisVec(sp.getInt("tilt_fwd", 0));
        double d = dot(e, u0);
        double[] f = unit(new double[]{e[0] - d * u0[0], e[1] - d * u0[1], e[2] - d * u0[2]});
        if (f == null || Math.abs(d) > 0.9) { tiltPitch = Double.NaN; tiltRoll = Double.NaN; return; }
        double[] r = {f[1] * u0[2] - f[2] * u0[1], f[2] * u0[0] - f[0] * u0[2], f[0] * u0[1] - f[1] * u0[0]};
        tiltPitch = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, dot(gn, f)))));
        tiltRoll = -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, dot(gn, r)))));
        if (sp.getBoolean("tilt_flip", false)) tiltRoll = -tiltRoll;
    }

    /** Ορίζει την τρέχουσα στάση ως «επίπεδη» (μηδέν). Επιστρέφει false αν δεν έρχονται δεδομένα. */
    public static boolean tiltCalibrate() {
        if (app == null) return false;
        double[] u;
        synchronized (V) { u = gF == null ? null : unit(gF.clone()); }
        if (u == null || System.currentTimeMillis() - tiltAt > 5000) return false;
        Prefs.sp(app).edit().putFloat("tilt_g0x", (float) u[0]).putFloat("tilt_g0y", (float) u[1]).putFloat("tilt_g0z", (float) u[2]).apply();
        computeTilt();
        shownPitch = shownRoll = Double.NaN;
        holdTilt(true);
        changed();
        return true;
    }

    public static boolean parseArduinoLine(String line) {
        if (line.startsWith("ACC,")) return parseAcc(line);
        int di = line.indexOf("Data:");
        if (di < 0) return false;
        String lower = line.toLowerCase(Locale.ROOT);
        int idi = lower.indexOf("0x7e");
        if (idi < 0) return false; // μόνο απαντήσεις εγκεφάλων 7E8..7EF
        String[] parts = line.substring(di + 5).trim().split("\\s+");
        byte[] b = new byte[parts.length];
        int n = 0;
        for (String s : parts) {
            try { b[n++] = (byte) Integer.parseInt(s, 16); } catch (Throwable t) { break; }
        }
        if (n < 2) return false;
        int pci = b[0] & 0xFF;
        if ((pci >> 4) != 0) return false; // μόνο single frame
        int len = Math.min(pci & 0x0F, n - 1);
        boolean ok = decode(b, 1, len);
        if (ok && len >= 1 && (b[1] & 0xFF) == 0x41) lastArduinoPid = System.currentTimeMillis();
        if (ok && len >= 1 && (b[1] & 0xFF) == 0x62) lastArduino62 = System.currentTimeMillis();
        if (ok) { lastObdData = System.currentTimeMillis(); lastArduinoObd = lastObdData; }
        return ok;
    }

    /** Απάντηση ELM327 (ATH0 ATS0), π.χ. «410C0BB8» ή «62208B043B». */
    public static boolean parseElm(String resp) {
        boolean any = false;
        for (String ln : resp.split("[\\r\\n]+")) {
            String s = ln.replace(" ", "").trim().toUpperCase(Locale.ROOT);
            if (s.endsWith("V") && s.matches("[0-9.]+V")) {
                try { set("volt", Double.parseDouble(s.substring(0, s.length() - 1))); any = true; } catch (Throwable ignored) {}
                continue;
            }
            int i = s.indexOf("41");
            int j = s.indexOf("62");
            int st = -1;
            if (s.startsWith("41") || s.startsWith("62")) st = 0;
            else if (i >= 0 && (j < 0 || i < j)) st = i;
            else if (j >= 0) st = j;
            if (st < 0) continue;
            s = s.substring(st);
            if ((s.length() & 1) == 1) s = s.substring(0, s.length() - 1);
            byte[] b = new byte[s.length() / 2];
            try {
                for (int k = 0; k < b.length; k++) b[k] = (byte) Integer.parseInt(s.substring(2 * k, 2 * k + 2), 16);
            } catch (Throwable t) { continue; }
            if (decode(b, 0, b.length)) { any = true; lastObdData = System.currentTimeMillis(); }
        }
        return any;
    }
}
