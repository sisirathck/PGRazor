#pragma once
#include <atomic>
#include <cstdint>

namespace pgr_aod {
// Discovery owns the streak. Only publish a fresh, uninterrupted run of
// completed empty/hidden scans to the graphics owner. No object IDs or roots.
struct SpawnScans {
    uint64_t first = 0, last = 0;
    std::atomic<uint64_t> stalled{0};
    void observe(uint64_t now, bool hiddenCamera, uint32_t count, uint32_t hidden,
                 uint32_t distantOrRecent = 0) {
        // A distant or recently processed object must not mask a hidden-spawn
        // stall. Pure range/recent misses alone do not justify a refresh.
        if (!hiddenCamera || (count && !hidden) || count != hidden + distantOrRecent) {
            first = last = 0;
            stalled.store(0);
            return;
        }
        if (!first || now - last > 5000) first = now;
        last = now;
        stalled.store(now - first >= 20000 ? now : 0);
    }
};
inline SpawnScans scans;

struct SpawnRecovery {
    uint64_t until = 0, next = 0;
    bool update(uint64_t now, bool ultra, bool masked, bool clear, uint64_t stalled) {
        if (!ultra || !clear) {
            until = 0;
            return false;
        }
        if (now < until) return true;
        if (!masked || now < next || !stalled || now - stalled > 5000) return false;
        // Allow several seconds of map updates behind the overlay. Limit the
        // cost even when walking through an area with genuinely no spawns.
        until = now + 10000;
        next = now + 60000;
        return true;
    }
};
}
