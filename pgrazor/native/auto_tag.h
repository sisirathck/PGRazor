#pragma once
#include <stdint.h>

struct PgrSharedMetadataOutput;
struct PgrTransferFactsOut;

// Enqueue auto-tagging for a newly caught Pokemon that was kept (not transferred).
// Runs synchronously on the Unity owner thread while `pokemon` and `gm` are caller-rooted,
// computes all desired tags without issuing RPCs, and pushes the job onto the async queue.
// Declared weak so module fixtures that do not link auto_tag.cpp skip it cleanly.
extern "C" void pgr_auto_tag_enqueue(uint64_t caught_id, void *pokemon, void *gm,
                                     const PgrTransferFactsOut *facts, uint64_t owner)
    __attribute__((weak));

// Advances the auto-tag state machine (at most one TaggingRpcService call in flight).
// Called from encounter_host.cpp on the Unity owner thread alongside pgr_auto_boost_tick.
extern "C" void pgr_auto_tag_tick(uint64_t tid, const PgrSharedMetadataOutput *metadata)
    __attribute__((weak));
