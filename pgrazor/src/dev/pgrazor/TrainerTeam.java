package dev.pgrazor;

import android.os.SystemClock;

/** One account-bound check before any gym travel. Only the main thread drives transitions. */
final class TrainerTeam {
    enum Mode {
        ASK("Ask each time"), RANDOM("Random"), RED("Valor"), BLUE("Mystic"), YELLOW("Instinct"), SKIP("Skip unassigned accounts");
        final String label;
        Mode(String label) { this.label = label; }
        static Mode read(String s) {
            return read(s, ASK);
        }
        static Mode read(String s, Mode fallback) {
            if (s != null) {
                for (Mode m : values()) if (m.name().equals(s)) return m;
            }
            return fallback;
        }
        boolean team() { return this == RED || this == BLUE || this == YELLOW; }
        boolean autoJoin() { return team() || this == RANDOM; }
        Mode resolveTeam() {
            if (this != RANDOM) return this;
            Mode[] teams = {RED, BLUE, YELLOW};
            return teams[new java.util.Random().nextInt(teams.length)];
        }
    }
    enum State { CHECK, CHOOSE, JOIN, READY, SKIP, STOP }
    private static volatile TrainerTeam current;
    private static volatile String lastObservedAccount = "", lastObservedTeam = "";
    private static long sequence = System.currentTimeMillis();
    final MultiAccount.Kind kind;
    final String account, trainer;
    final Mode mode;
    final Runnable single;
    final String token = Long.toString(++sequence);
    private volatile String response = "", command;
    private long since = SystemClock.elapsedRealtime();
    private Mode choice;
    State state = State.CHECK;
    String message = "Checking team";

    static boolean required(MultiAccount.Kind kind) {
        return kind == MultiAccount.Kind.RAID || kind == MultiAccount.Kind.GYM;
    }
    static TrainerTeam begin(MultiAccount.Kind kind, Mode mode, Runnable single) {
        if (current != null) throw new IllegalStateException("Finish the current team check first.");
        if (!AccountSwitcher.ready()) throw new IllegalStateException("Wait for the signed-in trainer.");
        return current = new TrainerTeam(kind, mode, single);
    }
    private TrainerTeam(MultiAccount.Kind kind, Mode mode, Runnable single) {
        this.kind = kind;
        this.mode = single == null ? mode : Mode.ASK;
        this.single = single;
        account = AccountSwitcher.current();
        trainer = AccountSwitcher.trainer(account);
        if (trainer.isEmpty()) throw new IllegalStateException("Wait for the trainer profile.");
        command = "TM1|" + token + "|READ";
    }
    static TrainerTeam pending() { return current; }
    static void reset() {
        TrainerTeam check = current;
        if (check != null) check.release();
    }
    static String config() {
        TrainerTeam t = current;
        return t != null && t.sameAccount() && Control.automationReady() ? t.command : null;
    }
    static void publish(String detail) {
        TrainerTeam t = current;
        if (t != null && detail.startsWith(t.token + "|")) {
            String value = detail.substring(t.token.length()+1);
            t.response = value;
            if ("UNSET".equals(value) || "RED".equals(value) || "BLUE".equals(value) || "YELLOW".equals(value)) {
                lastObservedAccount = t.account;
                lastObservedTeam = value;
            }
        }
    }
    static void cacheObserved(String accountId, String team) {
        if (accountId == null || accountId.isEmpty()) return;
        if ("UNSET".equals(team) || "RED".equals(team) || "BLUE".equals(team) || "YELLOW".equals(team)) {
            lastObservedAccount = accountId;
            lastObservedTeam = team;
        }
    }
    /** Last observed team ("UNSET", "RED", "BLUE", "YELLOW") for {@code accountId}, or "" if unknown. */
    static String cachedTeam(String accountId) {
        return accountId != null && accountId.equals(lastObservedAccount) ? lastObservedTeam : "";
    }
    private boolean sameAccount() {
        return AccountSwitcher.ready() && account.equals(AccountSwitcher.current());
    }
    void choose(Mode team) {
        if (current != this || state != State.CHOOSE || !team.team()) return;
        if (!sameAccount() || !Control.automationReady()) { stop("Trainer changed or game unavailable"); return; }
        choice = team;
        state = State.JOIN;
        message = "Waiting for team confirmation";
        since = SystemClock.elapsedRealtime();
        command = "TM1|" + token + "|" + team.name();
    }
    void stop(String reason) {
        command = null;
        state = State.STOP;
        message = reason;
    }
    void release() {
        if (current != this) return;
        command = null;
        current = null;
        TrainerTeamUi.close();
    }
    void poll() {
        if (state == State.STOP) return;
        if (!sameAccount() || !Control.automationReady()) { stop("Trainer changed or game unavailable"); return; }
        String reply = response;
        if (reply.equals("ERROR") || reply.startsWith("ERROR|")) {
            stop(reply.equals("ERROR|team join declined") || reply.equals("ERROR|team join rejected")
                ? "The game declined the team choice. Check the trainer profile."
                : "Could not confirm team. Check the trainer profile.");
            return;
        }
        if (state == State.CHOOSE) return; // A player's decision has no timer.
        if (SystemClock.elapsedRealtime() - since >= 30000) {
            stop("Team check timed out. Check the trainer profile."); return;
        }
        if (state == State.CHECK && reply.equals("UNSET")) {
            if (mode == Mode.SKIP) { state = State.SKIP; message = "Skipped (no team)"; return; }
            state = State.CHOOSE;
            message = "Choose a team";
            if (mode.autoJoin()) choose(mode.resolveTeam());
            else TrainerTeamUi.ask(this);
        } else if (Mode.read(reply).team()) {
            if (state == State.JOIN && !choice.name().equals(reply)) stop("Team confirmation did not match");
            else state = State.READY;
        }
    }
    static void tickSingle() {
        TrainerTeam t = current;
        if (t == null || t.single == null) return;
        if (MultiAccount.running() || MultiAccount.otherRunning(null)) t.stop("Another automation started");
        t.poll();
        if (t.state != State.READY && t.state != State.STOP) return;
        t.release();
        if (t.state == State.STOP) { TrainerTeamUi.notice(t.message); return; }
        try { t.single.run(); }
        catch (IllegalArgumentException | IllegalStateException e) { TrainerTeamUi.notice(e.getMessage()); }
    }
}
