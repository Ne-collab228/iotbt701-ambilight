package com.iotbt.ambilight;

import android.content.Context;
import android.content.SharedPreferences;

/** Настройки. Служба перечитывает их на каждом тике, поэтому меняются на ходу. */
final class Settings {
    static final String FADE = "fade", BRI = "briGain10", SAT = "satGain10",
            INTERVAL = "interval", WARM = "warmSat";
    static final int DEF_FADE = 3, DEF_BRI = 14, DEF_SAT = 16, DEF_INTERVAL = 300, DEF_WARM = 5;

    private Settings() { }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ambilight", Context.MODE_PRIVATE);
    }

    static void load(SharedPreferences s, ColorEngine.Params p) {
        p.fade = s.getInt(FADE, DEF_FADE);
        p.briGain = s.getInt(BRI, DEF_BRI) / 10.0;
        p.satGain = s.getInt(SAT, DEF_SAT) / 10.0;
        p.warmSat = s.getInt(WARM, DEF_WARM);
    }
}
