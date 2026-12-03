package gr.vaggelis.carhome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Δικό μας ραδιόφωνο διαδικτύου: αγαπημένα, αναζήτηση στον κατάλογο Radio Browser, λογότυπα. */
public class RadioActivity extends Activity {
    private final List<Player.Station> shown = new ArrayList<Player.Station>();
    private List<Player.Station> favs = new ArrayList<Player.Station>();
    private boolean showingFavs = true;
    private ListView list;
    private BaseAdapter ad;
    private TextView status, tabFav, tabGr;
    private EditText q;
    private NowBar bar;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Player.init(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF111114);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(0xFF1C1C21);
        tabFav = btn("★ Αγαπημένα");
        tabFav.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showFavs(); } });
        tabGr = btn("🇬🇷 Ελλάδα");
        tabGr.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { search("", true); } });
        q = new EditText(this);
        q.setHint("Αναζήτηση σταθμού…");
        q.setHintTextColor(0xFF777780); q.setTextColor(0xFFFFFFFF); q.setTextSize(17);
        q.setSingleLine(true);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        q.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int a, android.view.KeyEvent e) { search(q.getText().toString().trim(), false); return true; }
        });
        TextView go = btn("🔍");
        go.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { search(q.getText().toString().trim(), false); } });
        TextView home = btn("⌂");
        home.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        top.addView(tabFav); top.addView(tabGr);
        top.addView(q, new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(go); top.addView(home);
        root.addView(top, new LinearLayout.LayoutParams(-1, Ui.dp(this, 58)));

        status = new TextView(this);
        status.setTextColor(0xFFB0B0B8); status.setTextSize(14);
        status.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        root.addView(status);

        list = new ListView(this);
        list.setDividerHeight(1);
        ad = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup p) {
                Row r = cv != null && cv.getTag() instanceof Row ? (Row) cv.getTag() : new Row();
                r.bind(shown.get(i));
                return r.row;
            }
        };
        list.setAdapter(ad);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        bar = new NowBar(this);
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        showFavs();
    }

    @Override protected void onResume() {
        super.onResume();
        Player.onChange = new Runnable() { @Override public void run() { bar.refresh(); } };
        bar.refresh();
    }

    @Override protected void onPause() { super.onPause(); Player.onChange = null; }

    private TextView btn(String t) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextColor(0xFFFFFFFF); v.setTextSize(16); v.setGravity(Gravity.CENTER);
        v.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        v.setMinHeight(Ui.dp(this, 56));
        return v;
    }

    private void mark() {
        tabFav.setTextColor(showingFavs ? 0xFFFFB020 : 0xFFFFFFFF);
        tabGr.setTextColor(!showingFavs ? 0xFFFFB020 : 0xFFFFFFFF);
    }

    private void showFavs() {
        showingFavs = true;
        favs = Player.favorites(this);
        shown.clear(); shown.addAll(favs);
        status.setText(favs.isEmpty() ? "Δεν έχεις αγαπημένους σταθμούς ακόμα — πάτα «Ελλάδα» ή γράψε όνομα και πάτα ★ δίπλα στον σταθμό" : "Τα αγαπημένα σου — πάτα για να παίξει");
        mark();
        ad.notifyDataSetChanged();
    }

    private void search(String name, boolean greece) {
        showingFavs = false;
        mark();
        status.setText("Αναζήτηση…");
        shown.clear(); ad.notifyDataSetChanged();
        Player.searchStations(name, greece || name.length() == 0, new Player.StationsCb() {
            @Override public void got(List<Player.Station> l, boolean ok) {
                if (showingFavs) return;
                shown.clear(); shown.addAll(l);
                status.setText(!ok ? "Δεν υπάρχει σύνδεση στο ίντερνετ ή ο κατάλογος δεν απαντά" : l.isEmpty() ? "Δεν βρέθηκε σταθμός" : l.size() + " σταθμοί — πάτα για να παίξει, ☆ για αγαπημένο");
                ad.notifyDataSetChanged();
            }
        });
    }

    private final class Row {
        final LinearLayout row;
        final ImageView logo;
        final TextView name, info, star;
        Player.Station st;

        Row() {
            row = new LinearLayout(RadioActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(RadioActivity.this, 14), Ui.dp(RadioActivity.this, 6), 0, Ui.dp(RadioActivity.this, 6));
            logo = new ImageView(RadioActivity.this);
            logo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            logo.setBackgroundColor(0xFF2A2F3C);
            row.addView(logo, new LinearLayout.LayoutParams(Ui.dp(RadioActivity.this, 56), Ui.dp(RadioActivity.this, 56)));
            LinearLayout m = new LinearLayout(RadioActivity.this);
            m.setOrientation(LinearLayout.VERTICAL);
            m.setPadding(Ui.dp(RadioActivity.this, 14), 0, 0, 0);
            name = new TextView(RadioActivity.this);
            name.setTextColor(0xFFFFFFFF); name.setTextSize(19); name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info = new TextView(RadioActivity.this);
            info.setTextColor(0xFF9A9AA4); info.setTextSize(13); info.setSingleLine(true);
            info.setEllipsize(android.text.TextUtils.TruncateAt.END);
            m.addView(name); m.addView(info);
            row.addView(m, new LinearLayout.LayoutParams(0, -2, 1f));
            star = new TextView(RadioActivity.this);
            star.setTextSize(30); star.setGravity(Gravity.CENTER);
            row.addView(star, new LinearLayout.LayoutParams(Ui.dp(RadioActivity.this, 72), Ui.dp(RadioActivity.this, 56)));
            row.setTag(this);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    List<Player.Station> pl = showingFavs ? favs : new ArrayList<Player.Station>(shown);
                    int i = Player.indexOf(pl, st.url);
                    Player.get(RadioActivity.this).playStations(pl, Math.max(0, i));
                }
            });
            star.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    favs = Player.favorites(RadioActivity.this);
                    int i = Player.indexOf(favs, st.url);
                    if (i >= 0) favs.remove(i); else favs.add(st);
                    Player.saveFavorites(RadioActivity.this, favs);
                    if (showingFavs) showFavs(); else ad.notifyDataSetChanged();
                }
            });
        }

        void bind(final Player.Station s) {
            st = s;
            name.setText(s.name);
            info.setText(s.info);
            boolean fav = Player.indexOf(Player.favorites(RadioActivity.this), s.url) >= 0;
            star.setText(fav ? "★" : "☆");
            star.setTextColor(fav ? 0xFFFFB020 : 0xFF888890);
            logo.setImageDrawable(new RadioIconDrawable());
            Player.logo(s.logo, new Player.BitmapCb() {
                @Override public void got(Bitmap b) { if (b != null && st == s) logo.setImageBitmap(b); }
            });
        }
    }

    @Override public void onBackPressed() {
        if (!showingFavs) showFavs(); else finish();
    }
}
