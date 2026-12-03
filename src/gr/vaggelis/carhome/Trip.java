package gr.vaggelis.carhome;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Καταγραφή διαδρομών: από την εκκίνηση του κινητήρα μέχρι να σβήσει. Τρέχει μέσα στο CarService. */
public final class Trip {
    private Trip() {}

    private static Context app;
    public static boolean active = false;
    public static long startT, lastOnT, lastTick;
    public static double distKm, startFuel = Double.NaN, endFuel = Double.NaN, startOdo = Double.NaN, endOdo = Double.NaN, maxSpeed;
    private static double fuelSum; private static int fuelN;
    private static double movingSec, calcL, calcSec, onSec, mafRaw, mafSec, maxShownL;
    private static long lastSave = 0;

    public static void init(Context c) { app = c.getApplicationContext(); }

    public static String debug(Context c) {
        return "διαδρομή: " + (active ? "τρέχει" : "όχι") + " · στάθμη αρχής διαδρομής " + (Double.isNaN(startFuel) ? "—" : String.format(java.util.Locale.US, "%.1f", startFuel))
                + " · τώρα " + (Double.isNaN(endFuel) ? "—" : String.format(java.util.Locale.US, "%.1f", endFuel))
                + " · στάθμη γεμίσματος " + String.format(java.util.Locale.US, "%.1f", Prefs.f(c, "tank_f0", -1f))
                + " · fuel_l " + Car.fmt("fuel_l") + " (ηλικία " + (Car.age("fuel_l") == Long.MAX_VALUE ? "—" : (Car.age("fuel_l") / 1000) + "s") + ")";
    }

    private static boolean fresh(String k, long ms) { return !Double.isNaN(Car.get(k)) && Car.age(k) < ms; }

    /** Καλείται κάθε ~2 δευτερόλεπτα. */
    public static void tick() {
        if (app == null) return;
        long now = System.currentTimeMillis();
        boolean on;
        if (fresh("rpm", 6000)) on = Car.get("rpm") >= 300;
        else on = fresh("volt", 6000) && Car.get("volt") >= 13.3;
        if (on) {
            if (!active) begin(now);
            double sp = fresh("speed", 5000) ? Car.get("speed") : (fresh("gps_speed", 5000) ? Car.get("gps_speed") : 0);
            double dt = Math.min(5, (now - lastTick) / 1000.0);
            if (dt > 0 && lastTick > 0) {
                onSec += dt;
                // ροή καυσίμου από αέρα και λάμδα: g/s = MAF / (14.5 · λ), πετρέλαιο 835 g/L (περιλαμβάνει και την έγχυση της αναγέννησης)
                if (fresh("maf", 20000)) { mafRaw += Car.get("maf") / 14.5 * dt / 835.0; mafSec += dt; }   // με λ=1 (πάνω όριο)· διορθώνεται με συντελεστή
                if (fresh("maf", 20000) && fresh("lambda", 20000)) {
                    double gps = Car.get("maf") / (14.5 * Car.get("lambda"));
                    if (gps > 0 && gps < 30) { calcL += gps * dt / 835.0; calcSec += dt; }
                }
                distKm += sp * dt / 3600.0;
                if (sp > 3) movingSec += dt;
            }
            if (sp > maxSpeed) maxSpeed = sp;
            if (fresh("odo", 60000)) { if (Double.isNaN(startOdo)) startOdo = Car.get("odo"); endOdo = Car.get("odo"); }
            if (fresh("fuel_l", 900000)) {
                double f = Car.get("fuel_l");
                if (Double.isNaN(startFuel)) {
                    fuelSum += f; fuelN++;
                    if (fuelN >= 3) {
                        startFuel = fuelSum / fuelN;
                        float lf = Prefs.f(app, "last_fuel", -1f);   // γέμισμα: η στάθμη ανέβηκε ≥ 5 L από το τέλος της προηγούμενης διαδρομής
                        if (lf > 0 && startFuel - lf >= 5) newTank(startT - 1);
                        else if (Prefs.f(app, "tank_f0", -1f) <= 0) { Prefs.put(app, "tank_f0", (float) startFuel); Prefs.sp(app).edit().putLong("tank_since", startT - 1).apply(); }
                    }
                }
                else endFuel = Double.isNaN(endFuel) ? f : endFuel * 0.9 + f * 0.1;
            }
            lastOnT = now;
            if (now - lastSave > 20000) { lastSave = now; saveCur(); }
        } else if (active && now - lastOnT > 90000) {
            finish();
        }
        lastTick = now;
        publish();
    }

