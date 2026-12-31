package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plug-in registry for Automation Manager activities shown in the header Add picker.
 * Pure Java (no Android imports) so JVM tests can exercise registration and lookup directly.
 */
final class AutomationStepRegistry {
    private AutomationStepRegistry() {}

    /** Optional UI bridge installed by Android dialog classes to open settings screens. */
    interface UiBridge {
        void openSettings(String adapterId, Object activity);
    }

    interface AutomationStepAdapter {
        String id();
        String label();
        String subtitle();
        String summary(AutomationManagerPlan.Step step);
        void openSettings(Object activity);
    }

    private static volatile UiBridge uiBridge;
    private static final Map<String, AutomationStepAdapter> ADAPTERS = new LinkedHashMap<>();

    static void setUiBridge(UiBridge bridge) {
        uiBridge = bridge;
    }

    static synchronized void register(AutomationStepAdapter adapter) {
        if (adapter == null || adapter.id() == null || adapter.id().isEmpty()) {
            throw new IllegalArgumentException("Adapter id must not be empty");
        }
        ADAPTERS.put(adapter.id(), adapter);
    }

    static synchronized AutomationStepAdapter get(String id) {
        return id == null ? null : ADAPTERS.get(id);
    }

    static synchronized List<AutomationStepAdapter> all() {
        return Collections.unmodifiableList(new ArrayList<>(ADAPTERS.values()));
    }

    static AutomationStepAdapter forStep(AutomationManagerPlan.Step step) {
        return step == null ? null : get(step.typeId());
    }

    private static final class SimpleAdapter implements AutomationStepAdapter {
        private final AutomationManagerPlan.Kind kind;
        private final String subtitle;

        SimpleAdapter(AutomationManagerPlan.Kind kind, String subtitle) {
            this.kind = kind;
            this.subtitle = subtitle;
        }

        @Override public String id() { return kind.id; }
        @Override public String label() { return kind.title; }
        @Override public String subtitle() { return subtitle; }
        @Override public String summary(AutomationManagerPlan.Step step) {
            return step == null ? kind.quantity : step.summary();
        }
        @Override public void openSettings(Object activity) {
            UiBridge bridge = uiBridge;
            if (bridge != null && activity != null) bridge.openSettings(kind.id, activity);
        }
    }

    static {
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.WALK,
            "Walk nearby PokéStops and Gyms (default 150, up to live max)"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.ROUTE,
            "Follow nearby in-game Routes (Mateo gift exchange ON by default)"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.GYM,
            "P1: grab all free slots · P2: maintain defenders (default 5, coins < 50)"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.RAID,
            "Join matching raids with per-step tiers, bosses, passes, berries, skip & return"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.ROCKET,
            "Battle Rocket stops with per-step targets, types, berry, shiny stop & skip"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.MAX,
            "Join Max Battles with per-step tiers, bosses, wait, berry, MP stop & live list"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.SNIPER,
            "Snipe shinies with per-step exit goal, IV filter, species, walk & return"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.RESEARCH,
            "Open Research checkboxes and keep them applied"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.GIFTS,
            "Run Send & Open Gifts for this account"));
        register(new SimpleAdapter(
            AutomationManagerPlan.Kind.DAILIES,
            "Run selected EZ Button daily tasks for this account"));
    }
}
