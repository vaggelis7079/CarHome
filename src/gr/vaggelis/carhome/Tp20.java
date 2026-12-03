package gr.vaggelis.carhome;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Ελάχιστο VW TP2.0 + KWP2000 πάνω από ELM327, για να διαβάζουμε measuring blocks
 * από μονάδες της πλατφόρμας PQ35 (π.χ. καντράν 17: λίτρα, χιλιόμετρα, εξωτερική θερμοκρασία).
 */
public final class Tp20 {
    public interface Io { String cmd(String c, long timeout) throws Exception; }

    private final Io io;
    private int tx = -1, rx = -1, seq = 0;
    public String last = "";

    public Tp20(Io io) { this.io = io; }

    static byte[] bytes(String h) {
        h = h.replaceAll("[^0-9A-Fa-f]", "");
        byte[] o = new byte[h.length() / 2];
        for (int i = 0; i < o.length; i++) o[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        return o;
    }

    private int want = -1;   // ID από το οποίο δεχόμαστε απαντήσεις

    /** Με ATH1 κάθε γραμμή είναι «ID(3) + δεδομένα»· κρατάμε μόνο όσες έρχονται από το want. */
    private List<byte[]> frames(String c, int st) throws Exception {
        io.cmd(String.format("ATST%02X", st), 800);
        String r = io.cmd(c, 2500);
        last = r;
        List<byte[]> out = new ArrayList<byte[]>();
        String u = r.toUpperCase();
        if (u.contains("NO DATA") || u.contains("ERROR") || u.contains("?")) return out;
        for (String ln : r.replace("\r", "\n").split("\n")) {
            String t = ln.trim().replace(" ", "");
            if (!t.matches("[0-9A-Fa-f]{5,19}") || t.length() % 2 == 0) continue;
            int id = Integer.parseInt(t.substring(0, 3), 16);
            if (want >= 0 && id != want) continue;
            out.add(bytes(t.substring(3)));
        }
        return out;
    }

    public boolean open(int addr) throws Exception {
        io.cmd("ATCAF0", 1000);
        io.cmd("ATH1", 1000);
        io.cmd("ATSH200", 1000);
        io.cmd(String.format("ATCRA%03X", 0x200 + addr), 1000);
        want = 0x200 + addr;
        byte[] ok = null;
        for (byte[] f : frames(String.format("%02XC00010000301", addr), 0x32)) if (f.length >= 6 && (f[1] & 0xFF) == 0xD0) ok = f;
        if (ok == null) return false;
        tx = ((ok[3] & 0xFF) << 8 | (ok[2] & 0xFF)) & 0x7FF;
        rx = ((ok[5] & 0xFF) << 8 | (ok[4] & 0xFF)) & 0x7FF;
        io.cmd(String.format("ATSH%03X", tx), 1000);
        io.cmd(String.format("ATCRA%03X", rx), 1000);
        want = rx;
        boolean p = false;
        for (byte[] f : frames("A00F8AFF32FF", 0x32)) if (f.length > 0 && (f[0] & 0xFF) == 0xA1) p = true;
        if (!p) { tx = -1; return false; }
        seq = 0;
        return true;
    }

    /** Στέλνει μικρό μήνυμα KWP (έως 5 bytes) και μαζεύει την απάντηση. */
    public byte[] kwp(String reqHex) throws Exception {
        if (tx < 0) return null;
        byte[] req = bytes(reqHex);
        StringBuilder f = new StringBuilder(String.format("%02X%02X%02X", 0x10 | (seq & 0x0F), req.length >> 8, req.length & 0xFF));
        for (byte b : req) f.append(String.format("%02X", b & 0xFF));
        seq = (seq + 1) & 0x0F;
        List<byte[]> got = frames(f.toString(), 0xC8);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int expect = -1;
        for (int round = 0; round < 20; round++) {
            boolean ack = false, done = false;
            int aseq = 0;
            for (byte[] fr : got) {
                if (fr.length == 0) continue;
                int op = fr[0] & 0xF0;
                if (op > 0x30) continue;               // ACK / παράμετροι
                int s = 1;
                if (expect < 0 && fr.length >= 3) { expect = ((fr[1] & 0xFF) << 8) | (fr[2] & 0xFF); s = 3; }
                data.write(fr, s, fr.length - s);
                if (op == 0x00 || op == 0x10) { ack = true; aseq = ((fr[0] & 0x0F) + 1) & 0x0F; }
                if (op == 0x10 || op == 0x30) done = true;
            }
            if (!ack) break;
            List<byte[]> r = frames(String.format("B%X", aseq), done ? 0x08 : 0x64);
            if (done || r.isEmpty()) break;
            got = r;
        }
        byte[] all = data.toByteArray();
        if (expect > 0 && all.length > expect) { byte[] c = new byte[expect]; System.arraycopy(all, 0, c, 0, expect); all = c; }
        // «περίμενε» (7F xx 78): μία ακόμη προσπάθεια
        if (all.length >= 3 && (all[0] & 0xFF) == 0x7F && (all[2] & 0xFF) == 0x78) { Thread.sleep(300); return kwp(reqHex); }
        return all.length == 0 ? null : all;
    }

    public void close() {
        try { if (tx > 0) frames("A8", 0x08); } catch (Throwable ignored) {}
        tx = -1;
    }

    /** Επαναφέρει την ELM σε κανονικό ISO-TP προς τον κινητήρα. */
    public void restore() {
        try {
            io.cmd("ATCAF1", 1000);
            io.cmd("ATH0", 1000);
            io.cmd("ATCRA", 1000);
            io.cmd("ATSH7E0", 1000);
            io.cmd("ATST32", 1000);
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ τιμές measuring block
    /** Αριθμητική τιμή πεδίου (τύπος, a, b). NaN αν άγνωστος τύπος. */
    public static double value(int t, int a, int b) {
        switch (t) {
            case 1: return a * b * 0.2;
            case 2: return a * 0.002 * b;
            case 5: return a * (b - 100) * 0.1;
            case 6: return 0.001 * a * b;
            case 7: return 0.01 * a * b;
            case 8: return 0.1 * a * b;
            case 12: return 0.001 * a * b;
            case 19: return a * b * 0.01;
            case 21: return 0.001 * a * b;
            case 36: return a * 2560 + b * 10;
            default: return Double.NaN;
        }
    }
}