    /** Δίνει τις τιμές διαδρομής/συνόλου στα κοινά widgets τιμής (Car). */
    /** Υπόλοιπα χιλιόμετρα: λίτρα στη δεξαμενή ÷ μέση κατανάλωση (δεξαμενής, αλλιώς διαδρομής). -1 αν δεν υπάρχουν δεδομένα. */
    public static double range(Context c) {
        double f = Car.get("fuel_l");
        if (Double.isNaN(f) || f <= 0) return -1;
        double cons = tank(c)[3];
        if (cons <= 0) cons = live(c)[8];
        if (cons <= 0) return -1;
        return f / cons * 100.0;
    }

    private static void publish() {
        try {
            // στιγμιαία ροή: από λάμδα αν υπάρχει, αλλιώς MAF × συντελεστής
            if (fresh("maf", 6000)) {
                double maf = Car.get("maf"), lam = fresh("lambda", 6000) ? Car.get("lambda") : Double.NaN;
                double lph = Double.isNaN(lam) ? maf / 14.5 * mafK(app) * 3600.0 / 835.0 : maf / (14.5 * lam) * 3600.0 / 835.0;
                if (lph >= 0 && lph < 40) {
                    Car.set("fuel_lph", lph);
                    double sp = fresh("speed", 6000) ? Car.get("speed") : 0;
                    if (sp > 5) Car.set("cons_inst", Math.min(99, lph / sp * 100.0));
                }
            }
            double[] t = live(app), k = tank(app);
            double rg = range(app);
            if (rg >= 0) Car.set("range_km", Math.min(rg, 999));
            if (t[5] >= 0) {
                Car.set("trip_km", t[0]); if (t[6] == 0) { Car.set("trip_l", t[3]); Car.set("trip_cost", t[4]); }
                if (t[8] > 0) Car.set("trip_cons", t[8]); Car.set("trip_avg", t[2]);
            }
            Car.set("tank_km", k[0]); Car.set("tank_l", k[1]); Car.set("tank_cost", k[2]); if (k[3] > 0) Car.set("tank_cons", k[3]); else Car.clearKey("tank_cons");
        } catch (Throwable ignored) {}
    }

    private static void begin(long now) {
        active = true; startT = now; lastOnT = now; lastTick = 0;
        distKm = 0; startFuel = Double.NaN; endFuel = Double.NaN; startOdo = Double.NaN; endOdo = Double.NaN;
        maxSpeed = 0; fuelSum = 0; fuelN = 0; movingSec = 0; calcL = 0; calcSec = 0; onSec = 0; mafRaw = 0; mafSec = 0; maxShownL = 0; maxShownL = 0;
    }

    private static void saveCur() {
        try {
            double lf = !Double.isNaN(endFuel) ? endFuel : startFuel;
            if (!Double.isNaN(lf)) Prefs.put(app, "last_fuel", (float) lf);
            JSONObject o = toJson();
            Prefs.put(app, "trip_cur", o.toString());
        } catch (Throwable ignored) {}
    }

    /** Αποκατάσταση μετά από επανεκκίνηση της υπηρεσίας (αν πέρασαν < 3 λεπτά). */
    public static void restore() {
        try {
            String s = Prefs.s(app, "trip_cur", "");
            if (s.length() == 0) return;
            JSONObject o = new JSONObject(s);
            if (System.currentTimeMillis() - o.getLong("last") > 180000) { Prefs.put(app, "trip_cur", ""); finishFrom(o); return; }
            active = true; startT = o.getLong("t0"); lastOnT = o.getLong("last"); lastTick = 0;
            distKm = o.getDouble("km"); maxSpeed = o.optDouble("max", 0); movingSec = o.optDouble("mv", 0); calcL = o.optDouble("cl", 0); calcSec = o.optDouble("cs", 0); onSec = o.optDouble("os", 0); mafRaw = o.optDouble("mr", 0); mafSec = o.optDouble("ms", 0);
            startFuel = o.has("f0") ? o.getDouble("f0") : Double.NaN; endFuel = o.has("f1") ? o.getDouble("f1") : Double.NaN;
            startOdo = o.has("o0") ? o.getDouble("o0") : Double.NaN; endOdo = o.has("o1") ? o.getDouble("o1") : Double.NaN;
            fuelN = 3; fuelSum = Double.isNaN(startFuel) ? 0 : startFuel * 3;
        } catch (Throwable ignored) {}
    }

