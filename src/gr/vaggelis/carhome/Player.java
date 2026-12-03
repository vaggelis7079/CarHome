package gr.vaggelis.carhome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Ο δικός μας player: MP3 από USB / μνήμη και ραδιόφωνο διαδικτύου. Ζει όσο ζει η διεργασία του CarHome
 * (την κρατά ζωντανή η CarService) και εμφανίζεται στο σύστημα ως κανονικό MediaSession,
 * άρα το πλαίσιο μουσικής και τα βελάκια τον ελέγχουν όπως κάθε άλλη εφαρμογή.
 */
public class Player {
    public static final int NONE = 0, MP3 = 1, RADIO = 2;

    public static class Station {
        public String name = "", url = "", logo = "", info = "";
    }

    private static Player inst;
    public static volatile int mode = NONE;
    public static volatile String title = "", sub = "";
    public static volatile Bitmap art;
    public static volatile boolean playing = false;
    /** Καλείται (στο κύριο νήμα) όταν αλλάζει κάτι· την ορίζει η ανοιχτή οθόνη. */
    public static volatile Runnable onChange;
    /** Την ορίζει η αρχική οθόνη ώστε να ξαναδιαλέγει την ενεργή πηγή όταν αλλάζει ο player. */
    public static volatile Runnable homeHook;
    /** Η πηγή που διάλεξε ο χρήστης στα κουμπιά του πλαισίου (1 = MP3, 2 = e-radio), 0 = όποια παίζει. */
    public static volatile int pick = 0;

    /** Τρέχον τραγούδι/ώρα από την εφαρμογή μουσικής της ίδιας της οθόνης (αν στέλνει). */
    public static volatile String stockTitle = "", stockArtist = "", stockDump = "";
    public static volatile long stockAt = 0;

    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AudioManager am;
    private MediaSession ms;
    private MediaPlayer mp;
    private final List<String> files = new ArrayList<String>();
    private int fidx = 0;
    private final List<Station> stations = new ArrayList<Station>();
    private int sidx = 0;
    private int errors = 0;
    private boolean prepared = false;
    private int gen = 0;

