package gr.vaggelis.carhome;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Εφέ μουσικής σε όλη την οθόνη (screensaver). Πάτημα = επόμενο εφέ, παρατεταμένο πάτημα ή «Πίσω» = έξοδος. */
public class VizScreenActivity extends Activity {
    private SoundView sv;
    private TextView hint;
    private final Handler h = new Handler(Looper.getMainLooper());
    private int fx;       // δείκτης στο SoundView.FX, ή FX.length = αυτόματη εναλλαγή
    private boolean auto;

    private final Runnable autoNext = new Runnable() {
        @Override public void run() {
            if (!auto) return;
            next(false);
            h.postDelayed(this, 25000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        sv = new SoundView(this);
        sv.color = Ui.ACCENT;
        fx = Prefs.i(this, "ss_fx", SoundView.FX.length);
        auto = fx >= SoundView.FX.length;
        apply(auto ? 6 : fx);
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        hint = new TextView(this);
        hint.setText("Πάτημα: άλλο εφέ  ·  Παρατεταμένο πάτημα: έξοδος");
        hint.setTextColor(0xAAFFFFFF);
        hint.setTextSize(15);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.bottomMargin = Ui.dp(this, 24);
        root.addView(hint, lp);
        // ώρα και ημερομηνία πάνω αριστερά, ταχύτητα και χιλιόμετρα πάνω δεξιά
        clock = new TextView(this);
        clock.setTextColor(0xFFFFFFFF); clock.setTextSize(64); clock.setTypeface(Ui.LIGHT);
        clock.setShadowLayer(8, 0, 2, 0xCC000000);
        date = new TextView(this);
        date.setTextColor(0xFFE0E0E8); date.setTextSize(26);
        date.setShadowLayer(8, 0, 2, 0xCC000000);
        android.widget.LinearLayout left = new android.widget.LinearLayout(this);
        left.setOrientation(android.widget.LinearLayout.VERTICAL);
        left.addView(clock); left.addView(date);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        ll.leftMargin = Ui.dp(this, 36); ll.topMargin = Ui.dp(this, 22);
        root.addView(left, ll);
        spd = new TextView(this);
        spd.setTextColor(0xFFFFFFFF); spd.setTextSize(64); spd.setTypeface(Ui.LIGHT); spd.setGravity(Gravity.RIGHT);
        spd.setShadowLayer(8, 0, 2, 0xCC000000);
        odo = new TextView(this);
        odo.setTextColor(0xFFE0E0E8); odo.setTextSize(26); odo.setGravity(Gravity.RIGHT);
        odo.setShadowLayer(8, 0, 2, 0xCC000000);
        android.widget.LinearLayout right = new android.widget.LinearLayout(this);
        right.setOrientation(android.widget.LinearLayout.VERTICAL);
        right.addView(spd); right.addView(odo);
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        rl.rightMargin = Ui.dp(this, 36); rl.topMargin = Ui.dp(this, 22);
        root.addView(right, rl);
        tick.run();
        root.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { auto = false; next(true); } });
        root.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { finish(); return true; } });
        setContentView(root);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        h.postDelayed(new Runnable() { @Override public void run() { hint.animate().alpha(0f).setDuration(1200).start(); } }, 4000);
    }

    private TextView clock, date, spd, odo;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            java.util.Date d = new java.util.Date();
            clock.setText(new java.text.SimpleDateFormat("HH:mm", new java.util.Locale("el")).format(d));
            date.setText(new java.text.SimpleDateFormat("EEEE d MMMM yyyy", new java.util.Locale("el")).format(d));
            double sp = Car.get("gps_speed");
            if (Double.isNaN(sp) || !Car.fresh("gps_speed")) sp = Car.get("speed");
            spd.setText(Double.isNaN(sp) ? "– km/h" : Math.round(sp) + " km/h");
            double od = Car.get("odo");
            odo.setText(Double.isNaN(od) || !Car.fresh("odo") ? "" : Car.fmt("odo") + " km");
            h.postDelayed(this, 1000);
        }
    };

    private int cur = 0;

    private void apply(int idx) {
        cur = idx;
        sv.style = SoundView.FX[idx];
        sv.rainbow = sv.style >= 3;
        sv.invalidate();
    }

    private void next(boolean save) {
        apply((cur + 1) % SoundView.FX.length);
        if (save) Prefs.put(this, "ss_fx", cur);
    }

    @Override protected void onStart() {
        super.onStart();
        if (auto) h.postDelayed(autoNext, 25000);
    }

    @Override protected void onStop() {
        h.removeCallbacksAndMessages(null);
        super.onStop();
        finish();
    }
}
