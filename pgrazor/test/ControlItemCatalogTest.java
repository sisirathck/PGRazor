package dev.pgrazor;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

public final class ControlItemCatalogTest {
    private static final int UNKNOWN_RAID_PASS_ID = 9999;

    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void flag(String name, boolean value) throws Exception {
        java.lang.reflect.Field f = Control.class.getDeclaredField(name);
        f.setAccessible(true);
        f.setBoolean(null, value);
    }

    private static void testBoostReservesAndFreeBuffer() {
        SmartItems data = new SmartItems();
        check(data.boostPercent[0] == 30 && data.boostMinimum[0] == 10,
            "Boost reserve defaults to 3.0% (30 tenths) and 10 items");
        check(data.boostReserve(0, 1000) == 30 && data.boostReserve(0, 375) == 12 && data.boostReserve(0, 200) == 10,
            "Boost reserve uses tenths of a percent (30 = 3.0%, not 30%) and minimum floor");
        check(SmartItems.boostReserve(1000, 0, 5) == 5,
            "Zero boost percentage honors minimum floor");
        check(data.enabled && data.smart, "Smart Item Transfer is default smart logic and starts enabled");
        check(data.free(350) == 15, "Starter bag clamps free slots to minFree (15)");
        check(data.free(2000) == 60 && data.free(2001) == 61, "Mid-size bag scales and rounds up");
        check(data.free(13250) == 75, "Large coin-upgraded bag clamps free slots to maxFree (75)");
    }

    private static void test500BagNormalFillDeletesNothing() {
        Map<Integer, Integer> live = new HashMap<>();
        live.put(SmartItems.ID_LUCKY_EGG, 10);
        live.put(SmartItems.ID_STAR_PIECE, 10);
        live.put(UNKNOWN_RAID_PASS_ID, 15);
        live.put(SmartItems.ID_POKE_BALL, 200);
        live.put(SmartItems.ID_GREAT_BALL, 50);
        live.put(SmartItems.ID_ULTRA_BALL, 40);
        live.put(SmartItems.ID_MAX_POTION, 30);
        live.put(SmartItems.ID_MAX_REVIVE, 25);
        live.put(SmartItems.ID_POTION, 20);
        live.put(SmartItems.ID_NANAB_BERRY, 10);

        SmartItems.Plan plan = SmartItems.plan(
            500, 410,
            SmartItems.DEFAULT_TARGET_PERCENT,
            SmartItems.DEFAULT_MIN_FREE,
            SmartItems.DEFAULT_MAX_FREE,
            SmartItems.Preset.BALANCED,
            live, Collections.<Integer, Integer>emptyMap());

        check(!plan.paused && !plan.fixedOnlyMode, "Normal fill runs cleanly");
        check(plan.freeSlots == 15 && plan.protectedCount == 35 && plan.budget == 450 && plan.managedTotal == 375,
            "Budget breakdown matches protected + managed counts");
        check(plan.discardEstimate == 0 && plan.rulesString.isEmpty() && plan.emittedCaps.isEmpty(),
            "Under budget emits zero discard rules");
        check(plan.keepCaps.get(SmartItems.ID_POKE_BALL) == 275,
            "UI preview keepCaps includes headroom for unbounded sinks");
    }

