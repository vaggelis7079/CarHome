package gr.vaggelis.carhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Κόστος διαδρομής: τιμή καυσίμου, τρέχουσα διαδρομή και ιστορικό. */
public class TripActivity extends Activity {
    private LinearLayout list;
    private final Handler h = new Handler();
    private TextView priceV, consV;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.load(this);
        getWindow().getDecorView().setBackgroundColor(Ui.BG);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        LinearLayout root = Ui.vbox(this);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), 0);
        LinearLayout top = Ui.hbox(this);
        TextView back = Ui.text(this, "‹", 34, Ui.TXT, Ui.THIN);
        back.setPadding(0, 0, Ui.dp(this, 18), 0);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        top.addView(back);
        top.addView(Ui.text(this, "Κόστος διαδρομής", 24, Ui.TXT, Ui.LIGHT));
        root.addView(top, Ui.lp(-1, Ui.dp(this, 56), 0));
        ScrollView sv = new ScrollView(this);
        list = Ui.vbox(this);
        list.setPadding(0, 0, 0, Ui.dp(this, 24));
        sv.addView(list);
        root.addView(sv, Ui.lp(-1, 0, 1f));
        setContentView(root);
        render();
    }

    @Override protected void onResume() { super.onResume(); h.postDelayed(tick, 3000); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }
    private final Runnable tick = new Runnable() { @Override public void run() { render(); h.postDelayed(this, 3000); } };

    private LinearLayout card() {
        LinearLayout r = Ui.vbox(this);
        r.setBackground(Ui.card(this, Ui.CARD, Ui.LINE, 14));
        r.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 12));
        LinearLayout.LayoutParams lp = Ui.lp(-1, -2, 0);
        lp.bottomMargin = Ui.dp(this, 6);
        list.addView(r, lp);
        return r;
    }

    private void section(String s) {
        TextView t = Ui.text(this, s.toUpperCase(new Locale("el")), 12, Ui.ACCENT, Ui.MED);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 18), 0, Ui.dp(this, 8));
        list.addView(t);
    }

    private TextView small(LinearLayout r, String s, View.OnClickListener l) {
        TextView t = Ui.text(this, s, 24, Ui.TXT, Ui.LIGHT);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.card(this, Ui.BG, Ui.LINE, 12));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 48));
        lp.leftMargin = Ui.dp(this, 6);
        r.addView(t, lp);
        return t;
    }

    private void stepper(String label, final String key, final float def, final float step, final float min, final float max, final String unit) {
        LinearLayout r = Ui.hbox(this);
        r.setBackground(Ui.card(this, Ui.CARD, Ui.LINE, 14));
        r.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 8), 0);
        r.setMinimumHeight(Ui.dp(this, 62));
        r.addView(Ui.text(this, label, 17, Ui.TXT, null), Ui.lp(0, -2, 1f));
        final TextView v = Ui.text(this, "", 17, Ui.SUB, Ui.COND);
        v.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 12), 0);
        r.addView(v);
        v.setText(String.format(Locale.US, "%.2f %s", Prefs.f(this, key, def), unit));
        View.OnClickListener dn = new View.OnClickListener() { @Override public void onClick(View x) { bump(key, def, -step, min, max, v, unit); } };
        View.OnClickListener up = new View.OnClickListener() { @Override public void onClick(View x) { bump(key, def, step, min, max, v, unit); } };
        small(r, "−", dn);
        small(r, "+", up);
        LinearLayout.LayoutParams lp = Ui.lp(-1, -2, 0);
        lp.bottomMargin = Ui.dp(this, 6);
        list.addView(r, lp);
    }

    private void bump(String key, float def, float d, float min, float max, TextView v, String unit) {
        float f = Math.round((Prefs.f(this, key, def) + d) * 100f) / 100f;
        f = Math.max(min, Math.min(max, f));
        Prefs.put(this, key, f);
        v.setText(String.format(Locale.US, "%.2f %s", f, unit));
    }

    private static String dur(long ms) {
        long m = ms / 60000;
        return m >= 60 ? (m / 60) + " ω " + (m % 60) + " λ" : m + " λ";
    }

    private void render() {
        list.removeAllViews();
        section("Τιμή καυσίμου");
        stepper("Τιμή ανά λίτρο", "fuel_price", 1.80f, 0.01f, 0.5f, 4f, "€/L");

        section("Διαδρομή");
        final TripView tv = new TripView(this).config("km:t,avg:t,time:t,liters:t,cost:t,cons:t,tall:t,hist:t", true);
        tv.update();
        list.addView(tv, Ui.lp(-1, Ui.dp(this, 150), 0));

        section("Βαθμονόμηση κατανάλωσης");
        LinearLayout cal = card();
        cal.addView(Ui.text(this, String.format(Locale.US, "Συντελεστής MAF ×%.2f  (%s)", Trip.mafK(this), Prefs.f(this, "maf_k_manual", 0f) > 0 ? "χειροκίνητος" : "αυτόματος"), 17, Ui.TXT, null));
        TextView cb = Ui.text(this, "Βαθμονόμηση με το ταμπλό (πάτα και γράψε τα L/100 που δείχνει το αυτοκίνητο)", 16, Ui.ACCENT, null);
        cb.setPadding(0, Ui.dp(this, 10), 0, 0);
        cb.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            final EditText et = new EditText(TripActivity.this);
            et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            et.setHint("π.χ. 5.0");
            new AlertDialog.Builder(TripActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Μέση κατανάλωση ταμπλό (L/100) για τη διαδρομή που τρέχει")
                    .setView(et)
                    .setPositiveButton("OK", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int i) {
                        try {
                            double k = Trip.calibrate(TripActivity.this, Double.parseDouble(et.getText().toString().replace(',', '.')));
                            Toast.makeText(TripActivity.this, k > 0 ? String.format(Locale.US, "Συντελεστής ×%.2f", k) : "Χρειάζεται τρέχουσα διαδρομή ≥ 5 χλμ με MAF", Toast.LENGTH_LONG).show();
                        } catch (Throwable e) { Toast.makeText(TripActivity.this, "Λάθος αριθμός", Toast.LENGTH_SHORT).show(); }
                        render();
                    } })
                    .setNegativeButton("Άκυρο", null).show();
        } });
        cal.addView(cb);
        TextView ca = Ui.text(this, "Επιστροφή σε αυτόματο συντελεστή", 15, Ui.SUB, null);
        ca.setPadding(0, Ui.dp(this, 8), 0, 0);
        ca.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Trip.autoCal(TripActivity.this); render(); } });
        cal.addView(ca);

        section("Σύνολο από το τελευταίο γέμισμα");
        double[] tnk = Trip.tank(this);
        LinearLayout tcd = card();
        tcd.addView(Ui.text(this, String.format(Locale.US, "%.1f χλμ   ·   %.1f L   ·   %.2f €", tnk[0], tnk[1], tnk[2]), 20, Ui.ACCENT, null));
        tcd.addView(Ui.text(this, String.format(Locale.US, "μ.ο. κατανάλωση %s   ·   από %s", tnk[3] > 0 ? String.format(Locale.US, "%.1f L/100", tnk[3]) : "— (δεν μετριέται)", tnk[4] > 0 ? new SimpleDateFormat("dd/MM HH:mm").format(new Date((long) tnk[4])) : "την αρχή"), 14, Ui.SUB, null));
        double[] pt = Trip.prevTank(this);
        if (pt != null) tcd.addView(Ui.text(this, String.format(Locale.US, "Προηγούμενο γέμισμα: %.1f χλμ  ·  %.1f L  ·  %.2f €  ·  %.1f L/100", pt[0], pt[1], pt[2], pt[3]), 14, Ui.SUB, null));
        TextView rs = Ui.text(this, "Μηδενισμός συνόλου (γέμισα τώρα)", 16, 0xFFFF6A5E, null);
        rs.setPadding(0, Ui.dp(this, 10), 0, 0);
        rs.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            new AlertDialog.Builder(TripActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Μηδενισμός συνόλου;")
                    .setMessage("Το σύνολο αποθηκεύεται ως «προηγούμενο γέμισμα» και μετράει από την αρχή.")
                    .setPositiveButton("Μηδενισμός", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int i) { Trip.resetTank(TripActivity.this, System.currentTimeMillis()); render(); } })
                    .setNegativeButton("Άκυρο", null).show();
        } });
        tcd.addView(rs);
        TextView note2 = Ui.text(this, "Μηδενίζει και μόνο του όταν η στάθμη της δεξαμενής ανέβει πάνω από 5 L ανάμεσα σε δύο διαδρομές.", 12, Ui.SUB, null);
        note2.setPadding(0, Ui.dp(this, 6), 0, 0);
        tcd.addView(note2);

        section("Ιστορικό");
        JSONArray a;
        try { a = new JSONArray(Prefs.s(this, "trips", "[]")); } catch (Throwable t) { a = new JSONArray(); }
        double tk = 0, tl = 0, tc = 0;
        SimpleDateFormat df = new SimpleDateFormat("dd/MM HH:mm");
        for (int i = 0; i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i);
                tk += o.getDouble("km"); tl += o.getDouble("l"); tc += o.getDouble("cost");
                LinearLayout r = card();
                r.addView(Ui.text(this, df.format(new Date(o.getLong("t0"))) + "   ·   " + dur(o.getLong("t1") - o.getLong("t0")), 14, Ui.SUB, null));
                r.addView(Ui.text(this, String.format(Locale.US, "%.1f χλμ   ·   μ.ο. %.0f χλμ/ώρα (κίνηση %.0f)   ·   μέγ. %.0f", o.getDouble("km"), o.getDouble("avg"), o.getDouble("mv"), o.getDouble("max")), 16, Ui.TXT, null));
                r.addView(Ui.text(this, (o.optBoolean("meas") ? String.format(Locale.US, "%.1f L   ·   %.2f €", o.getDouble("l"), o.getDouble("cost")) + (o.getDouble("km") >= 0.3 ? String.format(Locale.US, "   ·   %.1f L/100", o.getDouble("l") / o.getDouble("km") * 100) : "") : "Δεν μετρήθηκε καύσιμο"), 18, Ui.ACCENT, null));
            } catch (Throwable ignored) {}
        }
        if (a.length() == 0) card().addView(Ui.text(this, "Καμία διαδρομή ακόμα.", 16, Ui.SUB, null));
        else {
            LinearLayout t = card();
            t.addView(Ui.text(this, String.format(Locale.US, "Σύνολο %d διαδρομών: %.1f χλμ  ·  %.1f L  ·  %.2f €", a.length(), tk, tl, tc), 17, Ui.TXT, null));
            TextView clr = Ui.text(this, "Καθαρισμός ιστορικού", 16, 0xFFFF6A5E, null);
            clr.setPadding(0, Ui.dp(this, 10), 0, 0);
            clr.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                new AlertDialog.Builder(TripActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Διαγραφή ιστορικού διαδρομών;")
                        .setPositiveButton("Διαγραφή", new DialogInterface.OnClickListener() { @Override public void onClick(DialogInterface d, int i) { Prefs.put(TripActivity.this, "trips", "[]"); render(); } })
                        .setNegativeButton("Άκυρο", null).show();
            } });
            t.addView(clr);
        }
        TextView note = Ui.text(this, "Τα λίτρα μετριούνται από τον αέρα/λάμδα ή από τη στάθμη της δεξαμενής (ακρίβεια περίπου 1 L, γι' αυτό στις μικρές διαδρομές το νούμερο ανεβαίνει με βήματα). Δεν γίνονται εκτιμήσεις.", 12, Ui.SUB, null);
        note.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), 0, 0);
        list.addView(note);
    }
}
