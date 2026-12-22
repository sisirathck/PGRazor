#pragma once
extern "C" void pgr_caught_encounter(unsigned long long encounter) __attribute__((weak));
// Same owner-thread reporting path as catch records. Optional in controller-only tests.
extern "C" void pgr_fled_record(void *target, unsigned long long encounter, int species) __attribute__((weak));
