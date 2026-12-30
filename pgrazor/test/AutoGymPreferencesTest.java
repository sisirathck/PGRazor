package dev.pgrazor;

import java.util.Properties;

public final class AutoGymPreferencesTest {
    static int checks;
    static void eq(Object expected, Object actual) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }
    static void reject(Runnable action) {
        checks++;
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted invalid input");
    }

    public static void main(String[] args) {
        AutoGymPreferences p = new AutoGymPreferences();
        eq(10000, p.radiusM); eq(0, p.maxGyms); eq(5, p.targetDefenders); eq(12, p.maxRunMinutes);
        eq(false, p.walk); eq(true, p.deploy); eq(true, p.preferGymTag); eq(false, p.feed);
        p.validate();
        eq("250 m", AutoGymPreferences.radiusSummary(250));
        eq("2 km", AutoGymPreferences.radiusSummary(2000));
        eq("10 km", AutoGymPreferences.radiusSummary(10000));

        AutoGymPreferences bad = new AutoGymPreferences();
        bad.radiusM = 300; reject(bad::validate); bad.radiusM = 10000; bad.validate();
        bad.maxGyms = -1; reject(bad::validate); bad.maxGyms = 1001; reject(bad::validate); bad.maxGyms = 1000; bad.validate();
        bad.targetDefenders = 0; reject(bad::validate); bad.targetDefenders = 21; reject(bad::validate); bad.targetDefenders = 20; bad.validate();
        bad.maxRunMinutes = 0; reject(bad::validate); bad.maxRunMinutes = 61; reject(bad::validate); bad.maxRunMinutes = 60; bad.validate();

        AutoGymPreferences set = new AutoGymPreferences();
        set.radiusM = 5000; set.maxGyms = 12; set.targetDefenders = 7; set.maxRunMinutes = 15;
        set.walk = true; set.deploy = false; set.preferGymTag = false; set.feed = true;
        Properties saved = new Properties(); set.write(saved); eq(8, saved.size());
        AutoGymPreferences back = new AutoGymPreferences(); back.read(saved);
        eq(5000, back.radiusM); eq(12, back.maxGyms); eq(7, back.targetDefenders); eq(15, back.maxRunMinutes);
        eq(true, back.walk); eq(false, back.deploy); eq(false, back.preferGymTag); eq(true, back.feed);

        AutoGymPreferences copy = back.copy(); copy.radiusM = 250; copy.targetDefenders = 3;
        eq(5000, back.radiusM); eq(7, back.targetDefenders);

        Properties corrupt = new Properties();
        corrupt.setProperty("autoGymRadiusM", "300"); corrupt.setProperty("autoGymMaxGyms", "x");
        corrupt.setProperty("autoGymTargetDefenders", "99"); corrupt.setProperty("autoGymMaxRunMinutes", "0");
        corrupt.setProperty("autoGymWalk", "maybe"); corrupt.setProperty("autoGymDeploy", "false");
        corrupt.setProperty("autoGymPreferGymTag", "invalid"); corrupt.setProperty("autoGymFeed", "true");
        AutoGymPreferences repaired = new AutoGymPreferences(); repaired.read(corrupt);
        eq(10000, repaired.radiusM); eq(0, repaired.maxGyms); eq(5, repaired.targetDefenders); eq(12, repaired.maxRunMinutes);
        eq(false, repaired.walk); eq(false, repaired.deploy); eq(true, repaired.preferGymTag); eq(true, repaired.feed);
        System.out.println("AutoGymPreferences: " + checks + " checks passed");
    }
}