    private static void test540Of500EvictsFillerAndRedundantMedicineFirst() {
        Map<Integer, Integer> live = new HashMap<>();
        live.put(SmartItems.ID_LUCKY_EGG, 20);
        live.put(UNKNOWN_RAID_PASS_ID, 15);
        live.put(SmartItems.ID_MAX_POTION, 30);
        live.put(SmartItems.ID_MAX_REVIVE, 30);
        live.put(SmartItems.ID_ULTRA_BALL, 80);
        live.put(SmartItems.ID_POKE_BALL, 250);
        live.put(SmartItems.ID_GREAT_BALL, 40);
        live.put(SmartItems.ID_HYPER_POTION, 25);
        live.put(SmartItems.ID_REVIVE, 20);
        live.put(SmartItems.ID_POTION, 20);
        live.put(SmartItems.ID_NANAB_BERRY, 10);

        SmartItems.Plan plan = SmartItems.plan(
            500, 540,
            SmartItems.DEFAULT_TARGET_PERCENT,
            SmartItems.DEFAULT_MIN_FREE,
            SmartItems.DEFAULT_MAX_FREE,
            SmartItems.Preset.BALANCED,
            live, Collections.<Integer, Integer>emptyMap());

        check(!plan.paused && !plan.fixedOnlyMode && plan.discardEstimate == 55,
            "Reward burst discards exact 55 excess items");
        check(Integer.valueOf(0).equals(plan.emittedCaps.get(SmartItems.ID_NANAB_BERRY)), "Nanab trimmed first");
        check(Integer.valueOf(0).equals(plan.emittedCaps.get(SmartItems.ID_POTION)), "Potion trimmed second");
        check(Integer.valueOf(0).equals(plan.emittedCaps.get(SmartItems.ID_REVIVE)), "Redundant Revive trimmed third");
        check(Integer.valueOf(20).equals(plan.emittedCaps.get(SmartItems.ID_HYPER_POTION)), "Redundant Hyper Potion trimmed by 5");
        check(!plan.emittedCaps.containsKey(SmartItems.ID_MAX_POTION)
            && !plan.emittedCaps.containsKey(SmartItems.ID_MAX_REVIVE)
            && !plan.emittedCaps.containsKey(SmartItems.ID_ULTRA_BALL)
            && !plan.emittedCaps.containsKey(SmartItems.ID_POKE_BALL)
            && !plan.emittedCaps.containsKey(SmartItems.ID_GREAT_BALL),
            "High-priority items untouched in emittedCaps");
        check(plan.keepCaps.containsKey(SmartItems.ID_ULTRA_BALL)
            && plan.keepCaps.get(SmartItems.ID_ULTRA_BALL) == 80,
            "Full preview keepCaps still exposes untouched items");
        check(plan.rulesString.contains("703:0;") && plan.rulesString.contains("101:0;")
            && plan.rulesString.contains("201:0;") && plan.rulesString.contains("103:20;"),
            "Rules string contains expected trims");
    }

    private static void testFixedOnlyAndPauseGuards() {
        Map<Integer, Integer> live = new HashMap<>();
        live.put(SmartItems.ID_LUCKY_EGG, 200);
        live.put(SmartItems.ID_STAR_PIECE, 250);
        live.put(SmartItems.ID_POKE_BALL, 60);
        live.put(SmartItems.ID_NANAB_BERRY, 10);

        Map<Integer, Integer> userRules = new HashMap<>();
        userRules.put(SmartItems.ID_POKE_BALL, SmartItems.encodeFixedCount(40));

        SmartItems.Plan fixedOnly = SmartItems.plan(
            500, 520,
            SmartItems.DEFAULT_TARGET_PERCENT,
            SmartItems.DEFAULT_MIN_FREE,
            SmartItems.DEFAULT_MAX_FREE,
            SmartItems.Preset.BALANCED,
            live, userRules);

        check(!fixedOnly.paused && fixedOnly.fixedOnlyMode && fixedOnly.budget == 0
            && fixedOnly.discardEstimate == 20 && "1:40;".equals(fixedOnly.rulesString)
            && fixedOnly.emittedCaps.size() == 1
            && Integer.valueOf(40).equals(fixedOnly.emittedCaps.get(SmartItems.ID_POKE_BALL))
            && !fixedOnly.emittedCaps.containsKey(SmartItems.ID_NANAB_BERRY),
            "Fixed-only fallback enforces only fixed caps when budget <= 0");

        Map<Integer, Integer> fullProtected = new HashMap<>();
        fullProtected.put(SmartItems.ID_LUCKY_EGG, 490);
        fullProtected.put(SmartItems.ID_NANAB_BERRY, 10);
        SmartItems.Plan noBudget = SmartItems.plan(
            500, 500, 97, 15, 75, SmartItems.Preset.BALANCED, fullProtected, Collections.<Integer, Integer>emptyMap());
        check(noBudget.paused && noBudget.rulesString.isEmpty() && noBudget.pauseReason != null,
            "No budget and no fixed rules pauses safely");

        Map<Integer, Integer> desync = new HashMap<>();
        desync.put(SmartItems.ID_POKE_BALL, 200);
        desync.put(SmartItems.ID_GREAT_BALL, 100);
        SmartItems.Plan badSnap = SmartItems.plan(
            500, 250, 97, 15, 75, SmartItems.Preset.BALANCED, desync, Collections.<Integer, Integer>emptyMap());
        check(badSnap.paused && badSnap.rulesString.isEmpty() && badSnap.emittedCaps.isEmpty()
            && badSnap.pauseReason.contains("protected < 0"),
            "Desynced snapshot pauses safely");
    }

