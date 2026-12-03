package gr.vaggelis.carhome;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Διαβάζει τα δεδομένα του αυτοκινήτου απευθείας από το CAN-box της οθόνης (TW / Hiworld),
 * με τον ίδιο τρόπο που τα διαβάζει η εφαρμογή «Car Info» (android.tw.john.TWUtil).
 * Μήνυμα 0x501 / arg1 0x41, byte[0]==2:  στροφές, ταχύτητα, τάση, εξωτ. θερμοκρασία, χιλιόμετρα, λίτρα καυσίμου.
 */
public final class TwBus {
    public static volatile String status = "TW: δεν ξεκίνησε";
    public static volatile long lastAt = 0;
    public static volatile String lastHex = "";
    public static volatile boolean fogOn = false;
    public static volatile String fogHex = "";
    public static volatile long fogAt = 0;

    private static Object tw;
    private static Method mWrite;
    private static boolean started = false;
    private static Handler main;

    // ---------------------------------------------------------------- καταγραφή για εύρεση πεδίων (πόρτες, λάμπες…)
    public static volatile boolean logging = false;
    public static volatile int logLines = 0;
    public static volatile String logPath = "";
    private static final java.util.HashMap<String, String> lastByKey = new java.util.HashMap<String, String>();
    private static java.io.FileWriter logW;
    private static final java.text.SimpleDateFormat TS = new java.text.SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT);

    private static java.io.File logFile(android.content.Context c) {
        java.io.File dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
        java.io.File f = null;
        try {
            if (dir != null && (dir.exists() || dir.mkdirs())) {
                f = new java.io.File(dir, "CarHome_canlog.txt");
                new java.io.FileWriter(f, true).close();
                return f;
            }
        } catch (Throwable ignored) {}
        dir = c.getExternalFilesDir(null);
        return new java.io.File(dir, "CarHome_canlog.txt");
    }

    public static synchronized String startLog(android.content.Context c) {
        try {
            java.io.File f = logFile(c);
            logW = new java.io.FileWriter(f, true);
            logPath = f.getAbsolutePath();
            lastByKey.clear();
            logging = true;
            logW.write("=== έναρξη " + new java.util.Date() + " ===\n");
            logW.flush();
            return logPath;
        } catch (Throwable t) {
            logging = false;
            return "σφάλμα: " + t.getClass().getSimpleName() + " " + t.getMessage();
        }
    }

    public static synchronized void stopLog() {
        logging = false;
        try { if (logW != null) { logW.write("=== τέλος ===\n"); logW.close(); } } catch (Throwable ignored) {}
        logW = null;
    }

    /** Γραμμή-σημάδι μέσα στο αρχείο, π.χ. «λάμπα ΚΑΜΕΝΗ». */
    public static synchronized void mark(String text) {
        if (!logging || logW == null) return;
        try {
            logW.write(TS.format(new java.util.Date()) + "  ### " + text + "\n");
            logW.flush();
            lastByKey.clear();     // ξαναγράφει όλα τα πακέτα μετά το σημάδι
            logLines++;
        } catch (Throwable ignored) {}
    }

    private static synchronized void logMsg(Message m) {
        if (!logging || logW == null) return;
        try {
            String payload;
            String key = String.format(Locale.ROOT, "%04X/%02X/%02X", m.what, m.arg1, m.arg2);
            if (m.obj instanceof byte[]) {
                byte[] b = ((byte[]) m.obj).clone();
                // το πακέτο ταχύτητας/στροφών αλλάζει συνέχεια: κρατάμε μόνο το σταθερό μέρος
                if (m.what == 0x501 && m.arg1 == 0x41 && b.length >= 13 && b[0] == 2) {
                    for (int i = 1; i <= 8; i++) b[i] = 0;
                    key += "/p2";
                } else if (b.length > 0) {
                    key += "/p" + String.format(Locale.ROOT, "%02X", b[0] & 0xFF);
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < b.length && i < 64; i++) sb.append(String.format(Locale.ROOT, "%02X ", b[i] & 0xFF));
                payload = sb.toString().trim();
            } else {
                payload = String.valueOf(m.obj);
            }
            String old = lastByKey.get(key);
            if (payload.equals(old)) return;
            lastByKey.put(key, payload);
            if (logLines > 20000) return;
            logW.write(TS.format(new java.util.Date()) + "  " + key + "  " + payload + "\n");
            logW.flush();
            logLines++;
        } catch (Throwable ignored) {}
    }

    private static final Handler.Callback CB = new Handler.Callback() {
        @Override public boolean handleMessage(Message m) {
            try {
                if (logging) logMsg(m);
                if (m.what == 0x501 && m.obj instanceof byte[]) {
                    byte[] b = (byte[]) m.obj;
                    lastAt = System.currentTimeMillis();
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < b.length && i < 20; i++) sb.append(String.format(Locale.ROOT, "%02X ", b[i] & 0xFF));
                    lastHex = "arg1=" + String.format("%02X", m.arg1) + " " + sb;
                    if (m.arg1 == 0x41 && b.length >= 13 && b[0] == 2) parse(b);
                    if (m.arg1 == 0x41 && b.length >= 6 && b[0] == 1) {
                        StringBuilder fh = new StringBuilder();
                        for (int i = 0; i < b.length && i < 8; i++) fh.append(String.format(Locale.ROOT, "%02X ", b[i] & 0xFF));
                        fogHex = fh.toString().trim();
                        boolean fog = (b[5] & 0x02) != 0;
                        Car.set("fog", fog ? 1 : 0);
                        fogOn = fog;
                        fogAt = System.currentTimeMillis();
                    }
                }
            } catch (Throwable ignored) {}
            return true;
        }
    };

    private static int u8(byte x) { return x & 0xFF; }

    static void parse(byte[] b) {
        int rpm = (u8(b[1]) << 8) | u8(b[2]);
        double speed = ((u8(b[3]) << 8) | u8(b[4])) / 100.0;
        double volt = ((u8(b[5]) << 8) | u8(b[6])) / 100.0;
        double temp = (short) ((b[7] << 8) | u8(b[8])) / 10.0;
        long km = ((long) u8(b[9]) << 16) | (u8(b[10]) << 8) | u8(b[11]);
        int fuel = u8(b[12]);
        // στροφές / ταχύτητα / τάση απευθείας από το CAN της οθόνης (χωρίς ELM)
        if (rpm >= 0 && rpm < 9000) Car.set("rpm", rpm);
        if (speed >= 0 && speed < 300) { Car.speedRaw = speed; Car.set("speed", Math.round(speed * Car.speedCal)); }
        if (volt > 8 && volt < 17) Car.set("volt", volt);
        if (fuel > 0 && fuel <= 120) Car.set("fuel_l", fuel);
        if (temp > -40 && temp < 70) Car.set("ambient", temp);
        if (km > 0) Car.set("odo", km);
        status = String.format(Locale.ROOT, "TW ✓  %d L · %.1f°C · %d km · %d rpm · %.1f V", fuel, temp, km, rpm, volt);
    }

    public static synchronized void start() {
        if (started) return;
        try {
            Class<?> c = Class.forName("android.tw.john.TWUtil");
            tw = c.getConstructor().newInstance();
            Method open = c.getMethod("open", short[].class);
            Object r = open.invoke(tw, new short[]{0x010a, 0x0501, 0x0508, 0x010b, 0x0201, 0x020b, (short) 0x9f1c});
            if (r instanceof Integer && ((Integer) r) != 0) { status = "TW: open απέτυχε (" + r + ")"; tw = null; return; }
            c.getMethod("start").invoke(tw);
            main = new Handler(Looper.getMainLooper(), CB);
            c.getMethod("addHandler", String.class, Handler.class).invoke(tw, "CarHome", main);
            mWrite = c.getMethod("write", int.class, int.class, int.class, Object.class);
            started = true;
            status = "TW: αναμονή δεδομένων";
            main.post(poll);
        } catch (Throwable t) {
            status = "TW: " + (t instanceof ClassNotFoundException ? "δεν υπάρχει TWUtil" : t.getClass().getSimpleName() + " " + t.getMessage());
            tw = null;
        }
    }

    /** Ζητά από το CAN-box τις σελίδες δεδομένων (όπως κάνει το Car Info). */
    private static final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!started) return;
            try {
                long age = System.currentTimeMillis() - lastAt;
                if (lastAt == 0 || age > 8000) {
                    for (int n = 1; n <= 3; n++) {
                        mWrite.invoke(tw, 0x501, 0x90, 2, new byte[]{0x41, (byte) n});
                        try { Thread.sleep(100); } catch (InterruptedException ignored) {}
                    }
                }
            } catch (Throwable t) { status = "TW write: " + t.getClass().getSimpleName(); }
            main.postDelayed(this, 6000);
        }
    };

    public static boolean live() { return System.currentTimeMillis() - lastAt < 20000; }
}
