package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;

/** Display-only preferences shared by profiles on this device. */
final class AmAodPreferences {
    private final SharedPreferences prefs;

    AmAodPreferences(Context context) {
        prefs = context.getSharedPreferences("pgrazor-am-display", Context.MODE_PRIVATE);
    }

    boolean expanded() { return prefs.getBoolean("expanded", false); }
    boolean gameClock() { return prefs.getBoolean("gameClock", true); }
    boolean bonuses() { return prefs.getBoolean("bonuses", true); }

    void setExpanded(boolean value) { prefs.edit().putBoolean("expanded", value).apply(); }
    void setGameClock(boolean value) { prefs.edit().putBoolean("gameClock", value).apply(); }
    void setBonuses(boolean value) { prefs.edit().putBoolean("bonuses", value).apply(); }
}
