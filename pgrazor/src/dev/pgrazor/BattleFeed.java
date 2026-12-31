package dev.pgrazor;

import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.Locale;
import org.json.JSONObject;

/** One live battle at a time for AOD display. Only observed events enter the log. */
final class BattleFeed {
    private static final long EXPIRE_MS = 12_000L;
    private static final long DEDUPE_MS = 950L;
    private static final long REOPEN_GUARD_MS = 1_500L;
    private static final int MAX_LOG_LINES = 4;

    private static final BattleFeed LIVE = new BattleFeed();

    private String kind = "", message = "", lastAction = "";
    private long started, seen, lastActionAt, lastEnd = -1;
    private final ArrayDeque<String> lines = new ArrayDeque<>();

    static void publish(String event, String json) {
        LIVE.accept(event, json, SystemClock.elapsedRealtime());
    }

    static Frame current() {
        return LIVE.frame(SystemClock.elapsedRealtime());
    }

    static void resetLive() {
        LIVE.reset();
    }

    static String clock(long ms) {
        long clamped = Math.max(0L, ms);
        return String.format(Locale.US, "%02d:%02d", clamped / 60_000L, (clamped / 1_000L) % 60L);
    }

    private static String mode(int id) {
        return id == 0 ? "raid" : id == 1 ? "gym" : id == 2 ? "max" : "";
    }

    private void end(long now) {
        kind = message = lastAction = "";
        lines.clear();
        lastEnd = now;
    }

    synchronized void reset() {
        end(0L);
        lastEnd = -1L;
    }

    private void note(long now, String text) {
        if (text.isEmpty() || (text.equals(lastAction) && now - lastActionAt < DEDUPE_MS)) return;
        lastAction = text;
        lastActionAt = now;
        lines.addFirst(clock(now - started) + "   " + text);
        if (lines.size() > MAX_LOG_LINES) lines.removeLast();
    }

    synchronized void accept(String event, String json, long now) {
        if (event == null || json == null || !json.startsWith("{")) return;
        boolean auto = event.equals("auto-raid") || event.equals("auto-max")
                || event.equals("auto-gym") || event.equals("auto-rocket");
        boolean scope = event.equals("battle-scope") || event.equals("rocket-scope");
        boolean action = event.equals("battle-action") || event.equals("rocket-action");
        boolean dodgeCue = event.equals("battle-dodge-cue");
        boolean ended = event.equals("battle-ended");
        boolean smart = event.equals("smart-battle");
        if (!auto && !scope && !action && !dodgeCue && !ended && !smart) return;
        try {
            JSONObject o = new JSONObject(json);
            if (smart) {
                if (kind.isEmpty() || now - seen > EXPIRE_MS) return;
                String phase = o.optString("phase");
                if ("team".equals(phase)) note(now, "Smart team selected");
                else if ("filled".equals(phase)) note(now, "Filled empty party slots");
                else if ("swapped".equals(phase)) note(now, "Swapped to best counter");
                else if ("swap-refused".equals(phase)) note(now, "Swap refused");
                return;
            }
            String type = auto ? event.substring(5)
                    : event.startsWith("rocket-") ? "rocket"
                    : mode(o.optInt("mode", -1));
            if (!type.equals("raid") && !type.equals("rocket")
                    && !type.equals("gym") && !type.equals("max")) return;
            String phase = o.optString("phase");
            if (auto && (o.has("detail") || phase.equals("diagnostic") || phase.isEmpty())) return;
            if (ended || (scope && !o.optBoolean("active")) || (auto && !phase.equals("battle"))) {
                if (type.equals(kind)) end(now);
                return;
            }
            if (action && !o.optBoolean("accepted", true)) return;
            if (!scope && !auto && kind.isEmpty() && lastEnd >= 0L && now - lastEnd < REOPEN_GUARD_MS) return;
            if (!kind.isEmpty() && !type.equals(kind) && !scope && !auto) return;
            if (!type.equals(kind) || now - seen > EXPIRE_MS) {
                end(now);
                kind = type;
                started = now;
            }
            seen = now;
            if (auto) {
                String msg = o.optString("message");
                if (!msg.isEmpty()) message = msg;
            } else if (action) {
                switch (o.optString("action")) {
                    case "quick": note(now, "You · Fast attack"); break;
                    case "charged": note(now, "You · Charged attack"); break;
                    case "shield": note(now, "You · Shield activated"); break;
                    case "dodge": note(now, "You · Dodge"); break;
                    case "max-attack": note(now, "You · Max attack"); break;
                    case "max-orb-move": note(now, "Moving toward a Max Orb"); break;
                }
            } else if (dodgeCue) {
                note(now, "Incoming attack");
            }
        } catch (org.json.JSONException ignored) {
        }
    }

    static final class Frame {
        final String title;
        final String elapsed;
        final String message;
        final String[] log;

        Frame(String title, String elapsed, String message, String[] log) {
            this.title = title;
            this.elapsed = elapsed;
            this.message = message;
            this.log = log;
        }
    }

    synchronized boolean active(long now) {
        if (!kind.isEmpty() && (now < seen || now - seen > EXPIRE_MS)) end(now);
        return !kind.isEmpty();
    }

    synchronized Frame frame(long now) {
        if (!active(now)) return null;
        String title = kind.equals("rocket") ? "TEAM GO ROCKET"
                : kind.toUpperCase(Locale.US) + " BATTLE";
        return new Frame(title, clock(now - started), message, lines.toArray(new String[0]));
    }
}
