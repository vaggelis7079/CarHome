package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.media.AudioManager;
import android.view.View;

/** Ζωντανό γράφημα ήχου για τον player: κυματομορφή (style 0) ή στήλες (style 1). Κινείται όσο παίζει μουσική. */
public class SoundView extends View {
    /** 0 κυματομορφή, 1 στήλες, 3 καθρέφτης, 4 κύκλοι, 5 ακτίνες, 6 σπίθες, 7 ουράνιο τόξο (το 2 = κανένα, δεν σχεδιάζεται). */
    public int style = 0;
    public static final int[] FX = {0, 1, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 3, 4, 5, 6, 7};
    public static final String[] FX_NAMES = {"Κυματομορφή", "Στήλες", "Μπάρες και κύματα", "Παλμογράφος", "Μπαταρία", "Ambience", "Αλχημεία", "Τούνελ", "Σιντριβάνι", "Μουσικά χρώματα", "Spikes", "Plenoptic", "Particle", "Splat", "Starburst", "Lava", "Φλόγες", "Color Cubes", "Ribbon", "Musical Sine", "Καθρέφτης", "Κύκλοι", "Ακτίνες", "Σπίθες", "Ουράνιο τόξο"};
    public static int fxIndex(int style) { for (int i = 0; i < FX.length; i++) if (FX[i] == style) return i; return 0; }
    /** Χρώματα που αλλάζουν συνεχώς (ουράνιο τόξο). */
    public boolean rainbow = false;
    public int color = Ui.ACCENT;
    /** Εξωτερική ένδειξη αναπαραγωγής (από MediaSession). null = μόνο από το AudioManager. */
    public Boolean playing = null;
    /** Ραδιόφωνο της οθόνης: δεν περνά από το Android, άρα θεωρούμε ότι παίζει αν δεν είναι σίγαση. */
    public boolean radioMode = false;

    private static final int N = 28;
    private final float[] lvl = new float[N], tgt = new float[N];
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final AudioManager am;
    private float phase = 0, amp = 0;
    private long lastTgt = 0, lastCheck = 0;
    private boolean active = false;
    private final java.util.Random rnd = new java.util.Random();
    private float beat = 0, hue = 0;
    private long lastBeat = 0;
    private static final int NP = 70;
    private final float[] px = new float[NP], py = new float[NP], pvx = new float[NP], pvy = new float[NP], pl = new float[NP];
    private final float[] hsv = new float[3];
    private final float[] cap = new float[N], capV = new float[N];
    private final float[][] trail = new float[6][96];
    private int trailN = 0; private long lastTrail = 0;
    private final float[] bx = {0.2f, 0.7f, 0.45f, 0.85f, 0.1f}, by = {0.3f, 0.6f, 0.8f, 0.2f, 0.7f};

    private int col(float off, float a) {
        hsv[0] = (hue * 360f + off * 360f) % 360f; hsv[1] = 0.85f; hsv[2] = 1f;
        return (Math.round(a * 255) << 24) | (android.graphics.Color.HSVToColor(hsv) & 0xFFFFFF);
    }

    public SoundView(Context c) {
        super(c);
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    }

