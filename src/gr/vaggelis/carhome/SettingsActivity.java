package gr.vaggelis.carhome;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Ρυθμίσεις: μεγάλα κουμπιά, φτιαγμένα για οθόνη αυτοκινήτου. */
public class SettingsActivity extends Activity {

    private interface Row { void refresh(); }
    private final List<Row> rows = new ArrayList<Row>();
    private LinearLayout list;
    private static final int[] BAUDS = {9600, 19200, 38400, 57600, 115200};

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
        top.addView(Ui.text(this, "Ρυθμίσεις", 24, Ui.TXT, Ui.LIGHT));
        root.addView(top, Ui.lp(-1, Ui.dp(this, 56), 0));

        ScrollView sv = new ScrollView(this);
        list = Ui.vbox(this);
        list.setPadding(0, 0, 0, Ui.dp(this, 24));
        sv.addView(list);
        root.addView(sv, Ui.lp(-1, 0, 1f));
        setContentView(root);

        // ---------------- Αρχική οθόνη
        section("Αρχική οθόνη");
        action("Επεξεργασία διάταξης", new Val() { @Override public String get() { return "Άνοιγμα ✎ ›"; } },
                new Runnable() { @Override public void run() {
                    startActivity(new Intent(SettingsActivity.this, HomeActivity.class)
                            .putExtra(HomeActivity.EXTRA_EDIT, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    finish();
                } });
        toggle("Κλείδωμα διάταξης", Prefs.LOCKED, false);
        toggle("Μουσική στα 432 Hz (στον player του CarHome)", "tune432", false);
        toggle("Τεστ καντράν όταν ξυπνά η οθόνη (κλειδί)", "gauge_test", true);
        stepI("Καθυστέρηση τεστ καντράν μετά το ξύπνημα (δλ)", "gauge_delay", 3, 1, 0, 15, "δλ");
        stepI("Κράτημα τελευταίας τιμής πριν σβήσει σε «—» (δλ)", "hold_s", 90, 10, 15, 600, "δλ");
        cycle("Θέμα", new String[]{"Σκοτεινό", "Φωτεινό"}, Prefs.THEME, 1);
        cycle("Screensaver εφέ μουσικής (όταν παίζει μουσική)", new String[]{"Κλειστό", "μετά από 1 λεπτό", "μετά από 2 λεπτά", "μετά από 5 λεπτά", "μετά από 10 λεπτά"}, "ss_idx", 0);
        cycle("Εφέ στο screensaver", fxChoices(), "ss_fx", SoundView.FX.length);
        cycle("Πλαίσια widgets", new String[]{"Κάρτες με περίγραμμα", "Κάρτες χωρίς περίγραμμα", "Καθόλου πλαίσια"}, "frame_mode", 0);
        stepI("Σελίδες αρχικής οθόνης", "pages", 2, 1, 1, 5, "");

        // ---------------- Σύστημα
        section("Car Info / CAN-box της οθόνης");
        action("Εξαγωγή APK εφαρμογής (π.χ. Car Info)", new Val() { @Override public String get() { return "διάλεξε ›"; } },
                new Runnable() { @Override public void run() {
                    if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 7);
                        return;
                    }
                    Apps.picker(SettingsActivity.this, "Ποια εφαρμογή;", new Apps.Pick() { public void picked(Apps.App a) {
                        try {
                            String path = CanBoxProbe.exportApk(SettingsActivity.this, a.pkg);
                            new android.app.AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                    .setTitle("Έτοιμο ✓").setMessage("Αποθηκεύτηκε:\n" + path + "\n\nΣτείλε μου αυτό το αρχείο.")
                                    .setPositiveButton("OK", null).show();
                        } catch (Throwable t) {
                            android.widget.Toast.makeText(SettingsActivity.this, "Απέτυχε: " + t.getMessage(), android.widget.Toast.LENGTH_LONG).show();
                        }
                    } });
                } });
        action("Εξαγωγή Car Info Service (com.tw.*) σε ένα αρχείο", new Val() { @Override public String get() { return "εξαγωγή ›"; } },
                new Runnable() { @Override public void run() {
                    if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 7);
                        return;
                    }
                    try {
                        String path = CanBoxProbe.exportTw(SettingsActivity.this);
                        new android.app.AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("Έτοιμο ✓").setMessage("Αποθηκεύτηκε:\n" + path + "\n\nΣτείλε μου αυτό το αρχείο (CarHome_tw_apks.zip).")
                                .setPositiveButton("OK", null).show();
                    } catch (Throwable t) {
                        android.widget.Toast.makeText(SettingsActivity.this, "Απέτυχε: " + t.getMessage(), android.widget.Toast.LENGTH_LONG).show();
                    }
                } });
        action("Ανίχνευση CAN-box", new Val() { @Override public String get() { return "αναφορά ›"; } },
                new Runnable() { @Override public void run() {
                    String rep = CanBoxProbe.report(SettingsActivity.this);
                    String path = CanBoxProbe.saveReport(SettingsActivity.this, rep);
                    TextView t = new TextView(SettingsActivity.this);
                    t.setText((path != null ? "Αποθηκεύτηκε: " + path + "\n\n" : "") + rep);
                    t.setTextIsSelectable(true);
                    t.setTypeface(android.graphics.Typeface.MONOSPACE);
                    t.setTextSize(12);
                    t.setPadding(30, 20, 30, 20);
                    ScrollView sv = new ScrollView(SettingsActivity.this);
                    sv.addView(t);
                    new android.app.AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("CAN-box / Car Info").setView(sv).setPositiveButton("OK", null).show();
                } });

        section("Σύστημα");
        action("Αρχική οθόνη", new Val() {
            @Override public String get() { return isDefaultHome() ? "✓ CarHome είναι η αρχική" : "Ορισμός ως προεπιλογή ›"; }
        }, new Runnable() { @Override public void run() { open(Settings.ACTION_HOME_SETTINGS, false); } });
        action("Player (πρόσβαση ειδοποιήσεων)", new Val() {
            @Override public String get() { return notifAccess() ? "✓ Ενεργό" : "Ενεργοποίηση ›"; }
        }, new Runnable() { @Override public void run() { open("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", false); } });
        action("Τοποθεσία (ταχύμετρο, χάρτης)", new Val() {
            @Override public String get() {
                return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ? "✓ Ενεργό" : "Άδεια ›";
            }
        }, new Runnable() { @Override public void run() {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
        } });
        action("Αναδυόμενος συναγερμός TPMS", new Val() {
            @Override public String get() { return Settings.canDrawOverlays(SettingsActivity.this) ? "✓ Επιτρέπεται" : "Εμφάνιση πάνω από άλλες ›"; }
        }, new Runnable() { @Override public void run() { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true); } });
        action("Μπαταρία", new Val() {
            @Override public String get() {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                return pm.isIgnoringBatteryOptimizations(getPackageName()) ? "✓ Χωρίς περιορισμό" : "Χωρίς περιορισμό ›";
            }
        }, new Runnable() { @Override public void run() { open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true); } });
        cycle("Αντιμετώπιση προβλήματος (μετά αλλαγή: επανεκκίνηση οθόνης)", new String[]{"Κανονική λειτουργία", "1: χωρίς player MP3/ραδιοφώνου", "2: και χωρίς τεστ καντράν", "3: και χωρίς ανάγνωση CAN-box"}, "safe", 0);
        action("Τελευταίο σφάλμα εφαρμογής", new Val() {
            @Override public String get() { String c = Prefs.s(SettingsActivity.this, "last_crash", ""); return c.length() == 0 ? "κανένα" : "δες ›"; }
        }, new Runnable() { @Override public void run() {
            String c = Prefs.s(SettingsActivity.this, "last_crash", "");
            android.widget.TextView t = new android.widget.TextView(SettingsActivity.this);
            t.setText(c.length() == 0 ? "Δεν έχει καταγραφεί σφάλμα." : c); t.setTextSize(12); t.setPadding(24, 24, 24, 24); t.setTextIsSelectable(true);
            android.widget.ScrollView sv = new android.widget.ScrollView(SettingsActivity.this); sv.addView(t);
            new android.app.AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Τελευταίο σφάλμα").setView(sv).setPositiveButton("OK", null).show();
        } });
        action("Ρυθμίσεις Android", new Val() { @Override public String get() { return "›"; } },
                new Runnable() { @Override public void run() { open(Settings.ACTION_SETTINGS, false); } });

        // ---------------- TPMS
        section("Ελαστικά");
        cycle("Μονάδα πίεσης", new String[]{"psi", "bar", "kPa"}, Prefs.UNIT, 0);
        stepF("Όριο χαμηλής πίεσης", Prefs.LOW_KPA, 180f, 5f, 50f, 400f, true);
        stepF("Όριο υψηλής πίεσης", Prefs.HIGH_KPA, 310f, 5f, 100f, 600f, true);
        stepI("Όριο θερμοκρασίας", Prefs.HIGH_TEMP, 75, 5, 40, 120, "°C");
        toggle("Ήχος συναγερμού", Prefs.SOUND, true);
        toggle("Μήνυμα στην οθόνη στον συναγερμό ελαστικού (δεν ανοίγει η εφαρμογή)", Prefs.POPUP, true);
        toggle("Εμφάνιση εφεδρικού", Prefs.SPARE, true);

        // ---------------- προχωρημένα
        // ---------------- OBD / Arduino
        section("OBD (ELM327) και Arduino");
        cycle("Ανάγνωση OBD από CarHome", new String[]{"Όχι", "Ναι, ELM327 Bluetooth"}, Prefs.OBD_SRC, 1);
        action("Αντάπτορας ELM327", new Val() {
            @Override public String get() {
                String n = Prefs.s(SettingsActivity.this, Prefs.BT_NAME, "");
                return n.length() > 0 ? n + " ›" : "Αυτόματα ›";
            }
        }, new Runnable() { @Override public void run() { chooseBt(); } });
        action("Κατάσταση", new Val() {
            @Override public String get() { return (Car.obdLive ? "✓ " : "") + Car.obdStatus + "  ·  " + CarService.clusterStatus; }
        }, new Runnable() { @Override public void run() { CarService.reconnect(SettingsActivity.this); for (Row r : rows) r.refresh(); } });
        action("Καντράν (λίτρα, χλμ, θερμοκρασία)", new Val() {
            @Override public String get() { return TwBus.status + " · καταγραφή ›"; }
        }, new Runnable() { @Override public void run() {
            TextView t = new TextView(SettingsActivity.this);
            t.setText(TwBus.status + "\nΟμίχλη πακέτο: " + TwBus.fogHex + "\nΤελευταίο πακέτο: " + TwBus.lastHex + "\n\nΚαύσιμο/διαδρομή: " + Trip.debug(SettingsActivity.this) + "\n\nΔιόρθωση ταχύτητας OBD από GPS: ×" + String.format(java.util.Locale.US, "%.3f", Car.speedCal) + "\n\nΣυντελεστής MAF (μαθαίνεται από τη δεξαμενή): ×" + String.format(java.util.Locale.US, "%.2f", Trip.mafK(SettingsActivity.this)) + " · MAF " + Car.fmt("maf") + " g/s\n\nΚατανάλωση από αέρα/λάμδα: λάμδα " + Car.fmt("lambda") + " · MAF " + Car.fmt("maf") + " g/s\n\nΣτάθμη δεξαμενής, ακατέργαστες τιμές (νεότερη πρώτη): " + (Car.fuelRaw.length() > 0 ? Car.fuelRaw : "καμία") + "\n\nΤεστ εκκίνησης (συμβάντα): " + (Car.startLog.length() > 0 ? Car.startLog : "κανένα ακόμα") + "\n\nΜουσική οθόνης: " + (Player.stockDump.length() > 0 ? Player.stockDump : "δεν έχει σταλεί τίποτα") + "\n\n" + (CarService.tpLog.length() > 0 ? CarService.tpLog.toString() : "ELM327 καντράν: καμία ανάγνωση."));
            t.setTextIsSelectable(true);
            t.setTypeface(android.graphics.Typeface.MONOSPACE);
            t.setTextSize(12);
            t.setPadding(30, 20, 30, 20);
            android.widget.ScrollView sv = new android.widget.ScrollView(SettingsActivity.this);
            sv.addView(t);
            new android.app.AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Επικοινωνία με το καντράν").setView(sv).setPositiveButton("OK", null).show();
        } });
        action("Κλίση αμαξιού (αισθητήρας GY-61 στο Arduino)", new Val() {
            @Override public String get() {
                double[] mv = Car.tiltMv;
                if (mv == null || System.currentTimeMillis() - Car.tiltAt > 5000) return "δεν έρχονται δεδομένα ACC από το Arduino ›";
                String s = String.format(java.util.Locale.US, "X=%.0f Y=%.0f Z=%.0f mV", mv[0], mv[1], mv[2]);
                if (!Double.isNaN(Car.tiltNoiseMv)) s += String.format(java.util.Locale.US, " · θόρυβος %.0f mV", Car.tiltNoiseMv);
                if (Car.tiltParked) s += " · σταματημένο (ένδειξη κλειδωμένη)";
                if (Double.isNaN(Car.tiltPitch)) return s + " · πάτα για μηδενισμό ›";
                return s + String.format(java.util.Locale.US, " · ανηφόρα %.1f° · πλάγια %.1f° ›", Car.tiltPitch, Car.tiltRoll);
            }
        }, new Runnable() { @Override public void run() {
            new android.app.AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Μηδενισμός κλίσης")
                    .setMessage("Το αμάξι να είναι τώρα σε σημείο που ξέρεις ότι είναι περίπου επίπεδο και ακίνητο. Θα οριστεί ως μηδέν.")
                    .setPositiveButton("Μηδένισε εδώ", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface d, int w) {
                            boolean ok = Car.tiltCalibrate();
                            android.widget.Toast.makeText(SettingsActivity.this, ok ? "Μηδενίστηκε" : "Δεν έρχονται δεδομένα από τον αισθητήρα", android.widget.Toast.LENGTH_LONG).show();
                            for (Row r : rows) r.refresh();
                        }
                    }).setNegativeButton("Άκυρο", null).show();
        } });
        toggle("Κλίση: αντίστροφη πλάγια ένδειξη (αν γέρνει ανάποδα)", "tilt_flip", false);
        cycle("Κλίση: κόκκινο όριο πλάγια", new String[]{"15°", "20°", "25°", "30°", "35°", "40°"}, "tilt_lim_roll_i", 2);
        cycle("Κλίση: κόκκινο όριο μπρος-πίσω", new String[]{"15°", "20°", "25°", "30°", "35°", "40°"}, "tilt_lim_pitch_i", 1);
        action("Κλίση: μηδένισε τα μέγιστα (πράσινες γραμμές)", new Val() { @Override public String get() { return String.format(java.util.Locale.US, "Δ %.0f° Α %.0f° ↑ %.0f° ↓ %.0f°", Car.maxRollR, Car.maxRollL, Car.maxPitchU, Car.maxPitchD); } },
                new Runnable() { @Override public void run() { Car.resetTiltMax(); } });
        cycle("Κλίση: ο άξονας του αισθητήρα που δείχνει μπροστά", new String[]{"+X", "−X", "+Y", "−Y"}, "tilt_fwd", 0);
        action("Αισθητήρες κίνησης της οθόνης (κλίση)", new Val() {
            @Override public String get() {
                try {
                    android.hardware.SensorManager sm = (android.hardware.SensorManager) getSystemService(SENSOR_SERVICE);
                    int acc = sm.getSensorList(android.hardware.Sensor.TYPE_ACCELEROMETER).size();
                    int gyr = sm.getSensorList(android.hardware.Sensor.TYPE_GYROSCOPE).size();
                    int all = sm.getSensorList(android.hardware.Sensor.TYPE_ALL).size();
                    return "επιταχυνσιόμετρο: " + (acc > 0 ? "ΝΑΙ" : "όχι") + " · γυροσκόπιο: " + (gyr > 0 ? "ΝΑΙ" : "όχι") + " · σύνολο " + all + " ›";
                } catch (Throwable t) { return "σφάλμα ›"; }
            }
        }, new Runnable() { @Override public void run() { showSensors(); } });
        action("Καταγραφή CAN-box (πόρτες, λάμπες)", new Val() {
            @Override public String get() {
                return TwBus.logging ? "● ΓΡΑΦΕΙ · " + TwBus.logLines + " γραμμές · πάτα για στοπ ›" : "Σταματημένη · πάτα για έναρξη ›";
            }
        }, new Runnable() { @Override public void run() {
            if (TwBus.logging) {
                TwBus.stopLog();
                android.widget.Toast.makeText(SettingsActivity.this, "Αρχείο: " + TwBus.logPath, android.widget.Toast.LENGTH_LONG).show();
            } else {
                TwBus.start();
                String r = TwBus.startLog(SettingsActivity.this);
                android.widget.Toast.makeText(SettingsActivity.this, "Γράφει στο: " + r, android.widget.Toast.LENGTH_LONG).show();
            }
            for (Row r : rows) r.refresh();
        } });
        action("Αναζήτηση θερμοκρασίας λαδιού (μηχανή αναμμένη)", new Val() {
            @Override public String get() { return CarService.oilScanStatus.length() > 0 ? CarService.oilScanStatus : "ξεκίνα ›"; }
        }, new Runnable() { @Override public void run() {
            CarService.oilScanStatus = "Ξεκινά… άφησε την εφαρμογή ανοιχτή ~5 λεπτά";
            CarService.oilScanReq = true;
            android.widget.Toast.makeText(SettingsActivity.this, "Αρχείο: Λήψεις/CarHome_oilscan.txt", android.widget.Toast.LENGTH_LONG).show();
            for (Row r : rows) r.refresh();
        } });
        action("Σφάλματα κεντρικών ηλεκτρικών (λάμπες)", new Val() {
            @Override public String get() { return CarService.bcmScanStatus.length() > 0 ? CarService.bcmScanStatus : "ξεκίνα ›"; }
        }, new Runnable() { @Override public void run() {
            CarService.bcmScanStatus = "Ξεκινά… ~1 λεπτό, διακόπτης on";
            CarService.bcmScanReq = true;
            android.widget.Toast.makeText(SettingsActivity.this, "Αρχείο: Λήψεις/CarHome_bcm.txt", android.widget.Toast.LENGTH_LONG).show();
            for (Row r : rows) r.refresh();
        } });
        action("Σήμανση γεγονότος στην καταγραφή", new Val() {
            @Override public String get() { return TwBus.logging ? "διάλεξε τι κάνεις τώρα ›" : "(πρώτα ξεκίνα την καταγραφή)"; }
        }, new Runnable() { @Override public void run() {
            if (!TwBus.logging) return;
            final String[] ev = {"Λάμπα προβολάκι ΚΑΜΕΝΗ (όπως είναι τώρα)", "Λάμπα προβολάκι ΟΚ (μετά την αλλαγή)",
                    "Φώτα θέσης αναμμένα", "Φώτα θέσης σβηστά", "Πορείας (φανάρια) αναμμένα", "Προβολάκια (ομίχλης) αναμμένα", "Προβολάκια (ομίχλης) σβηστά",
                    "Πόρτα οδηγού ΑΝΟΙΧΤΗ", "Πόρτα συνοδηγού ΑΝΟΙΧΤΗ", "Πίσω αριστερή πόρτα ΑΝΟΙΧΤΗ", "Πίσω δεξιά πόρτα ΑΝΟΙΧΤΗ", "Πορτ-μπαγκάζ ΑΝΟΙΧΤΟ",
                    "Όλες οι πόρτες ΚΛΕΙΣΤΕΣ", "Φλας αριστερό", "Φλας δεξιό", "Φλας (έκτακτης)", "Όπισθεν", "Φρένο πατημένο", "Χειρόφρενο τραβηγμένο"};
            new android.app.AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Τι συμβαίνει τώρα στο αυτοκίνητο;")
                    .setItems(ev, new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface d, int w) {
                            TwBus.mark(ev[w]);
                            android.widget.Toast.makeText(SettingsActivity.this, "Σημειώθηκε: " + ev[w], android.widget.Toast.LENGTH_SHORT).show();
                            for (Row r : rows) r.refresh();
                        }
                    }).show();
        } });
        stepF("Αιθάλη (g) που αντιστοιχεί στο 100%", Prefs.REGEN_G, 24f, 1f, 10f, 60f, false);
        stepF("Ρεζερβουάρ καυσίμου (λίτρα)", "tank_l", 55f, 1f, 30f, 100f, false);
        cycleArdBaud();
        cycle("Τέλος γραμμής εντολών Arduino", Prefs.EOL_NAMES, Prefs.ARD_EOL, 0);
        action("Arduino", new Val() {
            @Override public String get() { return (Car.arduinoLive ? "✓ " : "") + Car.arduinoStatus; }
        }, new Runnable() { @Override public void run() { CarService.reconnect(SettingsActivity.this); } });

        section("TPMS · Πρωτόκολλο USB (για προχωρημένους)");
        cycleBaud();
        stepF("Συντελεστής πίεσης (kPa ανά μονάδα)", Prefs.FACTOR, 3.44f, 0.01f, 0.5f, 10f, false);
        stepF("Μετατόπιση πίεσης (kPa)", Prefs.OFFSET, 0f, 1f, -200f, 200f, false);
        stepI("Μετατόπιση θερμοκρασίας", Prefs.TEMP_OFF, 50, 1, 0, 100, "");
        cycle("Αρίθμηση θέσεων", TpmsState.POSMAP_NAMES, Prefs.POSMAP, 0);
        action("Παρακολούθηση USB", new Val() { @Override public String get() { return "›"; } },
                new Runnable() { @Override public void run() { startActivity(new Intent(SettingsActivity.this, TpmsActivity.class)); } });
    }

    @Override protected void onResume() {
        super.onResume();
        for (Row r : rows) r.refresh();
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] g) {
        for (Row r : rows) r.refresh();
    }

    // ------------------------------------------------------------------ τύποι γραμμών

    private interface Val { String get(); }

    private void section(String s) {
        TextView t = Ui.text(this, s.toUpperCase(new Locale("el")), 12, Ui.ACCENT, Ui.MED);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 18), 0, Ui.dp(this, 8));
        list.addView(t);
    }

    private LinearLayout row(String label) {
        LinearLayout r = Ui.hbox(this);
        r.setBackground(Ui.card(this, Ui.CARD, Ui.LINE, 14));
        r.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 8), 0);
        r.setMinimumHeight(Ui.dp(this, 62));
        TextView l = Ui.text(this, label, 17, Ui.TXT, null);
        r.addView(l, Ui.lp(0, -2, 1f));
        LinearLayout.LayoutParams lp = Ui.lp(-1, -2, 0);
        lp.bottomMargin = Ui.dp(this, 6);
        list.addView(r, lp);
        return r;
    }

    private TextView value(LinearLayout r) {
        TextView v = Ui.text(this, "", 17, Ui.SUB, Ui.COND);
        v.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 12), 0);
        r.addView(v);
        return v;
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

    private void action(String label, final Val val, final Runnable run) {
        LinearLayout r = row(label);
        final TextView v = value(r);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { run.run(); } });
        rows.add(new Row() { @Override public void refresh() {
            String s = val.get();
            v.setText(s);
            v.setTextColor(s.startsWith("✓") ? Ui.OK : Ui.ACCENT);
        } });
    }

    private void toggle(String label, final String key, final boolean def) {
        LinearLayout r = row(label);
        final TextView v = value(r);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) {
            Prefs.put(SettingsActivity.this, key, !Prefs.b(SettingsActivity.this, key, def));
            try { Player.get(SettingsActivity.this).retune(); } catch (Throwable ignored) {}
            v.setText(Prefs.b(SettingsActivity.this, key, def) ? "Ναι" : "Όχι");
            v.setTextColor(Prefs.b(SettingsActivity.this, key, def) ? Ui.OK : Ui.SUB);
        } });
        rows.add(new Row() { @Override public void refresh() {
            v.setText(Prefs.b(SettingsActivity.this, key, def) ? "Ναι" : "Όχι");
            v.setTextColor(Prefs.b(SettingsActivity.this, key, def) ? Ui.OK : Ui.SUB);
        } });
    }

    private void cycle(String label, final String[] names, final String key, final int def) {
        LinearLayout r = row(label);
        final TextView v = value(r);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) {
            int i = (Prefs.i(SettingsActivity.this, key, def) + 1) % names.length;
            Prefs.put(SettingsActivity.this, key, i);
            for (Row rr : rows) rr.refresh();
            TpmsState.changed();
        } });
        rows.add(new Row() { @Override public void refresh() {
            int i = Prefs.i(SettingsActivity.this, key, def);
            v.setText(names[Math.max(0, Math.min(names.length - 1, i))] + "  ⟳");
        } });
    }

    private void chooseBt() {
        final java.util.List<android.bluetooth.BluetoothDevice> list = new java.util.ArrayList<android.bluetooth.BluetoothDevice>();
        try {
            android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ad != null) list.addAll(ad.getBondedDevices());
        } catch (Throwable ignored) {}
        String[] names = new String[list.size() + 1];
        names[0] = "Αυτόματα (όνομα με OBD / ELM)";
        for (int i = 0; i < list.size(); i++) {
            String n;
            try { n = list.get(i).getName(); } catch (Throwable t) { n = null; }
            names[i + 1] = (n != null ? n : "?") + "  ·  " + list.get(i).getAddress();
        }
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(list.isEmpty() ? "Δεν υπάρχουν ζευγαρωμένες συσκευές Bluetooth" : "Ποιος είναι ο ELM327;")
                .setItems(names, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int i) {
                        if (i == 0) { Prefs.put(SettingsActivity.this, Prefs.BT_ADDR, ""); Prefs.put(SettingsActivity.this, Prefs.BT_NAME, ""); }
                        else {
                            android.bluetooth.BluetoothDevice b = list.get(i - 1);
                            Prefs.put(SettingsActivity.this, Prefs.BT_ADDR, b.getAddress());
                            String n;
                            try { n = b.getName(); } catch (Throwable t) { n = b.getAddress(); }
                            Prefs.put(SettingsActivity.this, Prefs.BT_NAME, n != null ? n : b.getAddress());
                        }
                        CarService.reconnect(SettingsActivity.this);
                        for (Row r : rows) r.refresh();
                    }
                }).show();
    }

    private void cycleArdBaud() {
        LinearLayout r = row("Ταχύτητα Arduino (baud)");
        final TextView v = value(r);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) {
            int cur = Prefs.i(SettingsActivity.this, Prefs.ARD_BAUD, 115200), idx = 0;
            for (int i = 0; i < Prefs.ARD_BAUDS.length; i++) if (Prefs.ARD_BAUDS[i] == cur) idx = i;
            Prefs.put(SettingsActivity.this, Prefs.ARD_BAUD, Prefs.ARD_BAUDS[(idx + 1) % Prefs.ARD_BAUDS.length]);
            v.setText(Prefs.i(SettingsActivity.this, Prefs.ARD_BAUD, 115200) + "  ⟳");
            CarService.reconnect(SettingsActivity.this);
        } });
        rows.add(new Row() { @Override public void refresh() { v.setText(Prefs.i(SettingsActivity.this, Prefs.ARD_BAUD, 115200) + "  ⟳"); } });
    }

    private void cycleBaud() {
        LinearLayout r = row("Ταχύτητα σειριακής (baud)");
        final TextView v = value(r);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) {
            int cur = Prefs.baud(SettingsActivity.this), idx = 1;
            for (int i = 0; i < BAUDS.length; i++) if (BAUDS[i] == cur) idx = i;
            Prefs.put(SettingsActivity.this, Prefs.BAUD, BAUDS[(idx + 1) % BAUDS.length]);
            v.setText(Prefs.baud(SettingsActivity.this) + "  ⟳");
            CarService.reconnect(SettingsActivity.this);
        } });
        rows.add(new Row() { @Override public void refresh() { v.setText(Prefs.baud(SettingsActivity.this) + "  ⟳"); } });
    }

    private void stepF(String label, final String key, final float def, final float step,
                       final float min, final float max, final boolean pressure) {
        LinearLayout r = row(label);
        final TextView v = value(r);
        View.OnClickListener dn = new View.OnClickListener() { @Override public void onClick(View x) { bumpF(key, def, -step, min, max); } };
        View.OnClickListener up = new View.OnClickListener() { @Override public void onClick(View x) { bumpF(key, def, step, min, max); } };
        small(r, "−", dn);
        small(r, "+", up);
        rows.add(new Row() { @Override public void refresh() {
            float f = Prefs.f(SettingsActivity.this, key, def);
            if (pressure) v.setText(Prefs.fmtPressure(SettingsActivity.this, f) + " " + Prefs.unitName(SettingsActivity.this));
            else v.setText(step < 0.1f ? String.format(Locale.US, "%.2f", f) : String.format(Locale.US, "%.0f", f));
        } });
    }

    private void bumpF(String key, float def, float d, float min, float max) {
        float f = Prefs.f(this, key, def) + d;
        f = Math.round(f * 100f) / 100f;
        Prefs.put(this, key, Math.max(min, Math.min(max, f)));
        for (Row r : rows) r.refresh();
        TpmsState.changed();
    }

    private void stepI(String label, final String key, final int def, final int step,
                       final int min, final int max, final String suffix) {
        LinearLayout r = row(label);
        final TextView v = value(r);
        small(r, "−", new View.OnClickListener() { @Override public void onClick(View x) { bumpI(key, def, -step, min, max); } });
        small(r, "+", new View.OnClickListener() { @Override public void onClick(View x) { bumpI(key, def, step, min, max); } });
        rows.add(new Row() { @Override public void refresh() { v.setText(Prefs.i(SettingsActivity.this, key, def) + suffix); } });
    }

    private void bumpI(String key, int def, int d, int min, int max) {
        Prefs.put(this, key, Math.max(min, Math.min(max, Prefs.i(this, key, def) + d)));
        for (Row r : rows) r.refresh();
        TpmsState.changed();
    }

    // ------------------------------------------------------------------ βοηθητικά

    private void open(String action, boolean withPkg) {
        try {
            Intent i = new Intent(action);
            if (withPkg) i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {}
        }
    }

    private boolean notifAccess() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    private boolean isDefaultHome() {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }

    private static String[] fxChoices() {
        String[] a = java.util.Arrays.copyOf(SoundView.FX_NAMES, SoundView.FX.length + 1);
        a[SoundView.FX.length] = "Αυτόματη εναλλαγή";
        return a;
    }

    // ---------------------------------------------------------------- έλεγχος αισθητήρων κίνησης
    private static String sensorType(int t) {
        switch (t) {
            case android.hardware.Sensor.TYPE_ACCELEROMETER: return "Επιταχυνσιόμετρο";
            case android.hardware.Sensor.TYPE_GYROSCOPE: return "Γυροσκόπιο";
            case android.hardware.Sensor.TYPE_GRAVITY: return "Βαρύτητα";
            case android.hardware.Sensor.TYPE_LINEAR_ACCELERATION: return "Γραμμική επιτάχυνση";
            case android.hardware.Sensor.TYPE_ROTATION_VECTOR: return "Διάνυσμα περιστροφής";
            case android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR: return "Περιστροφή (game)";
            case android.hardware.Sensor.TYPE_MAGNETIC_FIELD: return "Μαγνητόμετρο";
            default: return "Τύπος " + t;
        }
    }

    private void showSensors() {
        final android.hardware.SensorManager sm = (android.hardware.SensorManager) getSystemService(SENSOR_SERVICE);
        final java.util.List<android.hardware.Sensor> all = sm.getSensorList(android.hardware.Sensor.TYPE_ALL);
        final TextView tv = new TextView(this);
        tv.setTextSize(15);
        tv.setPadding(40, 24, 40, 24);
        tv.setTextColor(0xFFEEEEEE);
        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        final java.util.HashMap<Integer, float[]> vals = new java.util.HashMap<Integer, float[]>();
        final int[] want = {android.hardware.Sensor.TYPE_ACCELEROMETER, android.hardware.Sensor.TYPE_GYROSCOPE,
                android.hardware.Sensor.TYPE_GRAVITY, android.hardware.Sensor.TYPE_LINEAR_ACCELERATION,
                android.hardware.Sensor.TYPE_ROTATION_VECTOR, android.hardware.Sensor.TYPE_MAGNETIC_FIELD};
        final android.hardware.SensorEventListener lis = new android.hardware.SensorEventListener() {
            @Override public void onSensorChanged(android.hardware.SensorEvent e) { vals.put(e.sensor.getType(), e.values.clone()); }
            @Override public void onAccuracyChanged(android.hardware.Sensor s, int a) {}
        };
        int registered = 0;
        for (int t : want) {
            android.hardware.Sensor sn = sm.getDefaultSensor(t);
            if (sn != null) { try { if (sm.registerListener(lis, sn, android.hardware.SensorManager.SENSOR_DELAY_UI)) registered++; } catch (Throwable ignored) {} }
        }
        final android.os.Handler hh = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable upd = new Runnable() {
            @Override public void run() {
                StringBuilder b = new StringBuilder();
                b.append("Αισθητήρες που βλέπει το Android: ").append(all.size()).append("\n\n");
                boolean any = false;
                for (int t : want) {
                    android.hardware.Sensor sn = sm.getDefaultSensor(t);
                    if (sn == null) { b.append("✗ ").append(sensorType(t)).append(": δεν υπάρχει\n"); continue; }
                    any = true;
                    float[] v = vals.get(t);
                    b.append("✓ ").append(sensorType(t)).append("  (").append(sn.getName()).append(")\n");
                    if (v == null) b.append("    καμία τιμή ακόμα\n");
                    else {
                        b.append("    ");
                        for (int i = 0; i < Math.min(3, v.length); i++) b.append(String.format(java.util.Locale.US, "%.2f  ", v[i]));
                        b.append("\n");
                    }
                }
                float[] g = vals.get(android.hardware.Sensor.TYPE_ACCELEROMETER);
                if (g == null) g = vals.get(android.hardware.Sensor.TYPE_GRAVITY);
                if (g != null) {
                    double pitch = Math.toDegrees(Math.atan2(-g[1], Math.sqrt(g[0] * g[0] + g[2] * g[2])));
                    double roll = Math.toDegrees(Math.atan2(g[0], g[2]));
                    b.append(String.format(java.util.Locale.US, "\nΚλίση (ενδεικτικά, όπως είναι τοποθετημένη η οθόνη):\n    μπρος-πίσω %.1f°   πλάγια %.1f°\n", pitch, roll));
                }
                if (!any) b.append("\nΗ οθόνη ΔΕΝ έχει αισθητήρα κίνησης. Για την κλίση χρειάζεται εξωτερικός (π.χ. στο Arduino).\n");
                b.append("\nΌλοι οι αισθητήρες:\n");
                for (android.hardware.Sensor sn : all) b.append("• ").append(sn.getName()).append("  [").append(sn.getVendor()).append("]\n");
                tv.setText(b.toString());
                hh.postDelayed(this, 250);
            }
        };
        upd.run();
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Αισθητήρες κίνησης")
                .setView(sv)
                .setPositiveButton("Κλείσιμο", null)
                .setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(android.content.DialogInterface d) {
                        hh.removeCallbacks(upd);
                        sm.unregisterListener(lis);
                    }
                }).show();
    }
}
