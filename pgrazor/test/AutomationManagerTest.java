package dev.pgrazor;

import android.os.SystemClock;
import java.util.Properties;

import static dev.pgrazor.AutomationManagerPreferences.Setting.*;

public final class AutomationManagerTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void catching() {
        AutomationManager.load(new Properties());
        check(!AutomationManager.active() && AutomationManager.get(BATCH_CATCH) == 1,
            "Fresh profiles choose Batch Catch and wait for Start");
        Control.setAreaCatch(30);
        Control.setVgpOptions(3);
        String standaloneConfig = Control.smartCatchConfig();
        AutomationManager.setActive(true);
        check((Control.vgpOptions() & 0x3f) == 0x23 && ((Control.vgpOptions() >> 8) & 63) == 50,
            "The managed catch lane sends the default 50 m Batch Catch radius");
        AutomationManager.set(BATCH_RADIUS, 0);
        check((Control.vgpOptions() & 1) == 0, "Zero radius holds Batch Catch");
        AutomationManager.set(BATCH_CATCH, 0);
        AutomationManager.set(SMART_SPEED, 5);
        check((Control.vgpOptions() & 0x3f) == 0x13, "Smart Catch runs even with a zero Batch Catch radius");
        String[] config = Control.smartCatchConfig().split(";", -1);
        check(config[1].equals("1") && config[15].equals("5"), "Smart Catch sends Ludicrous to native");
        check(Control.areaCatch() == 30 && Control.vgpOptionsSetting() == 3,
            "Manager changes preserve the manual catch radius and standalone Autopilot options");
        Properties saved = new Properties();
        AutomationManager.write(saved);
        AutomationManager.load(saved);
        check(!AutomationManager.active() && Control.vgpOptions() == 3 && Control.smartCatchConfig().equals(standaloneConfig),
            "Reload stops the manager and restores the standalone runtime settings");
        check(AutomationManager.get(BATCH_CATCH) == 0 && AutomationManager.get(BATCH_RADIUS) == 0
            && AutomationManager.get(SMART_SPEED) == 5, "Reload retains the saved catch settings");
    }

    private static void pokestops() {
        AutomationManager.load(new Properties());
        check(AutomationManager.get(SPIN_LIMIT) == 1200, "Default session spin limit");
        AutomationManager.setActive(true);
        int options = Control.vgpOptions();
        check((options & 2) != 0 && (options & (1 << 28)) != 0
            && ((options >> 14) & 127) == 15 && ((options >> 21) & 127) == 80,
            "Default batch spin range is sent to native");
        AutomationManager.set(SPIN_MIN, 70);
        AutomationManager.set(SPIN_MAX, 20);
        check(AutomationManager.get(SPIN_MIN) == 20, "Radius endpoints remain ordered");
        AutomationManager.set(SPIN_BATCH, 0);
        check((Control.vgpOptions() & (1 << 28)) == 0, "One-by-one has no batch range");
        AutomationManager.set(SPIN_LIMIT, 2);
        AutomationManager.spinResult(false);
        AutomationManager.spinResult(true);
        check((Control.vgpOptions() & 2) != 0, "Failed spins do not consume the limit");
        AutomationManager.spinResult(true);
        check((Control.vgpOptions() & 2) == 0, "Spin lane stops at the session limit");
        AutomationManager.setActive(false);
        AutomationManager.setActive(true);
        check(AutomationManager.spunStops() == 0 && (Control.vgpOptions() & 2) != 0,
            "A new session resets the spin count");
        AutomationManager.setActive(false);
    }

    private static void walking() {
        AutomationManager.load(new Properties());
        check(AutomationManager.get(RANDOMIZE_SPEED) == 0 && AutomationManager.get(WALK_MIN) == 6
            && AutomationManager.get(WALK_MAX) == 9 && AutomationManager.get(WALK_INTERVAL) == 27,
            "Fresh walking settings");
        AutomationManager.setActive(true);
        check(AutomationManager.walkSpeed(100) == 7, "Fixed walking defaults to 7 km/h");
        AutomationManager.set(RANDOMIZE_SPEED, 1);
        double previous = AutomationManager.walkSpeed(100);
        for (long now = 27100; now <= 2700100; now += 27000) {
            check(AutomationManager.walkSpeed(now - 1) == previous, "Speed stays fixed until the interval ends");
            double speed = AutomationManager.walkSpeed(now);
            check(speed >= 6 && speed <= 9 && Math.abs(speed * 100 - Math.rint(speed * 100)) < 1e-8,
                "Random speed stays within bounds at two-decimal precision");
            check(speed != previous, "The next interval changes the speed");
            previous = speed;
        }
        AutomationManager.set(WALK_INTERVAL, 12);
        double speed = AutomationManager.walkSpeed(3000000);
        check(AutomationManager.walkSpeed(3011999) == speed && AutomationManager.walkSpeed(3012000) != speed,
            "The configured interval takes effect");
        AutomationManager.set(WALK_MIN, 9);
        check(AutomationManager.walkSpeed(3000000) == 9, "A one-speed range always selects its endpoint");
        AutomationManager.set(RANDOMIZE_SPEED, 0);
        MotionEngine engine = new MotionEngine();
        engine.speed(5);
        engine.walkTo(1, 1);
        engine.setRouteSpeed(() -> AutomationManager.walkSpeed(0));
        check(engine.metersPerSecond() == 7 / 3.6 && engine.speedKmh == 5,
            "Managed walking uses the override without changing the saved speed");
        AutomationManager.setActive(false);
        check(engine.metersPerSecond() == 5 / 3.6, "Stop restores the ordinary speed on the current route");
        AutomationManager.setActive(true);
        engine.walkTo(2, 2);
        check(engine.metersPerSecond() == 5 / 3.6, "Replacing the route clears the override");
        Control.suspendForBackground();
        check(!AutomationManager.active(), "Backgrounding stops Automation Manager");
    }

    private static void tickWithPois(String snapshot, long elapsed) {
        SystemClock.now += elapsed;
        Control.renewLease();
        Control.leaseMapPoi();
        Control.setMapPoiSnapshot(snapshot);
        Control.tickAutomations(false);
    }

    private static void activity() throws Exception {
        AutomationManager.load(new Properties());
        check(AutomationManager.get(AUTO_WALK) == 1 && AutomationManager.get(AUTO_WALK_POIS) == 150,
            "Auto-walk defaults on at 150 POIs");
        AutomationManager.configureAutoWalk(true, 2);
        Properties saved = new Properties();
        AutomationManager.write(saved);
        AutomationManager.load(saved);
        check(AutomationManager.get(AUTO_WALK) == 1 && AutomationManager.get(AUTO_WALK_POIS) == 2,
            "Activity selection and POI count survive reload");

        ControlIdleWalkingTest.flag("foreground", true);
        Control.connect();
        Control.engine.position(10, 20);
        Control.engine.enabled = true;
        Control.configureQuickSummary(true);
        Control.setQuickSummaryReady(true, "Ready");
        Control.setItemReady(true, "Ready");
        Control.setVgpReady(true, "Ready");
        check(Control.startAutomationManager() == null && Control.vgpAllowed(),
            "Start enables both managed catching and the configured Auto-walk");
        tickWithPois("", 500);
        check(!Control.engine.walking && AutoWalkDynamic.waiting(), "The activity waits for POIs");

        String points = "{\"points\":[{\"lat\":10,\"lon\":20.00006},"
            + "{\"lat\":10,\"lon\":20.00012},{\"lat\":10,\"lon\":20.00018}]}";
        tickWithPois(points, 500);
        check(Control.ownsAutoWalk() && Control.engine.metersPerSecond() == 7 / 3.6,
            "The first POI uses the global walking speed");
        for (int i = 0; i < 20 && Control.engine.walking; i++) Control.engine.step(.25);
        AutomationManager.spinResult(true);
        tickWithPois(points, 500);
        tickWithPois(points, 1600);
        check(Control.engine.walking && Control.ownsAutoWalk(), "The activity takes the next distinct POI");
        AutoWalkDynamic.suspendManaged();
        AutomationManager.suspendActive();
        Control.engine.pause();
        Control.engine.enabled = true;
        check(Control.resumeAutomationManagerSingle() == null, "Resume the same managed visit");
        check(AutomationManager.spunStops() == 1 && AutoWalkDynamic.done() == 1,
            "Resume preserves confirmed spins and completed walking stops");
        tickWithPois(points, 1600);
        check(Control.engine.walking && Control.ownsAutoWalk(), "Resume replans the unfinished leg");
        for (int i = 0; i < 20 && Control.engine.walking; i++) Control.engine.step(.25);
        AutomationManager.spinResult(true);
        tickWithPois(points, 500);
        check(AutoWalkDynamic.managedStatus().equals("Finished · 2/2 POIs")
            && Math.abs(Control.engine.longitude - 20.00012) < 1e-9 && !Control.vgpAllowed(),
            "Walking completes at the requested count and stops catching when no activity remains");
        Control.stopAutomationManager();

        check(Control.startAutomationManager() == null, "Restart a managed walk");
        tickWithPois("{\"points\":[{\"lat\":10,\"lon\":20.00020}]}", 500);
        check(Control.ownsAutoWalk(), "Manager owns its active route");
        Control.stopAutomationManager();
        check(!Control.engine.walking && !AutoWalkDynamic.running() && !Control.vgpAllowed(),
            "Stop immediately ends the manager's route and catch permission");

        check(Control.startAutomationManager() == null, "Start can wait for a fresh POI snapshot again");
        tickWithPois("", 500);
        tickWithPois("", 30000);
        check(AutoWalkDynamic.managedStatus().equals("No more nearby POIs · 0/2 POIs"),
            "A run without loaded POIs ends its wait and reports the actual count");
        Control.stopAutomationManager();

        check(Control.startAutomationManager() == null, "Partial walk starts from a new row");
        AutomationManager.spinResult(true);
        tickWithPois("", 500);
        tickWithPois("", 30_000);
        check(AutomationManager.planOutcome() == AutomationManagerVisit.Outcome.PARTIAL
            && !AutomationManager.planCompleted() && AutomationManager.spunStops() == 1,
            "A no-more-POIs timeout preserves partial spins without completion or replay");
        Control.stopAutomationManager();
    }

    private static void stopOnlyOwnedMovement() {
        AutomationManager.setActivities(java.util.Collections.emptyList());
        AutomationManager.setActive(true);
        Control.startManagerReturnWalk(10, 20.001);
        check(Control.engine.walking, "AM return route is active");
        Control.stopAutomationManager();
        check(!Control.engine.walking, "Stop cancels an AM return route even without an Auto-walk activity");
        AutomationManager.configureAutoWalk(true, 2);
        AutomationManager.setActive(true);
        Control.startManagerReturnWalk(10, 20.001);
        Control.walkTo(10, 20.002);
        Control.stopAutomationManager();
        check(Control.engine.walking && Control.engine.targetLongitude == 20.002,
            "Stopping AM preserves a destination walk the player started");
        Control.engine.stop();
    }

    private static void pauseAndAutoTag() throws Exception {
        Properties empty = new Properties();
        AutomationManager.load(empty);
        check(AutomationManager.autoTagEnabled(), "Auto-tag defaults ON");
        check(AutomationManager.autoTagRuleEnabled(AutoTagPreferences.RULE_RESEARCH), "Research rule checked by default");
        check(AutomationManager.autoTagRuleEnabled(AutoTagPreferences.RULE_HATCHED), "Hatched rule checked by default");
        check(AutomationManager.autoTagRuleEnabled(AutoTagPreferences.RULE_LOCATION), "Location rule checked by default");
        check(AutomationManager.autoTagRuleCount() == AutoTagPreferences.RULE_FLAGS.length,
            "All Auto-tag rules checked by default");
        String idleConfig = AutomationManager.autoTagConfigString(80, 0, 0, 0, 0, "India");
        check(idleConfig.startsWith("T2|0|"), "Auto-tag inactive while manager is stopped");

        AutomationManager.setActive(true);
        String runningConfig = AutomationManager.autoTagConfigString(80, 0, 0, 0, 0, "India");
        check(runningConfig.startsWith("T2|1|"), "Auto-tag active while manager is running");

        AutomationManager.setPaused(true);
        check(AutomationManager.paused(), "Manager reports paused");
        check(AutomationManager.walkSpeed(1000) == 0.0, "Paused manager holds trainer in place");
        check(AutomationManager.autoTagConfigString(80, 0, 0, 0, 0, "India").startsWith("T2|0|"),
            "Auto-tag pauses while manager is paused");
        AutomationManager.setPaused(false);
        check(!AutomationManager.paused(), "Manager resumes");
        check(AutomationManager.autoTagConfigString(80, 0, 0, 0, 0, "India").startsWith("T2|1|"),
            "Auto-tag resumes with manager");
        AutomationManager.setActive(false);
    }

    private static void reviewRaid() throws Exception {
        AutomationManager.load(new Properties());
        AutomationManager.setActivities(java.util.Arrays.asList(
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID),
            AutomationManagerPlan.Step.walk(2)));
        AutoRaid.safe = false;
        int starts = AutoRaid.starts;
        AutoRaid.refuseStart = true;
        AutomationManager.setActive(true);
        AutomationManager.tickPlan(false);
        check(AutoRaid.starts == starts && AutomationManager.dashboardActivity().step.kind == AutomationManagerPlan.Kind.RAID,
            "Transient readiness refusal keeps the managed raid queued");
        AutoRaid.refuseStart = false;
        SystemClock.now += 2000;
        Control.renewLease();
        Control.event("joystick-menu", SystemClock.now + "|1");
        SystemClock.now += 700;
        Control.event("joystick-menu", SystemClock.now + "|1");
        AutomationManager.tickPlan(false);
        AutomationManager.tickPlan(false);
        AutomationManager.RaidReview review = AutomationManager.pendingRaidReview();
        check(review != null && AutomationManager.paused(), "Unresolved raid pauses its activity");
        check(AutoRaid.starts == starts + 1 && Control.resumeAutomationManager() != null,
            "Ordinary Resume cannot retry the raid");
        AutomationManager.suspendActive();
        check(AutomationManager.pendingRaidReview() == review, "Transient suspension preserves the review");
        AccountProfiles.verifiedProfile = "second";
        check(AutomationManager.acknowledgeRaidReview(review) != null, "Wrong account cannot acknowledge");
        AccountProfiles.verifiedProfile = "first";
        long now = SystemClock.now + 2000;
        SystemClock.now = now;
        Control.renewLease();
        Control.event("joystick-menu", now + "|1");
        check(AutomationManager.acknowledgeRaidReview(review) != null, "One map sample cannot acknowledge");
        SystemClock.now += 700;
        Control.event("joystick-menu", SystemClock.now + "|1");
        Control.setEncounterBerry(true, false);
        check(AutomationManager.acknowledgeRaidReview(review) != null, "Open encounter cannot acknowledge");
        Control.setEncounterBerry(false, false);
        check(AutomationManager.acknowledgeRaidReview(review) == null, "Same verified account and settled map can acknowledge");
        check(Control.resumeAutomationManager() == null && !AutomationManager.paused(), "Confirmed review resumes the manager");
        check(AutomationManager.dashboardActivity().step.kind == AutomationManagerPlan.Kind.WALK
            && AutoRaid.starts == starts + 1, "Resume continues at the next activity without replaying the raid");
        check(AutomationManager.acknowledgeRaidReview(review) != null, "Duplicate acknowledgement cannot advance again");
        Control.stopAutomationManager();
        AutoRaid.safe = true;
    }

    private static void emptyAndSkippedActivities() {
        AutomationManager.load(new Properties());
        AutomationManager.setActivities(java.util.Collections.emptyList());
        String refused = Control.startAutomationManager();
        check(refused != null && refused.toLowerCase().contains("add an activity")
            && !AutomationManager.active() && !Control.vgpAllowed(),
            "Starting AM with no activities prompts to add one and does not run catching");

        AutomationManager.setActive(true);
        AutomationManager.tickPlan(false);
        check(AutomationManager.currentActivityStatus().toLowerCase().contains("add an activity")
            && !Control.vgpAllowed() && AutomationManager.blocksIdleWalk(),
            "Empty active AM reports missing activities and blocks catching and idle walking");
        AutomationManager.setActive(false);

        AutomationManager.setActivities(java.util.Arrays.asList(
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID),
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID),
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID)));
        AutoRaid.refuseStart = true;
        AutomationManager.setActive(true);
        AutomationManager.tickPlan(false);
        check(!AutomationManager.allowsCatching() && AutomationManager.blocksIdleWalk() && !Control.vgpAllowed(),
            "Pre-start RAID readiness wait blocks catching and idle walking");
        AutomationManager.setActive(false);
        AutoRaid.refuseStart = false;

        boolean prevEnabled = Control.engine.enabled;
        Control.engine.enabled = false;
        String spoofRefused = Control.startAutomationManager();
        check(spoofRefused != null && !AutomationManager.active(),
            "AM with only RAID steps refuses to start while location spoofing is off");
        Control.engine.enabled = prevEnabled;

        AutomationManager.setActivities(java.util.Arrays.asList(
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID),
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID),
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID)));
        AutomationManager.setActive(true);
        // Refusals are failures, with one bounded retry for each row.
        AutoRaid.refuseMessage = Control.NEEDS_SPOOFING;
        for (int i = 0; i < 7; i++) {
            SystemClock.now += 5_000;
            Control.renewLease();
            AutomationManager.tickPlan(false);
        }
        AutoRaid.refuseMessage = null;
        AutomationManager.DashboardActivity done = AutomationManager.dashboardActivity();
        check(done.completed && done.outcome == AutomationManagerVisit.Outcome.FAILED && done.completedCount == 0,
            "Refused raids cannot earn a completion");
        check(done.status.contains("3 failed"), "Each failed raid is accounted for: " + done.status);
        check(!Control.vgpAllowed() && AutomationManager.blocksIdleWalk(),
            "Skipped plan stops catching and idle walking");
        Control.stopAutomationManager();
    }

    private static void gymActivityHandoff() throws Exception {
        AutomationManager.load(new Properties());
        AutomationManager.setActivities(java.util.Collections.singletonList(
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GYM)));
        ControlIdleWalkingTest.flag("desiredEnabled", true);
        Control.event("joystick-menu", "0|0");
        AutoGym.reset();
        check(Control.startAutomationManager() == null, "The Gym-only plan starts");
        check(!AutoGym.running() && !AutomationManager.planCompleted()
            && AutomationManager.currentActivityStatus().contains("waiting for a clear game map")
            && !Control.vgpAllowed(), "An unsettled map holds this Gym activity on the current visit");

        SystemClock.now += 2000;
        Control.renewLease();
        Control.event("joystick-menu", SystemClock.now + "|1");
        AutomationManager.tickPlan(false);
        check(!AutoGym.running() && !AutomationManager.planCompleted(), "One map sample is insufficient");
        SystemClock.now += 700;
        Control.event("joystick-menu", SystemClock.now + "|1");
        AutomationManager.tickPlan(false);
        String[] command = AutoGym.config().split("\\|", -1);
        check(command[6].equals("0") && command[8].equals("5"), "Managed Gym keeps uncapped P1 and the activity's P2 target");
        check(AutoGym.running() && !AutomationManager.planCompleted(), "Gym owns the visit while working");
        AutoGym.publish("{\"token\":" + command[1] + ",\"phase\":\"done\",\"message\":\"Reached defender goal\"}");
        AutomationManager.tickPlan(false);
        check(AutomationManager.planOutcome() == AutomationManagerVisit.Outcome.COMPLETE,
            "Confirmed Gym completion permits the normal rotation handoff");
        Control.stopAutomationManager();

        check(Control.startAutomationManager() == null, "A fresh Gym visit starts");
        command = AutoGym.config().split("\\|", -1);
        AutoGym.publish("{\"token\":" + command[1] + ",\"phase\":\"error\",\"message\":\"Runtime unavailable\"}");
        AutomationManager.tickPlan(false);
        AutomationManager.tickPlan(false);
        check(AutomationManager.planOutcome() == AutomationManagerVisit.Outcome.FAILED
            && AutomationManager.planOutcomeReason().contains("Runtime unavailable"),
            "A controller error is an unsuccessful visit for rotation");
        Control.stopAutomationManager();

        Control.event("joystick-menu", "0|0");
        check(Control.startAutomationManager() == null, "A Gym visit can wait for readiness again");
        SystemClock.now += AutomationManagerMultiAccount.READY_MS;
        Control.renewLease();
        AutomationManager.tickPlan(false);
        check(!AutomationManager.planCompleted(), "Gym readiness gets one deferred retry");
        SystemClock.now += 5_000;
        Control.renewLease();
        AutomationManager.tickPlan(false);
        SystemClock.now += AutomationManagerMultiAccount.READY_MS;
        Control.renewLease();
        AutomationManager.tickPlan(false);
        check(AutomationManager.planOutcomeReason().contains("Timed out"), "A blocked start has a bounded failure path");
        Control.stopAutomationManager();

        // Restore settled map readiness after the blocked-start check above.
        Control.renewLease();
        Control.event("joystick-menu", SystemClock.now + "|1");
        SystemClock.now += 700;
        Control.event("joystick-menu", SystemClock.now + "|1");

        // Default skipOnCoinCap=false keeps placing even when 50 coins are already earned.
        AutoGym.publish("{\"phase\":\"today-goal\",\"coins\":50}");
        check(Control.startAutomationManager() == null, "A profile with 50 earned coins can visit when skipOnCoinCap is off");
        check(AutoGym.running(), "Default Gym tile ignores 50 earned coins when skipOnCoinCap is off");
        command = AutoGym.config().split("\\|", -1);
        check(command.length == 13 && command[10].equals("20") && command[11].equals("0") && command[12].equals("0"),
            "Default Gym config sends p1Max=20, skipOnCoinCap=0, freeNeutralOnly=0");
        Control.stopAutomationManager();
        AutoGym.reset();

        // With per-tile skipOnCoinCap=true, actual earned 50 skips cleanly.
        Properties coinCapCfg = new Properties();
        coinCapCfg.setProperty("autoGymSkipOnCoinCap", "true");
        AutomationManager.setActivities(java.util.Collections.singletonList(
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GYM)
                .withCountAndConfig(5, AutomationManagerPlan.encodeConfig(coinCapCfg))));
        check(Control.startAutomationManager() == null, "A profile with a completed coin goal can visit");
        check(!AutoGym.running() && AutomationManager.dashboardActivity().allSkipped()
            && AutomationManager.planOutcome() == AutomationManagerVisit.Outcome.SKIPPED,
            "The confirmed coin cap stays an eligible skip when skipOnCoinCap is enabled");
        Control.stopAutomationManager();
        AutoGym.reset();

        // With per-tile skipOnCoinCap=true, expected coins alone (0 earned, stuck defenders) must NOT skip.
        AutoGym.read(new Properties());
        AutoGym.publish("{\"phase\":\"today-goal\",\"bagRead\":1,\"ids\":\"g1\",\"coins\":0,\"timers\":\"100:00:00\",\"direct\":1}");
        check(Control.startAutomationManager() == null, "Stuck defenders with 0 earned coins can visit");
        check(AutoGym.running(), "Expected coins alone never trigger skipOnCoinCap");
        command = AutoGym.config().split("\\|", -1);
        check(command.length == 13 && command[11].equals("1"), "Per-tile skipOnCoinCap=true reaches native config");
        Control.stopAutomationManager();
        AutoGym.reset();

        Properties freeOnly = new Properties();
        freeOnly.setProperty("autoGymFreeNeutralOnly", "true");
        AutomationManagerPlan.Step gym = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GYM);
        AutomationManager.setActivities(java.util.Arrays.asList(
            gym.withCountAndConfig(5, AutomationManagerPlan.encodeConfig(freeOnly)), gym));
        check(Control.startAutomationManager() == null && AutoGym.running(), "Free/neutral-only Gym starts");
        command = AutoGym.config().split("\\|", -1);
        check(command[12].equals("1"), "Free/neutral-only mode reaches native");
        AutoGym.publish("{\"token\":" + command[1] + ",\"phase\":\"done\",\"message\":\"No defender placed for 45 seconds\"}");
        AutomationManager.tickPlan(false);
        check(!AutoGym.running() && AutomationManager.dashboardActivity().skippedCount == 1,
            "Placement inactivity is an eligible skip when nothing was placed");
        AutomationManager.tickPlan(false);
        check(AutoGym.running() && AutoGym.config().split("\\|", -1)[12].equals("0"),
            "The next activity starts without retrying the free/neutral-only Gym");
        Control.stopAutomationManager();
        AutoGym.reset();
    }

    private static void raidRefusalHandoff() {
        AutomationManager.load(new Properties());
        AutomationManager.setActivities(java.util.Arrays.asList(
            AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID), AutomationManagerPlan.Step.walk(2)));
        int before = AutoRaid.starts;
        AutomationManager.setActive(true);
        AutomationManager.tickPlan(false);
        check(AutoRaid.starts == before + 1, "AM starts its owned raid");
        AutoRaid.joinRefused = true;
        AutomationManager.tickPlan(false);
        AutomationManager.tickPlan(false);
        check(AutomationManager.raidJoinRefusedForRotation() && !AutomationManager.planCompleted(),
            "A refused raid leaves the visit available for rotation handoff without counting a completion");
        check(AutomationManager.dashboardActivity().step.kind == AutomationManagerPlan.Kind.RAID
            && !AutomationManager.allowsCatching() && AutomationManager.blocksIdleWalk(),
            "The outgoing profile does not begin another activity or idle movement while awaiting handoff");
        Control.stopAutomationManager();
        check(!AutomationManager.raidJoinRefusedForRotation(), "Stopping the visit clears the handoff");
        AutoRaid.joinRefused = false;
    }

    public static void main(String[] args) throws Exception {
        catching();
        pokestops();
        walking();
        activity();
        stopOnlyOwnedMovement();
        pauseAndAutoTag();
        reviewRaid();
        emptyAndSkippedActivities();
        gymActivityHandoff();
        raidRefusalHandoff();
    }
}
