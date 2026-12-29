#include "aod_spawn_recovery.h"
#include <cassert>
int main() {
    pgr_aod::SpawnScans s;
    pgr_aod::SpawnRecovery r;
    for (int t=1000;t<21000;t+=1000) {
        s.observe(t,true,4,4);
        assert(!s.stalled.load());
    }
    s.observe(21000,true,0,0);
    auto ts=s.stalled.load();
    assert(ts==21000);
    assert(!r.update(ts,false,true,true,ts));
    assert(!r.update(ts,true,false,true,ts));
    assert(!r.update(ts,true,true,false,ts));
    assert(!r.update(ts+5001,true,true,true,ts));
    assert(r.update(ts,true,true,true,ts));
    assert(r.update(ts+9000,true,false,true,0));
    assert(!r.update(ts+10000,true,false,true,0));
    assert(!r.update(ts+59999,true,true,true,ts+59999));
    assert(r.update(ts+60000,true,true,true,ts+60000));
    assert(!r.update(ts+61000,true,false,false,0));
    s.observe(22000,true,4,3);
    assert(!s.stalled.load());
    for (int t=23000;t<=43000;t+=1000) s.observe(t,true,0,0);
    assert(s.stalled.load()==43000);
    s.observe(49000,true,0,0);
    assert(!s.stalled.load());
    s.observe(50000,false,4,4);
    assert(!s.first);
    for (int t=51000;t<=71000;t+=1000) s.observe(t,true,7,5,2);
    assert(s.stalled.load()==71000);
    s.observe(72000,true,7,5,1); // one actionable target
    assert(!s.stalled.load());
    for (int t=73000;t<=94000;t+=1000) s.observe(t,true,7,0,7);
    assert(!s.stalled.load()); // range or recent only
    s.observe(95000,true,7,6,1);
    s.observe(0,false,0,0);
    assert(!s.first && !s.last && !s.stalled.load());
}
