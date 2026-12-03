package gr.vaggelis.carhome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Υπηρεσία προσκηνίου που μαζεύει όλα τα δεδομένα:
 *  - USB: αναγνωρίζει μόνη της ποιο είναι το TPMS dongle και ποιο το Arduino (κείμενο «Data:»)
 *  - Arduino: διαβάζει τις απαντήσεις 0x7E8 και στέλνει τις εντολές B / U
 *  - ELM327 Bluetooth: ρωτάει OBD (01xx) και VAG DPF (22xxxx), με παύση όταν ανοίγει Torque / VAG DPF
 */
public class CarService extends Service implements TpmsState.Listener {

    public static final String ACTION_RECONNECT = "gr.vaggelis.carhome.RECONNECT";
    public static final String ACTION_OBD_PAUSE = "gr.vaggelis.carhome.OBD_PAUSE";
    public static final String ACTION_OBD_RESUME = "gr.vaggelis.carhome.OBD_RESUME";
    private static final String ACTION_PERM = "gr.vaggelis.carhome.USB_PERM";
    private static final String CH = "car";
    private static final int NID = 77;
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    static volatile boolean running = false;
    static volatile CarService self;
    public static final String ACTION_SHOW_YETI = "gr.vaggelis.carhome.SHOW_YETI";

    public static final int ROLE_PROBE = 0, ROLE_TPMS = 1, ROLE_ARDUINO = 2;

    private final Handler h = new Handler(Looper.getMainLooper());
    private volatile boolean stop = false;
    private volatile boolean usbRescan = false;
    private UsbManager um;
    private volatile boolean permPending = false;

    private final Map<String, Port> ports = new HashMap<String, Port>();

    // ELM
    public static volatile boolean oilScanReq = false;
    public static volatile String oilScanStatus = "";
    private volatile boolean obdPaused = false;
    private volatile long obdPauseUntil = 0;
    private volatile boolean obdKick = false;
    private volatile BluetoothSocket btSock;

    // TPMS συναγερμοί
    private int lastWorst = -1;
    private long lastBeep = 0;
    private final long[] lastAlarmShown = new long[5];

    // ================================================================== δημόσιο API

    public static void start(Context c) { send(c, null); }
    public static void reconnect(Context c) { send(c, ACTION_RECONNECT); }
    public static void pauseObd(Context c) { send(c, ACTION_OBD_PAUSE); }
    public static void resumeObd(Context c) { send(c, ACTION_OBD_RESUME); }

