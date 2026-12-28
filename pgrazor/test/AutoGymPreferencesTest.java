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
        eq(10000, p.radiusM); eq(0, p.maxGyms); eq(true, p.walk); eq(true, p.deploy);
        eq(true, p.feed); eq(true, p.maintainFiveDefenders); eq(false, p.skipAtCoinCap);
        p.read(new Properties());
        eq(true, p.feed); eq(true, p.maintainFiveDefenders);
        p.validate();
        eq("250 m", AutoGymPreferences.radiusSummary(250)); eq("2 km", AutoGymPreferences.radiusSummary(2000));
        eq("10 km", AutoGymPreferences.radiusSummary(10000));

        AutoGymPreferences bad = new AutoGymPreferences();
        bad.radiusM = 300; reject(bad::validate); bad.radiusM = 500; bad.validate();
        bad.radiusM = 10000; bad.validate();
        bad.maxGyms = -1; reject(bad::validate); bad.maxGyms = 1001; reject(bad::validate); bad.maxGyms = 1000; bad.validate();

        AutoGymPreferences set = new AutoGymPreferences();
        set.radiusM = 5000; set.maxGyms = 12; set.walk = false; set.deploy = false;
        set.feed = false; set.maintainFiveDefenders = false; set.skipAtCoinCap = true;
        Properties saved = new Properties(); set.write(saved); eq(7, saved.size());
        AutoGymPreferences back = new AutoGymPreferences(); back.read(saved);
        eq(5000, back.radiusM); eq(12, back.maxGyms); eq(false, back.walk); eq(false, back.deploy);

        eq(false, back.feed); eq(false, back.maintainFiveDefenders); eq(true, back.skipAtCoinCap);
        AutoGymPreferences copy = back.copy(); copy.radiusM = 250; eq(5000, back.radiusM);
        eq(false, copy.feed); eq(false, copy.maintainFiveDefenders); eq(true, copy.skipAtCoinCap);

        Properties corrupt = new Properties();
        corrupt.setProperty("autoGymRadiusM", "300"); corrupt.setProperty("autoGymMaxGyms", "x");
        corrupt.setProperty("autoGymWalk", "maybe"); corrupt.setProperty("autoGymDeploy", "false");
        AutoGymPreferences repaired = new AutoGymPreferences(); repaired.read(corrupt);
        eq(10000, repaired.radiusM); eq(0, repaired.maxGyms); eq(true, repaired.walk); eq(false, repaired.deploy);
        System.out.println("AutoGymPreferences: " + checks + " checks passed");
    }
}
