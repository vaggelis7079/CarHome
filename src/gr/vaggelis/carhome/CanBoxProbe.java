package gr.vaggelis.carhome;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;

/** Εργαλεία για να βρούμε πώς η οθόνη (CAN-box) δίνει τα στοιχεία στο Car Info. */
public final class CanBoxProbe {
    private CanBoxProbe() {}

    /** Αντιγράφει το APK μιας εγκατεστημένης εφαρμογής στα Downloads. Επιστρέφει τη διαδρομή. */
    public static String exportApk(Context c, String pkg) throws Exception {
        ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null || (!dir.exists() && !dir.mkdirs())) dir = c.getExternalFilesDir(null);
        String label = String.valueOf(c.getPackageManager().getApplicationLabel(ai)).replaceAll("[^A-Za-z0-9_\\-]", "_");
        File out = new File(dir, label + "_" + pkg + ".apk");
        copy(new File(ai.sourceDir), out);
        if (ai.splitSourceDirs != null) {
            int k = 1;
            for (String sp : ai.splitSourceDirs) copy(new File(sp), new File(dir, label + "_split" + (k++) + ".apk"));
        }
        return out.getAbsolutePath();
    }

    private static void copy(File a, File b) throws Exception {
        InputStream in = new FileInputStream(a);
        OutputStream o = new FileOutputStream(b);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        in.close();
        o.close();
    }

    /** Βάζει σε ένα zip τα APK της πλατφόρμας «tw» (Car Info Service, Ρυθμίσεις αυτοκινήτου, Car Choose…). */
    public static String exportTw(Context c) throws Exception {
        PackageManager pm = c.getPackageManager();
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null || (!dir.exists() && !dir.mkdirs())) dir = c.getExternalFilesDir(null);
        File zip = new File(dir, "CarHome_tw_apks.zip");
        java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new FileOutputStream(zip));
        int n = 0;
        for (PackageInfo p : pm.getInstalledPackages(0)) {
            String pk = p.packageName;
            boolean want = pk.equals("com.tw.carinfoservice") || pk.equals("com.tw.car") || pk.equals("com.tw.carchoose")
                    || (pk.startsWith("com.tw.") && (pk.contains("car") || pk.contains("can") || pk.contains("info") || pk.contains("radio") || pk.contains("music")))
                    || (pk.contains("radio") && !pk.contains("e-radio") && !pk.startsWith("com.google") && !pk.startsWith("com.android"));
            if (!want) continue;
            File f = new File(p.applicationInfo.sourceDir);
            z.putNextEntry(new java.util.zip.ZipEntry(pk + ".apk"));
            InputStream in = new FileInputStream(f);
            byte[] buf = new byte[65536];
            int k;
            while ((k = in.read(buf)) > 0) z.write(buf, 0, k);
            in.close();
            z.closeEntry();
            n++;
        }
        z.close();
        if (n == 0) throw new Exception("δεν βρέθηκαν εφαρμογές com.tw.*");
        return zip.getAbsolutePath() + "  (" + n + " εφαρμογές, " + (zip.length() / 1024) + " KB)";
    }

    /** Περιγραφή των κλάσεων επικοινωνίας με το CAN-box (TWUtil), αν υπάρχουν στο σύστημα. */
    public static String twClasses() {
        StringBuilder s = new StringBuilder();
        for (String cn : new String[]{"android.tw.john.TWUtil", "com.tw.john.TWUtil", "android.tw.TWUtil"}) {
            try {
                Class<?> k = Class.forName(cn);
                s.append(cn).append(" ✓\n");
                for (java.lang.reflect.Method m : k.getDeclaredMethods()) {
                    StringBuilder a = new StringBuilder();
                    for (Class<?> t : m.getParameterTypes()) a.append(t.getSimpleName()).append(",");
                    s.append("   ").append(m.getReturnType().getSimpleName()).append(" ").append(m.getName()).append("(").append(a).append(")\n");
                }
                for (java.lang.reflect.Constructor<?> m : k.getDeclaredConstructors()) {
                    StringBuilder a = new StringBuilder();
                    for (Class<?> t : m.getParameterTypes()) a.append(t.getSimpleName()).append(",");
                    s.append("   new(").append(a).append(")\n");
                }
            } catch (Throwable t) { s.append(cn).append(" ✗\n"); }
        }
        File[] fw = new File("/system/framework").listFiles();
        if (fw != null) for (File f : fw) if (f.getName().toLowerCase(Locale.ROOT).contains("tw")) s.append("framework: ").append(f.getName()).append("\n");
        File[] dev = new File("/dev").listFiles();
        if (dev != null) for (File f : dev) if (f.getName().toLowerCase(Locale.ROOT).startsWith("tw")) s.append("/dev/").append(f.getName()).append("\n");
        return s.toString();
    }

    /** Αναφορά: εφαρμογές CAN/Car Info, ιδιότητες συστήματος και ρυθμίσεις με σχετικά ονόματα. */
    public static String report(Context c) {
        StringBuilder s = new StringBuilder();
        String[] keys = {"can", "car", "oil", "fuel", "mileage", "odo", "outdoor", "temp", "syu", "fyt", "hiworld", "raise", "xbs", "ts.", "junsun", "mcu"};
        s.append("=== Εφαρμογές ===\n");
        PackageManager pm = c.getPackageManager();
        List<PackageInfo> pk = pm.getInstalledPackages(0);
        for (PackageInfo p : pk) {
            String l = String.valueOf(p.applicationInfo.loadLabel(pm));
            String k = (p.packageName + " " + l).toLowerCase(Locale.ROOT);
            if (k.contains("can") || k.contains("car") || k.contains("info") || k.contains("syu") || k.contains("mcu")
                    || k.contains("fyt") || k.contains("ts.") || k.contains("vehicle") || k.contains("junsun"))
                s.append(l).append("  ·  ").append(p.packageName).append("\n");
        }
        s.append("\n=== Επικοινωνία TW ===\n").append(twClasses());
        s.append("\n=== Ιδιότητες συστήματος ===\n");
        try {
            Process pr = Runtime.getRuntime().exec("getprop");
            BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream()));
            String ln;
            while ((ln = r.readLine()) != null) {
                String lo = ln.toLowerCase(Locale.ROOT);
                for (String k : keys) if (lo.contains(k)) { s.append(ln).append("\n"); break; }
            }
            r.close();
        } catch (Throwable t) { s.append("(").append(t.getMessage()).append(")\n"); }
        for (String table : new String[]{"system", "global", "secure"}) {
            s.append("\n=== Settings.").append(table).append(" ===\n");
            try {
                android.database.Cursor cu = c.getContentResolver().query(android.net.Uri.parse("content://settings/" + table), new String[]{"name", "value"}, null, null, null);
                if (cu != null) {
                    while (cu.moveToNext()) {
                        String n = cu.getString(0), v = cu.getString(1);
                        String lo = (n + "").toLowerCase(Locale.ROOT);
                        for (String k : keys) if (lo.contains(k)) { s.append(n).append(" = ").append(v).append("\n"); break; }
                    }
                    cu.close();
                }
            } catch (Throwable t) { s.append("(").append(t.getMessage()).append(")\n"); }
        }
        return s.toString();
    }

    public static String saveReport(Context c, String text) {
        try {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null || (!dir.exists() && !dir.mkdirs())) dir = c.getExternalFilesDir(null);
            File f = new File(dir, "CarHome_canbox.txt");
            FileOutputStream o = new FileOutputStream(f);
            o.write(text.getBytes("UTF-8"));
            o.close();
            return f.getAbsolutePath();
        } catch (Throwable t) { return null; }
    }
}
