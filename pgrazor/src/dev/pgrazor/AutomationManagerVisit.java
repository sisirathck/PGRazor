package dev.pgrazor;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Progress for one account visit. A retry belongs to the same pass as its first attempt. */
final class AutomationManagerVisit {
    enum Outcome { COMPLETE, PARTIAL, SKIPPED, TIMED_OUT, FAILED }

    private final List<AutomationManagerPlan.Step> plan;
    private final int cycles;
    private int row;
    private int child;
    private int passCompleted;
    private long onceRows, onceChildren;
    private long retryRows, retryChildren;
    private boolean retryingRow, retryingChild;
    int planPass = 1;
    int setPass = 1;
    int completed, partial, skipped, failed;
    boolean inFlight;
    String reason = "";
    String failureReason = "";

    AutomationManagerVisit(List<AutomationManagerPlan.Step> plan, int cycles) {
        this.plan = new ArrayList<>(plan);
        this.cycles = cycles;
        select();
    }

    AutomationManagerPlan.Step group() {
        return row < plan.size() && plan.get(row).kind == AutomationManagerPlan.Kind.SET ? plan.get(row) : null;
    }

    AutomationManagerPlan.Step step() {
        if (row == plan.size()) return null;
        AutomationManagerPlan.Step group = group();
        return group == null ? plan.get(row) : group.children.get(child);
    }

    int position() { return row + 1; }
    int childPosition() { return child + 1; }
    boolean retrying() { return group() == null ? retryingRow : retryingChild; }

    Outcome result() {
        if (failed > 0) return Outcome.FAILED;
        if (partial > 0) return Outcome.PARTIAL;
        return completed > 0 ? Outcome.COMPLETE : Outcome.SKIPPED;
    }

    void finish(Outcome outcome, String detail, boolean retrySafe) {
        AutomationManagerPlan.Step step = step();
        if (step == null) return;
        inFlight = false;
        if (detail != null && !detail.isEmpty()) reason = detail;
        boolean inSet = group() != null;
        if (retrySafe && !retrying() && (outcome == Outcome.TIMED_OUT || outcome == Outcome.FAILED)) {
            if (inSet) retryChildren |= 1L << child;
            else retryRows |= 1L << row;
        } else {
            switch (outcome) {
                case COMPLETE: completed++; break;
                case PARTIAL: partial++; failureReason = reason; break;
                case SKIPPED: skipped++; break;
                case TIMED_OUT:
                case FAILED: failed++; failureReason = reason; break;
            }
            if (step.runOnce) {
                if (inSet) onceChildren |= 1L << child;
                else onceRows |= 1L << row;
            }
        }
        if (inSet) nextChild();
        else nextRow();
        select();
    }

    private void nextRow() {
        row = retryingRow ? plan.size() : row + 1;
        retryingRow = false;
    }

    private void nextChild() {
        child = retryingChild ? group().children.size() : child + 1;
        retryingChild = false;
    }

    private void select() {
        if (plan.isEmpty()) return;
        while (true) {
            if (row == plan.size()) {
                if (retryRows != 0) {
                    row = Long.numberOfTrailingZeros(retryRows);
                    retryRows &= ~(1L << row);
                    retryingRow = true;
                } else {
                    // Avoid repeating an empty or unsuccessful pass indefinitely.
                    if (completed == passCompleted || failed != 0 || partial != 0
                            || (cycles != 0 && planPass >= cycles)) return;
                    planPass++;
                    passCompleted = completed;
                    row = 0;
                }
            }
            if ((onceRows & (1L << row)) != 0) {
                nextRow();
                continue;
            }
            AutomationManagerPlan.Step group = group();
            if (group == null) return;
            // Each Set is exhausted in the first full-plan pass of the visit.
            if (planPass > 1) {
                nextRow();
                continue;
            }
            int size = group.children.size();
            while (child < size && (onceChildren & (1L << child)) != 0) nextChild();
            if (child < size) return;
            if (retryChildren != 0) {
                child = Long.numberOfTrailingZeros(retryChildren);
                retryChildren &= ~(1L << child);
                retryingChild = true;
                return;
            }
            child = 0;
            if (setPass < group.count && onceChildren != (1L << size) - 1) {
                setPass++;
                continue;
            }
            onceChildren = 0;
            setPass = 1;
            nextRow();
        }
    }

