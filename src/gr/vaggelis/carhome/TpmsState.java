package gr.vaggelis.carhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Κοινή κατάσταση TPMS (μέσα στη διεργασία) + αποκωδικοποίηση πλαισίων.
 *
 * Αποκωδικοποίηση (υπόθεση, ρυθμίζεται από τις Ρυθμίσεις):
 *   55 AA LEN POS PRESS TEMP STATUS ... CHK
 *   kPa = PRESS * factor + offset,  °C = TEMP - tempOff
 *   CHK = XOR (ή άθροισμα) όλων των προηγούμενων bytes.
 * Το παράθυρο «Παρακολούθηση USB» δείχνει τα ακατέργαστα bytes ώστε να
 * επιβεβαιωθεί/διορθωθεί το πρωτόκολλο.
 */
public final class TpmsState {
    private TpmsState() {}

    public static final int FL = 0, FR = 1, RL = 2, RR = 3, SP = 4;
    public static final String[] NAMES = {"Εμπρός αριστερά", "Εμπρός δεξιά", "Πίσω αριστερά", "Πίσω δεξιά", "Εφεδρικό"};
    public static final String[] SHORT = {"ΕΑ", "ΕΔ", "ΠΑ", "ΠΔ", "ΡΕ"};

    public static final int LV_NONE = 0, LV_OK = 1, LV_STALE = 2, LV_WARN = 3, LV_ALARM = 4;
    public static final long STALE_MS = 20 * 60 * 1000L;

    public static class Tyre {
        public float kpa = Float.NaN;
        public int temp = Integer.MIN_VALUE;
        public int status = 0;
        public long at = 0;           // System.currentTimeMillis
        public boolean live = false;  // ήρθε σε αυτή τη συνεδρία
    }

    public interface Listener { void onTpms(); }

    public static final Tyre[] T = {new Tyre(), new Tyre(), new Tyre(), new Tyre(), new Tyre()};
    public static volatile String conn = "Αναζήτηση USB…";
    public static volatile String device = "";
    public static volatile boolean connected = false;
    public static volatile int frames = 0, badFrames = 0;
    /** Πότε ήρθε τελευταίο έγκυρο πλαίσιο ελαστικού, και πότε συνδέθηκε το USB. */
    public static volatile long lastFrameAt = 0, connAt = 0;
    public static final long RX_MS = 2 * 60 * 1000L;

    /** Συνδεδεμένο ΚΑΙ έρχονται πραγματικά δεδομένα από τους αισθητήρες. */
    public static boolean receiving() {
        return connected && lastFrameAt > 0 && System.currentTimeMillis() - lastFrameAt < RX_MS;
    }

    public static String rxAge() {
        if (lastFrameAt <= 0) return "κανένα δεδομένο ακόμα";
        long s = (System.currentTimeMillis() - lastFrameAt) / 1000;
        return s < 90 ? "πριν " + s + " δλ" : "πριν " + (s / 60) + " λ";
    }
    public static volatile long bytes = 0;

    private static final StringBuilder RAW = new StringBuilder();
    private static final StringBuilder FR_LOG = new StringBuilder();
    private static final List<Listener> LS = new ArrayList<Listener>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean loaded = false;
    private static boolean notifyPosted = false;

    // ------------------------------------------------------------------ listeners

    public static void add(Listener l) { synchronized (LS) { if (!LS.contains(l)) LS.add(l); } }
    public static void remove(Listener l) { synchronized (LS) { LS.remove(l); } }

    public static void changed() {
        synchronized (LS) {
            if (notifyPosted) return;
            notifyPosted = true;
        }
        MAIN.post(new Runnable() {
            @Override public void run() {
                List<Listener> copy;
                synchronized (LS) { notifyPosted = false; copy = new ArrayList<Listener>(LS); }
                for (Listener l : copy) { try { l.onTpms(); } catch (Throwable ignored) {} }
            }
        });
    }

    // ------------------------------------------------------------------ αποθήκευση