    private static void send(Context c, String action) {
        Intent i = new Intent(c, CarService.class);
        if (action != null) i.setAction(action);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) {}
    }

    /** Στέλνει εντολή στο Arduino (π.χ. «B» ή «U»). */
    public static boolean arduino(Context c, String cmd) {
        CarService s = self;
        if (s == null) return false;
        Port p = s.findRole(ROLE_ARDUINO);
        if (p == null) return false;
        int eol = Prefs.i(c, Prefs.ARD_EOL, 0);
        String full = cmd.toLowerCase(java.util.Locale.ROOT) + (eol == 0 ? "\r\n" : eol == 1 ? "\n" : "");
        boolean ok;
        synchronized (p) { ok = p.link.write(full.getBytes()); }
        if (ok && "r".equals(cmd)) { /* απλή ερώτηση, δεν αλλάζει κατάσταση */ }
        else if (ok) Car.onCommand(cmd); else { Car.lastCmd = cmd; Car.lastCmdAt = System.currentTimeMillis(); }
        Car.changed();
        return ok;
    }

    // ---- block/unblock/ανάγνωση: από το Mega αν παίρνει απαντήσεις από τον εγκέφαλο, αλλιώς από τον ELM (Bluetooth)
    private static final java.util.concurrent.ConcurrentLinkedQueue<String> elmQueue = new java.util.concurrent.ConcurrentLinkedQueue<String>();

    public static boolean megaHealthy() {
        return Car.arduinoLive && System.currentTimeMillis() - Car.lastArduinoObd < 15000;
    }

    /** cmd: "B" μπλοκ, "U" ξεμπλόκ, "r" ανάγνωση κατάστασης. */
    public static boolean regenCmd(Context c, String cmd) {
        return arduino(c, cmd);   // block/unblock/ένδειξη ΜΟΝΟ από το Mega — ποτέ από τον ELM
    }

    private void runElmRegen(InputStream in, OutputStream out, String q) {
        try {
            if ("B".equals(q) || "U".equals(q)) {
                cmd(in, out, "1003", 1500);
                cmd(in, out, "2EF199250531", 2000);          // login (όπως το «l» του Mega)
                cmd(in, out, "2EF1980003162C8251", 3000);    // 9 byte: ο ELM τα στέλνει σε πολλαπλά πλαίσια
                cmd(in, out, "B".equals(q) ? "2E031701" : "2E031700", 2000);
                sleep(1500);
            }
            String r = cmd(in, out, "220317", 2000);
            Car.parseElm(r);
        } catch (Throwable ignored) {}
    }

    /** Περιγραφή συσκευών USB για την οθόνη διάγνωσης. */
    public static String usbSummary() {
        CarService s = self;
        if (s == null) return "Η υπηρεσία δεν τρέχει";
        StringBuilder b = new StringBuilder();
        synchronized (s.ports) {
            for (Port p : s.ports.values()) {
                b.append(p.role == ROLE_TPMS ? "TPMS" : p.role == ROLE_ARDUINO ? "Arduino" : "Έλεγχος…")
                        .append(" · ").append(p.desc).append(" · ").append(p.baud).append(" baud\n");
            }
        }
        return b.length() == 0 ? "Καμία σειριακή συσκευή USB" : b.toString().trim();
    }

    // ================================================================== κύκλος ζωής

    @Override public void onCreate() {
        super.onCreate();
        if (Prefs.i(this, "safe", 0) == 0) Player.init(getApplicationContext());
        final Thread.UncaughtExceptionHandler prevH = Thread.getDefaultUncaughtExceptionHandler();
        final Context appC = getApplicationContext();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try { Prefs.put(appC, "last_crash", new java.text.SimpleDateFormat("dd/MM HH:mm:ss").format(new java.util.Date()) + " " + t.getName() + "\n" + android.util.Log.getStackTraceString(e)); } catch (Throwable ignored) {}
                if (prevH != null) prevH.uncaughtException(t, e);
            }
        });
        self = this;
        running = true;
        TpmsState.load(this);
        Car.load(this);
        if (Prefs.i(this, "safe", 0) < 3) TwBus.start();
        um = (UsbManager) getSystemService(USB_SERVICE);
        foreground("Εκκίνηση…");
        IntentFilter f = new IntentFilter();
        f.addAction(ACTION_PERM);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        registerReceiver(usbRx, f);
        TpmsState.add(this);
        new Thread(new Runnable() { @Override public void run() { usbLoop(); } }, "usb-hub").start();
        new Thread(new Runnable() { @Override public void run() { elmLoop(); } }, "elm").start();
        h.postDelayed(staleTick, 60000);
        try { Car.speedCal = Prefs.f(this, "speed_cal", 1f); } catch (Throwable ignored) {}
        try { Trip.init(getApplicationContext()); Trip.restore(); h.postDelayed(tripTick, 2000); } catch (Throwable t) { Prefs.put(this, "last_crash", "trip: " + android.util.Log.getStackTraceString(t)); }
    }

    private final Runnable tripTick = new Runnable() {
        @Override public void run() { try { Trip.tick(); } catch (Throwable ignored) {} h.postDelayed(this, 2000); }
    };

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : null;
        if (ACTION_RECONNECT.equals(a)) {
            usbRescan = true;
            permPending = false;
            closeAllPorts();
            obdKick = true;
        } else if (ACTION_OBD_PAUSE.equals(a)) {
            obdPaused = true;
            obdPauseUntil = SystemClock.elapsedRealtime() + 30 * 60 * 1000L;
            closeBt();
        } else if (ACTION_OBD_RESUME.equals(a)) {
            if (obdPaused) { obdPaused = false; obdKick = true; }
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        stop = true;
        self = null;
        TpmsState.remove(this);
        try { unregisterReceiver(usbRx); } catch (Throwable ignored) {}
        h.removeCallbacksAndMessages(null);
        closeAllPorts();
        closeBt();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    private final Runnable staleTick = new Runnable() {
        @Override public void run() { TpmsState.changed(); Car.changed(); h.postDelayed(this, 30000); }
    };

    private final BroadcastReceiver usbRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (ACTION_PERM.equals(i.getAction())) permPending = false;
            usbRescan = true;
        }
    };

    // ================================================================== USB

    private class Port {
        final String name;
        final UsbLink link;
        final String desc;
        volatile int role = ROLE_PROBE;
        volatile int baud;
        volatile boolean alive = true;
        Port(String n, UsbLink l, String d) { name = n; link = l; desc = d; }
    }

    private Port findRole(int role) {
        synchronized (ports) {
            for (Port p : ports.values()) if (p.role == role && p.alive) return p;
        }
        return null;
    }

    private void closeAllPorts() {
        synchronized (ports) {
            for (Port p : ports.values()) { p.alive = false; }
        }
    }

    private void usbLoop() {
        while (!stop) {
            usbRescan = false;
            try { scanUsb(); } catch (Throwable ignored) {}
            updateStatus();
            long end = SystemClock.elapsedRealtime() + 3000;
            while (!stop && !usbRescan && SystemClock.elapsedRealtime() < end) sleep(200);
        }
    }

    private void scanUsb() {
        HashMap<String, UsbDevice> all = um.getDeviceList();
        Set<String> present = new HashSet<String>(all.keySet());
        // κλείσιμο όσων αποσυνδέθηκαν
        synchronized (ports) {
            List<String> gone = new ArrayList<String>();
            for (Map.Entry<String, Port> e : ports.entrySet()) {
                if (!present.contains(e.getKey()) || !e.getValue().alive) { e.getValue().alive = false; gone.add(e.getKey()); }
            }
            for (String g : gone) ports.remove(g);
        }
        for (UsbDevice d : all.values()) {
            if (UsbLink.score(d) < 80) continue;
            synchronized (ports) { if (ports.containsKey(d.getDeviceName())) continue; }
            if (!um.hasPermission(d)) {
                if (!permPending) {
                    permPending = true;
                    int fl = Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0;
                    PendingIntent pi = PendingIntent.getBroadcast(this, 1,
                            new Intent(ACTION_PERM).setPackage(getPackageName()), fl);
                    try { um.requestPermission(d, pi); } catch (Throwable t) { permPending = false; }
                    TpmsState.conn = "Αναμονή άδειας USB…";
                    TpmsState.changed();
                }
                continue;
            }
            final UsbLink link = new UsbLink();
            int baud = Prefs.i(this, Prefs.ARD_BAUD, 115200);
            if (!link.open(um, d, baud)) continue;
            final Port p = new Port(d.getDeviceName(), link, UsbLink.describe(d));
            p.baud = baud;
            synchronized (ports) { ports.put(p.name, p); }
            new Thread(new Runnable() { @Override public void run() { portLoop(p); } }, "port").start();
        }
    }

    /** Υπάρχει έγκυρο πλαίσιο ελαστικού 55 AA 08 … XOR; */
    private static boolean hasTpmsFrame(byte[] b, int n) {
        for (int i = 0; i + 8 <= n; i++) {
            if ((b[i] & 0xFF) == 0x55 && (b[i + 1] & 0xFF) == 0xAA && (b[i + 2] & 0xFF) == 8) {
                int x = 0;
                for (int k = 0; k < 7; k++) x ^= b[i + k] & 0xFF;
                if (x == (b[i + 7] & 0xFF)) return true;
            }
        }
        return false;
    }

    /** Εντολή προς το TPMS dongle (το XOR συμπληρώνεται αυτόματα). */
    public static boolean tpms(byte[] cmd) {
        CarService s = self;
        if (s == null) return false;
        final Port p = s.findRole(ROLE_TPMS);
        if (p == null) return false;
        TpmsState.send(new TpmsState.Sender() {
            @Override public void write(byte[] b) { synchronized (p) { p.link.write(b); } }
        }, cmd);
        return true;
    }

    private static boolean printable(byte[] b, int n) {
        if (n < 6) return false;
        int ok = 0;
        for (int i = 0; i < n; i++) {
            int c = b[i] & 0xFF;
            if ((c >= 32 && c < 127) || c == '\r' || c == '\n' || c == '\t') ok++;
        }
        return ok >= n * 0.9;
    }

    /** Δύο συσκευές USB με ίδιο όνομα (π.χ. TPMS και Arduino, και τα δύο CH340): η μνήμη ρόλου δεν είναι αξιόπιστη. */
    private boolean dupDesc(String desc) {
        try {
            int c = 0;
            for (UsbDevice d : um.getDeviceList().values()) {
                if (UsbLink.score(d) > 0 && desc.equals(UsbLink.describe(d))) c++;
            }
            return c > 1;
        } catch (Throwable t) { return false; }
    }

    /** Ανιχνεύει τον ρόλο και μετά διαβάζει συνεχώς. */
    private void portLoop(Port p) {
        byte[] buf = new byte[512];
        byte[] acc = new byte[2048];
        try {
            // ---- ανίχνευση
            int role;
            final boolean dup = dupDesc(p.desc);
            synchronized (p) { p.link.setBaud(19200); } p.baud = 19200;
            int n0 = collect(p, acc, 5000);
            if (hasTpmsFrame(acc, n0) && findRole(ROLE_TPMS) == null) role = ROLE_TPMS;
            else { role = ROLE_ARDUINO; int abd = Prefs.i(this, Prefs.ARD_BAUD, 115200); synchronized (p) { p.link.setBaud(abd); } p.baud = abd; }
            p.role = role;
            updateStatus();

            // ---- κανονική λειτουργία
            if (role == ROLE_TPMS) {
                TpmsState.connected = true;
                TpmsState.connAt = System.currentTimeMillis();
                TpmsState.device = p.desc;
                TpmsState.conn = "Συνδέθηκε · " + p.link.kind + " · " + p.baud + " baud";
                TpmsState.changed();
                TpmsState.Parser parser = new TpmsState.Parser(this);
                if (n0 > 0) { TpmsState.raw(acc, n0); parser.feed(acc, n0); TpmsState.changed(); }
                while (p.alive && !stop) {
                    int n;
                    synchronized (p) { n = p.link.read(buf); }
                    if (n < 0) break;
                    if (n > 0 && n >= 8 && printable(buf, n)) {
                        String tx = new String(buf, 0, n);
                        if (tx.contains("ACC,") || tx.contains("ID: 0x") || tx.contains("Data:")) {
                            // λάθος ρόλος στη μνήμη: αυτό είναι το Arduino, όχι το TPMS
                            if (!dup) Prefs.put(this, "role_" + p.desc, "A");
                            Prefs.put(this, Prefs.ARD_BAUD, p.baud);
                            break;
                        }
                    }
                    if (n > 0) { TpmsState.raw(buf, n); parser.feed(buf, n); TpmsState.changed(); }
                    else sleep(20);
                    // χωρίς κανένα έγκυρο πλαίσιο για 10 λεπτά: ξανανοίγουμε τη θύρα USB
                    long ref = Math.max(TpmsState.lastFrameAt, TpmsState.connAt);
                    if (System.currentTimeMillis() - ref > 10 * 60 * 1000L) {
                        TpmsState.conn = "Καμία ενημέρωση 10 λεπτά · επανασύνδεση";
                        break;
                    }
                }
                TpmsState.connected = false;
                TpmsState.conn = "Αποσυνδέθηκε";
                TpmsState.changed();
            } else {
                StringBuilder line = new StringBuilder();
                Car.arduinoLive = true;
                Car.arduinoStatus = "Arduino συνδέθηκε · " + p.baud + " baud";
                Car.changed();
                while (p.alive && !stop) {
                    int n;
                    synchronized (p) { n = p.link.read(buf); }
                    if (n < 0) break;
                    if (n == 0) { sleep(10); continue; }
                    if (hasTpmsFrame(buf, n)) { // ήταν TPMS: ξαναδιάλεξε ρόλο
                        if (!dup) Prefs.put(this, "role_" + p.desc, "T");
                        Prefs.put(this, Prefs.BAUD, p.baud);
                        break;
                    }
                    for (int i = 0; i < n; i++) {
                        char c = (char) (buf[i] & 0xFF);
                        if (c == '\n' || c == '\r') {
                            if (line.length() > 0) handleArduinoLine(line.toString());
                            line.setLength(0);
                        } else if (line.length() < 300) line.append(c);
                    }
                }
                Car.arduinoLive = false;
                Car.arduinoStatus = "Arduino αποσυνδέθηκε";
                Car.changed();
            }
        } catch (Throwable ignored) {
        } finally {
            p.alive = false;
            try { p.link.close(); } catch (Throwable ignored) {}
            usbRescan = true;
            updateStatus();
        }
    }

    private int collect(Port p, byte[] acc, long ms) {
        byte[] buf = new byte[512];
        int total = 0;
        long end = SystemClock.elapsedRealtime() + ms;
        while (SystemClock.elapsedRealtime() < end && p.alive && !stop) {
            int n;
            synchronized (p) { n = p.link.read(buf); }
            if (n < 0) break;
            for (int i = 0; i < n && total < acc.length; i++) acc[total++] = buf[i];
            if (n == 0) sleep(20);
            if (total >= 200 || hasTpmsFrame(acc, total)) break;
        }
        return total;
    }

    private void handleArduinoLine(String ln) {
        if (Car.parseArduinoLine(ln)) return;
        String t = ln.trim();
        if (t.length() == 0 || t.equals("^J") || t.startsWith("^J")) return;
        Car.onArduinoText(t);
        Car.arduinoLine = t;
        Car.arduinoLineAt = System.currentTimeMillis();
        Car.changed();
    }

    // ================================================================== ELM327

    private void closeBt() {
        BluetoothSocket s = btSock;
        btSock = null;
        try { if (s != null) s.close(); } catch (Throwable ignored) {}
    }

    private void elmLoop() {
        while (!stop) {
            obdKick = false;
            if (Prefs.i(this, Prefs.OBD_SRC, 1) != 1) {
                Car.obdLive = false;
                Car.obdStatus = "OBD ανενεργό";
                Car.changed();
                waitKick(5000);
                continue;
            }
            if (obdPaused) {
                if (SystemClock.elapsedRealtime() > obdPauseUntil) obdPaused = false;
                else {
                    Car.obdLive = false;
                    Car.obdStatus = "OBD σε παύση (το χρησιμοποιεί άλλη εφαρμογή)";
                    Car.changed();
                    waitKick(3000);
                    continue;
                }
            }
            BluetoothDevice dev = pickBt();
            if (dev == null) {
                Car.obdLive = false;
                Car.obdStatus = "Δεν βρέθηκε ELM327 (Ρυθμίσεις → OBD)";
                Car.changed();
                waitKick(10000);
                continue;
            }
            Car.obdStatus = "Σύνδεση σε " + safeName(dev) + "…";
            Car.changed();
            try {
                runElm(dev);
            } catch (Throwable t) {
                Car.obdStatus = "OBD: " + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
            } finally {
                closeBt();
                Car.obdLive = false;
                Car.changed();
            }
            waitKick(obdPaused ? 1000 : 8000);
        }
    }

    private void waitKick(long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        while (!stop && !obdKick && SystemClock.elapsedRealtime() < end) sleep(200);
    }

    private static String safeName(BluetoothDevice d) {
        try { String n = d.getName(); return n != null ? n : d.getAddress(); } catch (Throwable t) { return "ELM327"; }
    }

    private BluetoothDevice pickBt() {
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null || !ad.isEnabled()) return null;
        String addr = Prefs.s(this, Prefs.BT_ADDR, "");
        try {
            if (addr.length() > 0) return ad.getRemoteDevice(addr);
            for (BluetoothDevice d : ad.getBondedDevices()) {
                String n = safeName(d).toUpperCase(Locale.ROOT);
                if (n.contains("OBD") || n.contains("ELM") || n.contains("V-LINK") || n.contains("VLINK")
                        || n.contains("VGATE") || n.contains("ICAR") || n.contains("KONNWEI")) {
                    Prefs.put(this, Prefs.BT_ADDR, d.getAddress());
                    Prefs.put(this, Prefs.BT_NAME, safeName(d));
                    return d;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private BluetoothSocket connectBt(BluetoothDevice d) throws Exception {
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        try { ad.cancelDiscovery(); } catch (Throwable ignored) {}
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            BluetoothSocket s = null;
            try {
                if (attempt == 0) s = d.createRfcommSocketToServiceRecord(SPP);
                else if (attempt == 1) s = d.createInsecureRfcommSocketToServiceRecord(SPP);
                else s = (BluetoothSocket) d.getClass().getMethod("createRfcommSocket", int.class).invoke(d, 1);
                s.connect();
                return s;
            } catch (Exception e) {
                last = e;
                try { if (s != null) s.close(); } catch (Throwable ignored) {}
            }
        }
        throw last != null ? last : new Exception("σύνδεση απέτυχε");
    }

    private String cmd(InputStream in, OutputStream out, String c, long timeout) throws Exception {
        while (in.available() > 0) in.read();
        out.write((c + "\r").getBytes());
        out.flush();
        StringBuilder b = new StringBuilder();
        long end = SystemClock.elapsedRealtime() + timeout;
        while (SystemClock.elapsedRealtime() < end) {
            if (in.available() > 0) {
                int ch = in.read();
                if (ch < 0) throw new Exception("κλείσιμο σύνδεσης");
                if (ch == '>') return b.toString();
                b.append((char) ch);
            } else {
                Thread.sleep(5);
            }
            if (obdPaused || stop || obdKick) throw new Exception("διακοπή");
        }
        return b.toString();
    }

    /** Δοκιμή θερμοκρασίας λαδιού: διαβάζει τα υποψήφια DID σε 6 γύρους των 10 s. Γράφει CarHome_oilscan.txt στις Λήψεις. */
    private void oilScan(InputStream in, OutputStream out) throws Exception {
        java.io.File dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
        java.io.File f = new java.io.File(dir, "CarHome_oilscan.txt");
        java.io.FileWriter w;
        try { w = new java.io.FileWriter(f, false); } catch (Throwable t) { f = new java.io.File(getExternalFilesDir(null), "CarHome_oilscan.txt"); w = new java.io.FileWriter(f, false); }
        try {
            String[] cand = {"221094", "222021", "222039", "22203C", "22203D", "22203E", "2220A1", "2220A8", "2220AB", "2220B0", "2220B2", "2220B7", "2220B9", "2229C4", "2229C6", "2229D1", "2229D2", "22F405"};
            w.write("Δοκιμή λαδιού · coolant=" + Car.get("coolant") + "\n");
            for (int round = 1; round <= 6; round++) {
                for (String c : cand) {
                    if (stop || obdPaused || obdKick) { w.write("διακόπηκε\n"); w.flush(); return; }
                    oilScanStatus = "Δοκιμή λαδιού: γύρος " + round + "/6 · " + c; Car.changed();
                    w.write("r" + round + " " + c + " = " + cmd(in, out, c, 700).replace("\r", " ").replace("\n", " ").trim() + "\n");
                    w.flush();
                }
                Thread.sleep(10000);
            }
            oilScanStatus = "Δοκιμή λαδιού τέλος · αρχείο " + f.getName();
        } finally { try { w.close(); } catch (Throwable ignored) {} }
        Car.changed();
    }

    public static volatile boolean bcmScanReq = false;
    public static volatile String bcmScanStatus = "";

    /** Διαβάζει τα σφάλματα (DTC) από τα κεντρικά ηλεκτρικά (09), τη ρύθμιση φώτων (55) και το καντράν (17). Γράφει CarHome_bcm.txt στις Λήψεις. */
    private void bcmScan(final InputStream in, final OutputStream out) throws Exception {
        java.io.File dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
        java.io.File f = new java.io.File(dir, "CarHome_bcm.txt");
        java.io.FileWriter w;
        try { w = new java.io.FileWriter(f, false); } catch (Throwable t) { f = new java.io.File(getExternalFilesDir(null), "CarHome_bcm.txt"); w = new java.io.FileWriter(f, false); }
        try {
            w.write("Σφάλματα κεντρικών ηλεκτρικών — άφησε τη βλάβη (λάμπα) ενεργή και τον διακόπτη on\n");
            // 2) UDS
            int[][] mods = {{0x70E, 0x778, 0x09}, {0x70D, 0x777, 0x55}, {0x714, 0x77E, 0x17}};
            for (int[] m : mods) {
                bcmScanStatus = String.format("Σάρωση UDS μονάδα %02X", m[2]); Car.changed();
                w.write("\n=== UDS μονάδα " + String.format("%02X", m[2]) + " ===\n");
                try {
                    for (String c : new String[]{"ATH0", "ATCAF1", String.format("ATSH%03X", m[0]), String.format("ATCRA%03X", m[1]), String.format("ATFCSH%03X", m[0]), "ATFCSD300000", "ATFCSM1", "ATSTFA"}) cmd(in, out, c, 1000);
                    for (String c : new String[]{"1901FF", "1902FF", "190208", "1902AF", "190AFF", "22F190", "22F187"}) {
                        w.write("> " + c + " → " + cmd(in, out, c, 8000).replace("\r", " ").replace("\n", " ").trim() + "\n");
                    }
                } catch (Throwable t) { w.write("σφάλμα: " + t.getMessage() + "\n"); }
                w.flush();
            }
            for (String c : new String[]{"ATFCSM0", "ATCRA", "ATSH7E0", "ATST32"}) { try { cmd(in, out, c, 1000); } catch (Throwable ignored) {} }
            w.write("\nΤέλος\n");
            bcmScanStatus = "Σάρωση τέλος · αρχείο " + f.getName();
        } finally { try { w.close(); } catch (Throwable ignored) {} }
        Car.changed();
    }

    private static String hex(byte[] r) {
        if (r == null) return "null";
        StringBuilder sb = new StringBuilder();
        for (byte x : r) sb.append(String.format("%02X ", x & 0xFF));
        return sb.toString().trim();
    }

    private static final String[] FAST = {"010C", "010D", "0110"};
    private static final String[] SLOW = {"0105", "010F", "010B", "0123", "ATRV", "0133", "012F", "0124", "0134", "015C"};
    private static final String[] DPF = {"22208B", "22208D", "22297B", "22297D", "222084", "22208C", "222087"};

    private long nextCluster = 0;
    public static final StringBuilder tpLog = new StringBuilder();
    private int clusterFails = 0;
    public static volatile String clusterStatus = "καντράν: αναμονή";

    /** Διαβάζει το measuring block 002 (και 003) του καντράν μέσω TP2.0. */
    private boolean readCluster(final InputStream in, final OutputStream out) {
        tpLog.setLength(0);
        Tp20 tp = new Tp20(new Tp20.Io() { public String cmd(String c, long t) throws Exception {
            String r = CarService.this.cmd(in, out, c, t);
            if (tpLog.length() < 8000) tpLog.append("> ").append(c).append("\n").append(r.trim()).append("\n");
            return r;
        } });
        boolean got = false;
        try {
            if (!tp.open(0x17)) {
                tp.close();
                tp.restore();
                return readClusterUds(in, out);
            }
            tp.kwp("1089");
            for (int g : new int[]{2, 3}) {
                byte[] r = tp.kwp(String.format("21%02X", g));
                if (r == null || r.length < 5 || (r[0] & 0xFF) != 0x61) continue;
                boolean tempDone = false;
                for (int i = 2, f = 1; i + 2 < r.length && f <= 4; i += 3, f++) {
                    int t = r[i] & 0xFF, a = r[i + 1] & 0xFF, b = r[i + 2] & 0xFF;
                    double v = Tp20.value(t, a, b);
                    if (Double.isNaN(v)) continue;
                    if (t == 19 && v >= 0 && v <= 120) { Car.set("fuel_l", v); got = true; }
                    else if (t == 36 && v > 0) { Car.set("odo", v); got = true; }
                    else if (t == 5 && g == 2 && !tempDone && v > -40 && v < 70) { Car.set("ambient", v); tempDone = true; got = true; }
                }
                if (got) break;
            }
            clusterStatus = got ? "καντράν ✓" : "καντράν: δεν βρέθηκαν λίτρα";
            tp.kwp("1081");
        } catch (Throwable e) {
            clusterStatus = "καντράν: " + e.getMessage();
        } finally {
            tp.close();
            tp.restore();
            try {
                java.io.File f = new java.io.File(getExternalFilesDir(null), "kantran_log.txt");
                java.io.FileWriter w = new java.io.FileWriter(f, false);
                w.write(clusterStatus + "\n" + tpLog);
                w.close();
            } catch (Throwable ignored) {}
        }
        return got;
    }

    private static boolean udsScanned = false;
    public static String udsFuelDid = null;

    /** Καντράν UDS (714/77E): ανίχνευση και μία σάρωση τιμών 22xx για να βρούμε τα λίτρα. */
    private boolean readClusterUds(InputStream in, OutputStream out) {
        try {
            for (String c : new String[]{"ATH0", "ATCAF1", "ATSH714", "ATCRA77E", "ATFCSH714", "ATFCSD300000", "ATFCSM1", "ATST19"}) cmd(in, out, c, 1000);
            String r = cmd(in, out, "22F187", 1500);
            tpLog.append("> 22F187 (UDS 714)\n").append(r.trim()).append("\n");
            String cl = r.replace(" ", "").replace("\r", "").replace("\n", "").toUpperCase(Locale.ROOT);
            if (!cl.contains("62F187")) { clusterStatus = "καντράν: δεν απαντά (ούτε TP2.0 ούτε UDS)"; return false; }
            String fdid = Prefs.s(this, "cl_fuel_did", "");
            if (fdid.length() == 4) {
                String v = cmd(in, out, "22" + fdid, 1500).replace(" ", "").replace("\r", "").replace("\n", "").toUpperCase(Locale.ROOT);
                int k = v.indexOf("62" + fdid);
                if (k >= 0 && v.length() >= k + 8) {
                    int raw = Integer.parseInt(v.substring(k + 6, Math.min(v.length(), k + 10)), 16);
                    if (v.length() < k + 10) raw = Integer.parseInt(v.substring(k + 6, k + 8), 16);
                    Car.set("fuel_l", raw * Prefs.f(this, "cl_fuel_mul", 1f));
                    clusterStatus = "καντράν UDS ✓";
                    return true;
                }
            }
            if (!udsScanned) {
                udsScanned = true;
                clusterStatus = "καντράν UDS: σάρωση τιμών…";
                tpLog.append("\n--- σάρωση τιμών καντράν (UDS 22xxxx) ---\n");
                int[][] ranges = {{0x2200, 0x22FF}, {0x2900, 0x290F}, {0xF400, 0xF44F}};
                for (int[] rg : ranges) for (int d = rg[0]; d <= rg[1]; d++) {
                    String did = String.format("%04X", d);
                    String a = cmd(in, out, "22" + did, 800).replace(" ", "").replace("\r", " ").replace("\n", " ").trim().toUpperCase(Locale.ROOT);
                    if (a.contains("62" + did)) tpLog.append(did).append(": ").append(a).append("\n");
                }
                tpLog.append("--- τέλος σάρωσης ---\n");
            }
            clusterStatus = "καντράν UDS: στείλε φωτογραφία της καταγραφής";
            return false;
        } catch (Throwable e) {
            clusterStatus = "καντράν UDS: " + e.getMessage();
            return false;
        } finally {
            for (String c : new String[]{"ATFCSM0", "ATCRA", "ATSH7E0", "ATST32"}) { try { cmd(in, out, c, 1000); } catch (Throwable ignored) {} }
        }
    }

    private void runElm(BluetoothDevice dev) throws Exception {
        BluetoothSocket s = connectBt(dev);
        btSock = s;
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        cmd(in, out, "ATZ", 2500);
        for (String c : new String[]{"ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP6", "ATSH7E0"}) cmd(in, out, c, 1500);
        String r = cmd(in, out, "0100", 6000);
        if (!r.replace(" ", "").contains("4100")) {
            cmd(in, out, "ATSP0", 1500);
            r = cmd(in, out, "0100", 8000);
            if (!r.replace(" ", "").contains("4100")) throw new Exception("ο εγκέφαλος δεν απαντά (μηχανή σβηστή;)");
            cmd(in, out, "ATSH7E0", 1500);
        }
        Car.obdLive = true;
        Car.obdStatus = "OBD συνδέθηκε · " + safeName(dev);
        Car.changed();

        Set<String> unsupported = new HashSet<String>();
        HashMap<String, Integer> fails = new HashMap<String, Integer>();
        boolean session = false;
        int si = 0, di = 0, cycle = 0;
        long lastOk = SystemClock.elapsedRealtime();
        while (!stop && !obdPaused && !obdKick && Prefs.i(this, Prefs.OBD_SRC, 1) == 1) {
            if (bcmScanReq) { bcmScanReq = false; try { bcmScan(in, out); } catch (Throwable t) { bcmScanStatus = "Σάρωση: " + t.getMessage(); } lastOk = SystemClock.elapsedRealtime(); }
            if (oilScanReq) { oilScanReq = false; try { oilScan(in, out); } catch (Throwable t) { oilScanStatus = "Σάρωση: " + t.getMessage(); } lastOk = SystemClock.elapsedRealtime(); }
            { String q; while ((q = elmQueue.poll()) != null) { runElmRegen(in, out, q); lastOk = SystemClock.elapsedRealtime(); } }
            long nowG = System.currentTimeMillis();
            boolean megaPid = Car.arduinoLive && nowG - Car.lastArduinoPid < 5000;
            boolean mega62 = Car.arduinoLive && nowG - Car.lastArduino62 < 15000;
            // Το Mega δίνει ΚΑΙ τα απλά OBD ΚΑΙ το DPF: ο ELM μένει σε αναμονή
            if (megaPid && mega62) {
                lastOk = SystemClock.elapsedRealtime();
                sleep(500);
                continue;
            }
            // Το Mega δίνει τα απλά OBD αλλά όχι DPF: ο ELM ζητά ΜΟΝΟ το DPF (αργά)
            boolean dpfOnly = false;   // η οθόνη (CAN) δίνει στροφές/ταχύτητα/τάση/καύσιμο/θερμ.: ο ELM ζητά ΜΟΝΟ DPF
            List<String> batch = new ArrayList<String>();
            boolean tw = TwBus.live();
            if (!dpfOnly) {
                // Στροφές/ταχύτητα/τάση έρχονται από το CAN της οθόνης: ο ELM δεν τα ζητά
                // στροφές/ταχύτητα/τάση: από το CAN της οθόνης. Ο ELM ζητά ψυκτικό, αέρα εισαγωγής κ.λπ. + DPF
                batch.add("0110");
                String sl = SLOW[si++ % SLOW.length];
                if (sl.equals("ATRV")) sl = SLOW[si++ % SLOW.length];
                batch.add(sl);
            } else {
                sleep(250);
            }
            // Το DPF το ζητά ο ELM μόνο όταν δεν έρχεται από το Mega
            if (dpfOnly || tw || cycle % 2 == 0) {
                for (int k = 0; k < DPF.length; k++) {
                    String c = DPF[di++ % DPF.length];
                    if (!unsupported.contains(c)) { batch.add(c); break; }
                }
            }
            cycle++;
            for (String c : batch) {
                String resp = cmd(in, out, c, 1500);
                String clean = resp.replace(" ", "").toUpperCase(Locale.ROOT);
                if (Car.parseElm(resp)) {
                    lastOk = SystemClock.elapsedRealtime();
                    fails.remove(c);
                } else if (c.startsWith("22") && (clean.contains("7F2231") || clean.contains("7F2212"))) {
                    unsupported.add(c);
                } else if (c.startsWith("22") && (clean.contains("7F227F") || clean.contains("7F2211") || clean.contains("7F2222"))) {
                    session = true;
                    cmd(in, out, "1003", 1500);
                } else if (c.startsWith("22")) {
                    Integer f = fails.get(c);
                    f = f == null ? 1 : f + 1;
                    fails.put(c, f);
                    if (f >= 8) unsupported.add(c);
                }
            }
            if (SystemClock.elapsedRealtime() - lastOk > 20000) throw new Exception("χωρίς απαντήσεις — επανασύνδεση");
            // καντράν (17): λίτρα / χιλιόμετρα / εξωτερική θερμοκρασία, κάθε 45 s
            long nowC = SystemClock.elapsedRealtime();
            if (false && nowC >= nextCluster && !TwBus.live()) {
                boolean ok = readCluster(in, out);
                clusterFails = ok ? 0 : clusterFails + 1;
                nextCluster = nowC + (ok ? 300000 : clusterFails < 3 ? 300000 : 900000);
                session = false;
                lastOk = SystemClock.elapsedRealtime();
            }
        }
    }

    // ================================================================== TPMS συναγερμοί

    @Override public void onTpms() {
        int w = TpmsState.worst(this);
        if (w != lastWorst) { lastWorst = w; updateStatus(); }
        if (w < TpmsState.LV_ALARM) return;
        long now = SystemClock.elapsedRealtime();
        int n = Prefs.b(this, Prefs.SPARE, true) ? 5 : 4;
        boolean anyLive = false;
        StringBuilder msg = new StringBuilder();
        boolean newAlarm = false;
        for (int i = 0; i < n; i++) {
            if (TpmsState.level(this, i) == TpmsState.LV_ALARM && TpmsState.T[i].live) {
                anyLive = true;
                if (now - lastAlarmShown[i] > 10 * 60 * 1000L) {
                    lastAlarmShown[i] = now; newAlarm = true;
                    if (msg.length() > 0) msg.append("\n");
                    msg.append(tyreAlarmText(i));
                }
            }
        }
        if (anyLive && Prefs.b(this, Prefs.SOUND, true) && now - lastBeep > 30000) { lastBeep = now; beep(); }
        // ΧΩΡΙΣ να ανοίγει η εφαρμογή: μόνο ένα μήνυμα πάνω από ό,τι βλέπεις, που σβήνει μόνο του
        if (newAlarm && Prefs.b(this, Prefs.POPUP, true)) showBanner(msg.toString());
    }

    private String tyreAlarmText(int i) {
        TpmsState.Tyre t = TpmsState.T[i];
        String why;
        if (t.kpa < Prefs.lowKpa(this)) why = "χαμηλή πίεση";
        else if (t.kpa > Prefs.highKpa(this)) why = "υψηλή πίεση";
        else if (t.temp != Integer.MIN_VALUE && t.temp >= Prefs.highTemp(this)) why = "υψηλή θερμοκρασία";
        else why = "διαρροή";
        String s = "⚠ Ελαστικό " + TpmsState.NAMES[i] + ": " + why + " · " + String.format(java.util.Locale.US, "%.1f bar", t.kpa / 100f);
        if (t.temp != Integer.MIN_VALUE) s += " · " + t.temp + "°C";
        return s;
    }

    private android.widget.TextView banner;
    private final Runnable hideBanner = new Runnable() { @Override public void run() { removeBanner(); } };

    private void removeBanner() {
        if (banner == null) return;
        try { ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).removeView(banner); } catch (Throwable ignored) {}
        banner = null;
    }

    private void showBanner(final String text) {
        h.post(new Runnable() {
            @Override public void run() {
                if (!Settings.canDrawOverlays(CarService.this)) {
                    android.widget.Toast.makeText(CarService.this, text, android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    removeBanner();
                    float d = getResources().getDisplayMetrics().density;
                    android.widget.TextView tv = new android.widget.TextView(CarService.this);
                    tv.setText(text);
                    tv.setTextColor(0xFFFFFFFF);
                    tv.setTextSize(22);
                    tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    tv.setGravity(android.view.Gravity.CENTER);
                    tv.setPadding((int) (24 * d), (int) (14 * d), (int) (24 * d), (int) (14 * d));
                    android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                    bg.setColor(0xEEC62828);
                    bg.setCornerRadius(16 * d);
                    tv.setBackground(bg);
                    android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
                            android.view.WindowManager.LayoutParams.WRAP_CONTENT, android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                    | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                    | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                            android.graphics.PixelFormat.TRANSLUCENT);
                    lp.gravity = android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL;
                    lp.y = (int) (70 * d);
                    ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).addView(tv, lp);
                    banner = tv;
                    h.removeCallbacks(hideBanner);
                    h.postDelayed(hideBanner, 10000);
                } catch (Throwable t) {
                    android.widget.Toast.makeText(CarService.this, text, android.widget.Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void beep() {
        try {
            final AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            final int old = am.getStreamVolume(AudioManager.STREAM_ALARM);
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
            tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1600);
            h.postDelayed(new Runnable() { @Override public void run() {
                tg.release();
                try { am.setStreamVolume(AudioManager.STREAM_ALARM, old, 0); } catch (Throwable ignored) {}
            } }, 2000);
        } catch (Throwable ignored) {}
        // κάθε φορά που χτυπά: η αρχική οθόνη ξαναδείχνει το Yeti με το ελαστικό που έχει πρόβλημα
        try { sendBroadcast(new Intent(ACTION_SHOW_YETI).setPackage(getPackageName())); } catch (Throwable ignored) {}
    }

    // ================================================================== ειδοποίηση

    private void updateStatus() {
        h.post(new Runnable() {
            @Override public void run() {
                String s;
                if (TpmsState.worst(CarService.this) == TpmsState.LV_ALARM) s = "⚠ Προσοχή στα ελαστικά";
                else s = (Car.obdLive ? "OBD ✓" : "OBD –") + "   " + (Car.arduinoLive ? "Arduino ✓" : "Arduino –")
                        + "   " + (TpmsState.connected ? "TPMS ✓" : "TPMS –");
                foreground(s);
            }
        });
    }

    private void foreground(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "CarHome", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, CH);
        } else {
            b = new Notification.Builder(this);
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, TpmsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        b.setContentTitle("CarHome").setContentText(text)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi).setOngoing(true);
        startForeground(NID, b.build());
    }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) {} }
}
