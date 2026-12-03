package gr.vaggelis.carhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Δικός μας επιλογέας εικόνας: δείχνει τη μνήμη της οθόνης και κάθε USB / κάρτα που είναι συνδεδεμένη. */
public class ImagePickActivity extends Activity {
    private File dir = null;                // null = λίστα με τις μονάδες αποθήκευσης
    private final List<File> items = new ArrayList<File>();
    private final List<String> names = new ArrayList<String>();
    private TextView path;
    private ListView list;
    private Adapter ad;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE") != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"}, 1);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF111114);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF1C1C21);
        TextView up = btn("⬆ Πίσω");
        up.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { goUp(); } });
        TextView roots = btn("💾 Μονάδες");
        roots.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { dir = null; load(); } });
        TextView cancel = btn("✕ Άκυρο");
        cancel.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { setResult(RESULT_CANCELED); finish(); } });
        path = new TextView(this);
        path.setTextColor(0xFFB0B0B8);
        path.setTextSize(14);
        path.setSingleLine(true);
        path.setEllipsize(android.text.TextUtils.TruncateAt.START);
        bar.addView(up); bar.addView(roots);
        bar.addView(path, new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(cancel);
        root.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));
        list = new ListView(this);
        list.setDividerHeight(1);
        ad = new Adapter();
        list.setAdapter(ad);
        list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                File f = items.get(pos);
                if (f.isDirectory()) { dir = f; load(); }
                else {
                    Intent r = new Intent().setData(Uri.fromFile(f));
                    setResult(RESULT_OK, r);
                    finish();
                }
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        load();
    }

    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] g) { load(); }

    private TextView btn(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(0xFFFFFFFF);
        v.setTextSize(16);
        v.setGravity(Gravity.CENTER);
        v.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        v.setMinHeight(Ui.dp(this, 56));
        return v;
    }

    private void goUp() {
        if (dir == null) return;
        File p = dir.getParentFile();
        // από τη ρίζα μιας μονάδας γυρνάμε στη λίστα μονάδων
        if (p == null || isRoot(dir) || !p.canRead()) dir = null; else dir = p;
        load();
    }

    private final List<File> roots = new ArrayList<File>();
    private final List<String> rootNames = new ArrayList<String>();

    private boolean isRoot(File f) { return roots.contains(f); }

    private void findRoots() {
        roots.clear(); rootNames.clear();
        Set<String> seen = new HashSet<String>();
        File emu = new File("/storage/emulated/0");
        if (emu.exists()) add(emu, "Μνήμη οθόνης", seen);
        else add(android.os.Environment.getExternalStorageDirectory(), "Μνήμη οθόνης", seen);
        String[] bases = {"/storage", "/mnt/media_rw", "/mnt/usb_storage", "/mnt/usbhost", "/mnt/usb", "/mnt/sdcard2", "/mnt/external_sd", "/mnt/extsd"};
        for (String bs : bases) {
            File[] fs = new File(bs).listFiles();
            if (fs == null) continue;
            for (File f : fs) {
                String n = f.getName();
                if (n.equals("emulated") || n.equals("self") || n.equals("sdcard0")) continue;
                if (!f.isDirectory()) continue;
                // αν έχει υποφακέλους usb (π.χ. /mnt/usb_storage/USB_DISK0) μπες μέσα
                File[] sub = f.listFiles();
                boolean wrapper = bs.startsWith("/mnt/usb") && sub != null && sub.length > 0 && sub[0].isDirectory() && sub.length <= 4 && n.toLowerCase().startsWith("usb") && false;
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

    private static boolean isImg(String n) {
        n = n.toLowerCase();
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".bmp") || n.endsWith(".gif");
    }

    private void load() {
        items.clear(); names.clear();
        if (dir == null) {
            findRoots();
            path.setText("  Διάλεξε μονάδα");
            for (int i = 0; i < roots.size(); i++) { items.add(roots.get(i)); names.add(rootNames.get(i)); }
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
                if (f.isDirectory() || isImg(f.getName())) { items.add(f); names.add(f.getName()); }
            }
            if (items.isEmpty()) { items.add(dir); names.add("(κενός φάκελος ή δεν επιτρέπεται η πρόσβαση)"); }
        }
        ad.notifyDataSetChanged();
        if (dir == null && items.size() <= 1)
            path.setText("  Δεν βρέθηκε USB. Έλεγξε ότι είναι συνδεδεμένο και δώσε άδεια αποθήκευσης.");
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View cv, ViewGroup parent) {
            LinearLayout row;
            ImageView iv;
            TextView tv;
            if (cv == null) {
                row = new LinearLayout(ImagePickActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(ImagePickActivity.this, 14), Ui.dp(ImagePickActivity.this, 6), Ui.dp(ImagePickActivity.this, 14), Ui.dp(ImagePickActivity.this, 6));
                iv = new ImageView(ImagePickActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(ImagePickActivity.this, 64), Ui.dp(ImagePickActivity.this, 48)));
                tv = new TextView(ImagePickActivity.this);
                tv.setTextColor(0xFFFFFFFF);
                tv.setTextSize(18);
                tv.setPadding(Ui.dp(ImagePickActivity.this, 14), 0, 0, 0);
                row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
                row.setTag(new View[]{iv, tv});
            } else {
                row = (LinearLayout) cv;
            }
            View[] t = (View[]) row.getTag();
            iv = (ImageView) t[0]; tv = (TextView) t[1];
            File f = items.get(i);
            tv.setText((f.isDirectory() ? "📁  " : "") + names.get(i));
            iv.setImageBitmap(null);
            if (!f.isDirectory() && isImg(f.getName())) {
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(f.getAbsolutePath(), o);
                    int s = 1;
                    while (o.outWidth / (s * 2) >= 128 && o.outHeight / (s * 2) >= 96) s *= 2;
                    o = new BitmapFactory.Options();
                    o.inSampleSize = s;
                    Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
                    iv.setImageBitmap(bm);
                } catch (Throwable ignored) {}
            }
            return row;
        }
    }

    @Override public void onBackPressed() {
        if (dir != null) goUp(); else { setResult(RESULT_CANCELED); finish(); }
    }
}