    public static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        SharedPreferences sp = Prefs.sp(c);
        for (int i = 0; i < 5; i++) {
            T[i].kpa = sp.getFloat("t" + i + "k", Float.NaN);
            T[i].temp = sp.getInt("t" + i + "t", Integer.MIN_VALUE);
            T[i].at = sp.getLong("t" + i + "a", 0);
            T[i].status = sp.getInt("t" + i + "s", 0);
        }
    }

    private static void save(Context c, int i) {
        Prefs.sp(c).edit()
                .putFloat("t" + i + "k", T[i].kpa)
                .putInt("t" + i + "t", T[i].temp)
                .putLong("t" + i + "a", T[i].at)
                .putInt("t" + i + "s", T[i].status)
                .apply();
    }

    // ------------------------------------------------------------------ επίπεδα

    public static int level(Context c, int i) {
        Tyre t = T[i];
        if (Float.isNaN(t.kpa)) return LV_NONE;
        boolean alarm = t.kpa < Prefs.lowKpa(c) || t.kpa > Prefs.highKpa(c)
                || (t.temp != Integer.MIN_VALUE && t.temp >= Prefs.highTemp(c))
                || ((t.status & 0x08) != 0 && System.currentTimeMillis() - t.at < STALE_MS);
        if (alarm) return LV_ALARM;
        if (System.currentTimeMillis() - t.at > STALE_MS || !t.live) return LV_STALE;
        boolean warn = t.kpa < Prefs.lowKpa(c) + 10f || (t.status & 0x10) != 0;
        return warn ? LV_WARN : LV_OK;
    }

    public static int worst(Context c) {
        int w = LV_NONE;
        int n = Prefs.b(c, Prefs.SPARE, true) ? 5 : 4;
        for (int i = 0; i < n; i++) w = Math.max(w, level(c, i));
        return w;
    }

    // ------------------------------------------------------------------ raw / logs

    public static void raw(byte[] b, int n) {
        synchronized (RAW) {
            for (int i = 0; i < n; i++) RAW.append(String.format(Locale.US, "%02X ", b[i] & 0xFF));
            if (RAW.length() > 6000) RAW.delete(0, RAW.length() - 4500);
        }
        bytes += n;
    }

    public static String rawText() { synchronized (RAW) { return RAW.toString(); } }

    public static void frameLog(String s) {
        synchronized (FR_LOG) {
            FR_LOG.insert(0, s + "\n");
            if (FR_LOG.length() > 5000) FR_LOG.setLength(4000);
        }
    }

    public static String frameText() { synchronized (FR_LOG) { return FR_LOG.toString(); } }

    public static void clearLogs() {
        synchronized (RAW) { RAW.setLength(0); }
        synchronized (FR_LOG) { FR_LOG.setLength(0); }
        frames = 0; badFrames = 0; bytes = 0;
    }

    // ------------------------------------------------------------------ parser

    public static final class Parser {
        private final byte[] buf = new byte[512];
        private int len = 0;
        private final Context c;
        private final Sender out;
        private boolean seedSent = false;
        public Parser(Context c) { this(c, null); }
        public Parser(Context c, Sender out) { this.c = c.getApplicationContext(); this.out = out; }

        /** Επιστρέφει τη θέση (0..4) αν άλλαξε κάποιο ελαστικό, αλλιώς -1. */
        public int feed(byte[] data, int n) {
            int changed = -1;
            for (int k = 0; k < n; k++) {
                if (len >= buf.length) len = 0;
                buf[len++] = data[k];
                int r = tryFrame();
                if (r >= 0) changed = r;
            }
            return changed;
        }

        private int tryFrame() {
            // συγχρονισμός στην κεφαλίδα 55 AA
            while (len >= 2 && !((buf[0] & 0xFF) == 0x55 && (buf[1] & 0xFF) == 0xAA)) shift(1);
            if (len < 3) return -1;
            int L = buf[2] & 0xFF;
            if (L < 6 || L > 32) { shift(1); return -1; }
            if (len < L) return -1;

            int x = 0, s = 0;
            for (int i = 0; i < L - 1; i++) { x ^= buf[i] & 0xFF; s += buf[i] & 0xFF; }
            int chk = buf[L - 1] & 0xFF;
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < L; i++) hex.append(String.format(Locale.US, "%02X ", buf[i] & 0xFF));
            if (chk != x && chk != (s & 0xFF)) {
                badFrames++;
                frameLog("✗ " + hex + "(λάθος checksum)");
                shift(1);
                return -1;
            }
            frames++;
            lastFrameAt = System.currentTimeMillis();
            int result = -1;
            int k3 = buf[3] & 0xFF;
            if (L == 8) {
                // κατάσταση ελαστικού (στέλνεται κάθε ~4 δ)
                int posRaw = k3;
                int p = buf[4] & 0xFF;
                int t = buf[5] & 0xFF;
                int st = buf[6] & 0xFF;
                int pos = mapPos(posRaw, Prefs.posmap(c));
                float kpa = p * Prefs.factor(c) + Prefs.offset(c);
                int temp = t - Prefs.tempOff(c);
                String flags = ((st & 0x20) != 0 ? " χωρίς σήμα" : "") + ((st & 0x08) != 0 ? " ΔΙΑΡΡΟΗ" : "")
                        + ((st & 0x10) != 0 ? " χαμηλή μπαταρία" : "");
                String desc = (pos >= 0 ? SHORT[pos] : "θέση " + String.format(Locale.US, "%02X", posRaw))
                        + " " + Prefs.fmtPressure(c, kpa) + Prefs.unitName(c) + " " + temp + "°C" + flags;
                frameLog("✓ " + hex + " " + desc);
                if (pos >= 0 && p != 0xFF) {
                    Tyre ty = T[pos];
                    ty.kpa = kpa;
                    ty.temp = temp;
                    ty.status = st;
                    ty.at = System.currentTimeMillis();
                    ty.live = (st & 0x20) == 0;
                    save(c, pos);
                    result = pos;
                }
                if (!seedSent && out != null) {
                    seedSent = true;
                    send(out, new byte[]{0x55, (byte) 0xAA, 6, 0x5B, (byte) (System.currentTimeMillis() & 0xFF), 0});
                }
            } else if (L == 6 && k3 == 0x00 && (buf[4] & 0xFF) == 0x88) {
                frameLog("♥ " + hex + "heartbeat");
                if (out != null) send(out, new byte[]{0x55, (byte) 0xAA, 6, 0, 0, 0});
            } else if (L == 6 && k3 == 0x18) {
                int pos = mapPos(buf[4] & 0xFF, 0);
                event = "Ο αισθητήρας " + (pos >= 0 ? NAMES[pos] : "?") + " καταχωρήθηκε ✓";
                frameLog("★ " + hex + event);
            } else if (L == 6 && k3 == 0xB5) {
                frameLog("· " + hex + "επιβεβαίωση γνησιότητας");
            } else if (L == 9) {
                int pos = k3 >= 1 && k3 <= 5 ? k3 - 1 : -1;
                String id = String.format(Locale.US, "%02X%02X%02X%02X", buf[4] & 0xFF, buf[5] & 0xFF, buf[6] & 0xFF, buf[7] & 0xFF);
                if (pos >= 0) IDS[pos] = id;
                frameLog("# " + hex + (pos >= 0 ? SHORT[pos] : "?") + " ID " + id);
            } else if (L == 7 && k3 == 0x30) {
                event = "Η εναλλαγή ελαστικών έγινε ✓";
                frameLog("⇄ " + hex + event);
            } else {
                frameLog("· " + hex);
            }
            shift(L);
            return result;
        }

        private void shift(int n) {
            if (n >= len) { len = 0; return; }
            System.arraycopy(buf, n, buf, 0, len - n);
            len -= n;
        }
    }

    public interface Sender { void write(byte[] b); }

    public static final String[] IDS = new String[5];
    public static volatile String event = "";

    /** Συμπληρώνει το XOR στο τελευταίο byte και στέλνει. */
    public static void send(Sender out, byte[] b) {
        int x = b[0] & 0xFF;
        for (int i = 1; i < b.length - 1; i++) x ^= b[i] & 0xFF;
        b[b.length - 1] = (byte) x;
        out.write(b);
    }

    /** Θέσεις όπως τις θέλει το dongle: ΕΑ 00, ΕΔ 01, ΠΑ 10, ΠΔ 11, ρεζέρβα 05. */
    public static final int[] DEV_POS = {0x00, 0x01, 0x10, 0x11, 0x05};

    /** Τρία συνηθισμένα σχήματα αρίθμησης θέσεων. */
    public static int mapPos(int raw, int scheme) {
        switch (scheme) {
            case 1: // 1,2,3,4,5
                if (raw >= 1 && raw <= 5) return raw - 1;
                return -1;
            case 2: // 0,1,2,3,4
                if (raw >= 0 && raw <= 4) return raw;
                return -1;
            default: // 00,01,10,11,05
                switch (raw) {
                    case 0x00: return FL;
                    case 0x01: return FR;
                    case 0x10: return RL;
                    case 0x11: return RR;
                    case 0x05: return SP;
                    default: return -1;
                }
        }
    }

    public static final String[] POSMAP_NAMES = {"A (00·01·10·11·05)", "B (01·02·03·04·05)", "C (00·01·02·03·04)"};
}