    void write(Properties out) {
        out.setProperty("position", row + "," + child + "," + planPass + "," + setPass);
        out.setProperty("counts", completed + "," + partial + "," + skipped + "," + failed + "," + passCompleted);
        out.setProperty("once", onceRows + "," + onceChildren);
        out.setProperty("retry", retryRows + "," + retryChildren);
        out.setProperty("retryingRow", Boolean.toString(retryingRow));
        out.setProperty("retryingChild", Boolean.toString(retryingChild));
        out.setProperty("inFlight", Boolean.toString(inFlight));
        out.setProperty("reason", reason);
        out.setProperty("failureReason", failureReason);
    }

    static AutomationManagerVisit restore(List<AutomationManagerPlan.Step> plan, int cycles, Properties in) {
        AutomationManagerVisit visit = new AutomationManagerVisit(plan, cycles);
        String[] position = in.getProperty("position", "").split(",", -1);
        String[] counts = in.getProperty("counts", "").split(",", -1);
        String[] once = in.getProperty("once", "").split(",", -1);
        String[] retry = in.getProperty("retry", "").split(",", -1);
        if (position.length != 4 || counts.length != 5 || once.length != 2 || retry.length != 2)
            throw new IllegalArgumentException("Incomplete activity checkpoint");
        visit.row = bounded(position[0], 0, plan.size());
        visit.planPass = bounded(position[2], 1, cycles == 0 ? Integer.MAX_VALUE : cycles);
        AutomationManagerPlan.Step group = visit.group();
        int size = group == null ? 0 : group.children.size();
        visit.child = bounded(position[1], 0, Math.max(0, size - 1));
        visit.setPass = bounded(position[3], 1, group == null ? 1 : group.count);
        visit.completed = bounded(counts[0], 0, Integer.MAX_VALUE);
        visit.partial = bounded(counts[1], 0, Integer.MAX_VALUE);
        visit.skipped = bounded(counts[2], 0, Integer.MAX_VALUE);
        visit.failed = bounded(counts[3], 0, Integer.MAX_VALUE);
        visit.passCompleted = bounded(counts[4], 0, visit.completed);
        visit.onceRows = mask(once[0], plan.size());
        visit.onceChildren = mask(once[1], size);
        visit.retryRows = mask(retry[0], plan.size());
        visit.retryChildren = mask(retry[1], size);
        visit.retryingRow = Boolean.parseBoolean(in.getProperty("retryingRow"));
        visit.retryingChild = Boolean.parseBoolean(in.getProperty("retryingChild"));
        visit.inFlight = Boolean.parseBoolean(in.getProperty("inFlight"));
        if (visit.row == plan.size() && (visit.retryingRow || visit.inFlight)
                || group != null && (visit.planPass != 1 || visit.retryingRow)
                || group == null && visit.retryingChild)
            throw new IllegalArgumentException("Invalid activity checkpoint");
        visit.reason = in.getProperty("reason", "");
        visit.failureReason = in.getProperty("failureReason", "");
        return visit;
    }

    private static int bounded(String value, int min, int max) {
        int number = Integer.parseInt(value);
        if (number < min || number > max) throw new IllegalArgumentException("Invalid activity checkpoint");
        return number;
    }

    private static long mask(String value, int size) {
        long number = Long.parseLong(value);
        if (number < 0 || number >= 1L << size) throw new IllegalArgumentException("Invalid activity checkpoint");
        return number;
    }
}
