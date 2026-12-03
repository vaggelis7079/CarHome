package gr.vaggelis.carhome;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class HomeActivity extends Activity implements TpmsState.Listener, GridBoard.Host {

    public static final String EXTRA_EDIT = "edit";
    private static final int RC_ICON = 11, RC_BG = 12, RC_CAR = 13, RC_LOGO = 14;
    private static final String[] MAP_STYLES = {"Σκούρο γκρι (Esri)", "Σκούρος (OSM)", "Δορυφόρος (Esri)", "Κανονικός (OSM)"};

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Locale EL = new Locale("el", "GR");

    private FrameLayout frame;
    private GridBoard board;
    private List<Widgets.Spec> specs;
    private View editBar, selBar;
    private boolean editing = false;
    private int page = 0;
    private int pendingIconSpec = -1;

    // ζωντανά views για ανανέωση
    private final List<SpeedoView> speedos = new ArrayList<SpeedoView>();
    private final List<View> redraw = new ArrayList<View>();
    private final List<Runnable> updaters = new ArrayList<Runnable>();
    private final List<Widgets.Spec> speedoSpecs = new ArrayList<Widgets.Spec>();

    // χάρτης
    private WebView map;
    private YetiView yeti;
    private boolean yetiUsed = false;
    private final java.util.HashMap<String, Boolean> yetiPending = new java.util.HashMap<String, Boolean>();
    private View mapFrame;
    private boolean mapReady = false;
    private int mapStyleLoaded = -1;

    // player
    private TextView mTitle, mArtist, mPlay;
    private ImageView mArt;
    private MediaController controller;
    private MediaSessionManager msm;

    // GPS
    private LocationManager lm;
    private long lastFixAt = 0;
    private float gpsKmh = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Prefs.i(this, "safe", 0) == 0) Player.init(getApplicationContext());
        if (Prefs.i(this, "safe", 0) < 2) {
            try {
                IntentFilter sf = new IntentFilter(Intent.ACTION_SCREEN_ON);
                sf.addAction(Intent.ACTION_SCREEN_OFF);
                registerReceiver(screenRx, sf);
                registerReceiver(yetiRx, new IntentFilter(CarService.ACTION_SHOW_YETI));
            } catch (Throwable ignored) {}
        }

        Ui.load(this);
        Window w = getWindow();
        w.getDecorView().setBackgroundColor(Ui.BG);
        w.setStatusBarColor(Ui.BG);
        w.setNavigationBarColor(Ui.BG);
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        TpmsState.load(this);
        Car.load(this);
        CarService.start(this);
        specs = Widgets.load(this);
        Widgets.seedPage2(this, specs);
        Widgets.undoRegen(this, specs);
        Widgets.seedTrip(this, specs);
        Widgets.ensureLiters(this, specs);
        Widgets.ensureTank(this, specs);
        build();

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        }
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_EDIT, false)) {
            Prefs.put(this, Prefs.LOCKED, false);
            h.post(new Runnable() { @Override public void run() { setEditing(true); } });
        }
    }

    // ================================================================== ΧΤΙΣΙΜΟ

    private void build() {
        Ui.load(this);
        if (map != null && map.getParent() != null) ((ViewGroup) map.getParent()).removeView(map);
        if (yeti != null && yeti.getParent() != null) ((ViewGroup) yeti.getParent()).removeView(yeti);
        yetiUsed = false;
        speedos.clear(); redraw.clear(); updaters.clear(); speedoSpecs.clear();
        mTitle = null;

        frame = new FrameLayout(this);
        board = new GridBoard(this, this);
        int p = Ui.dp(this, 6);
        board.setPadding(p, p, p, p);
        boolean mapUsed = false, playerUsed = false;
        int pages = Math.max(1, Prefs.i(this, "pages", 2));
        if (page >= pages) page = pages - 1;
        board.pages = pages;
        board.page = page;
        loadBackground();
        for (Widgets.Spec s : specs) {
            if (Math.min(s.i("pg", 0), pages - 1) != page) continue;
            View v;
            if (Widgets.MAP.equals(s.type)) { v = mapUsed ? placeholder("Μόνο ένας χάρτης") : mapWidget(s); mapUsed = true; }
            else if (Widgets.PLAYER.equals(s.type)) { v = playerUsed ? placeholder("Μόνο ένας player") : playerWidget(s); playerUsed = true; }
            else v = widget(s);
            scaleText(v, (float) s.f("txt", 1.0), (float) s.f("lbl", 1.0));
            colorize(v, Ui.pal(s.i("ncol", -1), 0), Ui.pal(s.i("lcol", -1), 0), Ui.pal(s.i("icol", -1), 0));
            attachTap(v, s);
            View wrapped = wrap(s, v);
            wrapped.setTag(s);
            board.addView(wrapped);
        }
        frame.addView(board, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);
        board.setEditing(editing);
        if (editing) showEditBar();
        if (mTitle != null) showMedia();
        onTpms();
    }

    /** Εφαρμόζει μέγεθος αριθμών (txt) και περιγραφών (lbl) σε όλο το widget. */
    private void scaleText(View v, float txt, float lbl) {
        if (v instanceof Tiles.ValueView) { ((Tiles.ValueView) v).txt = txt; ((Tiles.ValueView) v).lbl = lbl; }
        else if (v instanceof Tiles.BarView) { ((Tiles.BarView) v).txt = txt; ((Tiles.BarView) v).lbl = lbl; }
        else if (v instanceof Tiles.ClockView) { ((Tiles.ClockView) v).txt = txt; ((Tiles.ClockView) v).lbl = lbl; }
        else if (v instanceof Tiles.AppTile) { ((Tiles.AppTile) v).txt = txt; ((Tiles.AppTile) v).lbl = lbl; }
        else if (v instanceof CarView) { ((CarView) v).txt = txt; ((CarView) v).lbl = lbl; }
        else if (v instanceof SpeedoView) { ((SpeedoView) v).txt = txt; ((SpeedoView) v).lbl = lbl; }
        else if (v instanceof TextView) {
            TextView t = (TextView) v;
            float k = t == mTitle ? txt : lbl;
            if (k != 1f) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.getTextSize() * k);
        }
        if (v instanceof ViewGroup && !(v instanceof WebView)) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scaleText(g.getChildAt(i), txt, lbl);
        }
    }

    /** Χρώματα αριθμών / περιγραφών / εικονιδίων ανά widget (0 = θέμα). */
    private void colorize(View v, int num, int lab, int tint) {
        if (v instanceof Tiles.ValueView) { ((Tiles.ValueView) v).numColor = num; ((Tiles.ValueView) v).labColor = lab; }
        else if (v instanceof Tiles.BarView) { ((Tiles.BarView) v).numColor = num; ((Tiles.BarView) v).labColor = lab; }
        else if (v instanceof Tiles.ClockView) { ((Tiles.ClockView) v).numColor = num; ((Tiles.ClockView) v).labColor = lab; }
        else if (v instanceof Tiles.AppTile) { ((Tiles.AppTile) v).numColor = num; ((Tiles.AppTile) v).labColor = lab; ((Tiles.AppTile) v).tint = tint; }
        else if (v instanceof CarView) { ((CarView) v).numColor = num; ((CarView) v).labColor = lab; }
        else if (v instanceof SpeedoView) { ((SpeedoView) v).numColor = num; ((SpeedoView) v).labColor = lab; }
        else if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t == mTitle) { if (num != 0) t.setTextColor(num); }
            else if (lab != 0 && t.getCurrentTextColor() == Ui.SUB) t.setTextColor(lab);
        }
        if (v instanceof ViewGroup && !(v instanceof WebView)) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) colorize(g.getChildAt(i), num, lab, tint);
        }
    }

    /** «Άνοιγμα εφαρμογής με πάτημα» για widgets που δεν έχουν δική τους ενέργεια. */
    private void attachTap(View v, final Widgets.Spec s) {
        final String id = s.s("tap", "");
        if (id.length() == 0) return;
        if (Widgets.APP.equals(s.type) || Widgets.ALLAPPS.equals(s.type) || Widgets.SETTINGS.equals(s.type)
                || Widgets.MAP.equals(s.type) || Widgets.PLAYER.equals(s.type) || Widgets.DPF.equals(s.type)) return;
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) {
                Apps.App a = Apps.find(HomeActivity.this, id);
                if (a != null) launch(a.pkg, a.cls, a.label);
            }
        });
    }

    private View wrap(Widgets.Spec s, View inner) {
        FrameLayout f = new FrameLayout(this);
        boolean card = s.b("card", !(Widgets.APP.equals(s.type) || Widgets.ALLAPPS.equals(s.type)
                || Widgets.SETTINGS.equals(s.type) || Widgets.CLOCK.equals(s.type) || Widgets.STATUS.equals(s.type)));
        int cAlpha = s.i("calpha", Prefs.i(this, "tile_alpha", 72));        // % αδιαφάνειας κάρτας
        int tile = (Math.round(Math.max(0, Math.min(100, cAlpha)) * 2.55f) << 24) | (Ui.TILE & 0x00FFFFFF);
        if (card && Ui.FRAME_MODE < 2) f.setBackground(Ui.card(this, tile, cAlpha < 15 ? 0 : Ui.LINE, 18));
        f.setAlpha(Math.max(0.15f, Math.min(1f, s.i("alpha", 100) / 100f)));
        f.setClipToOutline(true);
        int pd = card ? Ui.dp(this, 4) : 0;
        f.setPadding(pd, pd, pd, pd);
        f.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        return f;
    }

    private View placeholder(String s) {
        TextView t = Ui.text(this, s, 13, Ui.DIM, null);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private View widget(final Widgets.Spec s) {
        switch (s.type) {
            case Widgets.SPEEDO: {
                SpeedoView sp = new SpeedoView(this);
                sp.showRpmArc = s.b("rpm", true);
                sp.showRpmNum = s.b("rpmnum", true);
                sp.max = s.i("max", 200);
                sp.maxRpm = Math.max(6000, Prefs.i(this, Prefs.RPM_MAX, 6000));
                sp.redRpm = 5000;
                loadLogo(sp);
                sp.showLogo = Prefs.b(this, "speedo_logo", false);
                sp.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (editing) return;
                        SpeedoView q = (SpeedoView) v;
                        q.showLogo = !q.showLogo;
                        Prefs.put(HomeActivity.this, "speedo_logo", q.showLogo);
                        q.invalidate();
                    }
                });
                speedos.add(sp);
                speedoSpecs.add(s);
                return sp;
            }
            case Widgets.TPMS: {
                LinearLayout t = Ui.vbox(this);
                t.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 4));
                CarView cv = new CarView(this);
                t.addView(cv, Ui.lp(-1, 0, 1f));
                redraw.add(cv);
                t.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { open(TpmsActivity.class); }
                });
                return t;
            }
            case Widgets.TPMSV: {
                TyreValuesView tv = new TyreValuesView(this);
                redraw.add(tv);
                tv.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { open(TpmsActivity.class); }
                });
                return tv;
            }
            case Widgets.CLOCK: {
                Tiles.ClockView c = new Tiles.ClockView(this);
                c.showDate = s.b("date", true);
                redraw.add(c);
                return c;
            }
            case Widgets.VALUE: {
                Tiles.ValueView v = new Tiles.ValueView(this, s.s("key", "alt"), s.s("label", ""), s.i("style", 0));
                redraw.add(v);
                return v;
            }
            case Widgets.BAR: {
                Tiles.BarView bv = new Tiles.BarView(this, s.s("key", "soot_pct"), s.s("label", ""), s.b("vertical", false));
                redraw.add(bv);
                return bv;
            }
            case Widgets.DPF: return dpfWidget(s);
            case Widgets.REGEN_B: return regenButton(true);
            case Widgets.REGEN_U: return regenButton(false);
            case Widgets.TRIP: return tripWidget(s);
            case Widgets.YETI3D: return yetiWidget(s);
            case Widgets.TILT: { TiltView tv2 = new TiltView(this); redraw.add(tv2); return tv2; }
            case Widgets.STATUS: return statusWidget();
            case Widgets.APP: {
                Tiles.AppTile a = new Tiles.AppTile(this);
                final Apps.App app = Apps.find(this, s.s("app", ""));
                Drawable custom = iconFor(s.s("icon", ""));
                a.icon = custom != null ? custom : (app != null ? app.icon : null);
                String nm = s.s("name", "");
                a.label = nm.length() > 0 ? nm : (app != null ? app.label : "Επίλεξε εφαρμογή");
                a.scale = (float) s.f("scale", 0.72);
                a.showLabel = s.b("label", true);
                a.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (app != null) launch(app.pkg, app.cls, app.label);
                        else pickAppFor(s);
                    }
                });
                return a;
            }
            case Widgets.ALLAPPS: {
                Tiles.AppTile a = new Tiles.AppTile(this);
                a.glyph = "⋮⋮";
                a.label = "Όλες";
                a.scale = (float) s.f("scale", 0.55);
                a.showLabel = s.b("label", true);
                a.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { open(AppsActivity.class); }
                });
                return a;
            }
            case Widgets.SETTINGS: {
                Tiles.AppTile a = new Tiles.AppTile(this);
                a.glyph = "⚙";
                a.label = "";
                a.scale = (float) s.f("scale", 0.7);
                a.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { open(SettingsActivity.class); }
                });
                return a;
            }
        }
        return placeholder(s.type);
    }

    private void tpmsStatus(TextView st) {
        int w = TpmsState.worst(this);
        int col; String s;
        switch (w) {
            case TpmsState.LV_ALARM: col = Ui.ALARM; s = "ΠΡΟΣΟΧΗ"; break;
            case TpmsState.LV_WARN: col = Ui.WARN; s = "Έλεγχος"; break;
            case TpmsState.LV_OK: col = Ui.OK; s = "OK"; break;
            case TpmsState.LV_STALE: col = Ui.SUB; s = "Τελευταίες τιμές"; break;
            default: col = Ui.DIM; s = "Χωρίς δεδομένα"; break;
        }
        st.setText((TpmsState.receiving() ? "● " : "○ ") + s + (TpmsState.connected && !TpmsState.receiving() ? " (χωρίς σήμα)" : ""));
        st.setTextColor(col);
    }

    private View statusWidget() {
        LinearLayout l = Ui.hbox(this);
        l.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        final TextView obd = Ui.text(this, "", 13, Ui.SUB, Ui.COND);
        final TextView ard = Ui.text(this, "", 13, Ui.SUB, Ui.COND);
        final TextView tp = Ui.text(this, "", 13, Ui.SUB, Ui.COND);
        ard.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        l.addView(obd); l.addView(ard); l.addView(tp);
        updaters.add(new Runnable() {
            @Override public void run() {
                obd.setText("● OBD"); obd.setTextColor(Car.obdLive ? Ui.OK : Ui.DIM);
                ard.setText("● Arduino"); ard.setTextColor(Car.arduinoLive ? Ui.OK : Ui.DIM);
                tp.setText("● TPMS"); tp.setTextColor(TpmsState.receiving() ? Ui.OK : TpmsState.connected ? Ui.WARN : Ui.DIM);
            }
        });
        l.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { open(TpmsActivity.class); }
        });
        return l;
    }

    private View dpfWidget(Widgets.Spec s) {
        LinearLayout l = Ui.hbox(this);
        l.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 8));
        final TextView st = Ui.text(this, "", 12, Ui.SUB, Ui.COND);
        st.setGravity(Gravity.CENTER);
        st.setSingleLine(true);
        st.setEllipsize(TextUtils.TruncateAt.END);
        final Tiles.BarView sb;
        // αριστερά: κάθετη ένδειξη αιθάλης
        if (s.b("sootbar", true)) {
            sb = new Tiles.BarView(this, "soot_pct", "", true);
            sb.clean = true;
            redraw.add(sb);
            l.addView(sb, Ui.lp(0, -1, 0.75f));
        } else sb = null;
        // στη μέση: κάθετο φίλτρο DPF + κατάσταση
        LinearLayout mid = Ui.vbox(this);
        final DpfView dv = new DpfView(this);
        redraw.add(dv);
        mid.addView(dv, Ui.lp(-1, 0, 1f));
        final FlameView flame = new FlameView(this);
        mid.addView(flame, Ui.lp(-1, Ui.dp(this, 36), 0f));
        l.addView(mid, Ui.lp(0, -1, 1.1f));
        // τιμές
        LinearLayout vals = Ui.vbox(this);
        String[] keys = {s.s("k1", "soot_calc"), s.s("k2", "dist_regen"), s.s("k3", "dpf_in")};
        int nvals = Math.max(0, Math.min(3, s.i("nvals", 2)));
        for (int ki = 0; ki < nvals; ki++) {
            Tiles.ValueView v = new Tiles.ValueView(this, keys[ki], "", 4);
            redraw.add(v);
            vals.addView(v, Ui.lp(-1, 0, 1f));
        }
        // δεξιά: τιμές και από κάτω τα δύο κουμπιά το ένα πάνω από το άλλο
        final TextView block = Ui.pill(this, "⛔ Μπλοκ", new View.OnClickListener() {
            @Override public void onClick(View v) { arduinoCmd("B", "Μπλοκ αναγέννησης"); }
        });
        final TextView unblock = Ui.pill(this, "✓ Ξεμπλόκ", new View.OnClickListener() {
            @Override public void onClick(View v) { arduinoCmd("U", "Ξεμπλόκ αναγέννησης"); }
        });
        for (TextView bt : new TextView[]{block, unblock}) { bt.setTextSize(14 * Ui.SCALE); bt.setMinHeight(0); bt.setMinimumHeight(0); bt.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0); }
        LinearLayout.LayoutParams bp1 = Ui.lp(-1, 0, 0.8f); bp1.topMargin = Ui.dp(this, 4);
        LinearLayout.LayoutParams bp2 = Ui.lp(-1, 0, 0.8f); bp2.topMargin = Ui.dp(this, 4);
        vals.addView(block, bp1);
        vals.addView(unblock, bp2);
        l.addView(vals, Ui.lp(0, -1, 1.1f));
        final TextView bl = block, ub = unblock;
        updaters.add(new Runnable() {
            @Override public void run() {
                boolean active = Car.regenActive();
                int rs = Car.regenReal();
                boolean conf = rs != 0;
                String state;
                int scol;
                if (active) { state = "ΑΝΑΓΕΝΝΗΣΗ ΕΝΕΡΓΗ"; scol = Ui.WARN; }
                else if (rs == 1) { state = conf ? "ΜΠΛΟΚ ✓" : "ΜΠΛΟΚ (στάλθηκε)"; scol = conf ? Ui.ALARM : Ui.WARN; }
                else if (rs == 2) { state = conf ? "ΕΛΕΥΘΕΡΗ ✓" : "ΕΛΕΥΘΕΡΗ (στάλθηκε)"; scol = conf ? Ui.OK : Ui.WARN; }
                else { state = Car.arduinoLive ? "Μπλοκ: άγνωστο" : ""; scol = Car.arduinoLive ? Ui.DIM : Ui.DIM; }
                if (active && rs == 1) state += " · μπλοκ";
                flame.on = active;
                dv.regen = active;
                dv.invalidate();
                if (sb != null) {
                    sb.label = "Αιθάλη";
                    sb.dotColor = Car.arduinoLive ? Ui.OK : Ui.DIM;
                }
                String line = Car.arduinoLine;
                boolean recent = System.currentTimeMillis() - Car.arduinoLineAt < 5 * 60 * 1000L;
                st.setText(state.length() > 0 ? state : (!Car.arduinoLive ? "Arduino –" : (recent && line.length() > 0 ? line : "Arduino ✓")));
                st.setTextColor(state.length() > 0 ? scol : (Car.arduinoLive ? Ui.OK : Ui.DIM));
                boolean b = rs == 1, u = rs == 2;
                int bc = conf ? Ui.ALARM : Ui.WARN, uc = conf ? Ui.OK : Ui.WARN;
                bl.setText(b ? (conf ? "⛔ Μπλοκ ✓" : "⛔ Μπλοκ …") : "⛔ Μπλοκ");
                ub.setText(u ? (conf ? "✓ Ξεμπλόκ ✓" : "✓ Ξεμπλόκ …") : "✓ Ξεμπλόκ");
                bl.setBackground(Ui.card(HomeActivity.this, b ? (bc & 0x00FFFFFF) | 0x55000000 : Ui.CARD, b ? bc : Ui.LINE, 12));
                ub.setBackground(Ui.card(HomeActivity.this, u ? (uc & 0x00FFFFFF) | 0x55000000 : Ui.CARD, u ? uc : Ui.LINE, 12));
            }
        });
        return l;
    }

    /** Ξεχωριστό κουμπί Μπλοκ ή Ξεμπλόκ αναγέννησης: φωτίζεται όταν είναι η ενεργή κατάσταση. */
    private View tripWidget(Widgets.Spec s) {
        final TripView tv = new TripView(this).config(s.s("items", ""), s.b("head", true));
        tv.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (!editing) startActivity(new Intent(HomeActivity.this, TripActivity.class)); } });
        tv.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) {
            if (editing) return false;
            new AlertDialog.Builder(HomeActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Γέμισες καύσιμο;")
                    .setMessage("Μηδενίζονται το κόστος και ο μέσος όρος κατανάλωσης «από γέμισμα» και μετράνε από την αρχή. Μηδενίζονται και μόνα τους όταν η στάθμη ανέβει πάνω από 5 L.")
                    .setPositiveButton("Μηδενισμός", new android.content.DialogInterface.OnClickListener() { @Override public void onClick(android.content.DialogInterface d, int i) {
                        Trip.resetTank(HomeActivity.this, System.currentTimeMillis()); tv.update(); } })
                    .setNegativeButton("Άκυρο", null).show();
            return true; } });
        updaters.add(new Runnable() { @Override public void run() { tv.update(); } });
        return tv;
    }

    // ------------------------------------------------------------------ Yeti 3D
    private View yetiWidget(Widgets.Spec s) {
        FrameLayout f = new FrameLayout(this);
        if (yetiUsed) { f.addView(placeholder("Μόνο ένα Yeti 3D"), new FrameLayout.LayoutParams(-1, -1)); return f; }
        yetiUsed = true;
        if (yeti == null) {
            try { yeti = new YetiView(this); } catch (Throwable t) { yeti = null; }
            if (yeti != null) for (java.util.Map.Entry<String, Boolean> e : yetiPending.entrySet()) yeti.setBlink(e.getKey(), e.getValue());
            yetiPending.clear();
        }
        h.post(new Runnable() { @Override public void run() { syncYeti(); } });
        if (yeti == null) { f.addView(placeholder("Το Yeti 3D δεν είναι διαθέσιμο"), new FrameLayout.LayoutParams(-1, -1)); return f; }
        f.addView(yeti, new FrameLayout.LayoutParams(-1, -1));
        TextView b = roundBtn("⚠", new View.OnClickListener() {
            @Override public void onClick(View v) { yetiManualDialog(); }
        });
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.BOTTOM);
        fl.setMargins(0, 0, Ui.dp(this, 8), Ui.dp(this, 8));
        f.addView(b, fl);
        return f;
    }

    /** Βλάβες που σημαδεύει ο ίδιος ο χρήστης (π.χ. καμένη λάμπα) μέχρι να τις ξεσημαδέψει. */
    private java.util.Set<String> yetiManual() {
        return new java.util.HashSet<String>(Prefs.sp(this).getStringSet("yeti_manual", new java.util.HashSet<String>()));
    }

    private void yetiManualDialog() {
        final java.util.Set<String> cur = yetiManual();
        final boolean[] chk = new boolean[YetiView.ZONES.length];
        for (int i = 0; i < chk.length; i++) chk[i] = cur.contains(YetiView.ZONES[i]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Σημάδεψε βλάβη στο Yeti")
                .setMultiChoiceItems(YetiView.LABELS, chk, new android.content.DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which, boolean on) { chk[which] = on; }
                })
                .setPositiveButton("OK", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        java.util.Set<String> out = new java.util.HashSet<String>();
                        for (int i = 0; i < chk.length; i++) if (chk[i]) out.add(YetiView.ZONES[i]);
                        Prefs.sp(HomeActivity.this).edit().putStringSet("yeti_manual", out).apply();
                        syncYeti();
                    }
                })
                .setNegativeButton("Άκυρο", null).show();
    }

    /** Συγχρονίζει τις βλάβες του Yeti: ελαστικά σε συναγερμό (TPMS) + όσα σημάδεψε ο χρήστης. */
    private boolean yetiInit = false;
    private final java.util.Set<String> yetiSeen = new java.util.HashSet<String>();

    /** Νέα βλάβη (ελαστικό σε συναγερμό ή σημαδεμένη): δείξε τη σελίδα με το Yeti 3D. */
    private void yetiFaultWatch() {
        java.util.Set<String> now = new java.util.HashSet<String>(yetiManual());
        String[] wheel = {"wheel_fl", "wheel_fr", "wheel_rl", "wheel_rr"};
        for (int i = 0; i < 4; i++) if (TpmsState.T[i].live && TpmsState.level(this, i) == TpmsState.LV_ALARM) now.add(wheel[i]);
        if (spareBad()) now.add("spare");
        boolean fresh = false;
        for (String z : now) if (!yetiSeen.contains(z)) fresh = true;
        yetiSeen.clear();
        yetiSeen.addAll(now);
        if (fresh && yetiInit) showYetiPage();
        yetiInit = true;
    }

    /** Πηγαίνει στη σελίδα που έχει το widget Yeti 3D (μόνο αν η αρχική οθόνη είναι ανοιχτή). */
    private void showYetiPage() {
        if (!resumedNow || editing) return;
        int pages = Math.max(1, Prefs.i(this, "pages", 2));
        for (Widgets.Spec sp : specs) {
            if (!Widgets.YETI3D.equals(sp.type)) continue;
            int pg = Math.min(sp.i("pg", 0), pages - 1);
            if (pg != page) goPage(pg, pg > page ? 1 : -1);
            return;
        }
    }

    private boolean spareBad() {
        return Prefs.b(this, Prefs.SPARE, true) && TpmsState.T[4].live && TpmsState.level(this, 4) == TpmsState.LV_ALARM;
    }

    private void syncYeti() {
        yetiFaultWatch();
        if (yeti == null) return;
        yeti.setTilt(Car.tiltFresh(), Car.tiltFresh() ? (float) Car.tiltPitch : 0f, Car.tiltFresh() ? (float) Car.tiltRoll : 0f);
        java.util.Set<String> man = yetiManual();
        String[] wheel = {"wheel_fl", "wheel_fr", "wheel_rl", "wheel_rr"};
        for (int i = 0; i < 4; i++) {
            boolean bad = TpmsState.T[i].live && TpmsState.level(this, i) == TpmsState.LV_ALARM;
            yeti.setFault(wheel[i], bad || man.contains(wheel[i]));
        }
        for (String z : YetiView.ZONES) {
            if (z.startsWith("wheel_")) continue;
            if ("spare".equals(z)) { yeti.setFault(z, spareBad() || man.contains(z)); continue; }
            yeti.setFault(z, man.contains(z));
        }
    }

    /** Αναβοσβήνει (on=true) ή σβήνει το κομμάτι του Yeti με το δοσμένο όνομα (προς το παρόν: πίσω φώτα). */
    public void highlightYeti(String material, boolean on) {
        if (on) showYetiPage();
        if (yeti != null) yeti.setBlink(material, on); else yetiPending.put(material, on);
    }

    private View regenButton(final boolean isBlock) {
        final TextView t = Ui.pill(this, isBlock ? "⛔ Μπλοκ" : "✓ Ξεμπλόκ", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (isBlock) arduinoCmd("B", "Μπλοκ αναγέννησης"); else arduinoCmd("U", "Ξεμπλόκ αναγέννησης");
            }
        });
        t.setTextSize(20 * Ui.SCALE);
        t.setMinHeight(0);
        t.setMinimumHeight(0);
        updaters.add(new Runnable() {
            @Override public void run() {
                int rs = Car.regenReal();
                boolean on = isBlock ? rs == 1 : rs == 2;
                boolean conf = rs != 0;
                int c = isBlock ? (conf ? Ui.ALARM : Ui.WARN) : (conf ? Ui.OK : Ui.WARN);
                t.setText((isBlock ? "⛔ Μπλοκ" : "✓ Ξεμπλόκ") + (on && !conf ? " …" : ""));
                t.setBackground(Ui.card(HomeActivity.this, on ? (c & 0x00FFFFFF) | 0x66000000 : Ui.CARD, on ? c : Ui.LINE, 12));
            }
        });
        return t;
    }

    private final android.os.Handler regenH = new android.os.Handler();
    /** Ζητά την πραγματική κατάσταση μπλοκ από το Mega (μία φορά, όχι περιοδικά). */
    private void askRegenLater(long ms) {
        regenH.postDelayed(new Runnable() { @Override public void run() { CarService.regenCmd(HomeActivity.this, "r"); } }, ms);
    }

    private void arduinoCmd(final String c, final String what) {
        if (editing) return;
        boolean ok = CarService.regenCmd(this, c);
        if (ok) askRegenLater(2000);
        Toast.makeText(this, ok ? what + " — στάλθηκε «" + c + "»" : "Αποτυχία αποστολής", Toast.LENGTH_SHORT).show();
        refresh();
    }

    // ------------------------------------------------------------------ χάρτης

    @SuppressLint("SetJavaScriptEnabled")
    private View mapWidget(Widgets.Spec s) {
        FrameLayout f = new FrameLayout(this);
        int style = s.i("style", 0);
        if (map == null) {
            try {
                map = new WebView(this);
                map.setBackgroundColor(Ui.BG);
                WebSettings ws = map.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setDomStorageEnabled(true);
                map.setWebViewClient(new WebViewClient() {
                    @Override public void onPageFinished(WebView v, String url) { mapReady = true; }
                });
                map.addJavascriptInterface(new MapBridge(), "CarHome");
            } catch (Throwable t) { map = null; }
        }
        if (map != null) {
            if (mapStyleLoaded != style) {
                mapStyleLoaded = style;
                mapReady = false;
                map.loadDataWithBaseURL("https://carhome.app/", mapHtml(style), "text/html", "utf-8", null);
            }
            f.addView(map, new FrameLayout.LayoutParams(-1, -1));
        } else {
            f.addView(placeholder("Ο χάρτης δεν είναι διαθέσιμος"), new FrameLayout.LayoutParams(-1, -1));
        }
        LinearLayout btns = Ui.vbox(this);
        btns.addView(roundBtn("🔍", new View.OnClickListener() { @Override public void onClick(View v) { askDestination(); } }));
        btns.addView(new View(this), new LinearLayout.LayoutParams(1, Ui.dp(this, 8)));
        btns.addView(roundBtn("◎", new View.OnClickListener() { @Override public void onClick(View v) { js("recenter()"); } }));
        btns.addView(new View(this), new LinearLayout.LayoutParams(1, Ui.dp(this, 8)));
        btns.addView(roundBtn("➤", new View.OnClickListener() { @Override public void onClick(View v) { openNavigation(); } }));
        btns.addView(new View(this), new LinearLayout.LayoutParams(1, Ui.dp(this, 8)));
        btns.addView(roundBtn("▣", new View.OnClickListener() { @Override public void onClick(View v) { pickWindowApp(); } }));
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        fl.setMargins(0, Ui.dp(this, 8), Ui.dp(this, 8), 0);
        f.addView(btns, fl);
        // ---- κάρτα πλοήγησης (από την ειδοποίηση του Google Maps / Waze)
        final LinearLayout nav = Ui.hbox(this);
        nav.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        nav.setBackground(Ui.card(this, 0xEE101828, Ui.ACCENT, 14));
        final ImageView navIc = new ImageView(this);
        nav.addView(navIc, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        LinearLayout navTx = Ui.vbox(this);
        navTx.setPadding(Ui.dp(this, 10), 0, 0, 0);
        final TextView navT = Ui.text(this, "", 20, Ui.TXT, Ui.MED);
        final TextView navS = Ui.text(this, "", 14, Ui.SUB, Ui.COND);
        navS.setSingleLine(true);
        navS.setEllipsize(TextUtils.TruncateAt.END);
        navTx.addView(navT);
        navTx.addView(navS);
        nav.addView(navTx);
        nav.setVisibility(View.GONE);
        nav.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String pk = MediaListener.navPkg;
                if (pk != null && !editing) openInMapArea(pk, null, mapFrame);
            }
        });
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.BOTTOM);
        nl.setMargins(Ui.dp(this, 8), 0, Ui.dp(this, 70), Ui.dp(this, 22));
        f.addView(nav, nl);
        updaters.add(new Runnable() {
            @Override public void run() {
                if (MediaListener.navActive()) {
                    navT.setText(MediaListener.navTitle);
                    String sub = MediaListener.navText;
                    if (MediaListener.navSub != null && MediaListener.navSub.length() > 0) sub += "  ·  " + MediaListener.navSub;
                    navS.setText(sub);
                    navIc.setImageBitmap(MediaListener.navIcon);
                    nav.setVisibility(View.VISIBLE);
                } else nav.setVisibility(View.GONE);
            }
        });
        mapFrame = f;
        return f;
    }

    // ---- προορισμός (έρχεται από τον χάρτη)
    private volatile double destLat = 0, destLon = 0;
    private volatile String destName = "";

    private class MapBridge {
        @android.webkit.JavascriptInterface
        public void dest(double lat, double lon, String name) { destLat = lat; destLon = lon; destName = name != null ? name : ""; }

        @android.webkit.JavascriptInterface
        public void tap() {
            h.post(new Runnable() {
                @Override public void run() {
                    if (editing) return;
                    for (Widgets.Spec s : specs) {
                        if (!Widgets.MAP.equals(s.type)) continue;
                        Apps.App a = Apps.find(HomeActivity.this, s.s("tap", ""));
                        if (a != null) { openInMapArea(a.pkg, a.cls, mapFrame); return; }
                        if (s.b("window", false) && Apps.installed(HomeActivity.this, "com.google.android.apps.maps")) {
                            openInMapArea("com.google.android.apps.maps", null, mapFrame); return;
                        }
                    }
                    openNavigation();
                }
            });
        }
    }

    /** Ανοίγει εφαρμογή· αν ζητηθεί, σε παράθυρο ακριβώς στη θέση του χάρτη. */
    private void openInMapArea(String pkg, String cls, View area) {
        Widgets.Spec m = mapSpec();
        boolean windowed = m != null && (m.b("window", false) || m.b("winall", false));
        updateWinRect();
        if (windowed && Apps.launchInWindow(this, pkg, cls)) return;
        Apps.launch(this, pkg, cls);
    }

    private Widgets.Spec mapSpec() {
        int pages = Math.max(1, Prefs.i(this, "pages", 2));
        for (Widgets.Spec sp : specs) if (Widgets.MAP.equals(sp.type) && Math.min(sp.i("pg", 0), pages - 1) == page) return sp;
        return null;
    }

    /** Ενημερώνει τη θέση/ρυθμίσεις του παραθύρου εφαρμογών (για Apps.launch από οπουδήποτε). */
    private void updateWinRect() {
        Widgets.Spec m = mapSpec();
        if (m == null || mapFrame == null || mapFrame.getWidth() == 0 || !mapFrame.isAttachedToWindow()) {
            Apps.winRect = null; Apps.winAll = false; return;
        }
        int[] loc = new int[2];
        mapFrame.getLocationOnScreen(loc);
        Apps.winRect = new android.graphics.Rect(loc[0], loc[1], loc[0] + mapFrame.getWidth(), loc[1] + mapFrame.getHeight());
        Apps.winAll = m.b("winall", false) && !editing;
    }

    /** Ξαναφέρνει στο παράθυρο την τελευταία εφαρμογή (λειτουργία «κράτα την εφαρμογή»). */
    private void restoreWindowApp(long delay) {
        final Widgets.Spec m = mapSpec();
        if (m == null || !m.b("winkeep", false) || editing) return;
        final String pkg = Prefs.s(this, "win_pkg", "");
        if (pkg.length() == 0) return;
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (editing || isFinishing()) return;
                if (System.currentTimeMillis() - Apps.lastLaunchAt < 1500) return;   // ο χρήστης μόλις άνοιξε κάτι άλλο
                updateWinRect();
                Apps.launchInWindow(HomeActivity.this, pkg, Prefs.s(HomeActivity.this, "win_cls", ""));
            }
        }, delay);
    }

    /** ▣ : διάλεξε εφαρμογή για να ανοίξει μέσα στο παράθυρο του χάρτη. */
    private void pickWindowApp() {
        if (editing) return;
        final String last = Prefs.s(this, "win_pkg", "");
        final List<Apps.App> all = Apps.list(this);
        final List<Apps.App> apps = new ArrayList<Apps.App>();
        Apps.App lastApp = null;
        for (Apps.App a : all) { if (a.pkg.equals(getPackageName())) continue; if (a.pkg.equals(last)) lastApp = a; else apps.add(a); }
        if (lastApp != null) apps.add(0, lastApp);
        String[] names = new String[apps.size() + (last.length() > 0 ? 2 : 1)];
        int k = 0;
        names[k++] = "⚙ Ρύθμιση αιωρούμενων παραθύρων…";
        if (last.length() > 0) names[k++] = "✕ Να μην ξανανοίγει αυτόματα";
        for (int j = 0; j < apps.size(); j++) names[k + j] = (j == 0 && lastApp != null ? "★ " : "") + apps.get(j).label;
        final int off = k;
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Εφαρμογή στο παράθυρο του χάρτη")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (w == 0) { showFreeformHelp(); return; }
                        if (off == 2 && w == 1) { closeWindowApp(); return; }
                        Apps.App a = apps.get(w - off);
                        updateWinRect();
                        if (!Apps.launchInWindow(HomeActivity.this, a.pkg, a.cls)) Apps.launch(HomeActivity.this, a.pkg, a.cls);
                        else if (!Apps.freeformOn(HomeActivity.this))
                            Toast.makeText(HomeActivity.this, "Αν άνοιξε σε πλήρη οθόνη: ▣ → ⚙ Ρύθμιση αιωρούμενων παραθύρων", Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void closeWindowApp() {
        Prefs.put(this, "win_pkg", "");
        Toast.makeText(this, "Το παράθυρο δεν θα ξανανοίγει αυτόματα. Κλείσε την εφαρμογή από το ✕ της.", Toast.LENGTH_LONG).show();
    }

    private void showFreeformHelp() {
        boolean on = Apps.freeformOn(this), can = Apps.canWriteSecure(this);
        if (!on && can) on = Apps.enableFreeform(this);
        String msg = on
                ? "Τα αιωρούμενα παράθυρα είναι ενεργά ✓\n\nΑν η εφαρμογή ανοίγει ακόμα σε πλήρη οθόνη, κάνε μία επανεκκίνηση της μονάδας."
                : "Το Android δεν επιτρέπει σε μια εφαρμογή να «κουμπώσει» άλλη εφαρμογή μέσα της. "
                + "Αυτό που γίνεται: η εφαρμογή ανοίγει ως αιωρούμενο παράθυρο ακριβώς πάνω στο πλαίσιο του χάρτη.\n\n"
                + "Για να δουλέψει πρέπει να ενεργοποιηθούν τα «αιωρούμενα παράθυρα» μία φορά:\n\n"
                + "Α) Με υπολογιστή (adb), μία φορά:\n" + Apps.ADB_GRANT + "\nκαι μετά ξαναπάτα αυτό το κουμπί — τα ρυθμίζει όλα μόνο του.\n\n"
                + "Β) Χωρίς υπολογιστή: Ρυθμίσεις → Επιλογές προγραμματιστή → ενεργοποίησε «Αναγκαστική αλλαγή μεγέθους δραστηριοτήτων» "
                + "και «Ενεργοποίηση παραθύρων ελεύθερης μορφής», και κάνε επανεκκίνηση.";
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Εφαρμογές μέσα στο παράθυρο του χάρτη").setMessage(msg)
                .setPositiveButton("OK", null)
                .setNeutralButton("Επιλογές προγραμματιστή", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                        catch (Throwable t) { Toast.makeText(HomeActivity.this, "Δεν βρέθηκαν", Toast.LENGTH_SHORT).show(); }
                    }
                }).show();
    }

    private void askDestination() {
        if (editing) return;
        final EditText et = new EditText(this);
        et.setHint("π.χ. Λάρισα, Πλατεία Ταχυδρομείου");
        et.setSingleLine(true);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Πού πάμε;").setView(et)
                .setPositiveButton("Αναζήτηση", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        String q = et.getText().toString().trim();
                        if (q.length() > 0) js("search(" + org.json.JSONObject.quote(q) + ")");
                    }
                })
                .setNeutralButton("Καθαρισμός διαδρομής", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) { js("clearRoute()"); }
                })
                .setNegativeButton("Άκυρο", null).show();
    }

    private String mapHtml(int style) {
        try {
            InputStream is = getAssets().open("map.html");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = is.read(b)) > 0) bo.write(b, 0, n);
            is.close();
            return bo.toString("UTF-8").replace("__STYLE__", String.valueOf(style));
        } catch (Throwable t) {
            return "<html><body style='background:#000'></body></html>";
        }
    }

    private TextView roundBtn(String s, View.OnClickListener l) {
        TextView t = Ui.text(this, s, 20, Ui.TXT, null);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.card(this, 0xE0000000, Ui.LINE, 24));
        t.setOnClickListener(l);
        t.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        return t;
    }

    // ------------------------------------------------------------------ player

    // πηγές ήχου: 0 Ράδιο, 1 Media, 2 Bluetooth
    private static final String[] SRC_KEYS = {"src_radio", "src_media", "src_bt"};
    private static final String[] SRC_NAMES = {"📻 Ράδιο", "🎵 MP3", "🌐 e-radio"};
    private final TextView[] srcTabs = new TextView[3];
    private TextView mPrev, mNext;
    private SoundView mViz;

    /** Βρίσκει μόνο του τις εφαρμογές Ράδιο / Media / Bluetooth της οθόνης (αν δεν έχουν οριστεί). */
    private void detectSources() {
        if (Prefs.s(this, SRC_KEYS[0], "").startsWith(getPackageName() + "/")) {   // το «Ράδιο» είναι το FM της οθόνης· το δικό μας ραδιόφωνο είναι το e-radio
            Prefs.put(this, SRC_KEYS[0], "");
            Prefs.put(this, "src_detected", "");
        }
        if (Prefs.s(this, "src_detected", "").length() > 0) return;
        List<Apps.App> all = Apps.list(this);
        String[][] want = {{"ραδιόφωνο", "radio", "fm"}, {"μουσική", "music", "media", "player"}, {"bt music", "bluetooth music", "μουσική bt", "a2dp", "bluetooth", "bt"}};
        for (int k = 0; k < 3; k++) {
            if (Prefs.s(this, SRC_KEYS[k], "").length() > 0) continue;
            Apps.App best = null; int bs = 0;
            for (Apps.App a : all) {
                String l = a.label.toLowerCase(EL), pk = a.pkg.toLowerCase(Locale.ROOT);
                for (int i = 0; i < want[k].length; i++) {
                    String w = want[k][i];
                    int sc = 0;
                    if (l.equals(w)) sc = 100 - i;
                    else if (l.startsWith(w)) sc = 80 - i;
                    else if (l.contains(w) || pk.contains(w.replace(" ", ""))) sc = 50 - i;
                    if (k == 0 && (l.contains("e-radio") || l.contains("eradio"))) sc -= 40; // διαδικτυακό ράδιο: όχι προεπιλογή
                    if (k == 0 && a.pkg.equals(getPackageName())) sc = 0;   // το δικό μας ραδιόφωνο είναι το e-radio, όχι το «Ράδιο» της οθόνης
                    if (k == 1 && l.contains("bt")) sc -= 40;
                    if (sc > bs) { bs = sc; best = a; }
                }
            }
            if (best != null) Prefs.put(this, SRC_KEYS[k], best.id());
        }
        Prefs.put(this, "src_detected", "1");
    }

    private int tapSrc = -1;
    private long tapAt = 0;

    private int sourceOf(String pkg) {
        if (Player.playing) return Player.pick > 0 ? Player.pick : (Player.mode == Player.RADIO ? 2 : 1);   // παίζει ο δικός μας player: αυτός είναι η πηγή
        if (tapSrc >= 0 && System.currentTimeMillis() - tapAt < 20000) return tapSrc;                       // μόλις πάτησες κουμπί πηγής
        if (pkg != null && pkg.equals(getPackageName())) return Player.pick > 0 ? Player.pick : (Player.mode == Player.RADIO ? 2 : 1);
        if (pkg == null) return -1;
        for (int k = 0; k < 3; k++) {
            String id = Prefs.s(this, SRC_KEYS[k], "");
            if (id.length() > 0 && id.startsWith(pkg + "/")) return k;
        }
        return -1;
    }

    private void openSource(int k) {
        if (editing) return;
        tapSrc = k; tapAt = System.currentTimeMillis();
        if (k == 0 && Player.playing) Player.get(this).pause();
        showMedia();
        if (k == 2) {
            Player.pick = 2; Prefs.put(this, "last_media_pkg", getPackageName());
            showMedia();
            startActivity(new Intent(this, RadioActivity.class)); return;
        }
        if (k == 1 && Prefs.s(this, SRC_KEYS[1], "").length() == 0) {
            Player.pick = 1; Prefs.put(this, "last_media_pkg", getPackageName());
            showMedia();
            startActivity(new Intent(this, Mp3Activity.class)); return;
        }
        Apps.App a = Apps.find(this, Prefs.s(this, SRC_KEYS[k], ""));
        if (a == null) { Toast.makeText(this, "Όρισε εφαρμογή από ⚙ του player", Toast.LENGTH_SHORT).show(); return; }
        if (Player.playing) Player.get(this).pause();   // άλλη πηγή: ο δικός μας player σταματά, να μη μπερδεύονται οι ήχοι
        Player.pick = 0;
        Prefs.put(this, "last_media_pkg", a.pkg);
        Apps.launch(this, a.pkg, a.cls);
    }

    private View playerWidget(Widgets.Spec spec) {
        detectSources();
        LinearLayout outer = Ui.vbox(this);
        if (spec.b("tabs", false)) {
            LinearLayout tabs = Ui.hbox(this);
            tabs.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6), 0);
            for (int k = 0; k < 3; k++) {
                final int kk = k;
                TextView t = Ui.text(this, SRC_NAMES[k], 13, Ui.SUB, Ui.MED);
                t.setGravity(Gravity.CENTER);
                t.setSingleLine(true);
                t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openSource(kk); } });
                LinearLayout.LayoutParams lp = Ui.lp(0, -1, 1f);
                if (k > 0) lp.leftMargin = Ui.dp(this, 6);
                tabs.addView(t, lp);
                srcTabs[k] = t;
            }
            outer.addView(tabs, Ui.lp(-1, 0, 0.42f));
        } else {
            for (int k = 0; k < 3; k++) srcTabs[k] = null;
        }
        LinearLayout pl = Ui.hbox(this);
        pl.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        pl.setGravity(Gravity.CENTER_VERTICAL);
        mPrev = mediaBtn("⏮", KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        pl.addView(mPrev);
        mArt = new ImageView(this);
        mArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mArt.setBackground(Ui.card(this, 0xFF16161A, 0, 10));
        mArt.setClipToOutline(true);
        mArt.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openPlayerApp(); } });
        pl.addView(mArt, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        LinearLayout mid = Ui.vbox(this);
        mid.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        LinearLayout tx = Ui.hbox(this);
        tx.setGravity(Gravity.BOTTOM);
        mTitle = Ui.text(this, "Τίποτα δεν παίζει", 19, Ui.TXT, Ui.MED);
        mTitle.setSingleLine(true);
        mTitle.setEllipsize(TextUtils.TruncateAt.END);
        mArtist = Ui.text(this, "", 13, Ui.SUB, Ui.COND);
        mArtist.setSingleLine(true);
        mArtist.setEllipsize(TextUtils.TruncateAt.END);
        mArtist.setPadding(Ui.dp(this, 10), 0, 0, 0);
        tx.addView(mTitle, new LinearLayout.LayoutParams(-2, -2));
        tx.addView(mArtist, Ui.lp(0, -2, 1f));
        tx.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openPlayerApp(); } });
        mid.addView(tx);
        int viz = spec.i("viz", 0);
        if (viz != 2) {
            mViz = new SoundView(this);
            mViz.style = viz;
            mViz.rainbow = spec.b("rainbow", viz >= 3);
            mViz.color = Ui.pal(spec.i("icol", -1), Ui.ACCENT);
            final Widgets.Spec vs = spec;
            mViz.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (editing) return;
                    int nx = (SoundView.fxIndex(vs.i("viz", 0)) + 1) % SoundView.FX.length;   // ένα πάτημα = επόμενο εφέ
                    vs.put("viz", SoundView.FX[nx]);
                    vs.put("rainbow", SoundView.FX[nx] >= 3);
                    Widgets.save(HomeActivity.this, specs);
                    SoundView sv2 = (SoundView) v;
                    sv2.style = SoundView.FX[nx];
                    sv2.rainbow = SoundView.FX[nx] >= 3;
                    sv2.invalidate();
                }
            });
            mViz.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { if (editing) return false; media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); return true; }
            });
            LinearLayout.LayoutParams vl = Ui.lp(-1, 0, 1f);
            vl.topMargin = Ui.dp(this, 4);
            mid.addView(mViz, vl);
        } else {
            mViz = null;
            mid.setGravity(Gravity.CENTER_VERTICAL);
            mid.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); } });
        }
        pl.addView(mid, Ui.lp(0, -1, 1f));
        mPlay = new TextView(this);          // κρυφό: κρατά την κατάσταση ▶/⏸
        mNext = mediaBtn("⏭", KeyEvent.KEYCODE_MEDIA_NEXT);
        pl.addView(mNext);
        outer.addView(pl, Ui.lp(-1, 0, 1f));
        return outer;
    }

    /** Επισημαίνει την ενεργή πηγή και προσαρμόζει τα κουμπιά (ράδιο: αναζήτηση σταθμού). */
    private void showSource(String pkg) {
        int k = sourceOf(pkg);
        for (int i = 0; i < 3; i++) {
            TextView t = srcTabs[i];
            if (t == null) continue;
            boolean on = i == k;
            t.setTextColor(on ? 0xFF000000 : Ui.SUB);
            t.setShadowLayer(0, 0, 0, 0);
            t.setBackground(Ui.card(this, on ? Ui.ACCENT : 0x33000000, on ? Ui.ACCENT : Ui.LINE, 10));
        }
        if (mPrev != null) {
            mPrev.setText(k == 0 ? "◀◀" : "⏮");
            mNext.setText(k == 0 ? "▶▶" : "⏭");
        }
    }

    private TextView mediaBtn(String s, final int key) {
        MediaIcon t = new MediaIcon(this);
        t.setText(s);
        t.setTextColor(Ui.TXT);
        t.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 52), -1));
        t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { media(key); } });
        return t;
    }

    // ================================================================== ΦΟΝΤΟ

    /** Κλειδιά φόντου ανά σελίδα (η σελίδα 1 κρατά τα παλιά κλειδιά). */
    private String bgKey() { return page == 0 ? Prefs.BG : Prefs.BG + "_" + page; }
    private String dimKey() { return page == 0 ? Prefs.BG_DIM : Prefs.BG_DIM + "_" + page; }
    private String bgNow() {
        String d = Prefs.s(this, Prefs.BG, "asset");
        return Prefs.s(this, bgKey(), d);
    }
    private int dimNow() {
        int d = Prefs.i(this, Prefs.BG_DIM, Ui.BRIGHT ? 15 : 45);
        return Prefs.i(this, dimKey(), d);
    }

    private void loadBackground() {
        String bg = bgNow();
        int dim = dimNow();
        Bitmap bm = null;
        try {
            if ("lines".equals(bg)) {
                InputStream is = getAssets().open("bg_lines.jpg");
                bm = BitmapFactory.decodeStream(is);
                is.close();
            } else if ("asset".equals(bg)) {
                InputStream is = getAssets().open("bg_yeti.jpg");
                bm = BitmapFactory.decodeStream(is);
                is.close();
            } else if (bg.length() > 0 && !"none".equals(bg)) {
                bm = BitmapFactory.decodeFile(bg);
            }
        } catch (Throwable ignored) {}
        board.setBackgroundImage(bm, dim);
    }

    private void loadLogo(SpeedoView sp) {
        String path = Prefs.s(this, "logo_img", "");
        sp.logo = null;
        if (path.length() > 0) try { sp.logo = BitmapFactory.decodeFile(path); } catch (Throwable ignored) {}
    }

    private void backgroundMenu() {
        int dim = dimNow();
        String[] items = {"Εικόνα από συλλογή / USB…", "Skoda Yeti (η δική σου)", "Μαύρο χωρίς εικόνα", "Γραμμές (μεταλλικό)",
                "Πιο σκοτεινό (τώρα " + dim + "%)", "Πιο φωτεινό (τώρα " + dim + "%)"};
        showList("bg", "Φόντο σελίδας " + (page + 1), items, new ListClick() {
            @Override public void click(int i) {
                switch (i) {
                    case 0: pickImage(RC_BG); return;
                    case 1: Prefs.put(HomeActivity.this, bgKey(), "asset"); break;
                    case 2: Prefs.put(HomeActivity.this, bgKey(), "none"); break;
                    case 3: Prefs.put(HomeActivity.this, bgKey(), "lines"); Prefs.put(HomeActivity.this, dimKey(), 0); break;
                    case 4: Prefs.put(HomeActivity.this, dimKey(), Math.min(90, dimNow() + 10)); break;
                    case 5: Prefs.put(HomeActivity.this, dimKey(), Math.max(0, dimNow() - 10)); break;
                }
                loadBackground();
                backgroundMenu();
            }
        });
    }

    // ================================================================== ΕΠΕΞΕΡΓΑΣΙΑ

    @Override public void onEditRequest() {
        if (editing) return;
        if (Prefs.b(this, Prefs.LOCKED, false)) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Η διάταξη είναι κλειδωμένη")
                    .setMessage("Ξεκλείδωμα για επεξεργασία;")
                    .setPositiveButton("Ξεκλείδωμα", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int i) {
                            Prefs.put(HomeActivity.this, Prefs.LOCKED, false);
                            setEditing(true);
                        }
                    }).setNegativeButton("Άκυρο", null).show();
            return;
        }
        setEditing(true);
    }

    private void setEditing(boolean on) {
        editing = on;
        board.setEditing(on);
        if (on) showEditBar();
        else {
            if (editBar != null) frame.removeView(editBar);
            if (selBar != null) frame.removeView(selBar);
            editBar = selBar = null;
            Widgets.save(this, specs);
        }
    }

    @Override public void onSelect(Widgets.Spec s) { showSelBar(s); }

    @Override public void onChanged() { Widgets.save(this, specs); }

    @Override public void onSwipe(int dir) { goPage(page + dir, dir); }

    /** Αλλαγή σελίδας με μικρή κίνηση. */
    /** Μετακινεί ολόκληρη τη σελίδα `from` στη θέση `to` (οι ενδιάμεσες μετατοπίζονται). Η σελίδα 1 είναι η αρχική. */
    private void movePage(int from, int to) {
        int pages = Math.max(1, Prefs.i(this, "pages", 2));
        if (from == to || to < 0 || to >= pages) return;
        for (Widgets.Spec s : specs) {
            int p = Math.min(s.i("pg", 0), pages - 1);
            int np = p;
            if (p == from) np = to;
            else if (from < to && p > from && p <= to) np = p - 1;
            else if (from > to && p >= to && p < from) np = p + 1;
            if (np != p || s.i("pg", 0) != p) s.put("pg", np);
        }
        Widgets.save(this, specs);
        page = to;
        build();
    }

    private void pageOrderMenu() {
        final int pages = Math.max(1, Prefs.i(this, "pages", 2));
        if (pages < 2) { Toast.makeText(this, "Υπάρχει μία μόνο σελίδα", Toast.LENGTH_SHORT).show(); return; }
        java.util.List<String> names = new java.util.ArrayList<String>();
        final java.util.List<Integer> to = new java.util.ArrayList<Integer>();
        if (page > 0) { names.add("◀ Μία θέση πριν (σελίδα " + page + ")"); to.add(page - 1); }
        if (page < pages - 1) { names.add("▶ Μία θέση μετά (σελίδα " + (page + 2) + ")"); to.add(page + 1); }
        if (page > 0) { names.add("★ Κάν' την πρώτη (αρχική)"); to.add(0); }
        if (page < pages - 1) { names.add("Στο τέλος (σελίδα " + pages + ")"); to.add(pages - 1); }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Σελίδα " + (page + 1) + " από " + pages + " — η πρώτη είναι η αρχική")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        int src = page;
                        movePage(src, to.get(i));
                        Toast.makeText(HomeActivity.this, "Η σελίδα είναι τώρα η " + (to.get(i) + 1), Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private void goPage(int np, final int dir) {
        int pages = Math.max(1, Prefs.i(this, "pages", 2));
        np = ((np % pages) + pages) % pages;
        if (np == page) return;
        page = np;
        Widgets.Spec sel = board.selected();
        stopMedia();
        build();
        startMedia();
        if (editing && sel != null && Math.min(sel.i("pg", 0), pages - 1) == page) board.select(sel);
        board.setTranslationX(dir * board.getWidth() * 0.25f);
        board.setAlpha(0.3f);
        board.animate().translationX(0).alpha(1f).setDuration(220).start();
    }

    private TextView barBtn(String s, View.OnClickListener l) {
        TextView t = Ui.text(this, s, 15, Ui.TXT, Ui.MED);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        t.setMinHeight(Ui.dp(this, 46));
        t.setBackground(Ui.card(this, Ui.CARD, Ui.LINE, 12));
        t.setOnClickListener(l);
        return t;
    }

    // θέση που έχει σύρει ο χρήστης τις γραμμές επεξεργασίας
    private float editBarDX = 0, editBarDY = 0, selBarDX = 0, selBarDY = 0;

    /** Γραμμή κουμπιών με λαβή ⠿ για σύρσιμο οπουδήποτε στην οθόνη. */
    private View bar(final boolean isEdit, View... items) {
        LinearLayout row = Ui.hbox(this);
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        row.setBackground(Ui.card(this, 0xF0050506, Ui.ACCENT, 16));
        final TextView handle = Ui.text(this, "⠿", 26, Ui.ACCENT, null);
        handle.setGravity(Gravity.CENTER);
        handle.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        handle.setMinHeight(Ui.dp(this, 46));
        row.addView(handle);
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.dp(this, 6);
            row.addView(items[i], lp);
        }
        final HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.addView(row);
        sv.setTranslationX(isEdit ? editBarDX : selBarDX);
        sv.setTranslationY(isEdit ? editBarDY : selBarDY);
        handle.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy, tx, ty;
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); tx = sv.getTranslationX(); ty = sv.getTranslationY();
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE: {
                        float nx = tx + e.getRawX() - sx, ny = ty + e.getRawY() - sy;
                        float minX = -sv.getLeft(), maxX = frame.getWidth() - sv.getRight();
                        float minY = -sv.getTop(), maxY = frame.getHeight() - sv.getBottom();
                        nx = Math.max(minX, Math.min(maxX, nx));
                        ny = Math.max(minY, Math.min(maxY, ny));
                        sv.setTranslationX(nx); sv.setTranslationY(ny);
                        if (isEdit) { editBarDX = nx; editBarDY = ny; } else { selBarDX = nx; selBarDY = ny; }
                        return true;
                    }
                }
                return true;
            }
        });
        return sv;
    }

    private void showEditBar() {
        if (editBar != null) frame.removeView(editBar);
        editBar = bar(true,
                barBtn("＋ Προσθήκη", new View.OnClickListener() { @Override public void onClick(View v) { addMenu(); } }),
                barBtn("Σελίδα " + (page + 1) + "/" + Math.max(1, Prefs.i(this, "pages", 2)) + " ▶", new View.OnClickListener() {
                    @Override public void onClick(View v) { goPage(page + 1, 1); } }),
                barBtn("⇄ Σειρά σελίδων", new View.OnClickListener() { @Override public void onClick(View v) { pageOrderMenu(); } }),
                barBtn("Φόντο", new View.OnClickListener() { @Override public void onClick(View v) { backgroundMenu(); } }),
                barBtn("Χρώματα", new View.OnClickListener() { @Override public void onClick(View v) { colorsMenu(); } }),
                barBtn(Ui.BRIGHT ? "☀ Φωτεινό" : "☾ Σκοτεινό", new View.OnClickListener() { @Override public void onClick(View v) {
                    Prefs.put(HomeActivity.this, Prefs.THEME, Ui.BRIGHT ? 0 : 1);
                    build(); } }),
                barBtn(new String[]{"▣ Πλαίσια", "▢ Χωρίς περίγραμμα", "◌ Χωρίς πλαίσια"}[Math.max(0, Math.min(2, Ui.FRAME_MODE))],
                        new View.OnClickListener() { @Override public void onClick(View v) {
                            Prefs.put(HomeActivity.this, "frame_mode", (Ui.FRAME_MODE + 1) % 3);
                            build(); } }),
                barBtn("Aα −", new View.OnClickListener() { @Override public void onClick(View v) { font(-0.05f); } }),
                barBtn("Aα +", new View.OnClickListener() { @Override public void onClick(View v) { font(0.05f); } }),
                barBtn("🔒", new View.OnClickListener() { @Override public void onClick(View v) {
                    Prefs.put(HomeActivity.this, Prefs.LOCKED, true);
                    setEditing(false);
                    Toast.makeText(HomeActivity.this, "Η διάταξη κλειδώθηκε", Toast.LENGTH_SHORT).show(); } }),
                barBtn("↺", new View.OnClickListener() { @Override public void onClick(View v) { resetMenu(); } }),
                barBtn("✓ Τέλος", new View.OnClickListener() { @Override public void onClick(View v) { setEditing(false); } }));
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        fl.topMargin = Ui.dp(this, 6);
        frame.addView(editBar, fl);
        showSelBar(board.selected());
    }

    private void showSelBar(final Widgets.Spec s) {
        if (selBar != null) frame.removeView(selBar);
        selBar = null;
        if (!editing || s == null) return;
        selBar = bar(false,
                Ui.text(this, "  " + Widgets.name(s.type) + "  " + s.w + "×" + s.h + "  ", 14, Ui.SUB, Ui.COND),
                barBtn("⚙ Ρυθμίσεις", new View.OnClickListener() { @Override public void onClick(View v) { configure(s); } }),
                barBtn("⧉ Αντίγραφο", new View.OnClickListener() { @Override public void onClick(View v) { duplicate(s); } }),
                barBtn("→ Σελίδα", new View.OnClickListener() { @Override public void onClick(View v) { moveToPage(s); } }),
                barBtn("🗑 Διαγραφή", new View.OnClickListener() { @Override public void onClick(View v) { delete(s); } }));
        boolean low = s.y + s.h / 2f > Widgets.ROWS / 2f;
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-2, -2,
                (low ? Gravity.TOP : Gravity.BOTTOM) | Gravity.CENTER_HORIZONTAL);
        if (low) fl.topMargin = Ui.dp(this, 66); else fl.bottomMargin = Ui.dp(this, 8);
        frame.addView(selBar, fl);
    }

    private void colorsMenu() {
        final String[][] k = {{"", "Χρώμα έμφασης"}, {"col_ok", "Ζώνη κανονική"}, {"col_warn", "Ζώνη προειδοποίησης"}, {"col_alarm", "Ζώνη συναγερμού"}};
        String[] items = new String[k.length + 3];
        items[0] = "Έμφαση: " + Ui.ACCENT_NAMES[Math.max(0, Math.min(Ui.ACCENT_NAMES.length - 1, Prefs.i(this, Prefs.ACCENT, 0)))];
        for (int i = 1; i < k.length; i++) {
            int c = Prefs.i(this, k[i][0], -1);
            items[i] = k[i][1] + ": " + (c < 0 ? "προεπιλογή" : Ui.PAL_NAMES[c]);
        }
        items[k.length] = "Επαναφορά χρωμάτων ζωνών";
        int ta = Prefs.i(this, "tile_alpha", 72);
        items[k.length + 1] = "Όλες οι κάρτες πιο διάφανες (τώρα " + ta + "%)";
        items[k.length + 2] = "Όλες οι κάρτες πιο συμπαγείς (τώρα " + ta + "%)";
        showList("colors", "Χρώματα (πάτα για αλλαγή)", items, new ListClick() {
                    @Override public void click(int i) {
                        if (i == 0) Prefs.put(HomeActivity.this, Prefs.ACCENT, (Prefs.i(HomeActivity.this, Prefs.ACCENT, 0) + 1) % Ui.ACCENTS.length);
                        else if (i < k.length) {
                            int c = Prefs.i(HomeActivity.this, k[i][0], -1) + 1;
                            Prefs.put(HomeActivity.this, k[i][0], c >= Ui.PAL.length ? -1 : c);
                        } else if (i == k.length) {
                            Prefs.sp(HomeActivity.this).edit().remove("col_ok").remove("col_warn").remove("col_alarm").apply();
                        } else {
                            int ta = Prefs.i(HomeActivity.this, "tile_alpha", 72) + (i == k.length + 1 ? -10 : 10);
                            Prefs.put(HomeActivity.this, "tile_alpha", Math.max(0, Math.min(100, ta)));
                        }
                        build();
                        colorsMenu();
                    }
                });
    }

    private void font(float d) {
        float f = Prefs.f(this, Prefs.FONT, 1f) + d;
        Prefs.put(this, Prefs.FONT, Math.max(0.8f, Math.min(1.4f, Math.round(f * 100f) / 100f)));
        build();
    }

    private void resetMenu() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Επαναφορά αρχικής διάταξης;")
                .setMessage("Τα widgets θα ξαναμπούν στις αρχικές θέσεις.")
                .setPositiveButton("Επαναφορά", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        specs = Widgets.defaults(HomeActivity.this);
                        Widgets.save(HomeActivity.this, specs);
                        build();
                    }
                }).setNegativeButton("Άκυρο", null).show();
    }

    private void addMenu() {
        String[] names = new String[Widgets.CATALOG.length];
        for (int i = 0; i < names.length; i++) names[i] = (String) Widgets.CATALOG[i][1];
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Προσθήκη στοιχείου")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        Object[] o = Widgets.CATALOG[i];
                        final String type = (String) o[0];
                        if (Widgets.unique(type) && onThisPage(type, null)) {
                            Toast.makeText(HomeActivity.this, "Υπάρχει ήδη σε αυτή τη σελίδα — βάλ' το σε άλλη σελίδα", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        final Widgets.Spec s = Widgets.make(Widgets.nextId(specs), type, 0, 0, (Integer) o[2] * Widgets.K, (Integer) o[3] * Widgets.K);
                        place(s);
                        if (Widgets.VALUE.equals(type) || Widgets.BAR.equals(type)) {
                            chooseKey(s, new Runnable() { @Override public void run() { addSpec(s); } });
                        } else if (Widgets.APP.equals(type)) {
                            s.put("card", false);
                            Apps.picker(HomeActivity.this, "Ποια εφαρμογή;", new Apps.Pick() {
                                @Override public void picked(Apps.App a) {
                                    if (a.pkg.length() > 0) s.put("app", a.id());
                                    addSpec(s);
                                }
                            });
                        } else {
                            addSpec(s);
                        }
                    }
                }).show();
    }

    /** Βρίσκει ελεύθερη θέση (ή πάνω αριστερά). */
    private void place(Widgets.Spec s) {
        for (int y = 0; y + s.h <= Widgets.ROWS; y++) {
            for (int x = 0; x + s.w <= Widgets.COLS; x++) {
                boolean free = true;
                for (Widgets.Spec o : specs) {
                    if (o.i("pg", 0) != page) continue;
                    if (x < o.x + o.w && x + s.w > o.x && y < o.y + o.h && y + s.h > o.y) { free = false; break; }
                }
                if (free) { s.x = x; s.y = y; return; }
            }
        }
        s.x = Math.max(0, (Widgets.COLS - s.w) / 2);
        s.y = Math.max(0, (Widgets.ROWS - s.h) / 2);
    }

    private void addSpec(Widgets.Spec s) {
        s.put("pg", page);
        specs.add(s);
        Widgets.save(this, specs);
        build();
        board.select(s);
    }

    /** Υπάρχει ήδη στοιχείο αυτού του τύπου στην τρέχουσα σελίδα; (το ίδιο το `self` δεν μετράει όταν γίνεται αντίγραφο σε ΑΛΛΗ σελίδα δεν χρειάζεται) */
    private boolean onThisPage(String type, Widgets.Spec self) {
        int pages = Math.max(1, Prefs.i(this, "pages", 2));
        for (Widgets.Spec s : specs) {
            if (!s.type.equals(type)) continue;
            if (Math.min(s.i("pg", 0), pages - 1) == page) return true;
        }
        return false;
    }

    private void duplicate(final Widgets.Spec s) {
        if (Widgets.unique(s.type)) {
            // μουσική / χάρτης / Yeti: μία φορά ανά σελίδα -> το αντίγραφο πάει σε άλλη σελίδα
            final int pages = Math.max(1, Prefs.i(this, "pages", 2));
            final java.util.List<Integer> free = new java.util.ArrayList<Integer>();
            java.util.List<String> names = new java.util.ArrayList<String>();
            for (int i = 0; i < pages; i++) {
                boolean has = false;
                for (Widgets.Spec o : specs) if (o.type.equals(s.type) && Math.min(o.i("pg", 0), pages - 1) == i) has = true;
                if (!has) { free.add(i); names.add("Σελίδα " + (i + 1)); }
            }
            if (free.isEmpty()) { Toast.makeText(this, "Υπάρχει ήδη σε όλες τις σελίδες — πρόσθεσε σελίδα στις ρυθμίσεις", Toast.LENGTH_LONG).show(); return; }
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Αντίγραφο σε ποια σελίδα;")
                    .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int i) {
                            Widgets.Spec c = Widgets.make(Widgets.nextId(specs), s.type, s.x, s.y, s.w, s.h);
                            try { c.cfg = new org.json.JSONObject(s.cfg.toString()); } catch (Throwable ignored) {}
                            c.put("pg", free.get(i));
                            c.id = Widgets.nextId(specs);
                            specs.add(c);
                            Widgets.save(HomeActivity.this, specs);
                            goPage(free.get(i), free.get(i) > page ? 1 : -1);
                            board.select(c);
                        }
                    }).show();
            return;
        }
        Widgets.Spec c = Widgets.make(Widgets.nextId(specs), s.type, s.x, s.y, s.w, s.h);
        try { c.cfg = new org.json.JSONObject(s.cfg.toString()); } catch (Throwable ignored) {}
        c.put("pg", page);
        place(c);
        addSpec(c);
    }

    private void moveToPage(final Widgets.Spec s) {
        final int pages = Math.max(1, Prefs.i(this, "pages", 2));
        String[] names = new String[pages];
        for (int i = 0; i < pages; i++) names[i] = "Σελίδα " + (i + 1) + (i == page ? "  (εδώ)" : "");
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Μετακίνηση σε σελίδα")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        if (i == page) return;
                        if (Widgets.unique(s.type)) {
                            for (Widgets.Spec o : specs) if (o != s && o.type.equals(s.type) && Math.min(o.i("pg", 0), pages - 1) == i) {
                                Toast.makeText(HomeActivity.this, "Αυτή η σελίδα έχει ήδη αυτό το στοιχείο", Toast.LENGTH_SHORT).show();
                                return;
                            }
                        }
                        s.put("pg", i);
                        Widgets.save(HomeActivity.this, specs);
                        goPage(i, i > page ? 1 : -1);
                        board.select(s);
                    }
                }).show();
    }

    private void delete(final Widgets.Spec s) {
        specs.remove(s);
        Widgets.save(this, specs);
        build();
    }

    private void rebuildKeepSelection(Widgets.Spec s) {
        Widgets.save(this, specs);
        build();
        if (editing && s != null) board.select(s);
        if (s != null && listDlg != null && listDlg.isShowing() && s.equals(listKey)) configure(s);
    }

    // ------------------------------------------------------------------ ρυθμίσεις widget

    private interface Item { String label(); void run(); }

    // ---- λίστα επιλογών που μένει ανοιχτή και κρατάει τη θέση κύλισης
    private interface ListClick { void click(int i); }
    private AlertDialog listDlg;
    private android.widget.ArrayAdapter<String> listAd;
    private Object listKey;
    private ListClick listCb;

    private void showList(Object key, String title, String[] labels, ListClick cb) {
        listCb = cb;
        if (listDlg != null && listDlg.isShowing() && key.equals(listKey)) {
            listAd.clear();
            listAd.addAll(labels);
            listAd.notifyDataSetChanged();      // ίδια θέση στη λίστα
            return;
        }
        if (listDlg != null && listDlg.isShowing()) listDlg.dismiss();
        android.widget.ListView lv = new android.widget.ListView(this);
        listAd = new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1,
                new ArrayList<String>(java.util.Arrays.asList(labels)));
        lv.setAdapter(listAd);
        lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> p, View v, int i, long id) {
                if (listCb != null) listCb.click(i);
            }
        });
        listKey = key;
        final AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setView(lv).setNegativeButton("Κλείσιμο", null).create();
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface x) { if (listDlg == d) { listDlg = null; listKey = null; } }
        });
        listDlg = d;
        d.show();
    }

    private void menu(final Widgets.Spec s, String title, final List<Item> items) {
        String[] names = new String[items.size()];
        for (int i = 0; i < names.length; i++) names[i] = items.get(i).label();
        showList(s, title, names, new ListClick() { @Override public void click(int i) { items.get(i).run(); } });
    }

    private Item toggle(final Widgets.Spec s, final String key, final boolean def, final String label) {
        return new Item() {
            @Override public String label() { return label + ": " + (s.b(key, def) ? "ναι" : "όχι"); }
            @Override public void run() { s.put(key, !s.b(key, def)); rebuildKeepSelection(s); configure(s); }
        };
    }

    private Item cardToggle(final Widgets.Spec s) {
        final boolean def = !(Widgets.APP.equals(s.type) || Widgets.ALLAPPS.equals(s.type) || Widgets.SETTINGS.equals(s.type)
                || Widgets.CLOCK.equals(s.type) || Widgets.STATUS.equals(s.type));
        return toggle(s, "card", def, "Σκούρα κάρτα πίσω");
    }

    private void tripSave(Widgets.Spec s, List<String[]> l) { s.put("items", TripView.join(l)); rebuildKeepSelection(s); }

    private List<String[]> tripList(Widgets.Spec s) {
        String v = s.s("items", "");
        if ("-".equals(v)) return new ArrayList<String[]>();
        return TripView.parse(v);
    }

    /** Επιλογή τιμής: ix = -1 προσθήκη στο τέλος, αλλιώς αλλαγή της θέσης ix. */
    private void tripPick(final Widgets.Spec s, final int ix) {
        showList("trip_pick", ix < 0 ? "Πρόσθεσε τιμή" : "Άλλαξε τιμή", TripView.NAMES, new ListClick() {
            @Override public void click(int i) {
                List<String[]> l = tripList(s);
                if (ix < 0) l.add(new String[]{TripView.KEYS[i], "t"}); else l.get(ix)[0] = TripView.KEYS[i];
                tripSave(s, l);
                if (listDlg != null) listDlg.dismiss();
                if (ix >= 0) tripItemMenu(s, ix); else configure(s);
            }
        });
    }

    private void tripItemMenu(final Widgets.Spec s, final int ix) {
        List<String[]> l = tripList(s);
        if (ix >= l.size()) { configure(s); return; }
        String[] row = l.get(ix);
        String[] names = {
                "Τιμή: " + TripView.NAMES[TripView.idx(row[0])] + " (πάτα για αλλαγή)",
                "Στυλ: " + TripView.STYLES[TripView.styleIdx(row[1])] + " (πάτα για αλλαγή)",
                "↑ Μετακίνηση πιο πάνω / πιο μπροστά",
                "↓ Μετακίνηση πιο κάτω / πιο πίσω",
                "🗑 Αφαίρεση"};
        showList("trip_item", (ix + 1) + ". " + TripView.NAMES[TripView.idx(row[0])], names, new ListClick() {
            @Override public void click(int i) {
                List<String[]> l = tripList(s);
                if (ix >= l.size()) return;
                if (i == 0) { tripPick(s, ix); return; }
                if (i == 1) { l.get(ix)[1] = TripView.styleCode((TripView.styleIdx(l.get(ix)[1]) + 1) % 3); tripSave(s, l); tripItemMenu(s, ix); return; }
                if (i == 2 && ix > 0) { String[] x = l.remove(ix); l.add(ix - 1, x); tripSave(s, l); tripItemMenu(s, ix - 1); return; }
                if (i == 3 && ix < l.size() - 1) { String[] x = l.remove(ix); l.add(ix + 1, x); tripSave(s, l); tripItemMenu(s, ix + 1); return; }
                if (i == 4) { l.remove(ix); tripSave(s, l); if (listDlg != null) listDlg.dismiss(); configure(s); }
            }
        });
    }

    private void configure(final Widgets.Spec s) {
        List<Item> it = new ArrayList<Item>();
        switch (s.type) {
            case Widgets.VALUE: {
                Car.Def d = Car.def(s.s("key", "alt"));
                final String[] styles = {"Αυτόματο", "Τόξο", "Μπάρα", "Μία γραμμή"};
                it.add(new Item() {
                    public String label() { return "Τιμή: " + (Car.def(s.s("key", "")) != null ? Car.def(s.s("key", "")).label : "?"); }
                    public void run() { chooseKey(s, new Runnable() { public void run() { rebuildKeepSelection(s); } }); }
                });
                it.add(new Item() {
                    public String label() { return "Στυλ: " + styles[Math.max(0, Math.min(3, s.i("style", 0)))]; }
                    public void run() { s.put("style", (s.i("style", 0) + 1) % 4); rebuildKeepSelection(s); configure(s); }
                });
                it.add(new Item() {
                    public String label() { return "Δικό σου όνομα…"; }
                    public void run() { textInput("Όνομα", s.s("label", ""), new Str() { public void set(String v) { s.put("label", v); rebuildKeepSelection(s); } }); }
                });
                break;
            }
            case Widgets.BAR: {
                it.add(new Item() {
                    public String label() { Car.Def d = Car.def(s.s("key", "soot_pct")); return "Τιμή: " + (d != null ? d.label : "?"); }
                    public void run() { chooseKey(s, new Runnable() { public void run() { rebuildKeepSelection(s); } }); }
                });
                it.add(new Item() {
                    public String label() { return "Προσανατολισμός: " + (s.b("vertical", false) ? "κάθετη" : "οριζόντια"); }
                    public void run() {
                        boolean v = !s.b("vertical", false);
                        s.put("vertical", v);
                        // αλλάζει και το σχήμα του πλαισίου για να ταιριάζει
                        if ((v && s.w > s.h) || (!v && s.h > s.w)) {
                            int nw = Math.min(s.h, Widgets.COLS), nh = Math.min(s.w, Widgets.ROWS);
                            s.w = nw; s.h = nh;
                            s.x = Math.max(0, Math.min(s.x, Widgets.COLS - s.w));
                            s.y = Math.max(0, Math.min(s.y, Widgets.ROWS - s.h));
                        }
                        rebuildKeepSelection(s); configure(s);
                    }
                });
                it.add(new Item() {
                    public String label() { return "Δικό σου όνομα…"; }
                    public void run() { textInput("Όνομα", s.s("label", ""), new Str() { public void set(String v) { s.put("label", v); rebuildKeepSelection(s); } }); }
                });
                break;
            }
            case Widgets.APP: {
                it.add(new Item() { public String label() { return "Αλλαγή εφαρμογής"; } public void run() { pickAppFor(s); } });
                it.add(new Item() { public String label() { return "Εικονίδιο από εικόνα (συλλογή / USB)"; } public void run() { pendingIconSpec = s.id; pickImage(RC_ICON); } });
                it.add(new Item() { public String label() { return "Εικονίδιο άλλης εφαρμογής"; } public void run() {
                    Apps.picker(HomeActivity.this, "Πάρε το εικονίδιο από…", new Apps.Pick() {
                        public void picked(Apps.App a) { s.put("icon", a.pkg.length() == 0 ? "" : "app:" + a.id()); rebuildKeepSelection(s); }
                    }); } });
                it.add(new Item() { public String label() { return "Όνομα…"; } public void run() {
                    textInput("Όνομα", s.s("name", ""), new Str() { public void set(String v) { s.put("name", v); rebuildKeepSelection(s); } }); } });
                addScaleItems(it, s, 0.72);
                it.add(toggle(s, "label", true, "Όνομα κάτω από το εικονίδιο"));
                it.add(new Item() { public String label() { return "Επαναφορά εικονιδίου & ονόματος"; } public void run() {
                    s.put("icon", ""); s.put("name", ""); rebuildKeepSelection(s); } });
                break;
            }
            case Widgets.TRIP: {
                final List<String[]> cur = TripView.parse("-".equals(s.s("items", "")) ? "" : s.s("items", ""));
                if ("-".equals(s.s("items", ""))) cur.clear();
                for (int i = 0; i < cur.size(); i++) {
                    final int ix = i;
                    final String[] row = cur.get(i);
                    it.add(new Item() {
                        public String label() { return (ix + 1) + ". " + TripView.NAMES[TripView.idx(row[0])] + " — " + TripView.STYLES[TripView.styleIdx(row[1])] + "  ›"; }
                        public void run() { tripItemMenu(s, ix); }
                    });
                }
                it.add(new Item() {
                    public String label() { return "＋ Προσθήκη τιμής"; }
                    public void run() { tripPick(s, -1); }
                });
                it.add(toggle(s, "head", true, "Τίτλος πάνω"));
                it.add(new Item() {
                    public String label() { return "Μηδενισμός συνόλου (γέμισα τώρα)"; }
                    public void run() { Trip.resetTank(HomeActivity.this, System.currentTimeMillis()); Toast.makeText(HomeActivity.this, "Το σύνολο μηδενίστηκε", Toast.LENGTH_SHORT).show(); refresh(); }
                });
                it.add(new Item() {
                    public String label() { return "Επαναφορά προεπιλογής"; }
                    public void run() { s.put("items", ""); rebuildKeepSelection(s); configure(s); }
                });
                break;
            }
            case Widgets.ALLAPPS:
            case Widgets.SETTINGS:
                addScaleItems(it, s, Widgets.ALLAPPS.equals(s.type) ? 0.55 : 0.7);
                if (Widgets.ALLAPPS.equals(s.type)) it.add(toggle(s, "label", true, "Όνομα κάτω από το εικονίδιο"));
                break;
            case Widgets.SPEEDO: {
                it.add(new Item() { public String label() { return "Λογότυπο στο κέντρο (πάτημα στο ταχύμετρο = εναλλαγή)…"; }
                    public void run() { pickImage(RC_LOGO); } });
                it.add(toggle(s, "rpm", true, "Τόξο στροφών"));
                it.add(toggle(s, "rpmnum", true, "Αριθμός στροφών"));
                it.add(new Item() {
                    public String label() { return "Κλίμακα στροφών: 0–" + Prefs.i(HomeActivity.this, Prefs.RPM_MAX, 5000); }
                    public void run() {
                        int m = Prefs.i(HomeActivity.this, Prefs.RPM_MAX, 5000);
                        m = m >= 8000 ? 4000 : m + 1000;
                        Prefs.put(HomeActivity.this, Prefs.RPM_MAX, m);
                        if (Prefs.i(HomeActivity.this, Prefs.RPM_RED, 4000) > m) Prefs.put(HomeActivity.this, Prefs.RPM_RED, m);
                        rebuildKeepSelection(s); configure(s);
                    }
                });
                it.add(new Item() {
                    public String label() { return "Κόκκινο από ψηλότερα  (τώρα " + Prefs.i(HomeActivity.this, Prefs.RPM_RED, 4000) + " rpm)"; }
                    public void run() {
                        int m = Prefs.i(HomeActivity.this, Prefs.RPM_MAX, 5000);
                        Prefs.put(HomeActivity.this, Prefs.RPM_RED, Math.min(m, Prefs.i(HomeActivity.this, Prefs.RPM_RED, 4000) + 250));
                        rebuildKeepSelection(s); configure(s);
                    }
                });
                it.add(new Item() {
                    public String label() { return "Κόκκινο από χαμηλότερα  (τώρα " + Prefs.i(HomeActivity.this, Prefs.RPM_RED, 4000) + " rpm)"; }
                    public void run() {
                        Prefs.put(HomeActivity.this, Prefs.RPM_RED, Math.max(1500, Prefs.i(HomeActivity.this, Prefs.RPM_RED, 4000) - 250));
                        rebuildKeepSelection(s); configure(s);
                    }
                });
                it.add(new Item() {
                    public String label() { return "Κλίμακα: 0–" + s.i("max", 200) + " km/h"; }
                    public void run() { int m = s.i("max", 200); s.put("max", m == 160 ? 200 : m == 200 ? 240 : 160); rebuildKeepSelection(s); configure(s); }
                });
                final String[] src = {"Αυτόματα (OBD, αλλιώς GPS)", "Μόνο GPS", "Μόνο OBD"};
                it.add(new Item() {
                    public String label() { return "Πηγή ταχύτητας: " + src[Math.max(0, Math.min(2, s.i("src", 0)))]; }
                    public void run() { s.put("src", (s.i("src", 0) + 1) % 3); rebuildKeepSelection(s); configure(s); }
                });
                break;
            }
            case Widgets.MAP:
                it.add(toggle(s, "window", false, "Πάτημα στον χάρτη: η εφαρμογή ανοίγει μέσα στο παράθυρο"));
                it.add(toggle(s, "winall", false, "ΟΛΕΣ οι εφαρμογές ανοίγουν μέσα στο παράθυρο του χάρτη"));
                it.add(toggle(s, "winkeep", false, "Κράτα την εφαρμογή στο παράθυρο (ξανανοίγει όταν γυρνάς στην αρχική)"));
                it.add(new Item() { public String label() { return "Αιωρούμενα παράθυρα: " + (Apps.freeformOn(HomeActivity.this) ? "ενεργά ✓" : "ανενεργά — πάτα για ενεργοποίηση"); }
                    public void run() { showFreeformHelp(); } });
                it.add(new Item() {
                    public String label() { return "Στυλ χάρτη: " + MAP_STYLES[Math.max(0, Math.min(MAP_STYLES.length - 1, s.i("style", 0)))]; }
                    public void run() { s.put("style", (s.i("style", 0) + 1) % MAP_STYLES.length); rebuildKeepSelection(s); configure(s); }
                });
                break;
            case Widgets.TPMS:
                it.add(new Item() { public String label() { return "Εικόνα αυτοκινήτου από συλλογή / USB…"; }
                    public void run() { pickImage(RC_CAR); } });
                it.add(new Item() {
                    public String label() { return "Περιστροφή εικόνας: " + Prefs.i(HomeActivity.this, "car_rot", 0) + "°"; }
                    public void run() { Prefs.put(HomeActivity.this, "car_rot", (Prefs.i(HomeActivity.this, "car_rot", 0) + 90) % 360); refresh(); configure(s); }
                });
                it.add(new Item() {
                    public String label() { return "Σχέδιο: " + (Prefs.i(HomeActivity.this, "car_style", 0) == 0 ? "γραμμές" : "γεμάτο"); }
                    public void run() { Prefs.put(HomeActivity.this, "car_style", 1 - Prefs.i(HomeActivity.this, "car_style", 0)); refresh(); configure(s); }
                });
                it.add(new Item() { public String label() { return "Επαναφορά στο σχέδιο Yeti"; }
                    public void run() { Prefs.put(HomeActivity.this, "car_img", ""); refresh(); } });
                it.add(new Item() { public String label() { return "Δοκιμή: φωτογραφία Yeti"; }
                    public void run() { Prefs.put(HomeActivity.this, "car_img", "asset"); refresh(); } });
                break;
            case Widgets.PLAYER:
                it.add(toggle(s, "tabs", false, "Κουμπιά πηγής (Ράδιο / Media / BT)"));
                it.add(new Item() {
                    public String label() {
                        int v = s.i("viz", 0);
                        return "Εφέ ήχου: " + (v == 2 ? "Κανένα" : SoundView.FX_NAMES[SoundView.fxIndex(v)]) + "  (πάτημα στο εφέ = επόμενο)";
                    }
                    public void run() {
                        int v = s.i("viz", 0);
                        int nx;
                        if (v == 2) nx = SoundView.FX[0];
                        else { int i = SoundView.fxIndex(v) + 1; nx = i >= SoundView.FX.length ? 2 : SoundView.FX[i]; }
                        s.put("viz", nx);
                        s.put("rainbow", nx >= 3);
                        rebuildKeepSelection(s); configure(s);
                    }
                });
                it.add(toggle(s, "rainbow", s.i("viz", 0) >= 3, "Χρώματα που αλλάζουν συνεχώς"));
                it.add(new Item() {
                    public String label() { return "Εφέ σε όλη την οθόνη τώρα (screensaver)"; }
                    public void run() { startActivity(new Intent(HomeActivity.this, VizScreenActivity.class)); }
                });
                for (int k = 0; k < 3; k++) {
                    final int kk = k;
                    it.add(new Item() {
                        public String label() {
                            Apps.App a = Apps.find(HomeActivity.this, Prefs.s(HomeActivity.this, SRC_KEYS[kk], ""));
                            return SRC_NAMES[kk] + ": " + (a != null ? a.label : "—");
                        }
                        public void run() {
                            Apps.picker(HomeActivity.this, "Εφαρμογή για " + SRC_NAMES[kk], new Apps.Pick() {
                                public void picked(Apps.App a) { Prefs.put(HomeActivity.this, SRC_KEYS[kk], a.pkg.length() == 0 ? "" : a.id()); rebuildKeepSelection(s); }
                            });
                        }
                    });
                }
                break;
            case Widgets.CLOCK:
                it.add(toggle(s, "date", true, "Ημερομηνία"));
                break;
            case Widgets.DPF: {
                it.add(toggle(s, "sootbar", true, "Μπάρα αιθάλης"));
                it.add(new Item() {
                    public String label() { return "Πόσες τιμές να δείχνει: " + Math.max(1, Math.min(3, s.i("nvals", 2))); }
                    public void run() { int n = Math.max(1, Math.min(3, s.i("nvals", 2))); s.put("nvals", n % 3 + 1); rebuildKeepSelection(s); configure(s); }
                });
                final String[] slots = {"k1", "k2", "k3"};
                final String[] defs = {"soot_calc", "dist_regen", "dpf_in"};
                for (int i = 0; i < 3; i++) {
                    final int k = i;
                    it.add(new Item() {
                        public String label() { Car.Def d = Car.def(s.s(slots[k], defs[k])); return "Τιμή " + (k + 1) + ": " + (d != null ? d.label : "?"); }
                        public void run() { chooseKeyInto(s, slots[k], new Runnable() { public void run() { rebuildKeepSelection(s); } }); }
                    });
                }
                break;
            }
        }
        if (Widgets.VALUE.equals(s.type) || Widgets.BAR.equals(s.type)) addLimitItems(it, s, s.s("key", Widgets.BAR.equals(s.type) ? "soot_pct" : "alt"));
        addTextItems(it, s);
        addColorItems(it, s);
        addAlphaItems(it, s);
        if (!(Widgets.APP.equals(s.type) || Widgets.ALLAPPS.equals(s.type) || Widgets.SETTINGS.equals(s.type)
                || Widgets.PLAYER.equals(s.type) || Widgets.DPF.equals(s.type))) {
            it.add(new Item() {
                public String label() {
                    Apps.App a = Apps.find(HomeActivity.this, s.s("tap", ""));
                    String def = Widgets.MAP.equals(s.type) ? "πλοήγηση (Google Maps)" : (Widgets.TPMS.equals(s.type) || Widgets.STATUS.equals(s.type) ? "οθόνη ελαστικών" : "τίποτα");
                    return "Με πάτημα ανοίγει: " + (a != null ? a.label : def);
                }
                public void run() {
                    Apps.picker(HomeActivity.this, "Τι ανοίγει με πάτημα;", new Apps.Pick() {
                        public void picked(Apps.App a) { s.put("tap", a.pkg.length() == 0 ? "" : a.id()); rebuildKeepSelection(s); }
                    });
                }
            });
        }
        it.add(cardToggle(s));
        menu(s, Widgets.name(s.type), it);
    }

    private Item palItem(final Widgets.Spec s, final String key, final String title) {
        return new Item() {
            public String label() { int i = s.i(key, -1); return title + ": " + (i < 0 ? "αυτόματο" : Ui.PAL_NAMES[i]); }
            public void run() { int i = s.i(key, -1) + 1; s.put(key, i >= Ui.PAL.length ? -1 : i); rebuildKeepSelection(s); configure(s); }
        };
    }

    private void addAlphaItems(List<Item> it, final Widgets.Spec s) {
        final String[][] k = {{"alpha", "Ορατότητα widget"}, {"calpha", "Κάρτα (φόντο)"}};
        for (final String[] kk : k) {
            for (final int dir : new int[]{1, -1}) {
                it.add(new Item() {
                    public String label() {
                        int def = "alpha".equals(kk[0]) ? 100 : Prefs.i(HomeActivity.this, "tile_alpha", 72);
                        return kk[1] + ": " + s.i(kk[0], def) + "%" + (dir > 0 ? "  ▲ πιο συμπαγές" : "  ▼ πιο διάφανο");
                    }
                    public void run() {
                        int def = "alpha".equals(kk[0]) ? 100 : Prefs.i(HomeActivity.this, "tile_alpha", 72);
                        int min = "alpha".equals(kk[0]) ? 20 : 0;
                        s.put(kk[0], Math.max(min, Math.min(100, s.i(kk[0], def) + dir * 10)));
                        rebuildKeepSelection(s); configure(s);
                    }
                });
            }
        }
    }

    private void addColorItems(List<Item> it, Widgets.Spec s) {
        it.add(palItem(s, "ncol", "Χρώμα αριθμών"));
        it.add(palItem(s, "lcol", "Χρώμα περιγραφών"));
        if (Widgets.APP.equals(s.type) || Widgets.ALLAPPS.equals(s.type) || Widgets.SETTINGS.equals(s.type))
            it.add(palItem(s, "icol", "Χρώμα εικονιδίου"));
    }

    /** Όρια ζωνών (κανονικό / προειδοποίηση / συναγερμός) για μία τιμή — ισχύουν παντού. */
    private void addLimitItems(List<Item> it, final Widgets.Spec s, final String key) {
        final Car.Def base = Car.baseDef(key);
        if (base == null || "rpm".equals(key)) return;
        final float span = base.max - base.min;
        float st = span / 50f;
        final float step = st >= 10 ? Math.round(st / 10f) * 10f : st >= 1 ? Math.round(st) : st >= 0.1f ? Math.round(st * 10f) / 10f : 0.01f;
        final String[][] z = {{"tw_", "Προειδοποίηση"}, {"ta_", "Συναγερμός"}};
        for (final String[] zz : z) {
            for (final int dir : new int[]{1, -1}) {
                it.add(new Item() {
                    public String label() {
                        Car.Def d = Car.def(key);
                        float v = "tw_".equals(zz[0]) ? d.warn : d.alarm;
                        String vs = Float.isNaN(v) ? "—" : String.format(Locale.US, step < 1 ? "%.1f" : "%.0f", v);
                        return zz[1] + (base.low ? " κάτω από " : " από ") + vs + " " + base.unit + (dir > 0 ? "   ▲" : "   ▼");
                    }
                    public void run() {
                        Car.Def d = Car.def(key);
                        float v = "tw_".equals(zz[0]) ? d.warn : d.alarm;
                        if (Float.isNaN(v)) v = base.min + span * ("tw_".equals(zz[0]) ? 0.75f : 0.9f);
                        v = Math.max(base.min, Math.min(base.max, v + dir * step));
                        Prefs.put(HomeActivity.this, zz[0] + key, v);
                        rebuildKeepSelection(s); configure(s);
                    }
                });
            }
        }
        it.add(new Item() {
            public String label() { return "Επαναφορά ορίων"; }
            public void run() {
                Prefs.sp(HomeActivity.this).edit().remove("tw_" + key).remove("ta_" + key).apply();
                rebuildKeepSelection(s); configure(s);
            }
        });
    }

    private void addTextItems(List<Item> it, final Widgets.Spec s) {
        final String[][] k = {{"txt", "Γράμματα (αριθμοί)"}, {"lbl", "Περιγραφές"}};
        for (final String[] kk : k) {
            it.add(new Item() {
                public String label() { return kk[1] + " μεγαλύτερα  (" + Math.round(s.f(kk[0], 1.0) * 100) + "%)"; }
                public void run() { s.put(kk[0], Math.min(3.0, Math.round((s.f(kk[0], 1.0) + 0.1) * 10) / 10.0)); rebuildKeepSelection(s); configure(s); }
            });
            it.add(new Item() {
                public String label() { return kk[1] + " μικρότερα  (" + Math.round(s.f(kk[0], 1.0) * 100) + "%)"; }
                public void run() { s.put(kk[0], Math.max(0.5, Math.round((s.f(kk[0], 1.0) - 0.1) * 10) / 10.0)); rebuildKeepSelection(s); configure(s); }
            });
        }
    }

    private void addScaleItems(List<Item> it, final Widgets.Spec s, final double def) {
        it.add(new Item() {
            public String label() { return "Μεγαλύτερο εικονίδιο (" + Math.round(s.f("scale", def) * 100) + "%)"; }
            public void run() { s.put("scale", Math.min(1.0, s.f("scale", def) + 0.08)); rebuildKeepSelection(s); configure(s); }
        });
        it.add(new Item() {
            public String label() { return "Μικρότερο εικονίδιο (" + Math.round(s.f("scale", def) * 100) + "%)"; }
            public void run() { s.put("scale", Math.max(0.25, s.f("scale", def) - 0.08)); rebuildKeepSelection(s); configure(s); }
        });
    }

    private void chooseKey(Widgets.Spec s, Runnable then) { chooseKeyInto(s, "key", then); }

    private void chooseKeyInto(final Widgets.Spec s, final String field, final Runnable then) {
        final String[] names = new String[Car.DEFS.length];
        for (int i = 0; i < names.length; i++) {
            Car.Def d = Car.DEFS[i];
            names[i] = d.label + (d.unit.length() > 0 ? "  (" + d.unit + ")" : "");
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Ποια τιμή;")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        s.put(field, Car.DEFS[i].key);
                        then.run();
                    }
                }).show();
    }

    private interface Str { void set(String v); }

    private void textInput(String title, String cur, final Str cb) {
        final EditText et = new EditText(this);
        et.setText(cur);
        et.setSelectAllOnFocus(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setView(et)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) { cb.set(et.getText().toString().trim()); }
                }).setNegativeButton("Άκυρο", null).show();
    }

    private void pickAppFor(final Widgets.Spec s) {
        Apps.picker(this, "Ποια εφαρμογή;", new Apps.Pick() {
            @Override public void picked(Apps.App a) {
                s.put("app", a.pkg.length() == 0 ? "" : a.id());
                s.put("icon", "");
                s.put("name", "");
                rebuildKeepSelection(s);
            }
        });
    }

    private Drawable iconFor(String s) {
        if (s == null || s.length() == 0) return null;
        if (s.startsWith("app:")) {
            Apps.App a = Apps.find(this, s.substring(4));
            return a != null ? a.icon : null;
        }
        File f = new File(s);
        if (!f.exists()) return null;
        Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath());
        return bm != null ? new BitmapDrawable(getResources(), bm) : null;
    }

    private void pickImage(final int rc) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Από πού;")
                .setItems(new String[]{"USB / μνήμη οθόνης (να διαλέξω φάκελο)", "Συλλογή / εφαρμογή αρχείων συστήματος"},
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int i) {
                                try {
                                    if (i == 0) startActivityForResult(new Intent(HomeActivity.this, ImagePickActivity.class), rc);
                                    else {
                                        Intent it = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                                        startActivityForResult(Intent.createChooser(it, "Διάλεξε εικόνα"), rc);
                                    }
                                } catch (Throwable t) { Toast.makeText(HomeActivity.this, "Δεν βρέθηκε εφαρμογή αρχείων/συλλογής", Toast.LENGTH_LONG).show(); }
                            }
                        }).show();
    }

    @Override protected void onActivityResult(int rc, int res, Intent data) {
        super.onActivityResult(rc, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (rc == RC_ICON) {
                File f = saveImage(data.getData(), 192, true, "icons", "w" + pendingIconSpec);
                for (Widgets.Spec s : specs) if (s.id == pendingIconSpec) { s.put("icon", f.getAbsolutePath()); rebuildKeepSelection(s); break; }
            } else if (rc == RC_CAR) {
                File f = saveImage(data.getData(), 900, false, "car", "car");
                String old = Prefs.s(this, "car_img", "");
                Prefs.put(this, "car_img", f.getAbsolutePath());
                if (old.length() > 0 && !old.equals(f.getAbsolutePath())) new File(old).delete();
                refresh();
            } else if (rc == RC_LOGO) {
                File f = saveImage(data.getData(), 500, false, "logo", "logo");
                String old = Prefs.s(this, "logo_img", "");
                Prefs.put(this, "logo_img", f.getAbsolutePath());
                if (old.length() > 0 && !old.equals(f.getAbsolutePath())) new File(old).delete();
                Prefs.put(this, "speedo_logo", true);
                build();
            } else if (rc == RC_BG) {
                File f = saveImage(data.getData(), 1600, false, "bg", "bg" + page);
                String old = Prefs.s(this, bgKey(), "");
                Prefs.put(this, bgKey(), f.getAbsolutePath());
                if (old.startsWith(getFilesDir().getAbsolutePath()) && !old.equals(f.getAbsolutePath())) new File(old).delete();
                loadBackground();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "Δεν φορτώθηκε η εικόνα", Toast.LENGTH_LONG).show();
        }
    }

    private File saveImage(Uri u, int max, boolean square, String dirName, String prefix) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream is = getContentResolver().openInputStream(u);
        BitmapFactory.decodeStream(is, null, o);
        is.close();
        int sample = 1;
        while (o.outWidth / (sample * 2) >= max && o.outHeight / (sample * 2) >= max) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        is = getContentResolver().openInputStream(u);
        Bitmap src = BitmapFactory.decodeStream(is, null, o2);
        is.close();
        if (src == null) throw new RuntimeException("εικόνα");
        float sc = Math.min(1f, Math.min(max / (float) src.getWidth(), max / (float) src.getHeight()));
        int w = Math.max(1, Math.round(src.getWidth() * sc)), hh = Math.max(1, Math.round(src.getHeight() * sc));
        Bitmap scaled = Bitmap.createScaledBitmap(src, w, hh, true);
        Bitmap out = scaled;
        if (square) {
            int S = Math.max(w, hh);
            out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
            new Canvas(out).drawBitmap(scaled, (S - w) / 2f, (S - hh) / 2f, null);
        }
        File dir = new File(getFilesDir(), dirName);
        dir.mkdirs();
        boolean png = square || "car".equals(dirName) || "logo".equals(dirName);
        File f = new File(dir, prefix + "_" + System.currentTimeMillis() + (png ? ".png" : ".jpg"));
        FileOutputStream os = new FileOutputStream(f);
        out.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, os);
        os.close();
        return f;
    }

    // ================================================================== ΚΥΚΛΟΣ ΖΩΗΣ

    private long lastTouch = System.currentTimeMillis();
    private final Runnable ssCheck = new Runnable() {
        @Override public void run() {
            h.postDelayed(this, 10000);
            int idx = Prefs.i(HomeActivity.this, "ss_idx", 0);
            int[] mins = {0, 1, 2, 5, 10};
            if (idx <= 0 || idx >= mins.length || editing) return;
            if (System.currentTimeMillis() - lastTouch < mins[idx] * 60000L) return;
            boolean music = false;
            try { music = ((AudioManager) getSystemService(AUDIO_SERVICE)).isMusicActive(); } catch (Throwable ignored) {}
            if (!music && System.currentTimeMillis() - MediaListener.radioAt < 120000) music = true;
            if (!music) return;
            lastTouch = System.currentTimeMillis();
            try { startActivity(new Intent(HomeActivity.this, VizScreenActivity.class)); } catch (Throwable ignored) {}
        }
    };

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        lastTouch = System.currentTimeMillis();
    }

    @Override protected void onResume() {
        super.onResume();
        askRegenLater(1500);
        if (Car.regenReadAt == 0) askRegenLater(6000);   // αν το Mega δεν ήταν έτοιμο ακόμα
        // η οθόνη ανοίγει αργά όταν γυρίζει το κλειδί: το τεστ γίνεται όταν εμφανιστεί η αρχική (πρώτη φορά ή μετά από παύση > 1 λεπτό)
        long nowR = SystemClock.elapsedRealtime();
        resumedNow = true;
        // τεστ καντράν μόνο όταν η μονάδα ΞΥΠΝΑ (κλειδί) ή μόλις έχει ανοίξει, ποτέ στη μέση της διαδρομής
        long sleptNow = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();
        boolean woke = sleptAtPause >= 0 && sleptNow - sleptAtPause >= 20000;
        boolean cold = !firstResumeDone && SystemClock.elapsedRealtime() < 240000;
        firstResumeDone = true;
        if (woke || cold) scheduleWakeTest();
        lastTouch = System.currentTimeMillis();
        h.removeCallbacks(ssCheck);
        h.postDelayed(ssCheck, 10000);
        if (Ui.ACCENT != Ui.ACCENTS[Math.max(0, Math.min(Ui.ACCENTS.length - 1, Prefs.i(this, Prefs.ACCENT, 0)))]
                || Ui.SCALE != Prefs.f(this, Prefs.FONT, 1f)
                || Ui.BRIGHT != (Prefs.i(this, Prefs.THEME, 1) == 1)
                || Ui.FRAME_MODE != Prefs.i(this, "frame_mode", 0)) build();
        CarService.start(this);
        CarService.resumeObd(this);
        TpmsState.add(this);
        Car.add(this);
        onTpms();
        tick.run();
        startGps();
        startMedia();
        if (map != null) map.onResume();
        if (mapFrame != null) mapFrame.post(new Runnable() { @Override public void run() { updateWinRect(); } });
    }

    @Override public void onTopResumedActivityChanged(boolean top) {
        super.onTopResumedActivityChanged(top);
        if (top) restoreWindowApp(700);
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(screenRx); } catch (Throwable ignored) {}
        try { unregisterReceiver(yetiRx); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override protected void onPause() {
        resumedNow = false;
        pausedAt = SystemClock.elapsedRealtime();
        sleptAtPause = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();
        h.removeCallbacks(ssCheck);
        TpmsState.remove(this);
        Car.remove(this);
        h.removeCallbacks(tick);
        stopGps();
        stopMedia();
        if (map != null) map.onPause();
        if (editing) Widgets.save(this, specs);
        super.onPause();
    }

    @Override public void onBackPressed() { if (editing) setEditing(false); }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i != null && i.getBooleanExtra(EXTRA_EDIT, false)) {
            Prefs.put(this, Prefs.LOCKED, false);
            setEditing(true);
        } else if (editing) {
            setEditing(false);
        } else if (page != 0) {
            goPage(0, -1);
        } else {
            js("recenter()");
        }
    }

    private void open(Class<?> c) {
        if (editing) return;
        startActivity(new Intent(this, c));
    }

    /** Εφαρμογές που θέλουν τον ELM327: τον αφήνουμε ελεύθερο όσο είναι ανοιχτές. */
    private void launch(String pkg, String cls, String label) {
        if (editing) return;
        Apps.launch(this, pkg, cls);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            h.removeCallbacks(this);
            updateSpeed();
            refresh();
            h.postDelayed(this, 1000);
        }
    };

    private long lastRadioAt = 0;

    private void refresh() {
        if (MediaListener.radioAt != lastRadioAt) { lastRadioAt = MediaListener.radioAt; if (mTitle != null) showMedia(); }
        for (View v : redraw) v.invalidate();
        for (Runnable r : updaters) r.run();
        syncYeti();
    }

    @Override public void onTpms() {
        refresh();
        updateSpeed();
    }

    // ================================================================== GPS

    /** Κατά το τεστ εκκίνησης ξαναζωγραφίζει τις ενδείξεις συχνά ώστε η κίνηση να είναι ομαλή. */
    private final Runnable testTick = new Runnable() {
        @Override public void run() {
            h.removeCallbacks(this);
            for (View v : redraw) v.invalidate();
            for (Runnable r : updaters) r.run();
            if (Car.testing()) h.postDelayed(this, 60);
            else refresh();
        }
    };

    private long screenOffAt = 0;
    private final android.content.BroadcastReceiver yetiRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { showYetiPage(); }
    };

    private final android.content.BroadcastReceiver screenRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) screenOffAt = SystemClock.elapsedRealtime();
            else {   // η οθόνη ξύπνησε (κλειδί): τεστ μετά από ρυθμιζόμενη καθυστέρηση
                long off = screenOffAt == 0 ? 0 : SystemClock.elapsedRealtime() - screenOffAt;
                screenOffAt = 0;
                if (off >= 20000) scheduleWakeTest();
            }
        }
    };

    private long lastTestAt = 0, pausedAt = 0;
    // static: μένουν αν ξαναδημιουργηθεί η οθόνη· σε νέα διεργασία (επανεκκίνηση εφαρμογής) είναι άγνωστα -> ΟΧΙ τεστ
    private static long sleptAtPause = -1;
    private static boolean firstResumeDone = false;

    /** Το τεστ ξεκινά λίγο μετά το ξύπνημα της οθόνης (η οθόνη αργεί να ανοίξει): καθυστέρηση από τις Ρυθμίσεις. */
    private void scheduleWakeTest() {
        int d = Math.max(0, Math.min(15, Prefs.i(this, "gauge_delay", 3)));
        h.postDelayed(new Runnable() { @Override public void run() { runTest(); } }, d * 1000L);
    }
    private boolean resumedNow = false;

    private void runTest() {
        if (Prefs.i(this, "safe", 0) >= 2) return;
        try { runTest0(); } catch (Throwable t) { Prefs.put(this, "last_crash", "runTest: " + android.util.Log.getStackTraceString(t)); }
    }

    private void runTest0() {
        long now = SystemClock.elapsedRealtime();
        if (lastTestAt != 0 && now - lastTestAt < 12000) return;
        if (Prefs.i(this, "gauge_test", 1) != 1) return;
        lastTestAt = now;
        for (SpeedoView sv : speedos) sv.startTest();
        Car.startTest();
        testTick.run();
    }

    private long consumedStart = 0;

    /** Τεστ ΜΟΝΟ μετά από εκκίνηση κινητήρα (μίζα): η Car εντοπίζει την άνοδο της τάσης / των στροφών. */
    private void checkStartEvent() {
        // το τεστ πια δεν εξαρτάται από τα δεδομένα OBD (έκανε λάθος στη διαδρομή): δες scheduleWakeTest()
    }

    private long lastCalSave = 0;

    private void updateSpeed() {
        checkStartEvent();
        boolean gpsFix = SystemClock.elapsedRealtime() - lastFixAt < 5000;
        boolean obd = Car.fresh("speed") && Car.age("speed") < 5000;
        // αυτόματη διόρθωση της ταχύτητας OBD με βάση το GPS (όταν και τα δύο είναι διαθέσιμα πάνω από 50 χλμ/ώ)
        if (obd && gpsFix && gpsKmh > 50 && Car.speedRaw > 50) {
            double r = gpsKmh / Car.speedRaw;
            if (r > 0.9 && r < 1.15) {
                Car.speedCal = Car.speedCal * 0.97 + r * 0.03;
                if (SystemClock.elapsedRealtime() - lastCalSave > 30000) { lastCalSave = SystemClock.elapsedRealtime(); Prefs.put(this, "speed_cal", (float) Car.speedCal); }
            }
        }
        double rpm = Car.fresh("rpm") && Car.age("rpm") < 5000 ? Car.get("rpm") : Double.NaN;
        for (int i = 0; i < speedos.size(); i++) {
            int src = speedoSpecs.get(i).i("src", 0);
            SpeedoView sv = speedos.get(i);
            if ((src == 0 && obd) || src == 2) sv.setSpeed(obd ? (float) Car.get("speed") : 0f, obd);
            else sv.setSpeed(gpsFix ? gpsKmh : 0f, gpsFix);
            sv.setRpm((float) rpm);
        }
    }

    private final LocationListener locL = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            lastFixAt = SystemClock.elapsedRealtime();
            float kmh = l.hasSpeed() ? l.getSpeed() * 3.6f : 0f;
            if (kmh < 2f) kmh = 0f;
            gpsKmh = kmh;
            Car.set("gps_speed", kmh);
            if (l.hasAltitude()) Car.set("alt", l.getAltitude());
            if (l.hasBearing() && kmh > 3) Car.set("heading", l.getBearing());
            updateSpeed();
            js(String.format(Locale.US, "setPos(%.6f,%.6f,%.1f)", l.getLatitude(), l.getLongitude(), kmh));
        }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    private final GnssStatus.Callback gnss = new GnssStatus.Callback() {
        @Override public void onSatelliteStatusChanged(GnssStatus st) {
            int used = 0;
            for (int i = 0; i < st.getSatelliteCount(); i++) if (st.usedInFix(i)) used++;
            Car.set("sats", used);
        }
    };

    @SuppressLint("MissingPermission")
    private void startGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, locL, Looper.getMainLooper());
            lm.registerGnssStatusCallback(gnss, h);
            Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (last == null) last = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (last != null) {
                final Location fl = last;
                if (fl.hasAltitude()) Car.set("alt", fl.getAltitude());
                h.postDelayed(new Runnable() {
                    @Override public void run() {
                        js(String.format(Locale.US, "setPos(%.6f,%.6f,0)", fl.getLatitude(), fl.getLongitude()));
                    }
                }, 3000);
            }
        } catch (Throwable ignored) {}
    }

    private void stopGps() {
        try { if (lm != null) { lm.removeUpdates(locL); lm.unregisterGnssStatusCallback(gnss); } } catch (Throwable ignored) {}
    }

    private void js(String code) {
        if (map != null && mapReady) {
            try { map.evaluateJavascript(code, null); } catch (Throwable ignored) {}
        }
    }

    private void openNavigation() {
        if (editing) return;
        if (destLat != 0 || destLon != 0) {
            String ll = String.format(Locale.US, "%.6f,%.6f", destLat, destLon);
            try {
                Intent g = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + ll)).setPackage("com.google.android.apps.maps");
                g.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(g);
                return;
            } catch (Throwable ignored) {}
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + ll + "?q=" + ll + "(" + Uri.encode(destName) + ")"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (Throwable ignored) {}
        }
        String[] navs = {"com.google.android.apps.maps", "com.waze", "com.sygic.aura", "net.osmand"};
        for (String n : navs) if (Apps.installed(this, n)) { Apps.launch(this, n, null); return; }
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Throwable ignored) {}
    }

    // ================================================================== MEDIA

    private boolean hasNotifAccess() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (s != null && s.contains(getPackageName())) return true;
        // με την άδεια WRITE_SECURE_SETTINGS (adb pm grant) τη δίνουμε μόνοι μας
        if (Apps.canWriteSecure(this)) {
            try {
                String me = new ComponentName(this, MediaListener.class).flattenToString();
                Settings.Secure.putString(getContentResolver(), "enabled_notification_listeners",
                        s == null || s.length() == 0 ? me : s + ":" + me);
                return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener sessL =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(List<MediaController> list) { chooseController(list); }
            };

    private final MediaController.Callback ctrlCb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { showMedia(); }
        @Override public void onPlaybackStateChanged(PlaybackState s) { showMedia(); }
        @Override public void onSessionDestroyed() { controller = null; showMedia(); }
    };

    private void startMedia() {
        if (mTitle == null) return;
        Player.homeHook = new Runnable() {
            @Override public void run() {
                try {
                    if (msm != null && hasNotifAccess()) chooseController(msm.getActiveSessions(new ComponentName(HomeActivity.this, MediaListener.class)));
                    else showMedia();
                } catch (Throwable ignored) { showMedia(); }
            }
        };
        if (!hasNotifAccess()) {
            mTitle.setText("Player");
            mArtist.setText("Πάτα εδώ για πρόσβαση ειδοποιήσεων");
            return;
        }
        try {
            msm = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            ComponentName cn = new ComponentName(this, MediaListener.class);
            msm.addOnActiveSessionsChangedListener(sessL, cn);
            chooseController(msm.getActiveSessions(cn));
        } catch (Throwable t) {
            mArtist.setText("Μη διαθέσιμο");
        }
    }

    private void stopMedia() {
        Player.homeHook = null;
        try { if (msm != null) msm.removeOnActiveSessionsChangedListener(sessL); } catch (Throwable ignored) {}
        try { if (controller != null) controller.unregisterCallback(ctrlCb); } catch (Throwable ignored) {}
    }

    private void chooseController(List<MediaController> list) {
        if (controller != null) { try { controller.unregisterCallback(ctrlCb); } catch (Throwable ignored) {} }
        controller = null;
        if (list != null && !list.isEmpty()) {
            if (Player.playing) {   // αν παίζει ο δικός μας player, αυτός είναι η πηγή
                for (MediaController mc : list) if (mc.getPackageName().equals(getPackageName())) { controller = mc; break; }
            }
            if (controller == null) for (MediaController mc : list) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) { controller = mc; break; }
            }
            if (controller == null) {
                // προτίμηση στην πηγή που χρησιμοποιήθηκε τελευταία
                String last = Prefs.s(this, "last_media_pkg", "");
                for (MediaController mc : list) if (mc.getPackageName().equals(last)) { controller = mc; break; }
            }
            if (controller == null && Prefs.s(this, "last_media_pkg", "").length() == 0) controller = list.get(0);
            if (controller != null) controller.registerCallback(ctrlCb, h);
            if (controller == null) { showMedia(); return; }
            PlaybackState pst = controller.getPlaybackState();
            if (pst != null && pst.getState() == PlaybackState.STATE_PLAYING) Prefs.put(this, "last_media_pkg", controller.getPackageName());
        }
        showMedia();
    }

    private void showMedia() {
        if (mTitle == null) return;
        if (controller == null) {
            String last = Prefs.s(this, "last_media_pkg", "");
            int k = sourceOf(last);
            if (k < 0) {   // δεν ξέρουμε τι παίζει: το ράδιο της οθόνης δεν δίνει MediaSession· το θεωρούμε προεπιλογή
                Apps.App ra = Apps.find(this, Prefs.s(this, SRC_KEYS[0], ""));
                if (ra != null) { last = ra.pkg; k = 0; }
            }
            String rt = MediaListener.radioTitle, rb = MediaListener.radioText;
            boolean haveStation = k == 0 && rt != null && (rt.length() > 0 || (rb != null && rb.length() > 0));
            String appName = "";
            try { if (last.length() > 0) appName = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(last, 0))); } catch (Throwable ignored) {}
            mTitle.setText(haveStation ? (rt.length() > 0 ? rt : rb) : (k == 1 && Player.stockTitle.length() > 0 ? Player.stockTitle : appName.length() > 0 ? "" : (k >= 0 ? SRC_NAMES[k].substring(SRC_NAMES[k].indexOf(' ') + 1) : "Τίποτα δεν παίζει")));
            mArtist.setText("");
            mArtist.setVisibility(View.GONE);
            if (mViz != null) { mViz.playing = null; mViz.radioMode = k == 0; mViz.invalidate(); }
            android.graphics.drawable.Drawable ic = null;
            try { if (last.length() > 0) ic = getPackageManager().getApplicationIcon(last); } catch (Throwable ignored) {}
            if (ic == null && k == 0) ic = new RadioIconDrawable();
            mArt.setImageDrawable(ic);
            mPlay.setText("▶");
            showSource(last);
            return;
        }
        if (mViz != null) mViz.radioMode = sourceOf(controller.getPackageName()) == 0;
        showSource(controller.getPackageName());
        MediaMetadata m = controller.getMetadata();
        String title = null, artist = null;
        Bitmap art = null;
        if (m != null) {
            title = m.getString(MediaMetadata.METADATA_KEY_TITLE);
            artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (artist == null) artist = m.getString(MediaMetadata.METADATA_KEY_ALBUM);
            art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        }
        String app = controller.getPackageName();
        try { app = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(app, 0))); }
        catch (Throwable ignored) {}
        mTitle.setText(title != null && title.length() > 0 ? title : (Player.stockTitle.length() > 0 && !controller.getPackageName().equals(getPackageName()) ? Player.stockTitle : ""));
        mArtist.setText("");
        mArtist.setVisibility(View.GONE);
        if (controller.getPackageName().equals(getPackageName())) {
            // ο δικός μας player: όνομα σταθμού / τραγουδιού και εικονίδιο ανά πηγή
            mTitle.setText(Player.title.length() > 0 ? Player.title : app);
            mArtist.setText(Player.mode == Player.MP3 ? Player.sub : "");
            mArtist.setVisibility(Player.mode == Player.MP3 && Player.sub.length() > 0 ? View.VISIBLE : View.GONE);
            if (Player.art != null) mArt.setImageBitmap(Player.art);
            else mArt.setImageDrawable(Player.mode == Player.RADIO ? new RadioIconDrawable() : new NoteIconDrawable());
        } else {
            try { mArt.setImageDrawable(getPackageManager().getApplicationIcon(controller.getPackageName())); }
            catch (Throwable t) { mArt.setImageDrawable(null); }
        }
        PlaybackState st = controller.getPlaybackState();
        boolean pl = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        mPlay.setText(pl ? "⏸" : "▶");
        if (mViz != null) { mViz.playing = pl; mViz.invalidate(); }
    }

    private void media(int key) {
        if (editing) return;
        String srcPkg = Prefs.s(this, "last_media_pkg", "");
        boolean ctlPlaying = false;
        try { PlaybackState ps = controller != null ? controller.getPlaybackState() : null; ctlPlaying = ps != null && ps.getState() == PlaybackState.STATE_PLAYING; } catch (Throwable ignored) {}
        if (controller != null && (ctlPlaying || srcPkg.length() == 0 || controller.getPackageName().equals(srcPkg))) {
            try {
                MediaController.TransportControls tc = controller.getTransportControls();
                if (key == KeyEvent.KEYCODE_MEDIA_NEXT) { tc.skipToNext(); return; }
                if (key == KeyEvent.KEYCODE_MEDIA_PREVIOUS) { tc.skipToPrevious(); return; }
                PlaybackState st = controller.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) tc.pause(); else tc.play();
                return;
            } catch (Throwable ignored) {}
        }
        // χωρίς media session: πλήκτρο πολυμέσων στο σύστημα + απευθείας στην επιλεγμένη εφαρμογή
        long t = SystemClock.uptimeMillis();
        KeyEvent dn = new KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, 0), up = new KeyEvent(t, t, KeyEvent.ACTION_UP, key, 0);
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(dn);
            am.dispatchMediaKeyEvent(up);
        } catch (Throwable ignored) {}
        if (srcPkg.length() == 0) {
            Apps.App ra0 = Apps.find(this, Prefs.s(this, SRC_KEYS[0], ""));
            if (ra0 != null) srcPkg = ra0.pkg;
        }
        if (srcPkg.length() > 0) {
            try {
                sendBroadcast(new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(srcPkg).putExtra(Intent.EXTRA_KEY_EVENT, dn));
                sendBroadcast(new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(srcPkg).putExtra(Intent.EXTRA_KEY_EVENT, up));
            } catch (Throwable ignored) {}
        }
        if (!hasNotifAccess() && System.currentTimeMillis() - notifHintAt > 60000) {
            notifHintAt = System.currentTimeMillis();
            Toast.makeText(this, "Για σίγουρο έλεγχο του player δώσε «Πρόσβαση ειδοποιήσεων» στο CarHome (πάτα τον τίτλο του player)", Toast.LENGTH_LONG).show();
        }
    }

    private long notifHintAt = 0;

    private void openPlayerApp() {
        if (editing) return;
        if (Player.mode != Player.NONE && (controller == null || controller.getPackageName().equals(getPackageName()))) {
            startActivity(new Intent(this, Player.mode == Player.RADIO ? RadioActivity.class : Mp3Activity.class));
            return;
        }
        if (!hasNotifAccess()) {
            try { startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); }
            catch (Throwable e) {
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Πρόσβαση ειδοποιήσεων")
                        .setMessage("Η οθόνη δεν έχει τη σελίδα ρυθμίσεων για αυτό. Δώσ' την μία φορά με υπολογιστή:\n\n"
                                + Apps.ADB_GRANT + "\n\nκαι μετά άνοιξε ξανά το CarHome — τα ρυθμίζει μόνο του.")
                        .setPositiveButton("OK", null).show();
            }
            return;
        }
        if (controller != null && controller.getPackageName().equals(getPackageName())) {
            startActivity(new Intent(this, Player.mode == Player.RADIO ? RadioActivity.class : Mp3Activity.class));
            return;
        }
        if (controller != null) Apps.launch(this, controller.getPackageName(), null);
    }
}
