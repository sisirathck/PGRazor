package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Temporary per-account session snapshots for the AOD "Session gains" view.
 *
 * <p>Because PGRazor switches accounts via cold process restarts, completed accounts from an active
 * {@link AutomationManagerMultiAccount} run are mirrored into that runner's device-wide run store
 * ({@value AutomationManagerMultiAccount#PREFS}, cleared on every new Multi-Account start) so all
 * accounts from the current automation session remain visible in the Snapshot dialog. Outside a
 * Multi-Account run, snapshots stay strictly in process memory. No passwords, tokens, coordinates,
 * or raw game IDs are ever stored.
 */
final class AodSessionSnapshots {
    private AodSessionSnapshots() {}

    static final String PREFS_KEY = "sessionSnapshots";
    static final int MAX_ACCOUNTS = 32;
    static final int MAX_CATCH_DETAILS = 25;
    private static final long SAVE_INTERVAL_MS = 15_000L;

    static final class Entry {
        final String accountId;
        final String accountName;
        final String status;
        final long elapsedMs;
        final boolean hasStats;
        final long xp;
        final long dust;
        final long caught;
        final long fled;
        final long shiny;
        final long stops;
        final double km;
        final long updatedAt;
        final List<String> catches;

        Entry(String accountId, String accountName, String status, long elapsedMs,
              boolean hasStats, long xp, long dust, long caught, long fled, long shiny,
              long stops, double km, long updatedAt, List<String> catches) {
            this.accountId = accountId == null ? "" : accountId;
            this.accountName = (accountName == null || accountName.trim().isEmpty()) ? "Account" : accountName.trim();
            this.status = (status == null || status.trim().isEmpty()) ? "Running" : status.trim();
            this.elapsedMs = Math.max(0L, elapsedMs);
            this.hasStats = hasStats;
            this.xp = Math.max(0L, xp);
            this.dust = dust;
            this.caught = Math.max(0L, caught);
            this.fled = Math.max(0L, fled);
            this.shiny = Math.max(0L, shiny);
            this.stops = Math.max(0L, stops);
            this.km = Math.max(0.0, km);
            this.updatedAt = updatedAt;
            if (catches == null || catches.isEmpty()) {
                this.catches = Collections.emptyList();
            } else {
                int end = Math.min(catches.size(), MAX_CATCH_DETAILS);
                this.catches = Collections.unmodifiableList(new ArrayList<>(catches.subList(0, end)));
            }
        }

        Entry withStatus(String newStatus, long nowMs) {
            return new Entry(accountId, accountName, newStatus, elapsedMs, hasStats,
                xp, dust, caught, fled, shiny, stops, km, nowMs, catches);
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", accountId);
            o.put("name", accountName);
            o.put("status", status);
            o.put("elapsedMs", elapsedMs);
            o.put("hasStats", hasStats);
            o.put("xp", xp);
            o.put("dust", dust);
            o.put("caught", caught);
            o.put("fled", fled);
            o.put("shiny", shiny);
            o.put("stops", stops);
            o.put("km", km);
            o.put("updatedAt", updatedAt);
            if (!catches.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (String c : catches) arr.put(c);
                o.put("catches", arr);
            }
            return o;
        }

        static Entry fromJson(JSONObject o) {
            if (o == null) return null;
            String id = o.optString("id", "").trim();
            if (id.isEmpty()) return null;
            List<String> list = new ArrayList<>();
            JSONArray arr = o.optJSONArray("catches");
            if (arr != null) {
                for (int i = 0; i < arr.length() && list.size() < MAX_CATCH_DETAILS; i++) {
                    String row = arr.optString(i, "").trim();
                    if (!row.isEmpty()) list.add(row);
                }
            }
            return new Entry(
                id,
                o.optString("name", "Account"),
                o.optString("status", "Running"),
                o.optLong("elapsedMs", 0L),
                o.optBoolean("hasStats", false),
                o.optLong("xp", 0L),
                o.optLong("dust", 0L),
                o.optLong("caught", 0L),
                o.optLong("fled", 0L),
                o.optLong("shiny", 0L),
                o.optLong("stops", 0L),
                o.optDouble("km", 0.0),
                o.optLong("updatedAt", 0L),
                list
            );
        }
    }

    /** Pure-Java ordered snapshot map (testable without Android). */
    static final class Store {
        private final LinkedHashMap<String, Entry> map = new LinkedHashMap<>();

        synchronized void clear() {
            map.clear();
        }

        synchronized void put(Entry entry) {
            if (entry == null || entry.accountId.isEmpty()) return;
            if (!map.containsKey(entry.accountId) && map.size() >= MAX_ACCOUNTS) {
                String oldest = map.keySet().iterator().next();
                map.remove(oldest);
            }
            map.put(entry.accountId, entry);
        }

        synchronized void updateStatus(String accountId, String status, long nowMs) {
            if (accountId == null || accountId.isEmpty() || status == null || status.trim().isEmpty()) return;
            Entry existing = map.get(accountId);
            if (existing != null) {
                map.put(accountId, existing.withStatus(status, nowMs));
            }
        }

        synchronized Entry get(String accountId) {
            return map.get(accountId);
        }

        synchronized List<Entry> entries() {
            return new ArrayList<>(map.values());
        }

        synchronized String encode() {
            JSONArray arr = new JSONArray();
            for (Entry e : map.values()) {
                try {
                    arr.put(e.toJson());
                } catch (JSONException ignored) {}
            }
            return arr.toString();
        }

        synchronized void load(String raw) {
            map.clear();
            if (raw == null || raw.isEmpty()) return;
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length() && map.size() < MAX_ACCOUNTS; i++) {
                    Entry e = Entry.fromJson(arr.optJSONObject(i));
                    if (e != null) map.put(e.accountId, e);
                }
            } catch (JSONException ignored) {}
        }

        /** Merges stored entries with the live active account's entry (live takes precedence). */
        static List<Entry> merge(List<Entry> stored, Entry live) {
            LinkedHashMap<String, Entry> merged = new LinkedHashMap<>();
            if (stored != null) {
                for (Entry e : stored) {
                    if (e != null && !e.accountId.isEmpty()) merged.put(e.accountId, e);
                }
            }
            if (live != null && !live.accountId.isEmpty()) {
                merged.put(live.accountId, live);
            }
            return new ArrayList<>(merged.values());
        }
    }

    private static final Object LOCK = new Object();
    private static final Store MEMORY = new Store();
    private static long lastSavedAt;

    static String accountDisplayName(String accountId) {
        if (accountId == null || accountId.isEmpty()) return "Account";
        AccountProfileStore.Profile p = AccountSwitcher.profile(accountId);
        if (p != null) {
            if (p.trainer != null && !p.trainer.isEmpty()) return p.trainer;
            if (p.label != null && !p.label.isEmpty()) return p.label;
        }
        String status = AccountProfiles.status();
        if (accountId.equals(AccountProfiles.currentId()) && status != null && !status.isEmpty()
                && !status.startsWith("Waiting") && !status.startsWith("Restoring")
                && !status.startsWith("Signed out") && !status.startsWith("Account ")) {
            return status;
        }
        return "default".equals(accountId) ? "Default" : "Account";
    }

    static Entry captureCurrent(long startedAtMs, double[] baselineValues, String statusOverride, long nowMs) {
        String id = AccountProfiles.currentId();
        String name = accountDisplayName(id);
        long elapsed = startedAtMs > 0L ? Math.max(0L, nowMs - startedAtMs) : 0L;
        double[] base = baselineValues != null ? baselineValues : SessionStats.snapshotLatest();
        SessionStatsHistory.Change change = SessionStats.since(base);
        boolean hasStats = change != null;
        long xp = hasStats ? Math.max(0L, Math.round(change.get(SessionStatsHistory.XP))) : 0L;
        long dust = hasStats ? Math.round(change.get(SessionStatsHistory.DUST)) : 0L;
        long statsCaught = hasStats ? Math.max(0L, Math.round(change.get(SessionStatsHistory.CAUGHT))) : 0L;
        long stops = hasStats ? Math.max(0L, Math.round(change.get(SessionStatsHistory.STOPS))) : 0L;
        double km = hasStats ? Math.max(0.0, change.get(SessionStatsHistory.KM)) : 0.0;

        AodCatches.Snapshot rows = new AodCatches.Snapshot(Control.aodCatches);
        long caught = Math.max(rows.caught, statsCaught);
        long fled = rows.escaped.length;
        long shiny = 0L;
        for (AodCatches.Notice n : rows.kept) {
            if (n.shiny) shiny++;
        }
        Context app = Control.application();
        JSONObject names = app == null ? null : PokemonSpeciesDialog.readNames(app);
        List<String> details = new ArrayList<>();
        for (int i = 0; i < rows.kept.length && details.size() < MAX_CATCH_DETAILS; i++) {
            AodCatches.Notice n = rows.kept[i];
            StringBuilder line = new StringBuilder(n.name(names));
            if (n.sum >= 0) {
                line.append(" · ").append(n.percent()).append(" IV");
            }
            if (n.cp > 0) {
                line.append(" (CP ").append(n.cp).append(")");
            }
            details.add(line.toString());
        }

        String status = statusOverride;
        if (status == null || status.isEmpty()) {
            status = AutomationManager.active() ? "Running"
                : (Control.screenBlankActive() ? "AMOLED active" : "Active");
        }
        return new Entry(id, name, status, elapsed, hasStats, xp, dust, caught, fled, shiny, stops, km, nowMs, details);
    }

    /** Records the current account's snapshot in memory, and mirrors to the run store during Multi-Account runs. */
    static void recordLive(Entry live, boolean forcePersist) {
        if (live == null || live.accountId.isEmpty()) return;
        synchronized (LOCK) {
            MEMORY.put(live);
            if (!AutomationManagerMultiAccount.running()) return;
            long now = System.currentTimeMillis();
            if (!forcePersist && now - lastSavedAt < SAVE_INTERVAL_MS) return;
            SharedPreferences p = AccountSwitcher.runStore(AutomationManagerMultiAccount.PREFS);
            if (p == null) return;
            Store persisted = new Store();
            persisted.load(p.getString(PREFS_KEY, ""));
            persisted.put(live);
            p.edit().putString(PREFS_KEY, persisted.encode()).apply();
            lastSavedAt = now;
        }
    }

    /** Flushes the active account's snapshot (with an optional final outcome) into the Multi-Account run store. */
    static void flushForMultiAccount(String accountId, String outcomeStatus) {
        if (!AutomationManagerMultiAccount.running()) return;
        long now = System.currentTimeMillis();
        AutomationManager.DashboardSession session = AutomationManager.dashboardSession();
        long startedAt = session != null && session.account.equals(AccountProfiles.currentId()) ? session.started : 0L;
        double[] baseline = session != null && session.account.equals(AccountProfiles.currentId()) ? session.baseline : null;
        synchronized (LOCK) {
            SharedPreferences p = AccountSwitcher.runStore(AutomationManagerMultiAccount.PREFS);
            if (p == null) return;
            Store persisted = new Store();
            persisted.load(p.getString(PREFS_KEY, ""));
            if (accountId != null && accountId.equals(AccountProfiles.currentId())) {
                Entry live = captureCurrent(startedAt, baseline, outcomeStatus, now);
                MEMORY.put(live);
                persisted.put(live);
            } else if (accountId != null && !accountId.isEmpty() && outcomeStatus != null) {
                Entry mem = MEMORY.get(accountId);
                if (mem != null) {
                    Entry updated = mem.withStatus(outcomeStatus, now);
                    MEMORY.put(updated);
                    persisted.put(updated);
                } else {
                    persisted.updateStatus(accountId, outcomeStatus, now);
                }
            }
            p.edit().putString(PREFS_KEY, persisted.encode()).commit();
            lastSavedAt = now;
        }
    }

    /** Clears temporary snapshots when a new Multi-Account run starts. */
    static void clearRunStore() {
        synchronized (LOCK) {
            MEMORY.clear();
            lastSavedAt = 0L;
            SharedPreferences p = AccountSwitcher.runStore(AutomationManagerMultiAccount.PREFS);
            if (p != null) p.edit().remove(PREFS_KEY).commit();
        }
    }

    /** Returns all accounts recorded for this session, with the live active account up to date. */
    static List<Entry> list(Entry currentLive) {
        synchronized (LOCK) {
            List<Entry> base = new ArrayList<>();
            SharedPreferences p = AccountSwitcher.runStore(AutomationManagerMultiAccount.PREFS);
            if (p != null) {
                Store persisted = new Store();
                persisted.load(p.getString(PREFS_KEY, ""));
                base.addAll(persisted.entries());
            }
            for (Entry e : MEMORY.entries()) {
                boolean replaced = false;
                for (int i = 0; i < base.size(); i++) {
                    if (base.get(i).accountId.equals(e.accountId)) {
                        base.set(i, e);
                        replaced = true;
                        break;
                    }
                }
                if (!replaced) base.add(e);
            }
            return Store.merge(base, currentLive);
        }
    }

    static String formatElapsed(long elapsedMs) {
        long totalSec = Math.max(0L, elapsedMs) / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m " + s + "s";
        return s + "s";
    }

    static String formatStatsSummary(Entry e) {
        String elapsed = formatElapsed(e.elapsedMs);
        if (!e.hasStats) {
            return String.format(Locale.US, "Elapsed %s  ·  Caught %,d  ·  Waiting for stats", elapsed, e.caught);
        }
        return String.format(Locale.US,
            "+%,d XP  ·  +%,d Stardust  ·  %s\nCaught %,d (Fled %,d%s)  ·  %,d stops  ·  %.1f km",
            e.xp, e.dust, elapsed, e.caught, e.fled,
            e.shiny > 0 ? String.format(Locale.US, ", ★ %,d", e.shiny) : "",
            e.stops, e.km);
    }
}
