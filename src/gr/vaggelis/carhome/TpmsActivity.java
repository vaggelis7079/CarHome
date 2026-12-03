package gr.vaggelis.carhome;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Μεγάλη οθόνη ελαστικών + παρακολούθηση USB (ακατέργαστα bytes). */
public class TpmsActivity extends Activity implements TpmsState.Listener {

    private final Handler h = new Handler(Looper.getMainLooper());
    private CarView car;
    private TextView conn, dev, stats, raw, framesTv, monBtn;
    private LinearLayout monitor;
    private boolean showMon = false;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.load(this);
        getWindow().getDecorView().setBackgroundColor(Ui.BG);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        TpmsState.load(this);
        CarService.start(this);

        LinearLayout root = Ui.hbox(this);
        root.setGravity(android.view.Gravity.FILL);
        root.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));

        // αριστερά: μεγάλο αμάξι
        LinearLayout left = Ui.vbox(this);
        LinearLayout top = Ui.hbox(this);
        TextView back = Ui.text(this, "‹", 34, Ui.TXT, Ui.THIN);
        back.setPadding(0, 0, Ui.dp(this, 18), 0);
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        top.addView(back);
        top.addView(Ui.text(this, "Πίεση ελαστικών", 24, Ui.TXT, Ui.LIGHT));
        left.addView(top, Ui.lp(-1, Ui.dp(this, 56), 0));
        car = new CarView(this);
        car.setLarge(true);
        left.addView(car, Ui.lp(-1, 0, 1f));
        root.addView(left, Ui.lp(0, -1, 1.25f));

        // δεξιά: κατάσταση και εργαλεία
        LinearLayout right = Ui.vbox(this);
        right.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), 0, 0);
        conn = Ui.text(this, "", 16, Ui.TXT, Ui.MED);
        right.addView(conn);
        dev = Ui.text(this, "", 12, Ui.SUB, Ui.COND);
        dev.setPadding(0, Ui.dp(this, 6), 0, 0);
        right.addView(dev);
        stats = Ui.text(this, "", 12, Ui.SUB, Ui.COND);
        stats.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        right.addView(stats);

        LinearLayout row1 = Ui.hbox(this);
        row1.addView(Ui.pill(this, "Επανασύνδεση", new View.OnClickListener() {
            @Override public void onClick(View v) { CarService.reconnect(TpmsActivity.this); }
        }), Ui.lp(0, -2, 1f));
        space(row1);
        row1.addView(Ui.pill(this, "Εκμάθηση αισθητήρα", new View.OnClickListener() {
            @Override public void onClick(View v) { pairMenu(); }
        }), Ui.lp(0, -2, 1f));
        right.addView(row1);
        LinearLayout row2 = Ui.hbox(this);
        row2.setPadding(0, Ui.dp(this, 8), 0, 0);
        row2.addView(Ui.pill(this, "Ρυθμίσεις", new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(TpmsActivity.this, SettingsActivity.class)); }
        }), Ui.lp(0, -2, 1f));
        space(row2);
        monBtn = Ui.pill(this, "Παρακολούθηση", new View.OnClickListener() {
            @Override public void onClick(View v) { showMon = !showMon; refreshMon(); }
        });
        row2.addView(monBtn, Ui.lp(0, -2, 1f));
        right.addView(row2);
        LinearLayout row4 = Ui.hbox(this);
        row4.setPadding(0, Ui.dp(this, 8), 0, 0);
        row4.addView(Ui.pill(this, "Εναλλαγή ελαστικών", new View.OnClickListener() {
            @Override public void onClick(View v) { exchangeMenu(); }
        }), Ui.lp(0, -2, 1f));
        space(row4);
        row4.addView(Ui.pill(this, "Αναγνωριστικά", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!CarService.tpms(new byte[]{0x55, (byte) 0xAA, 6, 7, 0, 0})) toastNoTpms();
                else Toast.makeText(TpmsActivity.this, "Ζητήθηκαν τα αναγνωριστικά…", Toast.LENGTH_SHORT).show();
            }
        }), Ui.lp(0, -2, 1f));
        right.addView(row4);

        monitor = Ui.vbox(this);
        monitor.setPadding(0, Ui.dp(this, 10), 0, 0);
        LinearLayout row3 = Ui.hbox(this);
        row3.addView(Ui.pill(this, "Αποθήκευση αρχείου", new View.OnClickListener() {
            @Override public void onClick(View v) { dump(); }
        }), Ui.lp(0, -2, 1f));
        space(row3);
        row3.addView(Ui.pill(this, "Καθαρισμός", new View.OnClickListener() {
            @Override public void onClick(View v) { TpmsState.clearLogs(); onTpms(); }
        }), Ui.lp(0, -2, 1f));
        monitor.addView(row3);
        TextView lbl1 = Ui.text(this, "ΠΛΑΙΣΙΑ", 11, Ui.ACCENT, Ui.MED);
        lbl1.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        monitor.addView(lbl1);
        framesTv = mono();
        ScrollView fs = new ScrollView(this);
        fs.addView(framesTv);
        monitor.addView(fs, Ui.lp(-1, 0, 1f));
        TextView lbl2 = Ui.text(this, "ΑΚΑΤΕΡΓΑΣΤΑ BYTES (HEX)", 11, Ui.ACCENT, Ui.MED);
        lbl2.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        monitor.addView(lbl2);
        raw = mono();
        final ScrollView rs = new ScrollView(this);
        rs.addView(raw);
        monitor.addView(rs, Ui.lp(-1, 0, 1f));
        right.addView(monitor, Ui.lp(-1, 0, 1f));
        root.addView(right, Ui.lp(0, -1, 1f));

        setContentView(root);
        refreshMon();
    }

    private TextView mono() {
        TextView t = Ui.text(this, "", 11, Ui.SUB, android.graphics.Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        return t;
    }

    private void space(LinearLayout row) {
        row.addView(new View(this), new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
    }

    private void refreshMon() {
        monitor.setVisibility(showMon ? View.VISIBLE : View.INVISIBLE);
        monBtn.setTextColor(showMon ? Ui.ACCENT : Ui.TXT);
        onTpms();
    }

    @Override protected void onResume() {
        super.onResume();
        TpmsState.add(this);
        onTpms();
    }

    @Override protected void onPause() {
        TpmsState.remove(this);
        super.onPause();
    }

    @Override public void onTpms() {
        car.invalidate();
        if (TpmsState.receiving()) {
            conn.setText("● " + TpmsState.conn + " · τελευταία ενημέρωση " + TpmsState.rxAge());
            conn.setTextColor(Ui.OK);
        } else if (TpmsState.connected) {
            conn.setText("○ USB συνδεδεμένο, αλλά δεν έρχονται δεδομένα από τους αισθητήρες (" + TpmsState.rxAge() + ")");
            conn.setTextColor(Ui.WARN);
        } else {
            conn.setText("○ " + TpmsState.conn);
            conn.setTextColor(Ui.WARN);
        }
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < 5; i++) if (TpmsState.IDS[i] != null) ids.append(TpmsState.SHORT[i]).append(" ").append(TpmsState.IDS[i]).append("   ");
        dev.setText(CarService.usbSummary() + "\n" + Car.obdStatus + " · " + CarService.clusterStatus + "\n" + Car.arduinoStatus
                + (ids.length() > 0 ? "\nID: " + ids : ""));
        stats.setText("Bytes: " + TpmsState.bytes + "   Πλαίσια: " + TpmsState.frames + "   Λάθη: " + TpmsState.badFrames
                + (TpmsState.event.length() > 0 ? "\n" + TpmsState.event : ""));
        if (showMon) {
            String r = TpmsState.rawText();
            raw.setText(r.length() > 1800 ? r.substring(r.length() - 1800) : r);
            framesTv.setText(TpmsState.frameText());
        }
    }

    private void toastNoTpms() {
        Toast.makeText(this, "Το TPMS δεν είναι συνδεδεμένο", Toast.LENGTH_SHORT).show();
    }

    private void pairMenu() {
        final String[] names = TpmsState.NAMES;
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Εκμάθηση νέου αισθητήρα — ποιο ελαστικό;")
                .setItems(names, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int i) {
                        if (!CarService.tpms(new byte[]{0x55, (byte) 0xAA, 6, 1, (byte) TpmsState.DEV_POS[i], 0})) { toastNoTpms(); return; }
                        TpmsState.event = "Εκμάθηση " + names[i] + ": ξεφούσκωσε/φούσκωσε λίγο το λάστιχο μέσα σε 2 λεπτά…";
                        onTpms();
                        new android.app.AlertDialog.Builder(TpmsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("Εκμάθηση: " + names[i])
                                .setMessage("Ενεργοποίησε τον αισθητήρα (άλλαξε λίγο την πίεση στο λάστιχο). Όταν καταχωρηθεί θα εμφανιστεί μήνυμα εδώ.")
                                .setPositiveButton("Διακοπή εκμάθησης", new android.content.DialogInterface.OnClickListener() {
                                    @Override public void onClick(android.content.DialogInterface dd, int w) {
                                        CarService.tpms(new byte[]{0x55, (byte) 0xAA, 6, 6, 0, 0});
                                    }
                                }).setNegativeButton("OK", null).show();
                    }
                }).show();
    }

    private void exchangeMenu() {
        final String[] pairs = {"Εμπρός αριστερά ↔ Εμπρός δεξιά", "Εμπρός αριστερά ↔ Πίσω αριστερά",
                "Εμπρός αριστερά ↔ Πίσω δεξιά", "Εμπρός δεξιά ↔ Πίσω αριστερά", "Εμπρός δεξιά ↔ Πίσω δεξιά",
                "Πίσω αριστερά ↔ Πίσω δεξιά", "Εφεδρικό ↔ Εμπρός αριστερά", "Εφεδρικό ↔ Εμπρός δεξιά",
                "Εφεδρικό ↔ Πίσω αριστερά", "Εφεδρικό ↔ Πίσω δεξιά"};
        final int[][] codes = {{0x00, 0x01}, {0x00, 0x10}, {0x00, 0x11}, {0x01, 0x10}, {0x01, 0x11}, {0x10, 0x11},
                {0x00, 0x05}, {0x01, 0x05}, {0x10, 0x05}, {0x11, 0x05}};
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Εναλλαγή θέσεων ελαστικών")
                .setItems(pairs, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int i) {
                        if (!CarService.tpms(new byte[]{0x55, (byte) 0xAA, 7, 3, (byte) codes[i][0], (byte) codes[i][1], 0})) toastNoTpms();
                        else Toast.makeText(TpmsActivity.this, "Στάλθηκε: " + pairs[i], Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private void chooseDevice() {
        UsbManager um = (UsbManager) getSystemService(USB_SERVICE);
        final java.util.List<UsbDevice> list = new java.util.ArrayList<UsbDevice>(um.getDeviceList().values());
        if (list.isEmpty()) { Toast.makeText(this, "Καμία συσκευή USB", Toast.LENGTH_SHORT).show(); return; }
        String[] names = new String[list.size() + 1];
        names[0] = "Αυτόματη επιλογή";
        for (int i = 0; i < list.size(); i++) names[i + 1] = UsbLink.describe(list.get(i));
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Ποιο είναι το TPMS;")
                .setItems(names, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int i) {
                        Prefs.put(TpmsActivity.this, Prefs.DEV_KEY, i == 0 ? "" : UsbLink.key(list.get(i - 1)));
                        CarService.reconnect(TpmsActivity.this);
                    }
                }).show();
    }

    private void dump() {
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2);
            return;
        }
        try {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            dir.mkdirs();
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File f = new File(dir, "tpms_dump_" + ts + ".txt");
            StringBuilder b = new StringBuilder();
            b.append("CarHome TPMS dump ").append(ts).append('\n');
            b.append("Σύνδεση: ").append(TpmsState.conn).append('\n');
            b.append("Συσκευή: ").append(TpmsState.device).append('\n');
            b.append("Baud: ").append(Prefs.baud(this)).append("  factor: ").append(Prefs.factor(this))
                    .append("  offset: ").append(Prefs.offset(this)).append("  tempOff: ").append(Prefs.tempOff(this))
                    .append("  posmap: ").append(Prefs.posmap(this)).append('\n');
            UsbManager um = (UsbManager) getSystemService(USB_SERVICE);
            for (UsbDevice d : um.getDeviceList().values()) b.append("USB: ").append(UsbLink.describe(d)).append('\n');
            b.append("\n== ΠΛΑΙΣΙΑ ==\n").append(TpmsState.frameText());
            b.append("\n== RAW ==\n").append(TpmsState.rawText()).append('\n');
            FileOutputStream os = new FileOutputStream(f);
            os.write(b.toString().getBytes("UTF-8"));
            os.close();
            Toast.makeText(this, "Αποθηκεύτηκε: Download/" + f.getName(), Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Toast.makeText(this, "Αποτυχία: " + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] g) {
        if (rc == 2 && g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) dump();
    }
}
