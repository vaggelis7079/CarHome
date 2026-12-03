package gr.vaggelis.carhome;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Όλες οι εφαρμογές σε μαύρο πλέγμα. Πάτημα = άνοιγμα, παρατεταμένο = πληροφορίες. */
public class AppsActivity extends Activity {
    private List<Apps.App> apps = new ArrayList<Apps.App>();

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
        top.addView(Ui.text(this, "Εφαρμογές", 24, Ui.TXT, Ui.LIGHT));
        root.addView(top, Ui.lp(-1, Ui.dp(this, 56), 0));

        final GridView g = new GridView(this);
        g.setNumColumns(GridView.AUTO_FIT);
        g.setColumnWidth(Ui.dp(this, 110));
        g.setVerticalSpacing(Ui.dp(this, 10));
        g.setHorizontalSpacing(Ui.dp(this, 10));
        g.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        g.setSelector(new android.graphics.drawable.ColorDrawable(0));
        root.addView(g, Ui.lp(-1, 0, 1f));
        setContentView(root);

        apps = Apps.list(this);
        g.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return apps.size(); }
            @Override public Object getItem(int i) { return apps.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup p) {
                LinearLayout cell;
                if (v instanceof LinearLayout) cell = (LinearLayout) v;
                else {
                    cell = Ui.vbox(AppsActivity.this);
                    cell.setGravity(Gravity.CENTER);
                    cell.setPadding(Ui.dp(AppsActivity.this, 6), Ui.dp(AppsActivity.this, 12),
                            Ui.dp(AppsActivity.this, 6), Ui.dp(AppsActivity.this, 10));
                    cell.setBackground(Ui.card(AppsActivity.this, Ui.CARD, Ui.LINE, 16));
                    ImageView iv = new ImageView(AppsActivity.this);
                    cell.addView(iv, new LinearLayout.LayoutParams(Ui.dp(AppsActivity.this, 52), Ui.dp(AppsActivity.this, 52)));
                    TextView t = Ui.text(AppsActivity.this, "", 13, Ui.SUB, Ui.COND);
                    t.setGravity(Gravity.CENTER);
                    t.setSingleLine(true);
                    t.setEllipsize(TextUtils.TruncateAt.END);
                    t.setPadding(0, Ui.dp(AppsActivity.this, 8), 0, 0);
                    cell.addView(t, new LinearLayout.LayoutParams(-1, -2));
                }
                Apps.App a = apps.get(i);
                ((ImageView) cell.getChildAt(0)).setImageDrawable(a.icon);
                ((TextView) cell.getChildAt(1)).setText(a.label);
                return cell;
            }
        });
        g.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int i, long id) {
                Apps.App a = apps.get(i);
                Apps.launch(AppsActivity.this, a.pkg, a.cls);
                finish();
            }
        });
        g.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int i, long id) {
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + apps.get(i).pkg)));
                } catch (Throwable ignored) {}
                return true;
            }
        });
    }
}