    private Player(Context c) {
        app = c.getApplicationContext();
        am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        try {
            ms = new MediaSession(app, "CarHomePlayer");
            ms.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            ms.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { Player.this.resume(); }
                @Override public void onPause() { Player.this.pause(); }
                @Override public void onSkipToNext() { Player.this.next(); }
                @Override public void onSkipToPrevious() { Player.this.prev(); }
                @Override public void onStop() { Player.this.pause(); }
            }, ui);
        } catch (Throwable ignored) { ms = null; }
        try {
            IntentFilter f = new IntentFilter();
            f.addAction("com.tw.music.info");
            f.addAction("com.tw.launcher.musicinfo");
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c2, Intent i) { stockInfo(i); }
            }, f);
        } catch (Throwable ignored) {}
    }

    /** Κούρδισμα 432 Hz: χαμηλώνει τον τόνο κατά 432/440 (-1,82%) χωρίς να αλλάζει η ταχύτητα. */
    private void tune(MediaPlayer m) {
        try {
            float pitch = Prefs.b(app, "tune432", false) ? 432f / 440f : 1f;
            android.media.PlaybackParams pp = new android.media.PlaybackParams();
            pp.setSpeed(1f);
            pp.setPitch(pitch);
            m.setPlaybackParams(pp);
        } catch (Throwable ignored) {}
    }

    /** Εφαρμόζεται αμέσως όταν αλλάζει η ρύθμιση, αν παίζει κάτι. */
    public void retune() {
        try { if (mp != null && prepared && mp.isPlaying()) tune(mp); } catch (Throwable ignored) {}
    }

    public static synchronized Player get(Context c) {
        if (inst == null) inst = new Player(c);
        return inst;
    }

    public static void init(Context c) { get(c); }

    // ------------------------------------------------------------------ μουσική της ίδιας της οθόνης (TW)
    private static void stockInfo(Intent i) {
        try {
            Bundle b = i.getExtras();
            if (b == null) return;
            StringBuilder dump = new StringBuilder(String.valueOf(i.getAction())).append(": ");
            String t = null, a = null;
            for (String k : b.keySet()) {
                Object v = b.get(k);
                dump.append(k).append('=').append(v).append("; ");
                if (!(v instanceof String)) continue;
                String lk = k.toLowerCase();
                String sv = (String) v;
                if (sv.length() == 0) continue;
                if (t == null && (lk.equals("title") || lk.contains("songname") || lk.equals("musicname") || lk.equals("name") || lk.equals("msg_title") || lk.equals("song"))) t = sv;
                else if (a == null && (lk.contains("artist"))) a = sv;
            }
            stockDump = dump.toString();
            if (t != null) { stockTitle = t; stockArtist = a != null ? a : ""; stockAt = System.currentTimeMillis(); Car.changed(); }
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ MP3
    public void playFiles(List<String> paths, int start) {
        files.clear(); files.addAll(paths);
        if (files.isEmpty()) return;
        mode = MP3; pick = 1;
        fidx = Math.max(0, Math.min(start, files.size() - 1));
        errors = 0;
        startTrack();
    }

    private void startTrack() {
        final int my = ++gen;
        releasePlayer();
        final String path = files.get(fidx);
        File f = new File(path);
        String t = f.getName();
        int dot = t.lastIndexOf('.');
        if (dot > 0) t = t.substring(0, dot);
        String artist = "";
        Bitmap cover = null;
        try {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(path);
            String mt = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String ma = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (mt != null && mt.trim().length() > 0) t = mt.trim();
            if (ma != null) artist = ma.trim();
            byte[] pic = r.getEmbeddedPicture();
            if (pic != null) cover = decode(pic, 400);
            r.release();
        } catch (Throwable ignored) {}
        setInfo(t, artist, cover);
        try {
            mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(path);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer m) {
                    if (my != gen) return;
                    prepared = true; errors = 0;
                    focus();
                    m.start();
                    tune(m);
                    setPlaying(true);
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) { if (my == gen) next(); }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int what, int extra) {
                    if (my != gen) return true;
                    if (++errors < 5 && files.size() > 1) { next(); return true; }
                    setInfo(title, "Σφάλμα αναπαραγωγής (" + what + "/" + extra + ")", art);
                    setPlaying(false);
                    return true;
                }
            });
            prepared = false;
            mp.prepareAsync();
        } catch (Throwable e) {
            if (++errors < 5 && files.size() > 1) { next(); return; }
            String m = String.valueOf(e.getMessage());
            setInfo(title, "Δεν ανοίγει το αρχείο: " + (m.length() > 60 ? m.substring(0, 60) : m), art);
            setPlaying(false);
        }
    }

    // ------------------------------------------------------------------ ραδιόφωνο διαδικτύου
    public void playStations(List<Station> list, int start) {
        stations.clear(); stations.addAll(list);
        if (stations.isEmpty()) return;
        mode = RADIO; pick = 2;
        sidx = Math.max(0, Math.min(start, stations.size() - 1));
        errors = 0;
        startStation();
    }

    private void startStation() {
        final int my = ++gen;
        releasePlayer();
        final Station st = stations.get(sidx);
        setInfo(st.name, "Σύνδεση…", null);
        logo(st.logo, new BitmapCb() {
            @Override public void got(Bitmap b) { if (my == gen && b != null) setInfo(title, sub, b); }
        });
        try {
            mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(st.url);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer m) {
                    if (my != gen) return;
                    prepared = true; errors = 0;
                    focus();
                    m.start();
                    tune(m);
                    setInfo(st.name, st.info, art);
                    setPlaying(true);
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int what, int extra) {
                    if (my != gen) return true;
                    setInfo(st.name, "Δεν παίζει ο σταθμός", art);
                    setPlaying(false);
                    return true;
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) { if (my == gen) { setInfo(st.name, "Η ροή σταμάτησε", art); setPlaying(false); } }
            });
            prepared = false;
            mp.prepareAsync();
        } catch (Throwable e) {
            setInfo(st.name, "Δεν παίζει ο σταθμός", art);
            setPlaying(false);
        }
    }

    // ------------------------------------------------------------------ έλεγχος
    public void next() {
        if (mode == MP3 && !files.isEmpty()) { fidx = (fidx + 1) % files.size(); startTrack(); }
        else if (mode == RADIO && !stations.isEmpty()) { sidx = (sidx + 1) % stations.size(); startStation(); }
    }

    public void prev() {
        if (mode == MP3 && !files.isEmpty()) {
            try { if (mp != null && prepared && mp.getCurrentPosition() > 4000) { mp.seekTo(0); return; } } catch (Throwable ignored) {}
            fidx = (fidx - 1 + files.size()) % files.size(); startTrack();
        } else if (mode == RADIO && !stations.isEmpty()) { sidx = (sidx - 1 + stations.size()) % stations.size(); startStation(); }
    }

    public void pause() {
        try { if (mp != null && prepared && mp.isPlaying()) mp.pause(); } catch (Throwable ignored) {}
        setPlaying(false);
    }

    public void resume() {
        if (mp == null || !prepared) {
            if (mode == MP3 && !files.isEmpty()) startTrack();
            else if (mode == RADIO && !stations.isEmpty()) startStation();
            return;
        }
        focus();
        try { mp.start(); setPlaying(true); } catch (Throwable ignored) {}
    }

    public void toggle() { if (playing) pause(); else resume(); }

    public int position() { try { return mp != null && prepared ? mp.getCurrentPosition() : 0; } catch (Throwable t) { return 0; } }
    public int duration() { try { return mp != null && prepared && mode == MP3 ? mp.getDuration() : 0; } catch (Throwable t) { return 0; } }
    public void seek(int ms) { try { if (mp != null && prepared && mode == MP3) mp.seekTo(ms); } catch (Throwable ignored) {} }
    public boolean hasQueue() { return mode == MP3 ? !files.isEmpty() : mode == RADIO && !stations.isEmpty(); }

    private final AudioManager.OnAudioFocusChangeListener focusL = new AudioManager.OnAudioFocusChangeListener() {
        @Override public void onAudioFocusChange(int c) {
            if (c == AudioManager.AUDIOFOCUS_LOSS) pause();
        }
    };

    private void focus() {
        try { am.requestAudioFocus(focusL, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN); } catch (Throwable ignored) {}
        try { if (ms != null) ms.setActive(true); } catch (Throwable ignored) {}
    }

    private void releasePlayer() {
        prepared = false;
        if (mp != null) {
            try { mp.setOnPreparedListener(null); mp.setOnCompletionListener(null); mp.setOnErrorListener(null); mp.release(); } catch (Throwable ignored) {}
            mp = null;
        }
    }

    // ------------------------------------------------------------------ κατάσταση προς το σύστημα και την οθόνη
    private void setInfo(String t, String s, Bitmap a) {
        title = t == null ? "" : t;
        sub = s == null ? "" : s;
        art = a;
        try {
            if (ms != null) {
                MediaMetadata.Builder b = new MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, sub);
                if (a != null) b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, a);
                ms.setMetadata(b.build());
            }
        } catch (Throwable ignored) {}
        fire();
    }

    private void setPlaying(boolean p) {
        playing = p;
        try {
            if (ms != null) {
                long act = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP;
                ms.setPlaybackState(new PlaybackState.Builder().setActions(act)
                        .setState(p ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position(), 1f).build());
            }
        } catch (Throwable ignored) {}
        if (p) Prefs.put(app, "last_media_pkg", app.getPackageName());
        fire();
    }

    private void fire() {
        ui.post(new Runnable() {
            @Override public void run() {
                Runnable r = onChange;
                if (r != null) { try { r.run(); } catch (Throwable ignored) {} }
                Runnable hh = homeHook;
                if (hh != null) { try { hh.run(); } catch (Throwable ignored) {} }
                Car.changed();
            }
        });
    }

    // ------------------------------------------------------------------ αγαπημένα σταθμοί
    public static List<Station> favorites(Context c) {
        List<Station> out = new ArrayList<Station>();
        try {
            JSONArray a = new JSONArray(Prefs.s(c, "radio_favs", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Station s = new Station();
                s.name = o.optString("n"); s.url = o.optString("u"); s.logo = o.optString("l"); s.info = o.optString("i");
                if (s.url.length() > 0) out.add(s);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void saveFavorites(Context c, List<Station> l) {
        JSONArray a = new JSONArray();
        try {
            for (Station s : l) {
                JSONObject o = new JSONObject();
                o.put("n", s.name); o.put("u", s.url); o.put("l", s.logo); o.put("i", s.info);
                a.put(o);
            }
        } catch (Throwable ignored) {}
        Prefs.put(c, "radio_favs", a.toString());
    }

    public static int indexOf(List<Station> l, String url) {
        for (int i = 0; i < l.size(); i++) if (l.get(i).url.equals(url)) return i;
        return -1;
    }

    // ------------------------------------------------------------------ δίκτυο
    public interface BitmapCb { void got(Bitmap b); }
    public interface TextCb { void got(String s); }

    private static final LruCache<String, Bitmap> LOGOS = new LruCache<String, Bitmap>(60);

    private static final android.os.Handler MAIN = new android.os.Handler(Looper.getMainLooper());

    public static Bitmap decode(byte[] d, int max) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            int s = 1;
            while (o.outWidth / (s * 2) >= max && o.outHeight / (s * 2) >= max) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            return BitmapFactory.decodeByteArray(d, 0, d.length, o);
        } catch (Throwable t) { return null; }
    }

    /** Κατεβάζει (σε νήμα) και κρατά στη μνήμη το λογότυπο ενός σταθμού· η απάντηση έρχεται στο κύριο νήμα. */
    public static void logo(final String url, final BitmapCb cb) {
        if (url == null || url.length() < 8) { cb.got(null); return; }
        Bitmap c = LOGOS.get(url);
        if (c != null) { cb.got(c); return; }
        new Thread(new Runnable() {
            @Override public void run() {
                final Bitmap b = decode(fetch(url, 1500000), 256);
                if (b != null) LOGOS.put(url, b);
                MAIN.post(new Runnable() { @Override public void run() { cb.got(b); } });
            }
        }).start();
    }

    public static void getText(final String url, final TextCb cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                byte[] d = fetch(url, 3000000);
                final String s = d == null ? null : new String(d, java.nio.charset.Charset.forName("UTF-8"));
                MAIN.post(new Runnable() { @Override public void run() { cb.got(s); } });
            }
        }).start();
    }

    private static byte[] fetch(String url, int max) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", "CarHome/3.14");
            c.setInstanceFollowRedirects(true);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); if (bo.size() > max) break; }
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) { return null; }
    }

    /** Αναζήτηση στον ανοιχτό κατάλογο Radio Browser. */
    public static void searchStations(final String name, final boolean greece, final StationsCb cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                String q = "/json/stations/search?hidebroken=true&limit=60&order=clickcount&reverse=true"
                        + (greece ? "&countrycode=GR" : "")
                        + (name != null && name.length() > 0 ? "&name=" + java.net.URLEncoder.encode(name) : "");
                String[] hosts = {"https://de1.api.radio-browser.info", "https://all.api.radio-browser.info", "https://nl1.api.radio-browser.info", "https://at1.api.radio-browser.info"};
                byte[] d = null;
                for (String h : hosts) { d = fetch(h + q, 3000000); if (d != null) break; }
                final List<Station> out = new ArrayList<Station>();
                final boolean ok = d != null;
                if (ok) {
                    try {
                        JSONArray a = new JSONArray(new String(d, java.nio.charset.Charset.forName("UTF-8")));
                        for (int i = 0; i < a.length(); i++) {
                            JSONObject o = a.getJSONObject(i);
                            Station s = new Station();
                            s.name = o.optString("name").trim();
                            s.url = o.optString("url_resolved");
                            if (s.url.length() == 0) s.url = o.optString("url");
                            s.logo = o.optString("favicon");
                            String tags = o.optString("tags");
                            s.info = (o.optString("countrycode") + "  " + (tags.length() > 40 ? tags.substring(0, 40) : tags)).trim();
                            if (s.name.length() > 0 && s.url.length() > 0) out.add(s);
                        }
                    } catch (Throwable ignored) {}
                }
                MAIN.post(new Runnable() { @Override public void run() { cb.got(out, ok); } });
            }
        }).start();
    }

    public interface StationsCb { void got(List<Station> l, boolean netOk); }
}
