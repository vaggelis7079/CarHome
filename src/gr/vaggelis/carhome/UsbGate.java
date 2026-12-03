package gr.vaggelis.carhome;

import android.app.Activity;
import android.os.Bundle;

/**
 * Αόρατη: δέχεται το «συνδέθηκε συσκευή USB» (TPMS / Arduino), δίνει την άδεια στην υπηρεσία
 * και κλείνει αμέσως — χωρίς να ανοίγει η οθόνη TPMS πάνω από την αρχική.
 */
public class UsbGate extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        CarService.reconnect(this);
        finish();
        overridePendingTransition(0, 0);
    }
}
