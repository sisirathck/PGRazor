package dev.pgrazor;

import java.util.Properties;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Host-side activity checks using a recording settings store and controller boundary shells. */
class ActivityPreferencesJUnitTest {
    private static final class RecordingProperties extends Properties {
        int writes;
        @Override public synchronized Object setProperty(String key, String value) {
            writes++;
            return super.setProperty(key, value);
        }
    }

    @Test void gymSettingsRoundTripAndRejectInvalidRadius() {
        AutoGymPreferences original = new AutoGymPreferences();
        original.radiusM = 2000;
        original.maxGyms = 7;
        original.feed = true;
        RecordingProperties store = new RecordingProperties();
        original.write(store);
        assertTrue(store.writes > 0);
        AutoGymPreferences restored = new AutoGymPreferences();
        restored.read(store);
        assertEquals(2000, restored.radiusM);
        assertEquals(7, restored.maxGyms);
        assertTrue(restored.feed);
        restored.radiusM = 123;
        assertThrows(IllegalArgumentException.class, restored::validate);
    }

    @Test void maxSettingsRoundTripAndRejectInvalidBattleCount() {
        AutoMaxPreferences original = new AutoMaxPreferences();
        original.maxBattles = 5;
        original.maxDistanceKm = 10;
        original.station = true;
        RecordingProperties store = new RecordingProperties();
        original.write(store);
        assertTrue(store.writes > 0);
        AutoMaxPreferences restored = new AutoMaxPreferences();
        restored.read(store);
        assertEquals(5, restored.maxBattles);
        assertEquals(10, restored.maxDistanceKm);
        assertTrue(restored.station);
        restored.maxBattles = 0;
        assertThrows(IllegalArgumentException.class, restored::validate);
    }

    @Test void raidRefusesUnavailableGameWithoutSavingOrStarting() {
        AutoRaid.reset();
        Control.engine = new MotionEngine();
        Control.ready = false;
        Control.saves = 0;
        try {
            assertThrows(IllegalArgumentException.class, () -> AutoRaid.start(new AutoRaidPreferences()));
            assertFalse(AutoRaid.running());
            assertNull(AutoRaid.config());
            assertEquals(0, Control.saves);
        } finally {
            AutoRaid.reset();
            Control.ready = true;
        }
    }
}
