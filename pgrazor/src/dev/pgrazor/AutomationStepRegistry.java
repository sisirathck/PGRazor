package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plug-in registry for Automation Manager activities.
 *
 * <p>Pure Java (no Android imports) so device-free tests can exercise registration and lookup
 * directly. Only implemented activities are registered here.
 */
final class AutomationStepRegistry {
    private AutomationStepRegistry() {}

    /** Optional UI callback installed by Android dialog classes for opening existing settings screens. */
    interface UiBridge {
        void openSettings(String adapterId, Object activity);
    }

    /** Common adapter contract for Automation Manager activities. */
    interface AutomationStepAdapter {
        String id();
        String label();
        String subtitle();
        String summary(AutomationManagerPlan.Step step);
        void openSettings(Object activity);
        boolean canRun();
        boolean start(Object context);
        void stop();
        boolean isImplemented();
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
        if (step == null) return get("auto_walk");
        return get(step.typeId());
    }

    private abstract static class BaseAdapter implements AutomationStepAdapter {
        private final String id;
        private final String label;
        private final String subtitle;

        BaseAdapter(String id, String label, String subtitle) {
            this.id = id;
            this.label = label;
            this.subtitle = subtitle;
        }

        public String id() { return id; }
        public String label() { return label; }
        public String subtitle() { return subtitle; }
        public boolean isImplemented() { return true; }
        public boolean canRun() { return true; }
        public boolean start(Object context) { return false; }
        public void stop() {}
        public void openSettings(Object activity) {
            UiBridge bridge = uiBridge;
            if (bridge != null && activity != null) bridge.openSettings(id, activity);
        }
    }

    static {
        register(new BaseAdapter("ez_dailies", "EZ Button Dailies",
                "Run selected daily tasks for this account") {
            @Override public String summary(AutomationManagerPlan.Step step) {
                if (step == null) return "Daily checklist";
                int total = Integer.bitCount(step.dailyMask);
                return total + (total == 1 ? " daily task" : " daily tasks");
            }
        });

        register(new BaseAdapter("auto_walk", "Auto-walk",
                "Optimized nearby stops walk with cooling-stop skip") {
            @Override public String summary(AutomationManagerPlan.Step step) {
                if (step == null) return "Nearby stops";
                return step.summary();
            }
        });

        for (AutomationManagerPlan.Kind kind : AutomationManagerPlan.Kind.values()) {
            if (kind == AutomationManagerPlan.Kind.WALK || kind == AutomationManagerPlan.Kind.DAILIES
                    || kind == AutomationManagerPlan.Kind.SET) continue;
            String subtitle = kind == AutomationManagerPlan.Kind.CONSUMABLES
                ? "Use selected items before the next activity" : kind.quantity;
            register(new BaseAdapter(kind.id, kind.title, subtitle) {
                @Override public String summary(AutomationManagerPlan.Step step) {
                    return step == null ? kind.quantity : step.summary();
                }
            });
        }
    }
}
