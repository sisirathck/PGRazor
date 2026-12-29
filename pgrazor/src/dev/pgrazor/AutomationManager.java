package dev.pgrazor;

import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;

import static dev.pgrazor.AutomationManagerPreferences.Setting.*;

/** Runtime ownership for the Catching and Auto-walk settings. */
final class AutomationManager {
    // The existing VGP options field carries the mode and the Batch Catch radius to encounter_host.
    private static final int SMART_MODE = 1 << 4;
    private static final int BATCH_MODE = 1 << 5;
    private static final int BATCH_RADIUS_SHIFT = 8;
    private static final AutomationManagerPreferences prefs = new AutomationManagerPreferences();
    static final AutoTagPreferences autoTag = new AutoTagPreferences();
    private static volatile boolean active;
    private static volatile boolean paused;
    private static long nextWalkRoll;
    private static int rolledSpeed = -1;
    private static int spunStops;

    private AutomationManager() {}

    static boolean active() { return active; }
    static boolean paused() { return active && paused; }

    static synchronized void setActive(boolean enabled) {
        if (enabled && !active) spunStops = 0;
        active = enabled;
        paused = false;
        if (!enabled) prefs.resetPrioritizeCatchState();
        resetWalkRoll();
    }

    /** Resume the same visit without clearing its confirmed spin count. */
    static synchronized void resumeActive() {
        active = true;
        paused = false;
        resetWalkRoll();
    }

    static synchronized void setPaused(boolean value) {
        if (!active) { paused = false; return; }
        paused = value;
        if (paused) resetWalkRoll();
    }

    static synchronized void load(Properties properties) {
        setActive(false);
        prefs.load(properties);
        autoTag.read(properties);
    }

    static synchronized void write(Properties properties) {
        prefs.write(properties);
        autoTag.write(properties);
    }

    static boolean autoTagEnabled() { return autoTag.enabled(); }
    static void setAutoTagEnabled(boolean on) {
        autoTag.setEnabled(on);
        Control.saveSettings();
    }
    static int autoTagMask() { return autoTag.mask(); }
    static boolean autoTagRuleEnabled(int flag) { return autoTag.ruleEnabled(flag); }
    static void setAutoTagRuleEnabled(int flag, boolean on) {
        autoTag.setRuleEnabled(flag, on);
        Control.saveSettings();
    }
    static void setAutoTagMask(int mask) {
        autoTag.setMask(mask);
        Control.saveSettings();
    }
    static int autoTagGymMinCp() { return autoTag.gymMinCp(); }
    static void setAutoTagGymMinCp(int cp) {
        autoTag.setGymMinCp(cp);
        Control.saveSettings();
    }
    static String autoTagStatus() { return autoTag.status(); }
    static void setAutoTagStatus(String status) {
        autoTag.setStatus(status);
        if (status.startsWith("Storage complete") || status.startsWith("Storage stopped")) autoTag.scan = 0;
    }
    static String autoTagSummaryText() { return autoTag.summaryText(); }
    static int autoTagRuleCount() { return autoTag.enabledRuleCount(); }
    static String autoTagConfigString(int keepIvPct, int keepLevel, int glRank, int ulRank, int mlRank, String country) {
        return autoTag.configString(active && !paused, keepIvPct, keepLevel, glRank, ulRank, mlRank, country);
    }

    static synchronized int get(AutomationManagerPreferences.Setting setting) {
        return prefs.get(setting);
    }

    static void set(AutomationManagerPreferences.Setting setting, int value) {
        synchronized (AutomationManager.class) {
            if (prefs.get(setting) == value) return;
            prefs.set(setting, value);
            if (setting == RANDOMIZE_SPEED || setting == WALK_MIN || setting == WALK_MAX
                    || setting == WALK_INTERVAL) resetWalkRoll();
        }
        Control.saveSettings();
    }

    static void configureAutoWalk(boolean enabled, int count) {
        synchronized (AutomationManager.class) {
            prefs.set(AUTO_WALK_POIS, count);
            prefs.set(AUTO_WALK, enabled ? 1 : 0);
        }
        Control.saveSettings();
    }

    static synchronized void spinResult(boolean success) {
        if (active && !paused && success && spunStops < prefs.get(SPIN_LIMIT)) spunStops++;
    }

    static synchronized int spunStops() { return spunStops; }

    static boolean needsBallCatalog() {
        return active && !paused && prefs.get(PRIORITIZE_CATCH) != 0;
    }