    private static void testLargeBagAndRareCandyProtection() {
        Map<Integer, Integer> live = new HashMap<>();
        live.put(SmartItems.ID_LUCKY_EGG, 100);
        live.put(SmartItems.ID_SINNOH_STONE, 40);
        live.put(SmartItems.ID_ULTRA_BALL, 8000);
        live.put(SmartItems.ID_POKE_BALL, 5060);

        SmartItems.Plan large = SmartItems.plan(
            13250, 13200, 97, 15, 75, SmartItems.Preset.BALANCED, live, Collections.<Integer, Integer>emptyMap());
        check(!large.paused && large.freeSlots == 75 && large.discardEstimate == 25
            && "1106:15;".equals(large.rulesString)
            && Integer.valueOf(15).equals(large.emittedCaps.get(SmartItems.ID_SINNOH_STONE))
            && !large.emittedCaps.containsKey(SmartItems.ID_ULTRA_BALL)
            && !large.emittedCaps.containsKey(SmartItems.ID_POKE_BALL),
            "Coin-upgraded 13,250 bag clamps free buffer and evolution stones");

        // Rare Candy must survive even Pass 3 emergency overflow.
        Map<Integer, Integer> candyOverflow = new HashMap<>();
        candyOverflow.put(SmartItems.ID_RARE_CANDY, 100);
        candyOverflow.put(SmartItems.ID_MAX_REVIVE, 260);
        SmartItems.Plan candyPlan = SmartItems.plan(
            350, 360, 97, 15, 75, SmartItems.Preset.BALANCED, candyOverflow, Collections.<Integer, Integer>emptyMap());
        check(!candyPlan.paused && !candyPlan.emittedCaps.containsKey(SmartItems.ID_RARE_CANDY)
            && candyPlan.emittedCaps.containsKey(SmartItems.ID_MAX_REVIVE),
            "Rare Candy is protected by default even during Pass 3 emergency overflow");
    }

    private static void testHysteresisDeadband() {
        SmartItems items = new SmartItems();
        Map<Integer, Integer> live = new HashMap<>();
        // budget = 500 - 15 = 485 -> Max Potion reserve = floor(485 * 60 / 1000) = 29, deadband = max(3, 7) = 7 -> release < 22
        // FAST_TM (prio 55, softCap 7) sits just above HYPER_POTION (prio 50, softCap 29).
        live.put(SmartItems.ID_MAX_POTION, 29);
        live.put(SmartItems.ID_HYPER_POTION, 30);
        live.put(SmartItems.ID_FAST_TM, 20);
        live.put(SmartItems.ID_ULTRA_BALL, 420); // total 499 > 485, excess 14

        SmartItems.Plan first = items.plan(500, 499, live);
        check(Integer.valueOf(16).equals(first.emittedCaps.get(SmartItems.ID_HYPER_POTION))
            && !first.emittedCaps.containsKey(SmartItems.ID_FAST_TM),
            "At Max Potion reserve (29), Hyper Potion is substituted and absorbs all 14 excess");

        // Drop Max Potion from 29 -> 25 (still within deadband >= 22): must remain substituted.
        live.put(SmartItems.ID_MAX_POTION, 25);
        live.put(SmartItems.ID_ULTRA_BALL, 424);
        SmartItems.Plan withinBand = items.plan(500, 499, live);
        check(Integer.valueOf(16).equals(withinBand.emittedCaps.get(SmartItems.ID_HYPER_POTION))
            && !withinBand.emittedCaps.containsKey(SmartItems.ID_FAST_TM),
            "Inside deadband, Hyper Potion stays substituted without flip-flopping");

        // Drop Max Potion below deadband (21 < 22): substitution clears, Hyper Potion protects its soft cap (29)
        // and FAST_TM absorbs the remaining 13 excess (20 -> 7).
        live.put(SmartItems.ID_MAX_POTION, 21);
        live.put(SmartItems.ID_ULTRA_BALL, 428);
        SmartItems.Plan released = items.plan(500, 499, live);
        check(Integer.valueOf(29).equals(released.emittedCaps.get(SmartItems.ID_HYPER_POTION))
            && Integer.valueOf(7).equals(released.emittedCaps.get(SmartItems.ID_FAST_TM)),
            "Below deadband, Hyper Potion keeps its soft cap (29) and Fast TM trims (20 -> 7)");
    }

