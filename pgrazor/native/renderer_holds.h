#pragma once
#include <cstdint>
#include <unordered_map>

// One owner per renderer. A completed scan releases absent objects, including
// pooled objects that still exist and need their original enabled state back.
struct RendererHolds {
 struct Entry {uintptr_t root;uint64_t seen;};
 std::unordered_map<void*,Entry> off;
 uint64_t pass=0;
 void begin(){++pass;}
 template<class Enabled,class Pin,class Disable>
 void hide(void *r,Enabled enabled,Pin pin,Disable disable){
  auto it=off.find(r);
  if(it!=off.end())it->second.seen=pass;
  if(!enabled(r))return; // Never take ownership of a game-disabled renderer.
  if(it==off.end())off.emplace(r,Entry{pin(r),pass});
  disable(r);
 }
 template<class Resolve,class Restore,class Free>
 int sweep(bool dead_only,Resolve resolve,Restore restore,Free release){
  int shown=0;
  for(auto it=off.begin();it!=off.end();){
   const auto entry=it->second;
   if(!dead_only&&entry.seen==pass){++it;continue;}
   if(void *r=resolve(entry.root)){
    if(dead_only){++it;continue;}
    restore(r);++shown;
   }
   release(entry.root);it=off.erase(it);
  }
  return shown;
 }
};

// Check the camera every graphics pass. If only secondary cameras might draw,
// run the expensive fallback scan once per six seconds behind the overlay.
struct RendererScanClock {
 uint64_t next=0;
 bool due(uint64_t now,bool hidden_main,bool fully_masked){
  if(fully_masked){next=0;return false;}
  if(!hidden_main){next=0;return true;}
  if(now<next)return false;
  next=now+6000;
  return true;
 }
};
