package dev.pgrazor;

import java.util.Properties;

/**
 * Pure Java per-step timed boost settings shared by Auto-walk and Auto Route steps in Automation Manager.
 * Activates at most one of each checked item (never re-pops a second during the step) and holds the step
 * until all active selected timers actually end in-game (no hardcoded duration cap — works for 15 min,
 * 30 min, 60 min, or 3+ hour event boosts).
 * Daily Adventure Incense is tried first when checked; if unavailable, falls back to normal Incense (never both).
 */
final class StepBoostPreferences {
    static final int MASK_EGG = 1;
    static final int MASK_STAR = 2;
    static final int MASK_INCENSE = 4;

    static final long ACTIVATION_GRACE_MS = 40_000L;          // wait briefly for initial buff activation

    public boolean dailyIncense;
    public boolean incense;
    public boolean starPiece;
    public boolean luckyEgg;

    boolean any() {
        return dailyIncense || incense || starPiece || luckyEgg;
    }

    int holdMask() {
        int mask = 0;
        if (luckyEgg) mask |= MASK_EGG;
        if (starPiece) mask |= MASK_STAR;
        if (incense || dailyIncense) mask |= MASK_INCENSE;
        return mask;
    }

    StepBoostPreferences copy() {
        StepBoostPreferences c = new StepBoostPreferences();
        c.dailyIncense = dailyIncense;
        c.incense = incense;
        c.starPiece = starPiece;
        c.luckyEgg = luckyEgg;
        return c;
    }

    private static boolean boolProp(Properties p, String key) {
        return "true".equals(p.getProperty("stepBoost" + key));
    }

    void read(Properties p) {
        if (p == null) return;
        dailyIncense = boolProp(p, "DailyIncense");
        incense = boolProp(p, "Incense");
        starPiece = boolProp(p, "StarPiece");
        luckyEgg = boolProp(p, "LuckyEgg");
    }

    void write(Properties p) {
        if (p == null) return;
        p.setProperty("stepBoostDailyIncense", String.valueOf(dailyIncense));
        p.setProperty("stepBoostIncense", String.valueOf(incense));
        p.setProperty("stepBoostStarPiece", String.valueOf(starPiece));
        p.setProperty("stepBoostLuckyEgg", String.valueOf(luckyEgg));
    }

    String summary() {
        if (!any()) return "";
        StringBuilder out = new StringBuilder();
        if (dailyIncense && incense) out.append("Daily→Incense");
        else if (dailyIncense) out.append("Daily Incense");
        else if (incense) out.append("Incense");
        if (starPiece) {
            if (out.length() > 0) out.append("+");
            out.append("Star Piece");
        }
        if (luckyEgg) {
            if (out.length() > 0) out.append("+");
            out.append("Lucky Egg");
        }
        return out.toString();
    }
}
