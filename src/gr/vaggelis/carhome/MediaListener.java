package gr.vaggelis.carhome;

import android.app.Notification;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * 1) Επιτρέπει την ανάγνωση του τι παίζει (MediaSession).
 * 2) Διαβάζει την ειδοποίηση πλοήγησης του Google Maps / Waze (επόμενη στροφή, απόσταση, δρόμος)
 *    για να εμφανίζεται πάνω στον χάρτη του CarHome.
 */
public class MediaListener extends NotificationListenerService {
    static volatile boolean connected = false;

    /** Τρέχουσα οδηγία πλοήγησης (null όταν δεν υπάρχει). */
    public static volatile String navTitle, navText, navSub, navPkg, navKey;
    public static volatile Bitmap navIcon;
    public static volatile long navAt = 0;

    /** Σταθμός από την ειδοποίηση της εφαρμογής ραδιοφώνου της οθόνης (αν δημοσιεύει). */
    public static volatile String radioTitle, radioText, radioKey, radioPkg;
    public static volatile long radioAt = 0;

    private static final String[] NAV_APPS = {"com.google.android.apps.maps", "com.waze", "com.sygic.aura", "net.osmand"};

    private static boolean isNav(String pkg) {
        for (String p : NAV_APPS) if (p.equals(pkg)) return true;
        return false;
    }

    @Override public void onListenerConnected() {
        connected = true;
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) for (StatusBarNotification s : all) onNotificationPosted(s);
        } catch (Throwable ignored) {}
    }

    @Override public void onListenerDisconnected() { connected = false; }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn != null && isRadio(sbn.getPackageName())) {
                Bundle rx = sbn.getNotification().extras;
                CharSequence rt = rx.getCharSequence(Notification.EXTRA_TITLE), rb = rx.getCharSequence(Notification.EXTRA_TEXT);
                if (rt != null || rb != null) {
                    radioTitle = rt != null ? rt.toString() : "";
                    radioText = rb != null ? rb.toString() : "";
                    radioKey = sbn.getKey();
                    radioPkg = sbn.getPackageName();
                    radioAt = System.currentTimeMillis();
                    Car.changed();
                }
                return;
            }
            if (sbn == null || !isNav(sbn.getPackageName())) return;
            Notification n = sbn.getNotification();
            boolean nav = Notification.CATEGORY_NAVIGATION.equals(n.category) || (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
            if (!nav) return;
            Bundle x = n.extras;
            CharSequence t = x.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence tx = x.getCharSequence(Notification.EXTRA_TEXT);
            CharSequence sub = x.getCharSequence(Notification.EXTRA_SUB_TEXT);
            if (t == null && tx == null) return;
            navTitle = t != null ? t.toString() : "";
            navText = tx != null ? tx.toString() : "";
            navSub = sub != null ? sub.toString() : "";
            navPkg = sbn.getPackageName();
            navKey = sbn.getKey();
            navIcon = icon(n);
            navAt = System.currentTimeMillis();
            Car.changed();
        } catch (Throwable ignored) {}
    }

    private boolean isRadio(String pkg) {
        String id = Prefs.s(this, "src_radio", "");
        return id.length() > 0 && pkg != null && id.startsWith(pkg + "/");
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null && sbn.getKey() != null && sbn.getKey().equals(radioKey)) {
            radioTitle = radioText = null;
            radioAt = System.currentTimeMillis();
            Car.changed();
        }
        if (sbn != null && sbn.getKey() != null && sbn.getKey().equals(navKey)) {
            navTitle = navText = navSub = null;
            navIcon = null;
            navAt = 0;
            Car.changed();
        }
    }

    public static boolean navActive() {
        return navAt > 0 && System.currentTimeMillis() - navAt < 10 * 60 * 1000L && navTitle != null;
    }

    private Bitmap icon(Notification n) {
        try {
            Icon ic = n.getLargeIcon();
            if (ic != null) {
                Drawable d = ic.loadDrawable(this);
                if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
                if (d != null) {
                    Bitmap b = Bitmap.createBitmap(Math.max(1, d.getIntrinsicWidth()), Math.max(1, d.getIntrinsicHeight()), Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(b);
                    d.setBounds(0, 0, c.getWidth(), c.getHeight());
                    d.draw(c);
                    return b;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }
}