    private static JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("t0", startT); o.put("last", lastOnT); o.put("km", distKm); o.put("max", maxSpeed); o.put("mv", movingSec); o.put("cl", calcL); o.put("cs", calcSec); o.put("os", onSec); o.put("mr", mafRaw); o.put("ms", mafSec);
        if (!Double.isNaN(startFuel)) o.put("f0", startFuel);
        if (!Double.isNaN(endFuel)) o.put("f1", endFuel);
        if (!Double.isNaN(startOdo)) o.put("o0", startOdo);
        if (!Double.isNaN(endOdo)) o.put("o1", endOdo);
        return o;
    }

    private static void finish() {
        try {
            double lf = !Double.isNaN(endFuel) ? endFuel : startFuel;
            if (!Double.isNaN(lf)) Prefs.put(app, "last_fuel", (float) lf); finishFrom(toJson()); } catch (Throwable ignored) {}
        active = false;
        Prefs.put(app, "trip_cur", "");
    }

    private static double curFuel(Context c) {
        if (active) { double f = !Double.isNaN(endFuel) ? endFuel : startFuel; return Double.isNaN(f) ? -1 : f; }
        return Prefs.f(c, "last_fuel", -1f);
    }

    private static double activeKm() {
        double km = distKm;
        if (!Double.isNaN(startOdo) && !Double.isNaN(endOdo) && endOdo > startOdo) km = Math.max(km, endOdo - startOdo);
        return km;
    }

    private static double rawTankKm(Context c) {
        double km = 0;
        long since = Prefs.sp(c).getLong("tank_since", 0);
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "trips", "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); if (o.getLong("t0") >= since) km += o.getDouble("km"); }
        } catch (Throwable ignored) {}
        if (active && startT >= since) km += activeKm();
        return km;
    }

    /** Πραγματική μέση κατανάλωση της δεξαμενής: (στάθμη στο γέμισμα − στάθμη τώρα) / χιλιόμετρα. -1 αν δεν υπάρχουν ακόμα αρκετά δεδομένα. */
    static double measuredCons(Context c) {
        float f0 = Prefs.f(c, "tank_f0", -1f);
        double cur = curFuel(c), km = rawTankKm(c);
        if (f0 > 0 && cur > 0 && km >= 20 && f0 - cur >= 1) {
            double v = (f0 - cur) / km * 100.0;
            if (v >= 2 && v <= 25) return v;
        }
        return -1;
    }

    /** Μέση κατανάλωση (L/100km): από τη δεξαμενή που τρέχει, αλλιώς από την προηγούμενη, αλλιώς 6. */
    /** Κατανάλωση από υπολογισμό αέρα/λάμδα στις διαδρομές της δεξαμενής (≥ 3 χλμ), αλλιώς -1. */
    static double calcCons(Context c) {
        double km = 0, l = 0;
        long since = Prefs.sp(c).getLong("tank_since", 0);
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "trips", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (o.getLong("t0") >= since && o.optBoolean("calc", false)) { km += o.getDouble("km"); l += o.getDouble("l"); }
            }
        } catch (Throwable ignored) {}
        if (active && startT >= since) {
            double[] pl = pickLiters(c, activeKm(), startFuel, endFuel, calcL, calcSec, onSec, mafRaw, mafSec);
            if (pl[1] >= 2) { km += activeKm(); l += pl[0]; }
        }
        if (km >= 0.5 && l > 0) { double v = l / km * 100.0; if (v >= 2 && v <= 25) return v; }
        return -1;
    }

    public static double avgCons(Context c) {
        double cc = calcCons(c);
        if (cc > 0) return cc;
        double m = measuredCons(c);
        if (m > 0) return m;
        double[] pt = prevTank(c);
        if (pt != null && pt[3] >= 2 && pt[3] <= 25) return pt[3];
        return 6.0;
    }

    /** Λίτρα διαδρομής: η στάθμη της δεξαμενής (ακρίβεια ~1 L) μετράει μόνο σε μεγάλες διαδρομές και όταν συμφωνεί με την εκτίμηση, αλλιώς μέση κατανάλωση. {λίτρα, 1=μετρημένα} */
    /** Συντελεστής διόρθωσης για τον υπολογισμό από MAF (το πετρέλαιο καίγεται με περίσσεια αέρα): μαθαίνεται από τη στάθμη της δεξαμενής. */
    static double mafK(Context c) {
        float man = Prefs.f(c, "maf_k_manual", 0f);
        if (man > 0) return man;
        float num = Prefs.f(c, "k_num", 0f), den = Prefs.f(c, "k_den", 0f);
        if (den >= 5 && num > 0) return Math.max(0.3, Math.min(1.0, num / den));
        return 0.55;
    }

    /** {λίτρα, τρόπος}: 2 = αέρας+λάμδα, 3 = αέρας (MAF) με μαθημένο συντελεστή, 1 = στάθμη δεξαμενής, 0 = άγνωστο. */
    static double[] pickLiters(Context c, double km, double f0, double f1, double cl, double cs, double os, double mr, double ms) {
        if (os > 30 && cs / os >= 0.6 && cl > 0.01) return new double[]{cl / (cs / os), 2};
        if (os > 30 && ms / os >= 0.6 && mr > 0.01) return new double[]{mr / (ms / os) * mafK(c), 3};
        if (km >= 10 && !Double.isNaN(f0) && !Double.isNaN(f1)) return new double[]{Math.max(0, f0 - f1), 1};   // η στάθμη έχει βήμα ~1 L: μόνο σε μεγαλύτερες διαδρομές
        return new double[]{0, 0};
    }

    private static void finishFrom(JSONObject o) {
        try {
            double km = o.getDouble("km");
            if (o.has("o0") && o.has("o1")) {
                double d = o.getDouble("o1") - o.getDouble("o0");
                if (d > 0 && d < km * 1.5 + 2) km = d;   // το χιλιομετρητής είναι πιο ακριβές
            }
            long t0 = o.getLong("t0"), t1 = o.getLong("last");
            if (km < 0.3 || t1 - t0 < 60000) return;   // πολύ μικρή: δεν καταγράφεται
            try {   // μάθηση συντελεστή MAF: πτώση στάθμης ≥ 3 L σε διαδρομή με επαρκή MAF
                double fa = o.has("f0") ? o.getDouble("f0") : Double.NaN, fb = o.has("f1") ? o.getDouble("f1") : Double.NaN;
                double os0 = o.optDouble("os", 0), ms0 = o.optDouble("ms", 0), mr0 = o.optDouble("mr", 0);
                if (!Double.isNaN(fa) && !Double.isNaN(fb) && fa - fb >= 3 && os0 > 30 && ms0 / os0 >= 0.6 && mr0 > 0.01) {
                    Prefs.put(app, "k_num", Prefs.f(app, "k_num", 0f) + (float) (fa - fb));
                    Prefs.put(app, "k_den", Prefs.f(app, "k_den", 0f) + (float) (mr0 / (ms0 / os0)));
                }
            } catch (Throwable ignored) {}
            double[] pl = pickLiters(app, km, o.has("f0") ? o.getDouble("f0") : Double.NaN, o.has("f1") ? o.getDouble("f1") : Double.NaN, o.optDouble("cl", 0), o.optDouble("cs", 0), o.optDouble("os", 0), o.optDouble("mr", 0), o.optDouble("ms", 0));
            double liters = pl[0]; boolean meas = pl[1] > 0;
            double price = Prefs.f(app, "fuel_price", 1.80f);
            JSONObject r = new JSONObject();
            r.put("t0", t0); r.put("t1", t1); r.put("km", km);
            r.put("avg", (t1 - t0) > 0 ? km / ((t1 - t0) / 3600000.0) : 0);
            r.put("mv", o.optDouble("mv", 0) > 5 ? km / (o.optDouble("mv", 0) / 3600.0) : 0);
            r.put("max", o.optDouble("max", 0));
            r.put("l", liters); r.put("meas", meas); r.put("calc", pl[1] >= 2); r.put("price", price); r.put("cost", liters * price);
            JSONArray old = new JSONArray(Prefs.s(app, "trips", "[]"));
            JSONArray n = new JSONArray();
            n.put(r);
            for (int i = 0; i < old.length() && n.length() < 100; i++) n.put(old.get(i));
            Prefs.put(app, "trips", n.toString());
        } catch (Throwable ignored) {}
    }

    /** {χλμ, διάρκεια ms, μέση km/h, λίτρα, κόστος, 1=τρέχουσα / 0=τελευταία / -1=καμία, εκτίμηση?1:0} */
    public static double[] live(Context c) {
        try {
            if (active) {
                double km = distKm;
                if (!Double.isNaN(startOdo) && !Double.isNaN(endOdo) && endOdo > startOdo) km = Math.max(km, endOdo - startOdo);
                long ms = System.currentTimeMillis() - startT;
                double avg = ms > 60000 ? km / (ms / 3600000.0) : 0;
                double[] pl = pickLiters(c, km, startFuel, endFuel, calcL, calcSec, onSec, mafRaw, mafSec);
                double l = pl[0], est = pl[1] > 0 ? 0 : 1;
                if (pl[1] > 0) { l = Math.max(l, maxShownL); maxShownL = l; }   // τα λίτρα μιας διαδρομής δεν μειώνονται ποτέ
                return new double[]{km, ms, avg, l, l * Prefs.f(c, "fuel_price", 1.80f), 1, est, maxSpeed, (est == 0 && km >= 0.3) ? l / km * 100 : -1};
            }
            JSONArray a = new JSONArray(Prefs.s(c, "trips", "[]"));
            if (a.length() > 0) {
                JSONObject o = a.getJSONObject(0);
                return new double[]{o.getDouble("km"), o.getLong("t1") - o.getLong("t0"), o.getDouble("avg"), o.getDouble("l"), o.getDouble("cost"), 0, o.optBoolean("meas") ? 0 : 1, o.optDouble("max", 0), (o.optBoolean("meas") && o.getDouble("km") >= 0.3) ? o.getDouble("l") / o.getDouble("km") * 100 : -1};
            }
        } catch (Throwable ignored) {}
        return new double[]{0, 0, 0, 0, 0, -1, 1, 0, -1};
    }

    // ---- σύνολο από το τελευταίο γέμισμα
    /** {χλμ, λίτρα, κόστος, L/100, από πότε ms} για τη δεξαμενή που τρέχει. */
    public static double[] tank(Context c) {
        double km = 0, l = 0, cost = 0;
        long since = Prefs.sp(c).getLong("tank_since", 0);
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "trips", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (o.getLong("t0") >= since) { km += o.getDouble("km"); l += o.getDouble("l"); cost += o.getDouble("cost"); }
            }
            if (active && startT >= since) { double[] t = live(c); km += t[0]; l += t[3]; cost += t[4]; }
        } catch (Throwable ignored) {}
        double cc = calcCons(c);
        if (km < 3) cc = -1;   // μετά το γέμισμα δείχνει «—» μέχρι να υπάρξουν ~3 χλμ
        if (cc > 0) return new double[]{km, l, cost, cc, since};
        float f0 = Prefs.f(c, "tank_f0", -1f);
        double cur = curFuel(c);
        if (f0 > 0 && cur > 0) {
            l = Math.max(0, f0 - cur); cost = l * Prefs.f(c, "fuel_price", 1.80f);
            return new double[]{km, l, cost, (km >= 3 && l >= 1) ? l / km * 100 : 0, since};
        }
        return new double[]{km, l, cost, 0, since};
    }

    /** Προηγούμενη δεξαμενή: {χλμ, λίτρα, κόστος, L/100, από, μέχρι} ή null. */
    public static double[] prevTank(Context c) {
        try {
            String s = Prefs.s(c, "tank_prev", "");
            if (s.length() == 0) return null;
            JSONObject o = new JSONObject(s);
            return new double[]{o.getDouble("km"), o.getDouble("l"), o.getDouble("cost"), o.getDouble("cons"), o.getDouble("from"), o.getDouble("to")};
        } catch (Throwable e) { return null; }
    }

    private static void newTank(long at) {
        resetTank(app, at);
        if (!Double.isNaN(startFuel)) Prefs.put(app, "tank_f0", (float) startFuel);
    }

    /** Μηδενισμός συνόλου (γέμισμα): αρχειοθετεί το σύνολο και ξεκινά καινούργιο από τη στιγμή at. */
    public static void resetTank(Context c, long at) {
        try {
            double[] t = tank(c);
            if (t[0] > 0.5) {
                JSONObject o = new JSONObject();
                o.put("km", t[0]); o.put("l", t[1]); o.put("cost", t[2]); o.put("cons", t[3]); o.put("from", t[4]); o.put("to", at);
                Prefs.put(c, "tank_prev", o.toString());
            }
        } catch (Throwable ignored) {}
        double cf = curFuel(c);
        Car.clearKey("tank_cons"); Car.clearKey("tank_km"); Car.clearKey("tank_l"); Car.clearKey("tank_cost");
        Prefs.sp(c).edit().putLong("tank_since", at).putFloat("tank_f0", cf > 0 ? (float) cf : -1f).apply();
    }

    /** Βαθμονόμηση με την κατανάλωση που δείχνει το ταμπλό για την τρέχουσα διαδρομή. Επιστρέφει το νέο συντελεστή ή -1 αν δεν γίνεται. */
    public static double calibrate(Context c, double dashL100) {
        if (!active || onSec < 60 || mafSec / onSec < 0.6 || mafRaw <= 0) return -1;
        double km = activeKm();
        if (km < 5) return -1;
        double raw = mafRaw / (mafSec / onSec);
        double k = dashL100 * km / 100.0 / raw;
        if (k < 0.2 || k > 1.5) return -1;
        Prefs.put(c, "maf_k_manual", (float) k);
        return k;
    }

    public static void autoCal(Context c) { Prefs.put(c, "maf_k_manual", 0f); }
}
