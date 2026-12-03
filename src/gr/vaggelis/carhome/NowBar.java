package gr.vaggelis.carhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Κάτω μπάρα «παίζει τώρα» για τις οθόνες Ραδιόφωνο και MP3. */
public class NowBar extends LinearLayout {
    private final ImageView art;
    private final TextView title, sub, play;
    private final SeekBar seek;
    private final Handler h = new Handler();
    private boolean dragging = false;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Player p = Player.get(getContext());
            int d = p.duration();
            seek.setVisibility(d > 0 ? View.VISIBLE : View.INVISIBLE);
            if (d > 0 && !dragging) { seek.setMax(d); seek.setProgress(p.position()); }
            h.postDelayed(this, 500);
        }
    };

    public NowBar(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(0xFF1C1C21);
        setPadding(Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 10), Ui.dp(c, 6));
        art = new ImageView(c);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackgroundColor(0xFF2A2F3C);
        addView(art, new LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56)));
        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(VERTICAL);
        mid.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 8), 0);
        title = new TextView(c);
        title.setTextColor(0xFFFFFFFF); title.setTextSize(19); title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub = new TextView(c);
        sub.setTextColor(0xFFB0B0B8); sub.setTextSize(14); sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        seek = new SeekBar(c);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {}
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar s) { Player.get(getContext()).seek(s.getProgress()); dragging = false; }
        });
        mid.addView(title); mid.addView(sub); mid.addView(seek, new LayoutParams(-1, Ui.dp(c, 22)));
        addView(mid, new LayoutParams(0, -2, 1f));
        addView(btn("⏮", new OnClickListener() { @Override public void onClick(View v) { Player.get(getContext()).prev(); } }));
        play = btn("▶", new OnClickListener() { @Override public void onClick(View v) { Player.get(getContext()).toggle(); } });
        addView(play);
        addView(btn("⏭", new OnClickListener() { @Override public void onClick(View v) { Player.get(getContext()).next(); } }));
        refresh();
    }

    private TextView btn(String s, OnClickListener l) {
        TextView t = new TextView(getContext());
        t.setText(s); t.setTextColor(0xFFFFFFFF); t.setTextSize(30); t.setGravity(Gravity.CENTER);
        t.setOnClickListener(l);
        t.setLayoutParams(new LayoutParams(Ui.dp(getContext(), 70), Ui.dp(getContext(), 56)));
        return t;
    }

    public void refresh() {
        title.setText(Player.title.length() > 0 ? Player.title : "Τίποτα δεν παίζει");
        sub.setText(Player.sub);
        play.setText(Player.playing ? "⏸" : "▶");
        Bitmap b = Player.art;
        if (b != null) art.setImageBitmap(b);
        else art.setImageDrawable(Player.mode == Player.RADIO ? new RadioIconDrawable() : new NoteIconDrawable());
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        h.post(tick);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        h.removeCallbacks(tick);
    }
}
