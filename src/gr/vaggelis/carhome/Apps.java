package gr.vaggelis.carhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Λίστα εφαρμογών, εκκίνηση και επιλογέας. */
public final class Apps {
    private Apps() {}

    public static class App {
        public String pkg, cls, label;
        public Drawable icon;
        public String id() { return pkg + "/" + cls; }
    }

    public interface Pick { void picked(App a); }

    public static List<App> list(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = pm.queryIntentActivities(q, 0);
        List<App> out = new ArrayList<App>();
        for (ResolveInfo ri : ris) {
            if (ri.activityInfo.packageName.equals(c.getPackageName()) && !ri.activityInfo.name.endsWith(".RadioActivity") && !ri.activityInfo.name.endsWith(".Mp3Activity") && !ri.activityInfo.name.endsWith(".TripActivity")) continue;
            App a = new App();
            a.pkg = ri.activityInfo.packageName;
            a.cls = ri.activityInfo.name;
            a.label = String.valueOf(ri.loadLabel(pm));
            try { a.icon = ri.loadIcon(pm); } catch (Throwable ignored) {}
            out.add(a);
        }
        Collections.sort(out, new Comparator<App>() {
            @Override public int compare(App x, App y) { return x.label.compareToIgnoreCase(y.label); }
        });
        return out;
    }

    public static App find(Context c, String id) {
        if (id == null || id.length() == 0 || !id.contains("/")) return null;
        String[] p = id.split("/", 2);
        PackageManager pm = c.getPackageManager();
        try {
            ComponentName cn = new ComponentName(p[0], p[1]);
            android.content.pm.ActivityInfo ai = pm.getActivityInfo(cn, 0);
            App a = new App();
            a.pkg = p[0];
            a.cls = p[1];
            a.label = String.valueOf(ai.loadLabel(pm));
            a.icon = ai.loadIcon(pm);
            return a;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Εφαρμογές που χρειάζονται τον ELM327 — όσο είναι ανοιχτές, το CarHome τον αφήνει ελεύθερο. */
    public static boolean usesObd(Context c, String pkg) {
        String label = "";
        try { label = String.valueOf(c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0))); }
        catch (Throwable ignored) {}
        String k = (pkg + " " + label).toLowerCase(java.util.Locale.ROOT);
        return k.contains("torque") || k.contains("dpf") || k.contains("obd") || k.contains("carscanner")
                || k.contains("car scanner") || k.contains("elm327") || k.contains("vcds") || k.contains("obdeleven");
    }

    // ------------------------------------------------------------ παράθυρο χάρτη
    /** Θέση του παραθύρου του χάρτη στην οθόνη (null αν δεν υπάρχει χάρτης). */
    public static volatile android.graphics.Rect winRect;
    /** true = όλες οι εφαρμογές ανοίγουν μέσα στο παράθυρο του χάρτη. */
    public static volatile boolean winAll = false;
    public static volatile long lastLaunchAt = 0;

    /** Υποστηρίζει / έχει ενεργοποιημένα αιωρούμενα παράθυρα (freeform) το σύστημα; */
    public static boolean freeformOn(Context c) {
        try {
            if (c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)) return true;
            return android.provider.Settings.Global.getInt(c.getContentResolver(), "enable_freeform_support", 0) != 0;
        } catch (Throwable t) { return false; }
    }

    public static boolean canWriteSecure(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    /** Ενεργοποιεί τα αιωρούμενα παράθυρα (χρειάζεται μία φορά: adb shell pm grant … WRITE_SECURE_SETTINGS). */
    public static boolean enableFreeform(Context c) {
        try {
            android.content.ContentResolver r = c.getContentResolver();
            android.provider.Settings.Global.putInt(r, "enable_freeform_support", 1);
            android.provider.Settings.Global.putInt(r, "force_resizable_activities", 1);
            android.provider.Settings.Global.putInt(r, "enable_non_resizable_multi_window", 1);
            return true;
        } catch (Throwable t) { return false; }
    }

    public static final String ADB_GRANT = "adb shell pm grant gr.vaggelis.carhome android.permission.WRITE_SECURE_SETTINGS";

    private static Intent intentFor(Context c, String pkg, String cls) {
        Intent i;
        if (cls != null && cls.length() > 0) i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(new ComponentName(pkg, cls));
        else i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return i;
    }

    /** Ανοίγει την εφαρμογή μέσα στο παράθυρο του χάρτη. Επιστρέφει false αν δεν γίνεται. */
    public static boolean launchInWindow(Context c, String pkg, String cls) {
        android.graphics.Rect r = winRect;
        if (r == null || r.width() < 50) return false;
        if (usesObd(c, pkg)) CarService.pauseObd(c);
        Intent i = intentFor(c, pkg, cls);
        if (i == null) return false;
        if (!freeformOn(c) && canWriteSecure(c)) enableFreeform(c);
        try {
            android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
            o.setLaunchBounds(new android.graphics.Rect(r));
            try { android.app.ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class).invoke(o, 5); } catch (Throwable ignored) {}
            c.startActivity(i, o.toBundle());
            Prefs.put(c, "win_pkg", pkg);
            Prefs.put(c, "win_cls", cls != null ? cls : "");
            lastLaunchAt = System.currentTimeMillis();
            return true;
        } catch (Throwable t) { return false; }
    }

    public static void launch(Context c, String pkg, String cls) {
        if (winAll && !c.getPackageName().equals(pkg) && launchInWindow(c, pkg, cls)) return;
        if (usesObd(c, pkg)) CarService.pauseObd(c);
        lastLaunchAt = System.currentTimeMillis();
        try {
            Intent i = intentFor(c, pkg, cls);
            if (i == null) throw new RuntimeException();
            c.startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(c, "Δεν ανοίγει: " + pkg, Toast.LENGTH_SHORT).show();
        }
    }

    public static boolean installed(Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Throwable t) { return false; }
    }

    /** Επιλογέας εφαρμογής (με «Κενό» στην αρχή). */
    public static void picker(final Activity a, String title, final Pick cb) {
        final List<App> apps = list(a);
        final App none = new App();
        none.label = "— Κενή θέση —";
        none.pkg = "";
        none.cls = "";
        apps.add(0, none);
        BaseAdapter ad = new BaseAdapter() {
            @Override public int getCount() { return apps.size(); }
            @Override public Object getItem(int i) { return apps.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup parent) {
                LinearLayout row;
                if (v instanceof LinearLayout) row = (LinearLayout) v;
                else {
                    row = Ui.hbox(a);
                    row.setPadding(Ui.dp(a, 16), Ui.dp(a, 8), Ui.dp(a, 16), Ui.dp(a, 8));
                    ImageView iv = new ImageView(a);
                    row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40)));
                    TextView tv = Ui.text(a, "", 17, Ui.TXT, null);
                    tv.setPadding(Ui.dp(a, 16), 0, 0, 0);
                    tv.setGravity(Gravity.CENTER_VERTICAL);
                    row.addView(tv);
                }
                App ap = apps.get(i);
                ((ImageView) row.getChildAt(0)).setImageDrawable(ap.icon);
                ((TextView) row.getChildAt(1)).setText(ap.label);
                return row;
            }
        };
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setAdapter(ad, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int i) { cb.picked(apps.get(i)); }
                })
                .setNegativeButton("Άκυρο", null)
                .show();
    }
}
