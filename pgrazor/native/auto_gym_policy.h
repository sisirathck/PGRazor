#pragma once
// Auto Gym decisions that need no game: the session command Java sends on transport string slot 12,
// which loaded gyms can be battled or filled, which one to go to next, how long a gym is skipped after a
// failure, and when a session ends. auto_gym.cpp owns the game work.
#include "gym_repeat_policy.h"
#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <map>
#include <string>
#include <vector>

namespace pgr_auto_gym {

// "A1|token|enabled|walk|radiusM|cooldownMs|maxGyms|deploy[|targetDefenders|maxRunMinutes[|maxPlaceDefenders|skipOnCoinCap|freeNeutralOnly]]"
//  enabled 0 stops after the current action; walk 0 teleports; radiusM is the locked area around the
//  anchor (the player's position when the session started); maxGyms 0 runs uncapped in Priority 1 (up to
//  maxPlaceDefenders); deploy 1 places defenders (through gym_runtime.cpp's Gym automation, which Java
//  turns on for the session). Optional trailing fields default to targetDefenders=5, maxRunMinutes=12,
//  maxPlaceDefenders=20, skipOnCoinCap=0, freeNeutralOnly=0.
struct Command {
    uint64_t token = 0;
    bool running = false;
    bool walk = false;
    int64_t radius_m = 10000;
    int64_t cooldown_ms = 0;
    int max_gyms = 0;
    bool deploy = true;
    int target_defenders = 5;
    int max_run_minutes = 12;
    int max_place_defenders = 20;
    bool skip_on_coin_cap = false;
    bool free_neutral_only = false;
};

constexpr int kDailyCoinCap = 50;
constexpr int kMaxActiveDefenders = 20;
constexpr int kDefaultTargetDefenders = 5;
constexpr int kDefaultMaxRunMinutes = 12;
constexpr int kDefaultMaxPlaceDefenders = 20;

inline bool parse_u64(const char* s, size_t n, uint64_t limit, uint64_t& out) {
    if (n == 0 || n > 19) return false;
    uint64_t v = 0;
    for (size_t i = 0; i < n; ++i) {
        if (s[i] < '0' || s[i] > '9') return false;
        v = v * 10 + static_cast<uint64_t>(s[i] - '0');
    }
    if (v > limit) return false;
    out = v;
    return true;
}

inline bool parse_command(const char* data, size_t size, Command& out) {
    if (!data || size < 18 || size > 180 || data[0] != 'A' || data[1] != '1' || data[2] != '|') return false;
    static const uint64_t limits[12] = {
        static_cast<uint64_t>(INT64_MAX), 1, 1, 10000, 7200000, 1000, 1, 20, 60, 20, 1, 1
    };
    uint64_t v[12]{};
    size_t field = 0, start = 3;
    for (size_t i = 3; i <= size; ++i) {
        if (i < size && data[i] != '|') continue;
        if (field >= 12 || !parse_u64(data + start, i - start, limits[field], v[field])) return false;
        ++field;
        start = i + 1;
    }
    if ((field != 7 && field != 9 && field != 12) || v[0] == 0 || v[3] < 100) return false;
    if (field >= 9 && (v[7] < 1 || v[8] < 1)) return false;
    if (field == 12 && v[9] < 1) return false;
    Command c;
    c.token = v[0];
    c.running = v[1] == 1;
    c.walk = v[2] == 1;
    c.radius_m = static_cast<int64_t>(v[3]);
    c.cooldown_ms = static_cast<int64_t>(v[4]);
    c.max_gyms = static_cast<int>(v[5]);
    c.deploy = v[6] == 1;
    c.target_defenders = field >= 9 ? static_cast<int>(v[7]) : kDefaultTargetDefenders;
    c.max_run_minutes = field >= 9 ? static_cast<int>(v[8]) : kDefaultMaxRunMinutes;
    c.max_place_defenders = field == 12 ? static_cast<int>(v[9]) : kDefaultMaxPlaceDefenders;
    c.skip_on_coin_cap = field == 12 && v[10] == 1;
    c.free_neutral_only = field == 12 && v[11] == 1;
    if (c.free_neutral_only) c.deploy = true;
    out = c;
    return true;
}

// Starter / eligibility gate: trainer level < 5 or team UNSET blocks Auto Gym.
inline const char* starter_gate_reason(int trainer_level, bool team_unset) {
    if (trainer_level > 0 && trainer_level < 5) return "Skipped: Trainer level below 5";
    if (team_unset) return "Skipped: Team not set";
    return nullptr;
}

// Coin cap formula: expected_coins = SUM(FLOOR(d.minutes_defended / 10)),
// coin_cap_reached = (earned_coins_today + expected_coins) >= 50.
inline int expected_coins_from_minutes(const std::vector<int64_t>& minutes_defended) {
    int total = 0;
    for (int64_t m : minutes_defended) {
        if (m >= 10) total += static_cast<int>(std::min<int64_t>(kDailyCoinCap, m / 10));
        if (total >= kDailyCoinCap) return kDailyCoinCap;
    }
    return total;
}

// Live projection between Today refreshes: exact second ages plus elapsed milliseconds.
inline int expected_coins_at(const std::vector<int64_t>& ages_seconds, int64_t elapsed_ms) {
    const int64_t elapsed_sec = elapsed_ms > 0 ? elapsed_ms / 1000 : 0;
    int total = 0;
    for (int64_t age : ages_seconds) {
        if (age < 0) continue;
        const int64_t live = age + elapsed_sec;
        if (live >= 600) total += static_cast<int>(std::min<int64_t>(kDailyCoinCap, live / 600));
        if (total >= kDailyCoinCap) return kDailyCoinCap;
    }
    return total;
}

inline bool coin_cap_reached(int earned_coins_today, int expected_coins) {
    if (earned_coins_today < 0) return false;
    const int exp = expected_coins > 0 ? expected_coins : 0;
    return (earned_coins_today + exp) >= kDailyCoinCap;
}

inline bool earned_coin_cap_reached(int earned_coins_today) {
    return earned_coins_today >= kDailyCoinCap;
}

// Conservative Pokemon GO distance-based teleport cooldown estimate (milliseconds).
inline int64_t estimate_cooldown_ms(double meters) {
    const double km = meters / 1000.0;
    if (km <= 1.0) return 30000;
    if (km <= 2.0) return 60000;
    if (km <= 5.0) return 120000;
    if (km <= 10.0) return 360000;
    if (km <= 20.0) return 660000;
    return 1800000;
}

// Enemy gym scoring metrics from GetGymDetailsFromServer (or fallback estimate from slots).
struct EnemyScore {
    bool scouted = false;
    int battles_needed = 18;   // SUM(CEIL(motivation * 3)), max 6 * 3 = 18
    int total_current_cp = 0;  // SUM(defender cp_now)
    int defender_count = 6;
};

inline int battles_for_motivation(double motivation) {
    if (!std::isfinite(motivation) || motivation <= 0.0) return 1;
    const double clamped = std::min(1.0, motivation);
    return std::max(1, std::min(3, static_cast<int>(std::ceil(clamped * 3.0 - 1e-9))));
}

inline EnemyScore score_from_defenders(const std::vector<std::pair<double, int>>& motivation_and_cp) {
    EnemyScore s;
    s.scouted = true;
    s.battles_needed = 0;
    s.total_current_cp = 0;
    s.defender_count = static_cast<int>(motivation_and_cp.size());
    for (const auto& entry : motivation_and_cp) {
        s.battles_needed += battles_for_motivation(entry.first);
        s.total_current_cp += std::max(0, entry.second);
    }
    if (s.battles_needed == 0) s.battles_needed = 1;
    return s;
}

// Remote heal / Golden Razz detection: motivation increased materially or defender count grew.
struct BattleBaseline {
    bool valid = false;
    int defender_count = 0;
    std::map<uint64_t, double> motivations;
};

inline bool remote_heal_detected(const BattleBaseline& before, int count_now,
                                 const std::map<uint64_t, double>& motivations_now) {
    if (!before.valid) return false;
    if (count_now > before.defender_count) return true;
    for (const auto& entry : motivations_now) {
        auto it = before.motivations.find(entry.first);
        if (it != before.motivations.end() && entry.second > it->second + 0.02) return true;
    }
    return false;
}

inline bool valid_coordinates(double lat, double lon);
// Offset a coordinate by (north_m, east_m) meters using local equirectangular approximation.
struct Waypoint {
    double lat = 0.0;
    double lon = 0.0;
};

inline Waypoint offset_waypoint(double lat, double lon, double north_m, double east_m) {
    constexpr double kEarth = 6371000.0;
    constexpr double kPi = 3.14159265358979323846;
    const double dlat = (north_m / kEarth) * (180.0 / kPi);
    const double cos_lat = std::max(0.05, std::cos(lat * kPi / 180.0));
    const double dlon = (east_m / (kEarth * cos_lat)) * (180.0 / kPi);
    return {lat + dlat, lon + dlon};
}

// Concentric ring sweep covering [0, radius_m] so Pokemon GO loads MapGym tiles beyond its ~1 km bubble.
// Teleporting to inspect a tile without acting does not trigger cooldown.
inline std::vector<Waypoint> generate_sweep_waypoints(double anchor_lat, double anchor_lon, int64_t radius_m) {
    std::vector<Waypoint> pts;
    if (!valid_coordinates(anchor_lat, anchor_lon)) return pts;
    pts.push_back({anchor_lat, anchor_lon});
    if (radius_m <= 1000) return pts;

    constexpr double kPi = 3.14159265358979323846;
    // Choose ring spacing so even a 10 km sweep stays compact (~45-61 waypoints, ~2-2.5 min total).
    const double ring_step_m = radius_m >= 6000 ? 2000.0 : 1200.0;
    const double max_r = static_cast<double>(radius_m) - 300.0;
    for (double r = ring_step_m; r <= max_r; r += ring_step_m) {
        const double circ = 2.0 * kPi * r;
        int count = static_cast<int>(std::round(circ / 2500.0));
        count = std::max(6, std::min(16, count));
        for (int i = 0; i < count; ++i) {
            const double angle = (2.0 * kPi * i) / count;
            pts.push_back(offset_waypoint(anchor_lat, anchor_lon, r * std::cos(angle), r * std::sin(angle)));
        }
    }
    // Include an outer rim ring near radius_m if there is an uncovered outer gap > 900 m.
    const double last_r = std::floor(max_r / ring_step_m) * ring_step_m;
    if (max_r - last_r > 900.0 && max_r >= ring_step_m) {
        const int count = 16;
        for (int i = 0; i < count; ++i) {
            const double angle = (2.0 * kPi * i) / count;
            pts.push_back(offset_waypoint(anchor_lat, anchor_lon, max_r * std::cos(angle), max_r * std::sin(angle)));
        }
    }
    return pts;
}

inline bool valid_coordinates(double lat, double lon) {
    return std::isfinite(lat) && std::isfinite(lon) && std::fabs(lat) <= 90.0 && std::fabs(lon) <= 180.0 &&
           !(lat == 0.0 && lon == 0.0);
}

inline double distance_m(double lat1, double lon1, double lat2, double lon2) {
    constexpr double kEarth = 6371000.0, kRad = 3.14159265358979323846 / 180.0;
    const double dlat = (lat2 - lat1) * kRad, dlon = (lon2 - lon1) * kRad;
    const double a = std::sin(dlat / 2) * std::sin(dlat / 2) +
                     std::cos(lat1 * kRad) * std::cos(lat2 * kRad) * std::sin(dlon / 2) * std::sin(dlon / 2);
    return 2 * kEarth * std::atan2(std::sqrt(a), std::sqrt(1 - a));
}

// A loaded gym as the map shows it (MapGym and its PokemonFortProto). Times are server wall clock.
struct Gym {
    std::string fort_id;
    double lat = 0.0, lon = 0.0;
    bool enabled = true;
    bool battle_disabled = false;     // GymDisplay.DisableGymBattle
    bool friendly = false;            // MapGym.IsFriendly: the player's team
    bool neutral = false;             // MapGym.IsNeutral: no team, no defenders
    int slots = -1;                   // GymDisplay.SlotsAvailable; -1 unknown
    int64_t deploy_lockout_end_ms = 0, same_team_lockout_end_ms = 0;
    int64_t raid_battle_ms = 0, raid_end_ms = 0;  // RaidInfo; 0 without a raid
    bool defending = false;           // one of the player's Pokémon already defends it
};

enum class Kind { Skip, Battle, Deploy };

// An egg that hatches this soon is not worth travelling to: the boss would take the gym mid battle.
constexpr int64_t kEggSoonMs = 120000;

// A raid boss holds the gym (the egg has hatched and the raid has not ended): it cannot be battled.
inline bool raid_boss_active(int64_t battle_ms, int64_t end_ms, int64_t wall_ms) {
    return battle_ms > 0 && battle_ms <= wall_ms && wall_ms < end_ms;
}
inline bool raid_boss_active(const Gym& g, int64_t wall_ms) { return raid_boss_active(g.raid_battle_ms, g.raid_end_ms, wall_ms); }
inline bool egg_hatches_soon(const Gym& g, int64_t wall_ms) {
    return g.raid_battle_ms > wall_ms && g.raid_end_ms > wall_ms && g.raid_battle_ms - wall_ms < kEggSoonMs;
}

// Battle: another team's gym (it has defenders), enabled, battles allowed, no raid boss (an egg is fine).
// Deploy: the player's team's gym with a free slot, or a neutral gym, with no defender of the player's and
// no deployment lockout. Everything else is skipped.
inline Kind classify(const Gym& g, int64_t wall_ms, bool deploy) {
    if (!g.enabled || g.fort_id.empty() || raid_boss_active(g, wall_ms)) return Kind::Skip;
    if (!g.friendly && !g.neutral) {
        if (g.battle_disabled || egg_hatches_soon(g, wall_ms)) return Kind::Skip;
        return Kind::Battle;
    }
    if (!deploy || g.defending) return Kind::Skip;
    if (g.deploy_lockout_end_ms > wall_ms || g.same_team_lockout_end_ms > wall_ms) return Kind::Skip;
    if (g.neutral) return Kind::Deploy;
    return g.slots >= 1 && g.slots <= 6 ? Kind::Deploy : Kind::Skip;
}

// Defenders an enemy gym has, from its free slots (6 when unknown).
inline int defenders_of(const Gym& g) { return g.slots >= 0 && g.slots <= 5 ? 6 - g.slots : 6; }
// Each defender to beat counts as this much extra walking, so a weak gym a little farther away wins
// over a full one next door.
constexpr double kDefenderCostM = 100.0;

// Actionable, not-quarantined gym within the radius of the anchor.
// Priority 1 (free slots: neutral or friendly vacant, raid_active == false) picks the nearest candidate
// from current coordinates to minimize teleport cooldown.
// Priority 2 (enemy gyms, raid_active == false) sorts by:
//   total_battles_needed ASC, total_current_cp ASC, distance ASC.
inline int select_p1_free_slot(const std::vector<Gym>& gyms, double lat, double lon, const Command& cmd,
                               const std::map<std::string, int64_t>& quarantine, int64_t now_ms, int64_t wall_ms,
                               double anchor_lat, double anchor_lon, bool deploy, int64_t remaining_budget_ms = -1) {
    if (!cmd.deploy || !deploy) return -1;
    int best = -1;
    double best_d = 0.0;
    for (size_t i = 0; i < gyms.size(); ++i) {
        const Gym& g = gyms[i];
        if (!valid_coordinates(g.lat, g.lon)) continue;
        if (distance_m(anchor_lat, anchor_lon, g.lat, g.lon) > double(cmd.radius_m)) continue;
        auto q = quarantine.find(g.fort_id);
        if (q != quarantine.end() && q->second > now_ms) continue;
        if (classify(g, wall_ms, true) != Kind::Deploy) continue;
        const double d = distance_m(lat, lon, g.lat, g.lon);
        if (!cmd.walk && remaining_budget_ms >= 0 && d > 80.0 && estimate_cooldown_ms(d) > remaining_budget_ms) continue;
        if (best < 0 || d < best_d) {
            best = static_cast<int>(i);
            best_d = d;
        }
    }
    return best;
}

inline int select_p2_enemy(const std::vector<Gym>& gyms, double lat, double lon, const Command& cmd,
                           const std::map<std::string, int64_t>& quarantine, int64_t now_ms, int64_t wall_ms,
                           double anchor_lat, double anchor_lon,
                           const std::map<std::string, EnemyScore>* scores = nullptr,
                           int64_t remaining_budget_ms = -1) {
    int best = -1;
    int best_battles = 0;
    int best_cp = 0;
    double best_d = 0.0;
    for (size_t i = 0; i < gyms.size(); ++i) {
        const Gym& g = gyms[i];
        if (!valid_coordinates(g.lat, g.lon)) continue;
        if (distance_m(anchor_lat, anchor_lon, g.lat, g.lon) > double(cmd.radius_m)) continue;
        auto q = quarantine.find(g.fort_id);
        if (q != quarantine.end() && q->second > now_ms) continue;
        if (classify(g, wall_ms, false) != Kind::Battle) continue;
        const double d = distance_m(lat, lon, g.lat, g.lon);
        if (!cmd.walk && remaining_budget_ms >= 0 && d > 80.0 && estimate_cooldown_ms(d) > remaining_budget_ms) continue;
        int battles = defenders_of(g) * 3;
        int cp = defenders_of(g) * 3000;
        if (scores) {
            auto it = scores->find(g.fort_id);
            if (it != scores->end() && it->second.scouted) {
                battles = it->second.battles_needed;
                cp = it->second.total_current_cp;
            }
        }
        const bool better = best < 0
            || battles < best_battles
            || (battles == best_battles && cp < best_cp)
            || (battles == best_battles && cp == best_cp && d < best_d);
        if (better) {
            best = static_cast<int>(i);
            best_battles = battles;
            best_cp = cp;
            best_d = d;
        }
    }
    return best;
}

// Legacy combined helper: always prefers P1 free slots before P2 battles.
inline int select_target(const std::vector<Gym>& gyms, double lat, double lon, const Command& cmd,
                         const std::map<std::string, int64_t>& quarantine, int64_t now_ms, int64_t wall_ms,
                         double anchor_lat, double anchor_lon, bool deploy, Kind* kind_out = nullptr) {
    const int p1 = select_p1_free_slot(gyms, lat, lon, cmd, quarantine, now_ms, wall_ms, anchor_lat, anchor_lon, deploy);
    if (p1 >= 0) {
        if (kind_out) *kind_out = Kind::Deploy;
        return p1;
    }
    const int p2 = select_p2_enemy(gyms, lat, lon, cmd, quarantine, now_ms, wall_ms, anchor_lat, anchor_lon);
    if (p2 >= 0) {
        if (kind_out) *kind_out = Kind::Battle;
        return p2;
    }
    if (kind_out) *kind_out = Kind::Skip;
    return -1;
}

// How long a gym is skipped after each kind of failure (boot clock).
constexpr int64_t kFailSkipMs = 600000;            // would not open, a press did nothing, could not reach it
constexpr int64_t kDeployDeclinedSkipMs = 1800000; // the defender was refused or never placed
constexpr int64_t kRaidSkipMaxMs = 1800000;        // a raid boss took it: until the raid ends, at most this
constexpr int64_t kRaidSkipMinMs = 60000;
inline int64_t raid_skip_ms(int64_t raid_end_ms, int64_t wall_ms) {
    if (raid_end_ms <= wall_ms) return kRaidSkipMaxMs;
    return std::max(kRaidSkipMinMs, std::min(kRaidSkipMaxMs, raid_end_ms - wall_ms));
}

// Session counters and when they end the session.
struct Tally {
    int defeated = 0, deployed = 0, losses_in_row = 0;
};
constexpr int kMaxLossesInRow = 3;
enum class End { None, Done, Losses };
inline void on_defeated(Tally& t) { ++t.defeated; t.losses_in_row = 0; }
inline void on_loss(Tally& t) { ++t.losses_in_row; }
// A round won (a defender beaten, the gym not yet down) also breaks a losing streak.
inline void on_round_won(Tally& t) { t.losses_in_row = 0; }
inline End end_rule(const Command& c, const Tally& t) {
    if (t.losses_in_row >= kMaxLossesInRow) return End::Losses;
    if (c.max_gyms > 0 && t.defeated >= c.max_gyms) return End::Done;
    return End::None;
}

// What a finished "Battle until defeated" session (gym_repeat.cpp) means for the gym it fought.
enum class Round { Running, Defeated, Raid, Loss, Other };
inline Round round_from_repeat_end(int end_reason) {
    switch (end_reason) {
        case pgr_gym_repeat::END_NONE: return Round::Running;
        case pgr_gym_repeat::END_DEFEATED: return Round::Defeated;
        case pgr_gym_repeat::END_RAID: return Round::Raid;
        case pgr_gym_repeat::END_LOSS: return Round::Loss;
        // The battle closed with no result (the defeat screen can lead straight back to the map): the
        // round was not finished, which counts as a lost round.
        case pgr_gym_repeat::END_MANUAL_CANCEL: return Round::Loss;
        default: return Round::Other;
    }
}

}  // namespace pgr_auto_gym