    private boolean isPlaying() {
        long now = System.currentTimeMillis();
        if (now - lastCheck > 500) {
            lastCheck = now;
            boolean sys = false;
            try { sys = am != null && am.isMusicActive(); } catch (Throwable ignored) {}
            boolean radio = false;
            if (radioMode && am != null) {
                try { radio = !am.isStreamMute(AudioManager.STREAM_MUSIC) && am.getStreamVolume(AudioManager.STREAM_MUSIC) > 0; } catch (Throwable ignored) { radio = true; }
            }
            active = (playing != null && playing) || sys || radio;
        }
        return active;
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        boolean on = isPlaying();
        amp += ((on ? 1f : 0.06f) - amp) * 0.08f;
        long now = System.currentTimeMillis();
        if (now - lastTgt > 110) {
            lastTgt = now;
            for (int i = 0; i < N; i++) {
                float base = 0.35f + 0.45f * (float) Math.abs(Math.sin(i * 0.55 + phase * 0.7));
                tgt[i] = Math.min(1f, base * (0.55f + rnd.nextFloat() * 0.75f));
            }
        }
        for (int i = 0; i < N; i++) lvl[i] += (tgt[i] - lvl[i]) * 0.22f;
        phase += on ? 0.16f : 0.03f;
        hue = (hue + (on ? 0.0035f : 0.0008f)) % 1f;
        if (on && now - lastBeat > 380 + rnd.nextInt(260)) { lastBeat = now; beat = 0.7f + rnd.nextFloat() * 0.3f; }
        beat *= 0.90f;
        if (style >= 3) {
            drawFx(c, w, h, on);
            if (on || amp > 0.08f) postInvalidateOnAnimation(); else postInvalidateDelayed(500);
            return;
        }

        p.setShader(new LinearGradient(0, 0, w, 0, color, Ui.blend(color, 0xFFFFFFFF, 0.35f), Shader.TileMode.CLAMP));
        p.setShadowLayer(h * 0.05f, 0, 0, 0x99000000);
        float mid = h / 2f;
        if (style == 1) {
            p.setStyle(Paint.Style.FILL);
            float gap = w / N, bw = gap * 0.62f;
            for (int i = 0; i < N; i++) {
                float bh = Math.max(h * 0.06f, lvl[i] * amp * h * 0.92f);
                float x = i * gap + (gap - bw) / 2f;
                c.drawRoundRect(x, h - bh, x + bw, h, bw / 2f, bw / 2f, p);
            }
        } else {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int layer = 0; layer < 3; layer++) {
                p.setAlpha(layer == 0 ? 255 : layer == 1 ? 130 : 70);
                p.setStrokeWidth(Math.max(2f, h * (layer == 0 ? 0.07f : 0.045f)));
                path.reset();
                int steps = 90;
                for (int s = 0; s <= steps; s++) {
                    float x = w * s / steps;
                    float k = (float) s / steps * (N - 1);
                    int i0 = (int) k, i1 = Math.min(N - 1, i0 + 1);
                    float env = lvl[i0] + (lvl[i1] - lvl[i0]) * (k - i0);
                    float edge = (float) Math.sin(Math.PI * s / steps);           // λεπταίνει στις άκρες
                    double wave = Math.sin(s * (0.33 + layer * 0.11) + phase * (2.2 - layer * 0.5) + layer)
                            * 0.75 + 0.25 * Math.sin(s * 0.9 - phase * 3);
                    float y = mid + (float) wave * env * edge * amp * (h * 0.44f) * (layer == 0 ? 1f : 0.7f);
                    if (s == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                c.drawPath(path, p);
            }
            p.setAlpha(255);
        }
        p.setShader(null);
        if (on || amp > 0.08f) postInvalidateOnAnimation();
        else postInvalidateDelayed(500);
    }

    // ------------------------------------------------------------------ εφέ τύπου Windows Media Player
    private void drawFx(Canvas c, float w, float h, boolean on) {
        float cx = w / 2f, cy = h / 2f, m = Math.min(w, h);
        p.setShadowLayer(0, 0, 0, 0);
        if (style == 3) {                 // καθρέφτης: στήλες πάνω και κάτω από τη μέση
            p.setStyle(Paint.Style.FILL);
            int n = N;
            float gap = w / n, bw = gap * 0.7f;
            for (int i = 0; i < n; i++) {
                float bh = Math.max(h * 0.02f, lvl[i] * amp * h * 0.46f * (0.7f + beat * 0.5f));
                float x = i * gap + (gap - bw) / 2f;
                p.setColor(rainbow ? col(i / (float) n, 1f) : color);
                c.drawRoundRect(x, cy - bh, x + bw, cy, bw / 2f, bw / 2f, p);
                p.setAlpha(120);
                c.drawRoundRect(x, cy, x + bw, cy + bh * 0.8f, bw / 2f, bw / 2f, p);
                p.setAlpha(255);
            }
        } else if (style == 4) {          // κύκλοι που διαστέλλονται με τον ρυθμό
            p.setStyle(Paint.Style.STROKE);
            for (int k = 0; k < 6; k++) {
                float t = ((phase * 0.18f) + k / 6f) % 1f;
                float r = m * 0.08f + t * m * (0.45f + 0.12f * beat) * (0.4f + 0.6f * amp);
                p.setStrokeWidth(Math.max(2f, m * (0.05f - 0.04f * t)));
                p.setColor(rainbow ? col(t + k * 0.1f, (1f - t) * (0.4f + 0.6f * amp)) : (color & 0x00FFFFFF) | (Math.round((1f - t) * 255) << 24));
                c.drawOval(cx - r * (w / m), cy - r * (h / m), cx + r * (w / m), cy + r * (h / m), p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(rainbow ? col(0f, 1f) : color);
            c.drawCircle(cx, cy, m * (0.05f + 0.05f * beat) * (0.4f + amp), p);
        } else if (style == 5) {          // ακτίνες γύρω από το κέντρο
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            int n = 48;
            float r0 = m * 0.16f;
            p.setStrokeWidth(Math.max(2f, m * 0.035f));
            for (int i = 0; i < n; i++) {
                double a = Math.PI * 2 * i / n + phase * 0.05;
                float l = Math.max(m * 0.02f, lvl[i % N] * amp * m * 0.34f * (0.75f + beat * 0.4f));
                p.setColor(rainbow ? col(i / (float) n, 1f) : color);
                c.drawLine(cx + (float) Math.cos(a) * r0, cy + (float) Math.sin(a) * r0 * (h / m) * 0.9f,
                        cx + (float) Math.cos(a) * (r0 + l), cy + (float) Math.sin(a) * (r0 + l) * (h / m) * 0.9f, p);
            }
        } else if (style == 6) {          // σπίθες που εκτοξεύονται στον ρυθμό
            p.setStyle(Paint.Style.FILL);
            if (on && beat > 0.6f) {
                for (int k = 0; k < 7; k++) for (int i = 0; i < NP; i++) if (pl[i] <= 0) {
                    double a = rnd.nextDouble() * Math.PI * 2, sp = (0.004 + rnd.nextDouble() * 0.014) * m * (0.6 + beat);
                    px[i] = cx; py[i] = cy; pvx[i] = (float) (Math.cos(a) * sp * (w / m)); pvy[i] = (float) (Math.sin(a) * sp * (h / m)); pl[i] = 1f;
                    break;
                }
            }
            for (int i = 0; i < NP; i++) if (pl[i] > 0) {
                px[i] += pvx[i]; py[i] += pvy[i]; pvy[i] += m * 0.0002f; pl[i] -= 0.012f;
                p.setColor(rainbow ? col(pl[i] * 0.5f + i * 0.01f, Math.max(0f, pl[i])) : (color & 0x00FFFFFF) | (Math.round(Math.max(0f, pl[i]) * 255) << 24));
                c.drawCircle(px[i], py[i], m * 0.018f * (0.4f + pl[i]), p);
            }
            p.setColor(rainbow ? col(0f, 0.9f) : color);
            c.drawCircle(cx, cy, m * (0.025f + 0.04f * beat), p);
        } else if (style == 8) {          // Bars and Waves: στήλες με "καπάκια" και κύμα από πάνω
            p.setStyle(Paint.Style.FILL);
            float gap = w / N, bw = gap * 0.72f;
            for (int i = 0; i < N; i++) {
                float bh = Math.max(h * 0.04f, lvl[i] * amp * h * 0.80f * (0.8f + beat * 0.3f));
                float x = i * gap + (gap - bw) / 2f;
                p.setShader(new LinearGradient(0, h - bh, 0, h, rainbow ? col(i / (float) N, 1f) : 0xFFFFFFFF, rainbow ? col(i / (float) N + 0.2f, 0.9f) : color, Shader.TileMode.CLAMP));
                c.drawRect(x, h - bh, x + bw, h, p);
                p.setShader(null);
                float top = h - bh;
                if (cap[i] == 0 || top < cap[i]) { cap[i] = top; capV[i] = 0; }
                else { capV[i] += h * 0.0006f; cap[i] = Math.min(h - h * 0.02f, cap[i] + capV[i]); }
                p.setColor(0xFFFFFFFF);
                c.drawRect(x, cap[i] - h * 0.035f, x + bw, cap[i] - h * 0.01f, p);
            }
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, h * 0.035f)); p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(rainbow ? col(0.5f, 0.9f) : Ui.blend(color, 0xFFFFFFFF, 0.5f));
            path.reset();
            for (int st = 0; st <= 80; st++) {
                float x = w * st / 80f;
                float y = h * 0.35f + (float) Math.sin(st * 0.22 + phase * 2) * h * 0.14f * amp * (0.6f + lvl[st * (N - 1) / 80]);
                if (st == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            c.drawPath(path, p);
        } else if (style == 9) {          // Scope: λεπτή φωτεινή γραμμή με ίχνος
            long nw = System.currentTimeMillis();
            if (nw - lastTrail > 60) {
                lastTrail = nw;
                int t = trailN++ % trail.length;
                for (int st = 0; st < 96; st++) {
                    float k = st / 95f * (N - 1); int i0 = (int) k, i1 = Math.min(N - 1, i0 + 1);
                    float env = lvl[i0] + (lvl[i1] - lvl[i0]) * (k - i0);
                    trail[t][st] = (float) (Math.sin(st * 0.45 + phase * 3) * 0.6 + Math.sin(st * 1.3 - phase * 5) * 0.4) * env * amp;
                }
            }
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            for (int a = 0; a < trail.length; a++) {
                int t = ((trailN - 1 - a) % trail.length + trail.length) % trail.length;
                p.setStrokeWidth(Math.max(1.5f, h * (a == 0 ? 0.04f : 0.02f)));
                p.setColor(rainbow ? col(a * 0.06f, 1f - a * 0.16f) : (a == 0 ? 0xFFFFFFFF : ((color & 0x00FFFFFF) | (Math.round((1f - a * 0.16f) * 255) << 24))));
                path.reset();
                for (int st = 0; st < 96; st++) {
                    float x = w * st / 95f, y = cy + trail[t][st] * h * 0.42f;
                    if (st == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                c.drawPath(path, p);
            }
        } else if (style == 10) {         // Battery: πλέγμα από φωτεινά κελιά
            p.setStyle(Paint.Style.FILL);
            int cols = 18, rows = 8;
            float gw = w / cols, gh = h / rows;
            for (int i = 0; i < cols; i++) {
                int lit = Math.round(lvl[i * N / cols] * amp * rows * (0.85f + beat * 0.3f));
                for (int j = 0; j < rows; j++) {
                    boolean on2 = j < lit;
                    float f = j / (float) rows;
                    p.setColor(on2 ? (rainbow ? col(i / (float) cols + f * 0.3f, 1f) : Ui.blend(color, 0xFFFF4040, f * f)) : 0x22FFFFFF);
                    float x = i * gw + gw * 0.12f, y = h - (j + 1) * gh + gh * 0.12f;
                    c.drawRoundRect(x, y, x + gw * 0.76f, y + gh * 0.76f, gw * 0.15f, gw * 0.15f, p);
                }
            }
        } else if (style == 11) {         // Ambience: μαλακές φωτεινές κηλίδες που πλέουν
            p.setStyle(Paint.Style.FILL);
            for (int k = 0; k < 5; k++) {
                float x = w * (0.5f + 0.42f * (float) Math.sin(phase * (0.13f + k * 0.04f) + bx[k] * 9));
                float y = h * (0.5f + 0.38f * (float) Math.cos(phase * (0.11f + k * 0.05f) + by[k] * 9));
                float r = m * (0.45f + 0.35f * lvl[k * 5] * amp + 0.25f * beat);
                int cc = rainbow ? col(k / 5f, 1f) : Ui.blend(color, 0xFFFFFFFF, k * 0.12f);
                p.setShader(new android.graphics.RadialGradient(x, y, Math.max(8f, r), (cc & 0x00FFFFFF) | 0xA0000000, cc & 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
            }
            p.setShader(null);
        } else if (style == 12) {         // Alchemy: σπείρες από σωματίδια
            p.setStyle(Paint.Style.FILL);
            for (int arm = 0; arm < 5; arm++) for (int j = 0; j < 22; j++) {
                float t = j / 22f;
                double a = phase * 0.5 + arm * Math.PI * 2 / 5 + t * 5.5 + beat * 0.6;
                float r = t * m * (0.30f + 0.35f * amp * (0.5f + lvl[(j + arm * 3) % N]));
                p.setColor(rainbow ? col(t + arm * 0.2f, 1f - t * 0.7f) : (color & 0x00FFFFFF) | (Math.round((1f - t * 0.75f) * 255) << 24));
                c.drawCircle(cx + (float) Math.cos(a) * r * (w / m), cy + (float) Math.sin(a) * r * (h / m), m * (0.012f + 0.03f * (1f - t)), p);
            }
        } else if (style == 13) {         // Τούνελ: περιστρεφόμενα πολύγωνα που έρχονται προς το μέρος μας
            p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND);
            for (int k = 0; k < 9; k++) {
                float t = ((phase * 0.07f * (0.5f + amp)) + k / 9f) % 1f;
                float r = m * (0.04f + t * t * 0.9f) * (1f + 0.12f * beat);
                p.setStrokeWidth(Math.max(2f, m * 0.05f * t));
                p.setColor(rainbow ? col(t + hue, t) : (color & 0x00FFFFFF) | (Math.round(t * 255) << 24));
                path.reset();
                int sides = 6;
                for (int i = 0; i <= sides; i++) {
                    double a = Math.PI * 2 * i / sides + phase * 0.12 + t * 1.4;
                    float x = cx + (float) Math.cos(a) * r * (w / m), y = cy + (float) Math.sin(a) * r * (h / m);
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                c.drawPath(path, p);
            }
        } else if (style == 14) {         // Σιντριβάνι: σωματίδια από κάτω που πέφτουν
            p.setStyle(Paint.Style.FILL);
            if (on) for (int k = 0; k < 2 + (int) (beat * 5); k++) for (int i = 0; i < NP; i++) if (pl[i] <= 0) {
                px[i] = w * (0.5f + (rnd.nextFloat() - 0.5f) * 0.12f); py[i] = h;
                pvx[i] = (rnd.nextFloat() - 0.5f) * w * 0.012f; pvy[i] = -h * (0.022f + rnd.nextFloat() * 0.018f) * (0.7f + beat * 0.5f); pl[i] = 1f; break;
            }
            for (int i = 0; i < NP; i++) if (pl[i] > 0) {
                px[i] += pvx[i]; py[i] += pvy[i]; pvy[i] += h * 0.0011f; pl[i] -= 0.011f;
                if (py[i] > h) pl[i] = 0;
                p.setColor(rainbow ? col(px[i] / w + hue, Math.max(0f, pl[i])) : (color & 0x00FFFFFF) | (Math.round(Math.max(0f, pl[i]) * 255) << 24));
                c.drawCircle(px[i], py[i], m * 0.02f, p);
            }
        } else if (style == 15) {         // Musical Colors: πολύχρωμες κάθετες γραμμές
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            int n = 60; float gap = w / n;
            p.setStrokeWidth(Math.max(2f, gap * 0.55f));
            for (int i = 0; i < n; i++) {
                float l = Math.max(h * 0.05f, lvl[i * N / n] * amp * h * (0.5f + 0.5f * (float) Math.abs(Math.sin(i * 0.37 + phase))) * (0.85f + beat * 0.3f));
                p.setColor(col(i / (float) n, 1f));
                c.drawLine(i * gap + gap / 2, cy - l / 2, i * gap + gap / 2, cy + l / 2, p);
            }
        } else if (style == 16) {          // Spikes: τριγωνικές ακίδες από το κέντρο
            p.setStyle(Paint.Style.FILL);
            int n = 56; float r0 = m * 0.10f;
            for (int i = 0; i < n; i++) {
                double a = Math.PI * 2 * i / n + phase * 0.04;
                float l = r0 + Math.max(m * 0.03f, lvl[i % N] * amp * m * 0.40f * (0.7f + beat * 0.5f) * (0.6f + 0.4f * (float) Math.abs(Math.sin(i * 1.7 + phase))));
                float ca = (float) Math.cos(a), sa = (float) Math.sin(a), k = (float) (Math.PI * r0 / n);
                path.reset();
                path.moveTo(cx + (ca * r0 - sa * k) * (w / m), cy + (sa * r0 + ca * k) * (h / m));
                path.lineTo(cx + ca * l * (w / m), cy + sa * l * (h / m));
                path.lineTo(cx + (ca * r0 + sa * k) * (w / m), cy + (sa * r0 - ca * k) * (h / m));
                path.close();
                p.setColor(rainbow ? col(i / (float) n, 1f) : color);
                c.drawPath(path, p);
            }
        } else if (style == 17) {         // Plenoptic: συμμετρικές καμπύλες σαν καλειδοσκόπιο
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(Math.max(2f, m * 0.025f));
            for (int rot = 0; rot < 8; rot++) {
                c.save();
                c.translate(cx, cy);
                c.rotate(rot * 45f + phase * 2f);
                path.reset();
                for (int st = 0; st <= 50; st++) {
                    float t = st / 50f;
                    float r = m * (0.08f + 0.42f * t) * (0.55f + 0.45f * amp * lvl[(int) (t * (N - 1))]);
                    float yy = (float) Math.sin(t * 7 + phase * 1.3) * m * 0.12f * (0.4f + amp * (0.6f + beat * 0.4f));
                    if (st == 0) path.moveTo(r, yy); else path.lineTo(r, yy);
                }
                p.setColor(rainbow ? col(rot / 8f, 0.95f) : (color & 0x00FFFFFF) | 0xE0000000);
                c.drawPath(path, p);
                c.restore();
            }
        } else if (style == 18) {         // Particle: σμήνος σωματιδίων γύρω από το κέντρο
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 48; i++) {
                double a = phase * (0.15 + i * 0.006) + i * 2.4;
                float r = m * (0.08f + 0.32f * (float) Math.abs(Math.sin(phase * 0.22 + i))) * (0.5f + 0.5f * amp * (0.4f + lvl[i % N]) + beat * 0.2f);
                p.setColor(rainbow ? col(i / 48f, 0.9f) : (color & 0x00FFFFFF) | 0xE6000000);
                c.drawCircle(cx + (float) Math.cos(a) * r * (w / m), cy + (float) Math.sin(a) * r * (h / m), m * (0.012f + 0.022f * lvl[i % N] * amp), p);
            }
        } else if (style == 19) {         // Splat: πιτσιλιές χρώματος στον ρυθμό
            p.setStyle(Paint.Style.FILL);
            if (on && beat > 0.7f) {
                for (int i = 0; i < NP; i++) if (pl[i] <= 0) {
                    px[i] = rnd.nextFloat() * w; py[i] = rnd.nextFloat() * h;
                    pvx[i] = m * (0.05f + 0.12f * rnd.nextFloat()); pvy[i] = rnd.nextFloat(); pl[i] = 1f; break;
                }
            }
            for (int i = 0; i < NP; i++) if (pl[i] > 0) {
                pl[i] -= 0.008f;
                float al = Math.max(0f, pl[i]);
                p.setColor(rainbow || true ? col(pvy[i], al * 0.85f) : color);
                c.drawCircle(px[i], py[i], pvx[i] * (1.2f - al * 0.2f), p);
                for (int k = 0; k < 6; k++) {
                    double a = k * 1.047 + pvy[i] * 6;
                    c.drawCircle(px[i] + (float) Math.cos(a) * pvx[i] * 1.5f, py[i] + (float) Math.sin(a) * pvx[i] * 1.5f, pvx[i] * 0.22f, p);
                }
            }
        } else if (style == 20) {         // Starburst: αστέρια που αναβοσβήνουν
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 44; i++) {
                float x = w * ((i * 0.6180339f) % 1f), y = h * ((i * 0.4142f + 0.3f) % 1f);
                float tw = 0.3f + 0.7f * (float) Math.abs(Math.sin(phase * 0.5 + i));
                float sz = m * (0.02f + 0.07f * tw * (0.4f + amp * lvl[i % N]) + 0.03f * beat);
                int cc = rainbow ? col(i / 44f, tw) : (color & 0x00FFFFFF) | (Math.round(tw * 255) << 24);
                p.setColor(cc);
                p.setStrokeWidth(Math.max(1.5f, m * 0.008f));
                c.drawLine(x - sz, y, x + sz, y, p);
                c.drawLine(x, y - sz, x, y + sz, p);
                c.drawLine(x - sz * 0.6f, y - sz * 0.6f, x + sz * 0.6f, y + sz * 0.6f, p);
                c.drawLine(x - sz * 0.6f, y + sz * 0.6f, x + sz * 0.6f, y - sz * 0.6f, p);
            }
        } else if (style == 21) {         // Lava: ζεστές κηλίδες που ανεβαίνουν
            p.setStyle(Paint.Style.FILL);
            for (int k = 0; k < 7; k++) {
                float t = ((phase * 0.02f * (1f + k * 0.3f)) + k * 0.19f) % 1.3f;
                float x = w * (0.12f + 0.76f * ((k * 0.37f) % 1f)) + (float) Math.sin(phase * 0.2 + k) * w * 0.05f;
                float y = h * (1.15f - t);
                float r = m * (0.22f + 0.20f * lvl[(k * 4) % N] * amp + 0.1f * beat);
                int cc = rainbow ? col(k / 7f, 1f) : Ui.blend(0xFFFF3B00, 0xFFFFC000, k / 7f);
                p.setShader(new android.graphics.RadialGradient(x, y, Math.max(8f, r), (cc & 0x00FFFFFF) | 0xC8000000, cc & 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawCircle(x, y, r, p);
            }
            p.setShader(null);
        } else if (style == 22) {         // Φλόγες
            p.setStyle(Paint.Style.FILL);
            int n = 26; float gw = w / n;
            for (int i = 0; i < n; i++) {
                float hh = h * (0.18f + 0.78f * lvl[i * N / n] * amp) * (0.85f + beat * 0.25f);
                float tip = (float) Math.sin(phase * 3 + i * 1.3) * gw * 0.5f;
                path.reset();
                path.moveTo(i * gw - gw * 0.15f, h);
                path.quadTo(i * gw + gw * 0.2f, h - hh * 0.55f, i * gw + gw / 2 + tip, h - hh);
                path.quadTo(i * gw + gw * 0.8f, h - hh * 0.55f, i * gw + gw * 1.15f, h);
                path.close();
                p.setShader(new LinearGradient(0, h, 0, h - hh, rainbow ? col(i / (float) n, 1f) : 0xFFFFE070, rainbow ? col(i / (float) n + 0.3f, 0f) : 0x00FF2000, Shader.TileMode.CLAMP));
                c.drawPath(path, p);
            }
            p.setShader(null);
        } else if (style == 23) {         // Color Cubes: τετράγωνα που σφύζουν
            p.setStyle(Paint.Style.FILL);
            int cols = 10, rows = 5; float gw = w / cols, gh = h / rows;
            for (int i = 0; i < cols; i++) for (int j = 0; j < rows; j++) {
                float sc = 0.25f + 0.75f * lvl[(i * 3 + j * 5) % N] * amp * (0.8f + beat * 0.3f);
                float ww = gw * 0.9f * sc, hh = gh * 0.9f * sc;
                p.setColor(rainbow ? col(i / (float) cols + j * 0.07f, 0.95f) : Ui.blend(color, 0xFFFFFFFF, j / (float) rows * 0.5f));
                float xc = i * gw + gw / 2, yc = j * gh + gh / 2;
                c.drawRoundRect(xc - ww / 2, yc - hh / 2, xc + ww / 2, yc + hh / 2, ww * 0.18f, ww * 0.18f, p);
            }
        } else if (style == 24) {         // Ribbon: κορδέλες που κυματίζουν
            p.setStyle(Paint.Style.FILL);
            for (int rb = 0; rb < 4; rb++) {
                path.reset();
                int steps = 60;
                for (int st = 0; st <= steps; st++) {
                    float x = w * st / steps; float k = (float) st / steps * (N - 1);
                    float env = lvl[(int) k];
                    float y = cy + (float) Math.sin(st * 0.16 + phase * (1.2 + rb * 0.3) + rb * 1.7) * h * 0.3f * (0.3f + env * amp) + (rb - 1.5f) * h * 0.06f;
                    if (st == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                for (int st = steps; st >= 0; st--) {
                    float x = w * st / steps; float k = (float) st / steps * (N - 1);
                    float env = lvl[(int) k];
                    float y = cy + (float) Math.sin(st * 0.16 + phase * (1.2 + rb * 0.3) + rb * 1.7) * h * 0.3f * (0.3f + env * amp) + (rb - 1.5f) * h * 0.06f + h * (0.05f + 0.05f * env * amp);
                    path.lineTo(x, y);
                }
                path.close();
                p.setColor(rainbow ? col(rb / 4f, 0.7f) : (Ui.blend(color, 0xFFFFFFFF, rb * 0.15f) & 0x00FFFFFF) | 0xB0000000);
                c.drawPath(path, p);
            }
        } else if (style == 25) {         // Musical Sine: περιστρεφόμενες καμπύλες Lissajous
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            for (int ly = 0; ly < 3; ly++) {
                p.setStrokeWidth(Math.max(2f, m * (0.035f - ly * 0.009f)));
                p.setColor(rainbow ? col(ly / 3f, 1f - ly * 0.25f) : (color & 0x00FFFFFF) | (Math.round((1f - ly * 0.3f) * 255) << 24));
                path.reset();
                for (int st = 0; st <= 120; st++) {
                    double t = st / 120.0 * Math.PI * 2;
                    float amp2 = 0.3f + 0.7f * amp * (0.5f + lvl[st * (N - 1) / 120]) + beat * 0.15f;
                    float x = cx + (float) Math.sin(3 * t + phase * 0.5 + ly * 0.6) * w * 0.40f * amp2 * (0.6f + 0.4f * (ly + 1) / 3f);
                    float y = cy + (float) Math.sin(2 * t + phase * 0.35) * h * 0.40f * amp2;
                    if (st == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                c.drawPath(path, p);
            }
        } else {                          // 7: ουράνιο τόξο — πολλά κύματα με συνεχώς αλλάζοντα χρώματα
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int layer = 0; layer < 6; layer++) {
                p.setStrokeWidth(Math.max(2f, h * 0.05f));
                p.setColor(col(layer / 6f, 0.95f - layer * 0.1f));
                path.reset();
                int steps = 100;
                for (int st = 0; st <= steps; st++) {
                    float x = w * st / steps;
                    float k = (float) st / steps * (N - 1);
                    int i0 = (int) k, i1 = Math.min(N - 1, i0 + 1);
                    float env = lvl[i0] + (lvl[i1] - lvl[i0]) * (k - i0);
                    float edge = (float) Math.sin(Math.PI * st / steps);
                    double wv = Math.sin(st * (0.18 + layer * 0.05) + phase * (1.4 + layer * 0.35) + layer * 1.1);
                    float y = cy + (float) wv * env * edge * amp * h * 0.40f * (0.8f + beat * 0.3f);
                    if (st == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                c.drawPath(path, p);
            }
        }
        p.setStyle(Paint.Style.FILL);
    }
}
