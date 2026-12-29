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

    private AutomationManager() {}

    static boolean active() { return active; }
    static boolean paused() { return active && paused; }

    static synchronized void setActive(boolean enabled) {
        active = enabled;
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

    static synchronized int vgpOptions(int standaloneOptions, int heldLanes) {
        if (!active || paused) return standaloneOptions & ~heldLanes;
        int radius = prefs.get(BATCH_RADIUS);
        boolean batch = prefs.get(BATCH_CATCH) != 0;
        int options = batch ? BATCH_MODE | (radius << BATCH_RADIUS_SHIFT) : SMART_MODE;
        if (!batch || radius > 0) options |= 1;
        return options & ~heldLanes;
    }

    private static void resetWalkRoll() {
        rolledSpeed = -1;
        nextWalkRoll = 0;
    }

    static synchronized double walkSpeed(long now) {
        if (!active || paused) return Double.NaN;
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