    static boolean prioritizeCatchHoldingSpin() {
        if (!active || paused || prefs.get(PRIORITIZE_CATCH) == 0) {
            prefs.resetPrioritizeCatchState();
            return false;
        }
        int used = Control.itemBagOccupiedCount();
        int max = Control.itemBagMax();
        java.util.Map<Integer, Integer> counts = Control.itemCounts();
        boolean ballsKnown = counts != null && !counts.isEmpty();
        int poke = ballsKnown ? counts.getOrDefault(SmartItems.ID_POKE_BALL, 0) : 0;
        int great = ballsKnown ? counts.getOrDefault(SmartItems.ID_GREAT_BALL, 0) : 0;
        int ultra = ballsKnown ? counts.getOrDefault(SmartItems.ID_ULTRA_BALL, 0) : 0;
        boolean wasActive = prefs.isPrioritizeCatchActive();
        boolean nowActive = prefs.updatePrioritizeCatch(used, max, ballsKnown, poke, great, ultra);
        if (wasActive != nowActive) {
            int pct = (used >= 0 && max > 0) ? (int) Math.min(100L, (used * 100L) / max) : -1;
            Control.event("automation-manager-bag-catch", nowActive
                ? "ON bag=" + pct + "% balls=" + poke + "/" + great + "/" + ultra
                : "OFF (resume spin) bag=" + pct + "% balls=" + poke + "/" + great + "/" + ultra);
        }
        return nowActive;
    }

    static String prioritizeCatchStatus() {
        if (prefs.get(PRIORITIZE_CATCH) == 0) return "";
        int used = Control.itemBagOccupiedCount();
        int max = Control.itemBagMax();
        java.util.Map<Integer, Integer> counts = Control.itemCounts();
        boolean ballsKnown = counts != null && !counts.isEmpty();
        int poke = ballsKnown ? counts.getOrDefault(SmartItems.ID_POKE_BALL, 0) : -1;
        int great = ballsKnown ? counts.getOrDefault(SmartItems.ID_GREAT_BALL, 0) : -1;
        int ultra = ballsKnown ? counts.getOrDefault(SmartItems.ID_ULTRA_BALL, 0) : -1;
        int pct = (used >= 0 && max > 0) ? (int) Math.min(100L, (used * 100L) / max) : -1;
        int thresh = prefs.get(PRIORITIZE_CATCH_BAG_PCT);
        String res = prefs.get(PRIORITIZE_CATCH_RES_POKE) + "/"
            + prefs.get(PRIORITIZE_CATCH_RES_GREAT) + "/"
            + prefs.get(PRIORITIZE_CATCH_RES_ULTRA);
        if (active && !paused && prefs.isPrioritizeCatchActive()) {
            return "Catch-only active · waiting for balls ≤ " + res
                + (ballsKnown ? " (now " + poke + "/" + great + "/" + ultra + ")" : "");
        }
        if (pct < 0) return "Waiting for bag occupancy data (threshold " + thresh + "%)";
        if (!ballsKnown) return "Bag " + pct + "% · waiting for ball counts";
        if (poke <= prefs.get(PRIORITIZE_CATCH_RES_POKE)
            && great <= prefs.get(PRIORITIZE_CATCH_RES_GREAT)
            && ultra <= prefs.get(PRIORITIZE_CATCH_RES_ULTRA)) {
            return "Ball reserve reached (" + poke + "/" + great + "/" + ultra + " ≤ " + res + ") · spinning allowed";
        }
        return "Bag " + pct + "% (threshold " + thresh + "%) · balls " + poke + "/" + great + "/" + ultra;
    }

    static synchronized int vgpOptions(int standaloneOptions, int heldLanes) {
        if (!active || paused) return standaloneOptions & ~heldLanes;
        int radius = prefs.get(BATCH_RADIUS);
        boolean batch = prefs.get(BATCH_CATCH) != 0;
        int options = batch ? BATCH_MODE | (radius << BATCH_RADIUS_SHIFT) : SMART_MODE;
        if (!batch || radius > 0) options |= 1;
        if (spunStops < prefs.get(SPIN_LIMIT) && (heldLanes & 2) == 0 && !prioritizeCatchHoldingSpin()) {
            options |= 2;
            if (prefs.get(SPIN_BATCH) != 0) {
                options |= 1 << 28;
                options |= prefs.get(SPIN_MIN) << 14;
                options |= prefs.get(SPIN_MAX) << 21;
            }
        }
        return options & ~heldLanes;
    }

    private static void resetWalkRoll() {
        rolledSpeed = -1;
        nextWalkRoll = 0;
    }

    static synchronized double walkSpeed(long now) {
        if (!active) return Double.NaN;
        if (paused) return 0.0;
        if (prefs.get(RANDOMIZE_SPEED) == 0) return prefs.get(WALK_SPEED);
        if (rolledSpeed < 0 || now >= nextWalkRoll) {
            int first = prefs.get(WALK_MIN) * 100;
            int last = prefs.get(WALK_MAX) * 100;
            int choices = last - first + 1;
            boolean excludePrevious = choices > 1 && rolledSpeed >= first && rolledSpeed <= last;
            int roll = first + ThreadLocalRandom.current().nextInt(choices - (excludePrevious ? 1 : 0));
            if (excludePrevious && roll >= rolledSpeed) roll++;
            rolledSpeed = roll;
            nextWalkRoll = now + prefs.get(WALK_INTERVAL) * 1000L;
        }
        return rolledSpeed / 100.0;
    }
}
