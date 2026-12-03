package gr.vaggelis.carhome;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.util.Locale;

/**
 * Ελάχιστος οδηγός USB-σειριακής (CH340, CP210x, FTDI, PL2303, CDC-ACM)
 * και γενική ανάγνωση HID/vendor endpoints – χωρίς εξωτερικές βιβλιοθήκες.
 */
public final class UsbLink {

    public static final int VID_CH34X = 0x1A86, VID_CP210X = 0x10C4, VID_FTDI = 0x0403, VID_PL2303 = 0x067B;

    private UsbDeviceConnection conn;
    private UsbInterface iface, ctrlIface;
    private UsbEndpoint in, out;
    private int vid;
    private UsbDevice dev;
    public String kind = "?";

    public static String key(UsbDevice d) {
        return String.format(Locale.US, "%04X:%04X", d.getVendorId(), d.getProductId());
    }

    public static String describe(UsbDevice d) {
        String name = null;
        try { name = d.getProductName(); } catch (Throwable ignored) {}
        String mf = null;
        try { mf = d.getManufacturerName(); } catch (Throwable ignored) {}
        StringBuilder b = new StringBuilder(key(d));
        if (mf != null) b.append(" ").append(mf);
        if (name != null) b.append(" ").append(name);
        b.append(" [");
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            if (i > 0) b.append(",");
            b.append(String.format(Locale.US, "κλ.%d", d.getInterface(i).getInterfaceClass()));
        }
        b.append("]");
        return b.toString();
    }

    /** Βαθμολογία: πόσο πιθανό είναι να είναι το TPMS dongle (0 = όχι). */
    public static int score(UsbDevice d) {
        boolean hasIn = false, audio = false, storage = false, hid = false, cdc = false, vendor = false;
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface f = d.getInterface(i);
            int c = f.getInterfaceClass();
            if (c == UsbConstants.USB_CLASS_AUDIO) audio = true;
            if (c == UsbConstants.USB_CLASS_MASS_STORAGE) storage = true;
            if (c == UsbConstants.USB_CLASS_HID) hid = true;
            if (c == UsbConstants.USB_CLASS_CDC_DATA || c == UsbConstants.USB_CLASS_COMM) cdc = true;
            if (c == UsbConstants.USB_CLASS_VENDOR_SPEC) vendor = true;
            for (int e = 0; e < f.getEndpointCount(); e++) {
                if (f.getEndpoint(e).getDirection() == UsbConstants.USB_DIR_IN) hasIn = true;
            }
        }
        if (audio || storage || !hasIn) return 0;
        int v = d.getVendorId();
        if (v == VID_CH34X || v == VID_CP210X || v == VID_FTDI || v == VID_PL2303 || v == 0x2341 || v == 0x2A03) return 100;
        if (cdc) return 80;
        if (vendor) return 60;
        if (hid) return 20;   // πληκτρολόγια/ποντίκια επίσης HID – χαμηλή προτεραιότητα
        return 10;
    }

    public boolean open(UsbManager um, UsbDevice d, int baud) {
        vid = d.getVendorId();
        dev = d;
        conn = um.openDevice(d);
        if (conn == null) return false;

        // Επιλογή interface με IN endpoint (προτιμάμε bulk)
        UsbInterface best = null;
        UsbEndpoint bestEp = null;
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface f = d.getInterface(i);
            if (f.getInterfaceClass() == UsbConstants.USB_CLASS_COMM) ctrlIface = f;
            for (int e = 0; e < f.getEndpointCount(); e++) {
                UsbEndpoint ep = f.getEndpoint(e);
                if (ep.getDirection() != UsbConstants.USB_DIR_IN) continue;
                boolean bulk = ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK;
                if (bestEp == null || (bulk && bestEp.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK)) {
                    best = f;
                    bestEp = ep;
                }
            }
        }
        if (best == null) { close(); return false; }
        iface = best;
        in = bestEp;
        for (int e = 0; e < best.getEndpointCount(); e++) {
            UsbEndpoint ep = best.getEndpoint(e);
            if (ep.getDirection() == UsbConstants.USB_DIR_OUT) { out = ep; break; }
        }
        if (!conn.claimInterface(iface, true)) { close(); return false; }
        if (ctrlIface != null && ctrlIface != iface) conn.claimInterface(ctrlIface, true);
        setBaud(baud);
        return true;
    }

    /** (Ξανα)ρυθμίζει την ταχύτητα χωρίς να κλείσει η σύνδεση. */
    public void setBaud(int baud) {
        if (conn == null) return;
        try {
            if (vid == VID_CH34X) { kind = "CH340"; initCh34x(baud); }
            else if (vid == VID_CP210X) { kind = "CP210x"; initCp210x(baud); }
            else if (vid == VID_FTDI) { kind = "FTDI"; initFtdi(baud); }
            else if (vid == VID_PL2303) { kind = "PL2303"; initPl2303(baud); }
            else if (iface.getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA || ctrlIface != null) {
                kind = "CDC"; initCdc(baud);
            } else if (iface.getInterfaceClass() == UsbConstants.USB_CLASS_HID) {
                kind = "HID";
            } else {
                kind = "Vendor";
            }
        } catch (Throwable ignored) {}
    }

    /** Γράφει bytes (π.χ. εντολή προς Arduino). */
    public boolean write(byte[] data) {
        if (conn == null || out == null) return false;
        return conn.bulkTransfer(out, data, data.length, 1000) >= 0;
    }

    public UsbDevice device() { return dev; }

    /** Διαβάζει bytes. Επιστρέφει πλήθος, 0 σε timeout, -1 σε σφάλμα. */
    public int read(byte[] out) {
        if (conn == null) return -1;
        int max = Math.min(out.length, Math.max(in.getMaxPacketSize(), 64));
        int n = conn.bulkTransfer(in, out, max, 400);
        if (n < 0) return 0;  // timeout ή κενό
        if (vid == VID_FTDI) {
            // Το FTDI βάζει 2 bytes κατάστασης σε κάθε πακέτο 64 bytes
            int pk = in.getMaxPacketSize() > 0 ? in.getMaxPacketSize() : 64;
            int w = 0;
            for (int s = 0; s < n; s += pk) {
                int end = Math.min(n, s + pk);
                for (int k = s + 2; k < end; k++) out[w++] = out[k];
            }
            n = w;
        }
        return n;
    }

    public boolean alive() { return conn != null; }

    public void close() {
        try { if (conn != null && iface != null) conn.releaseInterface(iface); } catch (Throwable ignored) {}
        try { if (conn != null) conn.close(); } catch (Throwable ignored) {}
        conn = null;
    }

    // ------------------------------------------------------------------ chips

    private int ctl(int type, int req, int val, int idx, byte[] data) {
        return conn.controlTransfer(type, req, val, idx, data, data == null ? 0 : data.length, 1000);
    }

    /** Ίδια ακολουθία με τον οδηγό της αρχικής εφαρμογής TPMS (usb-serial-for-android, έκδοση με πίνακα). */
    private void initCh34x(int baud) {
        byte[] two = new byte[2];
        ctl(0xC0, 0x5F, 0, 0, two);
        ctl(0x41, 0xA1, 0, 0, null);
        ch34xBaud(baud);
        ctl(0xC0, 0x95, 0x2518, 0, two);
        ctl(0x41, 0x9A, 0x2518, 0x0050, null);
        ctl(0xC0, 0x95, 0x0706, 0, two);
        ctl(0x41, 0xA1, 0x501F, 0xD90A, null);
        ch34xBaud(baud);
        ctl(0x41, 0xA4, ~(0x20 | 0x40) & 0xFFFF, 0, null);   // DTR+RTS
        ctl(0xC0, 0x95, 0x0706, 0, two);
    }

    private void ch34xBaud(int baud) {
        int[] t = {2400, 0xD901, 0x0038, 4800, 0x6402, 0x001F, 9600, 0xB202, 0x0013, 19200, 0xD902, 0x000D,
                38400, 0x6403, 0x000A, 115200, 0xCC03, 0x0008};
        for (int i = 0; i < t.length; i += 3) {
            if (t[i] == baud) {
                ctl(0x41, 0x9A, 0x1312, t[i + 1], null);
                ctl(0x41, 0x9A, 0x0F2C, t[i + 2], null);
                return;
            }
        }
        // άλλες ταχύτητες: γενικός τύπος
        long factor = 1532620800L / baud, divisor = 3;
        while (factor > 0xFFF0 && divisor > 0) { factor >>= 3; divisor--; }
        factor = 0x10000 - factor;
        divisor |= 0x0080;
        ctl(0x41, 0x9A, 0x1312, (int) ((factor & 0xFF00) | divisor), null);
        ctl(0x41, 0x9A, 0x0F2C, (int) (factor & 0xFF), null);
        ctl(0x41, 0x9A, 0x2518, 0x00C3, null);
    }

    private void initCp210x(int baud) {
        int i = iface.getId();
        ctl(0x41, 0x00, 0x0001, i, null);                     // IFC_ENABLE
        byte[] b = {(byte) baud, (byte) (baud >> 8), (byte) (baud >> 16), (byte) (baud >> 24)};
        ctl(0x41, 0x1E, 0, i, b);                             // SET_BAUDRATE
        ctl(0x41, 0x03, 0x0800, i, null);                     // 8N1
        ctl(0x41, 0x07, 0x0303, i, null);                     // DTR+RTS
    }

    private void initFtdi(int baud) {
        ctl(0x40, 0x00, 0, 0, null);                          // reset
        int div;
        switch (baud) {
            case 9600: div = 0x4138; break;
            case 38400: div = 0xC04E; break;
            case 57600: div = 0x0034; break;
            case 115200: div = 0x001A; break;
            default: div = 0x809C; // 19200
        }
        ctl(0x40, 0x03, div, 0, null);
        ctl(0x40, 0x04, 0x0008, 0, null);                     // 8N1
        ctl(0x40, 0x01, 0x0303, 0, null);                     // DTR+RTS
    }

    private void initPl2303(int baud) {
        byte[] buf = new byte[1];
        ctl(0xC0, 0x01, 0x8484, 0, buf);
        ctl(0x40, 0x01, 0x0404, 0, null);
        ctl(0xC0, 0x01, 0x8484, 0, buf);
        ctl(0xC0, 0x01, 0x8383, 0, buf);
        ctl(0x40, 0x01, 0x0000, 1, null);
        ctl(0x40, 0x01, 0x0001, 0, null);
        ctl(0x40, 0x01, 0x0002, 0x44, null);
        lineCoding(baud, 0);
        ctl(0x21, 0x22, 0x0003, 0, null);
    }

    private void initCdc(int baud) {
        int idx = ctrlIface != null ? ctrlIface.getId() : 0;
        lineCoding(baud, idx);
        ctl(0x21, 0x22, 0x0003, idx, null);
    }

    private void lineCoding(int baud, int idx) {
        byte[] lc = {(byte) baud, (byte) (baud >> 8), (byte) (baud >> 16), (byte) (baud >> 24), 0, 0, 8};
        ctl(0x21, 0x20, 0, idx, lc);
    }
}
