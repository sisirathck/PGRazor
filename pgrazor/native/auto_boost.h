#pragma once
#include <stdint.h>
#include <cstdio>
#include <cstring>
struct PgrSharedMetadataOutput;
// Auto inventory boosts: Lucky Egg, Star Piece, Incense, and Daily Adventure Incense.
// While the map shows, uses an enabled item whenever it is not active, stock exceeds its reserve,
// and its minimum interval has elapsed. All four use IPlayerBuffService.ActivateBuffItem.
// Settings ride transport string slot 26:
//   B1|egg|star (legacy)
//   B2|egg|eggRes|eggInt|star|starRes|starInt|inc|incRes|incInt|dai|daiInt
//   B4|item|serial|settings (AMOLED), B5|item|serial|settings (Activity Session)
// Unity owner thread only.
void pgr_auto_boost_tick(uint64_t tid,const PgrSharedMetadataOutput *metadata);
void pgr_auto_boost_stop(uint64_t tid);
// Read the live game buffs for a claim. Independent of boost settings and UI observations.
bool pgr_auto_boost_both_active(uint64_t tid,const PgrSharedMetadataOutput *metadata);

namespace pgr_auto_boost {
static constexpr int kMaxReserve = 100000;
static constexpr int kMaxIntervalMin = 1440;

// AOD can remove the WorldMap layer without leaving the gameplay map. In
// that mode require settled map controls, as with the Sniper map gate.
inline bool map_ready(bool camera_visible,bool world_hidden,int64_t menu_clear_ms){
 return world_hidden ? menu_clear_ms>=350 : camera_visible;
}

struct ItemRule {
 bool enabled=false;
 int reserve=0;       // Keep at least this many items in the bag (bag items only).
 int interval_min=0;  // Minimum minutes between activations (0 = whenever boost ends).
};

struct Config {
 bool valid=false;
 bool egg=false, star=false, incense=false, daily_incense=false;
 ItemRule rules[4];   // [0]=Lucky Egg, [1]=Star Piece, [2]=Incense, [3]=Daily Adventure Incense
};

inline bool valid_bit(int v){return v==0||v==1;}
inline bool valid_res(int v){return v>=0&&v<=kMaxReserve;}
inline bool valid_int(int v){return v>=0&&v<=kMaxIntervalMin;}

// Parses "B1|egg|star" (legacy) or
// "B2|egg|eggRes|eggInt|star|starRes|starInt|inc|incRes|incInt|dai|daiInt".
// Anything else is invalid (all off).
inline Config parse(const char *s){
 Config c;if(!s)return c;
 int end=0;
 if(s[0]=='B'&&s[1]=='1'&&s[2]=='|'){
  int e=0,st=0;
  if(std::sscanf(s,"B1|%d|%d%n",&e,&st,&end)!=2||s[end]||!valid_bit(e)||!valid_bit(st))return c;
  c.valid=true;c.egg=e==1;c.star=st==1;
  c.rules[0].enabled=c.egg;c.rules[1].enabled=c.star;
  return c;
 }
 if(s[0]=='B'&&s[1]=='2'&&s[2]=='|'){
  int e=0,er=0,ei=0,st=0,sr=0,si=0,inc=0,ir=0,ii=0,dai=0,di=0;
  if(std::sscanf(s,"B2|%d|%d|%d|%d|%d|%d|%d|%d|%d|%d|%d%n",
     &e,&er,&ei,&st,&sr,&si,&inc,&ir,&ii,&dai,&di,&end)!=11||s[end])return c;
  if(!valid_bit(e)||!valid_bit(st)||!valid_bit(inc)||!valid_bit(dai))return c;
  if(!valid_res(er)||!valid_res(sr)||!valid_res(ir))return c;
  if(!valid_int(ei)||!valid_int(si)||!valid_int(ii)||!valid_int(di))return c;
  c.valid=true;
  c.egg=e==1;c.star=st==1;c.incense=inc==1;c.daily_incense=dai==1;
  c.rules[0]={c.egg,er,ei};
  c.rules[1]={c.star,sr,si};
  c.rules[2]={c.incense,ir,ii};
  c.rules[3]={c.daily_incense,0,di};
  return c;
 }
 return c;
}

inline Config parse_snapshot(const char *snapshot,bool &observe,int &request,uint64_t &serial){
 if(std::strncmp(snapshot,"B4|",3)!=0&&std::strncmp(snapshot,"B5|",3)!=0)return parse(snapshot);
 const char *payload=snapshot+3;
 int item=0,offset=0;
 unsigned long long value=0;
 if(std::sscanf(payload,"%d|%llu|%n",&item,&value,&offset)!=2||offset<=0||item<0||item>4)return {};
 Config config=parse(payload+offset);
 if(config.valid){
  observe=true;
  request=item;
  serial=uint64_t(value);
 }
 return config;
}

// Legacy helper kept for existing tests.
inline bool should_use(bool wanted,bool active,int count,uint64_t now,uint64_t not_before){
 return wanted&&!active&&count>0&&now>=not_before;
}

// Full rule check: wanted, not active, stock > reserve (or usable for Daily Incense),
// past settle/backoff wait, and past minimum interval since last activation.
inline bool should_use_rule(bool wanted,bool active,int count,int reserve,
                            uint64_t now,uint64_t not_before,
                            uint64_t last_used_ms,int interval_min){
 if(!wanted||active||now<not_before)return false;
 if(count<=reserve)return false;
 if(interval_min>0&&last_used_ms>0){
  const uint64_t wait_ms=uint64_t(interval_min)*60000ULL;
  if(now<last_used_ms+wait_ms)return false;
 }
 return true;
}
}