    private static void testPersistenceAndLegacyMigration() {
        Properties legacy = new Properties();
        legacy.setProperty("amItemsVersion", "2");
        legacy.setProperty("amItemsEnabled", "true");
        legacy.setProperty("amItemsSmart", "true");
        legacy.setProperty("amItemsTarget", "95");
        legacy.setProperty("amItemsMinimum", "30");
        legacy.setProperty("amItem1", "350");       // Legacy Smart % -> dropped -> RULE_AUTO
        legacy.setProperty("amItem1301", "50");     // Legacy share on Rare Candy -> dropped -> RULE_KEEP_ALL
        legacy.setProperty("amItem2", "-26");       // Fixed count 25 -> preserved
        legacy.setProperty("amItem1102", "1001");   // Keep all -> preserved
        legacy.setProperty("amBoostLinked0", "true");
        legacy.setProperty("amBoostShare0", "45");
        legacy.setProperty("amBoostMinimum0", "25");

        SmartItems migrated = SmartItems.read(legacy);
        check(migrated.enabled && migrated.smart && migrated.target == 95
            && migrated.minimum == 30 && migrated.maxFree == 75
            && migrated.preset == SmartItems.Preset.BALANCED,
            "Legacy preferences migrate cleanly");
        check(migrated.ruleFor(SmartItems.ID_POKE_BALL) == SmartItems.RULE_AUTO,
            "Legacy Smart % on core item maps to RULE_AUTO");
        check(migrated.ruleFor(SmartItems.ID_RARE_CANDY) == SmartItems.RULE_KEEP_ALL,
            "Legacy value on Rare Candy preserves default protection");
        check(migrated.ruleFor(SmartItems.ID_GREAT_BALL) == SmartItems.encodeFixedCount(25),
            "Legacy fixed count rule preserved");
        check(migrated.ruleFor(SmartItems.ID_KINGS_ROCK) == SmartItems.RULE_KEEP_ALL,
            "Legacy Keep All rule preserved");
        check(migrated.linked[0] && migrated.boostPercent[0] == 45 && migrated.boostMinimum[0] == 25,
            "Existing amBoostMinimum0 key preserved");

        migrated.setPreset(SmartItems.Preset.RAID_FOCUSED);
        migrated.maxFree = 60;
        Properties out = new Properties();
        migrated.write(out);
        check("3".equals(out.getProperty("amItemsVersion"))
            && "25".equals(out.getProperty("amBoostMinimum0"))
            && !out.containsKey("amItem1") && !out.containsKey("amItem1301"),
            "Write uses schema v3 and amBoostMinimum* key, omitting default overrides");

        SmartItems roundtrip = SmartItems.read(out);
        check(roundtrip.preset == SmartItems.Preset.RAID_FOCUSED && roundtrip.maxFree == 60
            && roundtrip.boostMinimum[0] == 25 && roundtrip.ruleFor(SmartItems.ID_GREAT_BALL) == -26,
            "Roundtrip preserves preset, maxFree, boost minimum, and fixed cap");

        // Rare Candy and non-auto items ignore RULE_AUTO override.
        roundtrip.setRule(SmartItems.ID_RARE_CANDY, SmartItems.RULE_AUTO);
        check(roundtrip.ruleFor(SmartItems.ID_RARE_CANDY) == SmartItems.RULE_KEEP_ALL,
            "Protected catalog items ignore RULE_AUTO");
    }

