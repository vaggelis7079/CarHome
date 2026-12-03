package gr.vaggelis.carhome;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Δικός μας MP3 player: διαλέγεις USB ή μνήμη, φάκελο και τραγούδι· παίζει όλο τον φάκελο. */
public class Mp3Activity extends Activity {
    private File dir = null;
    private final List<File> items = new ArrayList<File>();
    private final List<String> names = new ArrayList<String>();
    private final List<File> roots = new ArrayList<File>();
    private final List<String> rootNames = new ArrayList<String>();
    private TextView path;
    private ListView list;
    private BaseAdapter ad;
    private NowBar bar;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Player.init(this);
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE") != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"}, 1);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF111114);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(0xFF1C1C21);
        TextView up = btn("⬆ Πίσω");
        up.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { goUp(); } });
        TextView rt = btn("💾 Μονάδες");
        rt.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dir = null; load(); } });
        TextView home = btn("⌂ Αρχική");
        home.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        path = new TextView(this);
        path.setTextColor(0xFFB0B0B8); path.setTextSize(14); path.setSingleLine(true);
        path.setEllipsize(android.text.TextUtils.TruncateAt.START);
        top.addView(up); top.addView(rt);
        top.addView(path, new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(home);
        root.addView(top, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));
        list = new ListView(this);
        list.setDividerHeight(1);
        ad = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup p) {
                TextView t = cv instanceof TextView ? (TextView) cv : new TextView(Mp3Activity.this);
                t.setTextColor(0xFFFFFFFF); t.setTextSize(19);
                t.setPadding(Ui.dp(Mp3Activity.this, 16), Ui.dp(Mp3Activity.this, 14), Ui.dp(Mp3Activity.this, 16), Ui.dp(Mp3Activity.this, 14));
                File f = items.get(i);
                t.setText((f.isDirectory() ? "📁  " : "♪  ") + names.get(i));
                return t;
            }
        };
        list.setAdapter(ad);
        list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                File f = items.get(pos);
                if (f.isDirectory()) { dir = f; load(); return; }
                if (!isAudio(f.getName())) return;
                List<String> paths = new ArrayList<String>();
                int start = 0;
                for (File x : items) if (!x.isDirectory() && isAudio(x.getName())) {
                    if (x.equals(f)) start = paths.size();
                    paths.add(x.getAbsolutePath());
                }
                if (!f.canRead()) { android.widget.Toast.makeText(Mp3Activity.this, "Δεν επιτρέπεται η ανάγνωση του αρχείου — δώσε άδεια αποθήκευσης στο CarHome", android.widget.Toast.LENGTH_LONG).show(); return; }
                android.widget.Toast.makeText(Mp3Activity.this, "Ξεκινά: " + f.getName(), android.widget.Toast.LENGTH_SHORT).show();
                Prefs.put(Mp3Activity.this, "mp3_dir", dir != null ? dir.getAbsolutePath() : "");
                Player.get(Mp3Activity.this).playFiles(paths, start);
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        bar = new NowBar(this);
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        String last = Prefs.s(this, "mp3_dir", "");
        if (last.length() > 0 && new File(last).isDirectory()) dir = new File(last);
        load();
    }

    @Override protected void onResume() {
        super.onResume();
        Player.onChange = new Runnable() { @Override public void run() { bar.refresh(); } };
        bar.refresh();
    }

    @Override protected void onPause() { super.onPause(); Player.onChange = null; }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] g) { load(); }

    private TextView btn(String t) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextColor(0xFFFFFFFF); v.setTextSize(16); v.setGravity(Gravity.CENTER);
        v.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        v.setMinHeight(Ui.dp(this, 56));
        return v;
    }

    static boolean isAudio(String n) {
        n = n.toLowerCase();
        return n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".aac") || n.endsWith(".wav") || n.endsWith(".flac")
                || n.endsWith(".ogg") || n.endsWith(".wma") || n.endsWith(".opus");
    }

    private void goUp() {
        if (dir == null) return;
        File p = dir.getParentFile();
        if (p == null || roots.contains(dir) || !p.canRead()) dir = null; else dir = p;
        load();
    }

    private void findRoots() {
        roots.clear(); rootNames.clear();
        Set<String> seen = new HashSet<String>();
        File emu = new File("/storage/emulated/0");
        add(emu.exists() ? emu : android.os.Environment.getExternalStorageDirectory(), "Μνήμη οθόνης", seen);
        String[] bases = {"/storage", "/mnt/media_rw", "/mnt/usb_storage", "/mnt/usbhost", "/mnt/usb", "/mnt/sdcard2", "/mnt/external_sd", "/mnt/extsd"};
        for (String bs : bases) {
            File[] fs = new File(bs).listFiles();
            if (fs == null) continue;
            for (File f : fs) {
                String n = f.getName();
                if (n.equals("emulated") || n.equals("self") || n.equals("sdcard0") || !f.isDirectory()) continue;
                add(f, "USB / κάρτα  (" + n + ")", seen);
            }
        }
    }

    private void add(File f, String label, Set<String> seen) {
        String key;
        try { key = f.getCanonicalPath(); } catch (Throwable t) { key = f.getAbsolutePath(); }
        if (seen.contains(key)) return;
        seen.add(key);
        roots.add(f); rootNames.add(label);
    }

    private void load() {
        findRoots();
        items.clear(); names.clear();
        if (dir == null) {
            path.setText("  Διάλεξε μονάδα");
            for (int i = 0; i < roots.size(); i++) { items.add(roots.get(i)); names.add(rootNames.get(i)); }
            if (roots.size() <= 1) path.setText("  Δεν βρέθηκε USB — έλεγξε τη σύνδεση και την άδεια αποθήκευσης");
        } else {
            path.setText("  " + dir.getAbsolutePath());
            File[] fs = dir.listFiles();
            if (fs == null) fs = new File[0];
            Arrays.sort(fs, new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
            for (File f : fs) {
                if (f.getName().startsWith(".")) continue;
                if (f.isDirectory() || isAudio(f.getName())) { items.add(f); names.add(f.getName()); }
            }
            if (items.isEmpty()) path.setText("  " + dir.getAbsolutePath() + "  — δεν υπάρχουν τραγούδια εδώ");
        }
        ad.notifyDataSetChanged();
    }

    @Override public void onBackPressed() {
        if (dir != null) goUp(); else finish();
    }
}
