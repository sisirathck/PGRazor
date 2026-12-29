#include "renderer_holds.h"
#undef NDEBUG
#include <cassert>
#include <cstdio>

struct Object {bool enabled=true,alive=true;};

int main(){
 RendererHolds holds;
 int pins=0,writes=0,restored=0;
 auto hide=[&](Object &obj){
  holds.hide(&obj,[](void *p){return static_cast<Object*>(p)->enabled;},
   [&](void *p){++pins;return reinterpret_cast<uintptr_t>(p);},
   [&](void *p){++writes;static_cast<Object*>(p)->enabled=false;});
 };
 auto sweep=[&](bool dead_only=false){
  return holds.sweep(dead_only,[](uintptr_t root)->void*{
   auto *o=reinterpret_cast<Object*>(root);return o->alive?o:nullptr;},
   [&](void *p){++restored;static_cast<Object*>(p)->enabled=true;},
   [&](uintptr_t){--pins;});
 };
 Object disabled{false},pool[2][100];
 for(int i=0;i<300;++i){
  holds.begin();hide(disabled);
  for(auto &o:pool[i%2]){hide(o);hide(o);}
  assert(sweep()==(i?100:0));
  assert(pins==100&&holds.off.size()==100&&!disabled.enabled);
 }
 assert(writes==30000&&restored==29900);
 pool[1][0].alive=false;
 assert(sweep(true)==0&&pins==99);
 pool[1][1].enabled=true;
 hide(pool[1][1]);
 assert(writes==30001&&pins==99);
 holds.begin();
 assert(sweep()==99&&pins==0&&!pool[1][0].enabled&&pool[1][1].enabled);
 RendererScanClock clock;
 int scans=0;
 for(int t=0;t<60000;t+=2000)scans+=clock.due(t,true,false);
 assert(scans==10);
 assert(clock.due(59000,false,false)); // recovery or leaving AOD
 assert(clock.due(60000,true,false));
 assert(!clock.due(61000,true,true));
 assert(clock.due(62000,true,false)); // secondary camera just became active
 std::puts("PASS 300 renderer rotations, restore, pruning and scan scheduling");
}