    public static void main(String[] args) throws Exception {
        testBoostReservesAndFreeBuffer();
        test500BagNormalFillDeletesNothing();
        test540Of500EvictsFillerAndRedundantMedicineFirst();
        testFixedOnlyAndPauseGuards();
        testLargeBagAndRareCandyProtection();
        testHysteresisDeadband();
        testPersistenceAndLegacyMigration();

        Control.configureQuickSummary(true);
        Control.setQuickSummaryReady(true, "Ready");
        flag("foreground", true);
        Control.connect();
        Control.setItemReady(true, "Ready");
        Control.inventory.enabled = false;
        check(Control.itemAccessAllowed(), "Shared item readiness remains available with auto-discard off");
        check(!Control.itemTransferEnabled() && Control.itemCatalogMode() == 0, "Idle disabled transfer requests no bag scan");
        Control.requestItemCatalog();
        check(Control.itemCatalogMode() == 2, "Opening inventory settings explicitly requests catalog");
        android.os.SystemClock.now += 5001;
        Control.renewLease();
        check(Control.itemCatalogMode() == 0, "Closed settings demand expires");
        Control.requestBerryCatalog();
        check(Control.itemCatalogMode() == 1, "Buddy controls request only berry quantities");
        android.os.SystemClock.now += 5001;
        Control.renewLease();
        check(Control.itemCatalogMode() == 0, "Berry UI demand expires");
        Control.setBerryReady(true);
        Control.setRaidPremiumCatch(true);
        Control.setAutoBerry(0);
        Control.setEncounterBerryEnabled(false);
        check(!Control.berriesAllowed(), "Raid premium catch respects the berry master switch");
        Control.setEncounterBerryEnabled(true);
        check(Control.berriesAllowed() && Control.autoBerry() == 0 && Control.effectiveBerryPriority().isEmpty(),
            "Premium raids can use berries without changing the empty regular priority");
        Control.setBerryReady(false);
        check(!Control.berriesAllowed(), "Inventory readiness still required");
        Control.setRaidPremiumCatch(false);
        Control.setEncounterBerry(true, false);
        check(Control.itemCatalogMode() == 1, "Visible catch overlay requests only berry quantities");
        Control.setEncounterBerry(false, false);
        check(Control.itemCatalogMode() == 0, "Leaving encounter stops berry sampling");
        Control.event("item-bag", "{\"total\":327,\"max\":625}");
        Control.BagStock bag = Control.bagStock();
        check(bag.total == 327 && bag.capacity == 625 && bag.ageSeconds() == 0 && Control.dashboardCatalogAge() == -1,
            "An exact bag reading is fresh before any catalog arrives");
        android.os.SystemClock.now += 13000;
        Control.renewLease();
        Control.setItemCatalog("1|Poké Ball|30");
        check(bag.ageSeconds() == 13 && Control.dashboardCatalogAge() == 0,
            "A fresh catalog does not make old bag totals fresh");
        Control.event("item-bag", "{\"total\":0,\"max\":625}");
        check(Control.bagStock().total == 0 && Control.bagStock().ageSeconds() == 0, "An empty bag is a valid fresh sample");
        Control.event("item-bag", "{\"total\":300,\"max\":625,\"poke\":40,\"great\":20,\"ultra\":10}");
        bag = Control.bagStock();
        check(bag.ballCount(0) == 40 && bag.ballCount(1) == 20 && bag.ballCount(2) == 10 && bag.ballsAgeSeconds() == 0,
            "Direct item-bag ball counts update without catalog filter delegates");
        android.os.SystemClock.now += 13000;
        Control.renewLease();
        Control.event("item-bag", "{\"total\":301,\"max\":625}");
        bag = Control.bagStock();
        check(bag.total == 301 && bag.ageSeconds() == 0 && bag.ballsAgeSeconds() == 13,
            "A total-only item-bag update does not falsely refresh stale ball counts");
        Control.event("item-bag", "{\"total\":42}");
        check(Control.bagStock().total == 301 && Control.bagStock().capacity == 625, "Partial readings preserve the last complete bag");
        Control.event("item-bag-items", "{\"rows\":\"1|Poke Ball|40\\n701|Razz Berry|15\\n1301|Rare Candy|8\\n999|Ignored|0\"}");
        bag = Control.bagStock();
        check(bag.total == 301 && bag.capacity == 625 && bag.poke == 40
            && bag.items.size() == 3 && bag.itemsAgeSeconds() == 0 && bag.ballsAgeSeconds() == 13,
            "item-bag-items updates full bag list without resetting totals or ball timestamps");
        check(bag.items.get(1).id == 701 && bag.items.get(1).count == 15
            && "Golden Razz Berry".equals(SmartItems.displayName(706, "Golden Razz"))
            && SmartItems.groupOf(701) == SmartItems.GROUP_BERRIES
            && SmartItems.groupOf(9999) == SmartItems.GROUP_OTHER,
            "SmartItems helpers resolve canonical names and groups");
        android.os.SystemClock.now += 13000;
        Control.renewLease();
        Control.event("item-bag", "{\"total\":302,\"max\":625}");
        bag = Control.bagStock();
        check(bag.total == 302 && bag.items.size() == 3 && bag.itemsAgeSeconds() == 13,
            "Total-only item-bag update preserves previous items without falsely refreshing itemsAgeSeconds");
        Control.event("item-bag-items", "{\"rows\":\"\"}");
        check(Control.bagStock().items.isEmpty() && Control.bagStock().itemsAgeSeconds() == 0,
            "Empty item-bag-items clears the held items list cleanly");
        Control.requestItemCatalog();
        flag("foreground", false);
        check(Control.itemCatalogMode() == 0, "Background cannot request a catalog");
        flag("foreground", true);
        check(Control.itemAccessAllowed(), "Shared availability was not tied to auto-discard");
        System.out.println("PASS: SmartItems Clamped Priority Overflow and Control inventory sampling");
    }
}
