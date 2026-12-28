#include "auto_boost.h"
#include "battery.h"
#include "menu_visibility.h"
#include "scene_cache.h"
#include "shared_metadata.h"
#include "runtime_bootstrap.h"
#include "runtime_metadata.h"
#include "runtime_transport.h"
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <string>
#include <time.h>
#include <unistd.h>
#include <utility>

// Runtime. Every 10 s on the map the player's active buffs (IPlayerBuffService.ActiveBuffs) and
// active incense (IPlayerBuffService.get_ActiveIncense) are read.
// All four items use IPlayerBuffService.ActivateBuffItem. Confirm via active buffs.
// Each item respects its configured reserve (stock > reserve) and minimum interval (minutes).
namespace {
using namespace pgr_shared_meta;
using namespace pgr_auto_boost;
struct Failure {const char *where;};
void require(bool ok,const char *where){if(!ok)throw Failure{where};}
PgrBootBinding boot{};const PgrSharedMetadataOutput *md=nullptr;
bool initialized=false,busy=false,faulted=false;uint64_t owner=0;
uint64_t clock_ms(){timespec t{};clock_gettime(CLOCK_BOOTTIME,&t);return uint64_t(t.tv_sec)*1000+t.tv_nsec/1000000;}
template<class F>F fn(const void *p){require(p,"missing runtime export");return reinterpret_cast<F>(const_cast<void*>(p));}
void *exp(const char *name){std::string n="il2cpp_";n+=name;void *p=dlsym(boot.handle,n.c_str());require(p,name);return p;}
struct Root {
 uintptr_t h=0;
 Root()=default;explicit Root(void *v){if(v){h=fn<uintptr_t(*)(void*,int)>(boot.runtime.gchandle_new)(v,0);require(h,"GC root");}}
 Root(const Root&)=delete;Root& operator=(const Root&)=delete;
 Root(Root &&r) noexcept:h(r.h){r.h=0;}
 Root& operator=(Root &&r) noexcept {if(this!=&r){reset();h=r.h;r.h=0;}return *this;}
 ~Root(){reset();}void reset(){if(h){fn<void(*)(uintptr_t)>(boot.runtime.gchandle_free)(h);h=0;}}
 void *get()const{return h?fn<void*(*)(uintptr_t)>(boot.runtime.gchandle_get_target)(h):nullptr;}
 explicit operator bool()const{return get()!=nullptr;}
};
void *klass(void *o){require(o,"null object");return fn<void*(*)(void*)>(boot.runtime.object_get_class)(o);}
void *cls(const char *ns,const char *name){
 const auto *api=static_cast<const PgrMetaApi*>(pgrazor_runtime_metadata_api(1));require(api,"metadata API");
 PgrMetaClassQuery q{};q.version=1;q.size=sizeof(q);q.name_space=ns;q.name=name;q.canonical_match=PGR_MD_MATCH_EXACT;
 PgrMetaClassResult out{};require(api->resolve_class(&q,&out)==0,name);return const_cast<void*>(out.klass);
}
void *cls_opt(const char *ns,const char *name){
 const auto *api=static_cast<const PgrMetaApi*>(pgrazor_runtime_metadata_api(1));if(!api)return nullptr;
 PgrMetaClassQuery q{};q.version=1;q.size=sizeof(q);q.name_space=ns;q.name=name;q.canonical_match=PGR_MD_MATCH_EXACT;
 PgrMetaClassResult out{};return api->resolve_class(&q,&out)==0?const_cast<void*>(out.klass):nullptr;
}
void *method(void *k,const char *name,int count){void *m=fn<void*(*)(void*,const char*,int)>(boot.meta.class_get_method_from_name)(k,name,count);require(m,name);return m;}
void *method_opt(void *k,const char *name,int count){return k?fn<void*(*)(void*,const char*,int)>(boot.meta.class_get_method_from_name)(k,name,count):nullptr;}
void *invoke(void *m,void *o,void **args=nullptr){void *ex=nullptr;void *v=fn<void*(*)(void*,void*,void**,void**)>(boot.runtime.runtime_invoke)(m,o,args,&ex);require(!ex,"managed call failed");return v;}
void *call(void *o,const char *name,int n=0,void **args=nullptr){return invoke(method(klass(o),name,n),o,args);}
template<class T>T unbox(void *o){require(o,"null result");T v{};auto p=fn<void*(*)(void*)>(boot.runtime.object_unbox)(o);require(p,"boxed value");memcpy(&v,p,sizeof(v));return v;}
template<class T>T at(void *o,size_t off){T v{};memcpy(&v,static_cast<char*>(o)+off,sizeof(v));return v;}
void *h(unsigned id){return const_cast<void*>(md->opt_handles[id]);}
Root type_object(void *k){return Root(fn<void*(*)(void*)>(exp("type_get_object"))(fn<void*(*)(void*)>(boot.meta.class_get_type)(k)));}
Root resolve(void *contract){
 Root map(pgr_scene_map(h(H_IL_MAP),h(H_IL_FIND_M)));if(!map)return {};
 Root container(invoke(h(H_IL_CONTAINER_M),map.get()));if(!container)return {};
 Root target=type_object(contract);void *resolve_args[]={target.get()};return Root(invoke(h(H_IL_RESOLVE_M),container.get(),resolve_args));
}
int literal(void *k,const char *name){void *f=fn<void*(*)(void*,const char*)>(boot.meta.class_get_field_from_name)(k,name);require(f,name);require((fn<int(*)(void*)>(boot.meta.field_get_flags)(f)&0x8050)==0x8050,name);int n=0;fn<void(*)(void*,void*)>(boot.runtime.field_static_get_value)(f,&n);return n;}

const PgrRuntimeTransportApi *transport(){return static_cast<const PgrRuntimeTransportApi*>(pgrazor_runtime_transport_api(1));}
void event(const std::string &json){auto tr=transport();if(!tr)return;PgrRuntimeTransportString s[]={{"auto-boost",10},{json.c_str(),uint32_t(json.size())}};tr->emit(19,nullptr,0,s,2);}
void status(const char *phase,const std::string &message){event(std::string("{\"phase\":\"")+phase+"\",\"message\":\""+message+"\"}");}

// Slot 26 settings, honoured only with a fresh snapshot while the game is active, the account ready
// and the map showing (the same gates Smart healing uses).
Config configured(bool &on_map,bool &dashboard,int &request,uint64_t &serial){
 Config c;on_map=false;auto tr=transport();PgrRuntimeTransportSample a{};char s[128]{};uint32_t n=0;
 if(!tr||tr->sample(&a)||!a.snapshot_fresh||a.fault||tr->get_string(26,s,sizeof(s)-1,&n)||n>=sizeof(s))return {};
 s[n]=0;
 c=parse_snapshot(s,dashboard,request,serial);if(!c.valid)return {};
 int active=0,ready=0,map=0;tr->get_bool(3,&active);tr->get_bool(16,&ready);tr->get_bool(38,&map);
 if(!active||!ready){
  dashboard=false;request=0;
  c.egg=c.star=c.incense=c.daily_incense=false;
  for(auto &r:c.rules)r.enabled=false;
  return c;
 }
 const bool world_hidden=pgr_battery_world_hidden();
 on_map=map_ready(map!=0,world_hidden,world_hidden?pgr_menu_map_clear_ms():0);
 return c;
}

constexpr uint64_t kPollMs=10000,kSettleMs=30000,kBackoffMs=600000;constexpr int kMaxMisses=3;
struct Boost {
 const char *name;const char *item_field;bool is_incense;bool is_daily;
 void *klass=nullptr;int item=0;
 uint64_t not_before=0;uint64_t last_used_ms=0;int misses=0;bool pending=false;
};
struct State {
 Root buffs_service,items,daily_service;
 void *buff_service_class=nullptr;
 void *buff_iface=nullptr,*buff_base=nullptr,*is_active=nullptr;
 void *incense_class=nullptr,*server_now=nullptr;
 void *activate_buff_item=nullptr,*get_active_incense=nullptr,*daily_is_usable=nullptr;
 uint64_t last_request=0;
 bool observing=false,observed_on_map=false;
 Boost boost[4]={
  {"Lucky Egg","LuckyEgg",false,false},
  {"Star Piece","StarPiece",false,false},
  {"Incense","IncenseOrdinary",true,false},
  {"Daily Adventure Incense","IncenseDailyAdventure",true,true}
 };
 uint64_t next_poll=0;
} st;

void prepare_buff_types(){
 if(st.buff_service_class)return;
 st.buff_iface=cls("Niantic.Holoholo.Items","IPlayerBuff");
 st.buff_base=cls("Niantic.Holoholo.Items","ItemBuffBase");
 st.is_active=method(st.buff_base,"get_IsActive",0);
 st.boost[0].klass=cls("Niantic.Holoholo.Items","LuckyEgg");
 st.boost[1].klass=cls("Niantic.Holoholo.Items","StarPiece");
 st.buff_service_class=cls("Niantic.Holoholo.Items","IPlayerBuffService");
}

void prepare(){
 if(st.buffs_service&&st.items&&st.boost[3].item>0)return;
 prepare_buff_types();
 st.buffs_service=resolve(st.buff_service_class);
 st.items=resolve(cls("Niantic.Holoholo","IItemBag"));
 require(st.buffs_service&&st.items,"buff service, item bag or game data unavailable");
 if(!st.boost[3].item){
  st.activate_buff_item=method(klass(st.buffs_service.get()),"ActivateBuffItem",1);
  st.get_active_incense=method(klass(st.buffs_service.get()),"get_ActiveIncense",0);
  void *item=cls("Holoholo.Rpc","Item");
  st.incense_class=cls_opt("Niantic.Holoholo.Items","Incense");
  st.server_now=method_opt(cls_opt("Niantic.Holoholo","TimeUtil"),"ServerNowMs",0);
  for(auto &b:st.boost){b.item=literal(item,b.item_field);require(b.item>0,b.item_field);}
 }
}

void prepare_daily_incense(){
 if(st.daily_service)return;
 // The optional service can become available after the item bag and buff service.
 try{
  void *contract=cls_opt("Items.PlayerBuffs.Incense","IDailyIncenseService");
  if(!contract)return;
  Root service=resolve(contract);
  if(!service)return;
  void *is_usable=method_opt(klass(service.get()),"get_IsUsable",0);
  if(!is_usable)return;
  st.daily_is_usable=is_usable;
  st.daily_service=std::move(service);
 }catch(const Failure&){
  // Retry on a later poll without pausing the other boosts.
 }
}

// Which boosts are currently running (active[2] and active[3] are true if ANY incense is active).
int aod_seconds_left(void *buff){
 try{
  int64_t end=unbox<int64_t>(call(buff,"get_EndTimestamp"));
  if(end>0&&end<100000000000LL)end*=1000;
  // A missing server clock leaves the duration unknown.
  if(!st.server_now)return -1;
  int64_t wall=unbox<int64_t>(invoke(st.server_now,nullptr));
  if(wall<=0)return -1;
  if(end<=wall||end-wall>24LL*60*60*1000)return -1;
  return int((end-wall+999)/1000);
 }catch(const Failure&){return -1;}
}
void running_buffs(void *service,int incense_index,int incense,bool active[4],int *left){
 Root list(call(service,"get_ActiveBuffs"));
 require(bool(list),"Active buffs unavailable");
 void *k=klass(list.get());
 const int n=unbox<int32_t>(invoke(method(k,"get_Count",0),list.get()));
 require(n>=0&&n<=256,"buff list size");
 if(!n)return;
 Root array(fn<void*(*)(void*,uintptr_t)>(exp("array_new"))(st.buff_iface,uintptr_t(n)));
 require(bool(array),"buff list copy");
 int zero=0;void *args[]={array.get(),&zero};invoke(method(k,"CopyTo",2),list.get(),args);
 for(int i=0;i<n;++i){
  void *b=at<void*>(array.get(),0x20+size_t(i)*8);if(!b)continue;
  void *bk=klass(b);
  if(left&&incense_index>=0&&st.incense_class)try{
   if(bk==st.incense_class||fn<bool(*)(void*,void*,bool)>(exp("class_is_subclass_of"))(bk,st.incense_class,false)){
    auto field=fn<void*(*)(void*,const char*)>(boot.meta.class_get_field_from_name)(bk,"itemId");
    if(field){
     int32_t item=0;
     fn<void(*)(void*,void*,void*)>(boot.runtime.field_get_value)(b,field,&item);
     if(item==incense)left[incense_index]=aod_seconds_left(b);
    }
   }
  }catch(const Failure&){}
  for(int j=0;j<2;++j)if(bk==st.boost[j].klass&&unbox<bool>(invoke(st.is_active,b))){
   active[j]=true;
   if(left)left[j]=aod_seconds_left(b);
  }
 }
}

void running(bool active[4],int *left){
 active[0]=active[1]=false;
 const int inc=unbox<int32_t>(invoke(st.get_active_incense,st.buffs_service.get()));
 const int incense_index=inc==st.boost[2].item?2:inc==st.boost[3].item?3:-1;
 active[2]=active[3]=inc!=0;
 if(incense_index>=0)left[incense_index]=-1;
 running_buffs(st.buffs_service.get(),incense_index,inc,active,left);
}

int stock(const Boost &b){
 if(b.is_daily){
  if(!st.daily_service||!st.daily_is_usable)return -1;
  try{
   return unbox<bool>(invoke(st.daily_is_usable,st.daily_service.get()))?1:0;
  }catch(const Failure&){
   st.daily_service.reset();
   st.daily_is_usable=nullptr;
   return -1;
  }
 }
 int id=b.item;void *a[]={&id};const int n=unbox<int32_t>(call(st.items.get(),"GetItemCount",1,a));return n>0?n:0;
}

void activate(int j,uint64_t now){
 Boost &b=st.boost[j];
 require(st.activate_buff_item!=nullptr,"ActivateBuffItem unavailable");
 int arg=b.item;void *args[]={&arg};
 // A managed exception can arrive after the request was submitted.
 b.pending=true;b.not_before=now+kSettleMs;b.last_used_ms=now;
 invoke(st.activate_buff_item,st.buffs_service.get(),args);
 status("pending",std::string(b.name)+" requested");
}

void ensure_init(const PgrSharedMetadataOutput *metadata,uint64_t tid){
 if(initialized)return;
 auto api=static_cast<const PgrBootApi*>(pgrazor_runtime_bootstrap_api(1));boot.version=1;boot.size=sizeof(boot);
 require(api&&api->snapshot(&boot)==0,"runtime unavailable");md=metadata;require(md,"shared metadata");owner=tid;initialized=true;
}

void tick(const Config &c,uint64_t now,bool on_map,bool dashboard,int request,uint64_t serial){
 prepare();
 if(dashboard||c.daily_incense)prepare_daily_incense();
 bool active[4];int left[4]{},counts[4]{-1,-1,-1,-1};
 running(active,left);
 if(dashboard){
  std::string data;
  for(int i=0;i<4;++i){
   try{counts[i]=stock(st.boost[i]);}catch(const Failure&){}
   data+=std::to_string(counts[i])+"|"+std::to_string(left[i])+"|";
  }
  data+=active[2]?"1":"0";
  data+=on_map?"|1":"|0";
  PgrRuntimeTransportString fields[]={{"aod-boosts",10},{data.c_str(),uint32_t(data.size())}};
  transport()->emit(19,nullptr,0,fields,2);
  if(on_map&&request>0&&serial>st.last_request&&now>=serial&&now-serial<12000){
   st.last_request=serial;
   const int i=request-1;
   Boost &b=st.boost[i];
   if(counts[i]>0&&!active[i]&&now>=b.not_before&&(!b.is_incense||!st.boost[5-i].pending||now>=st.boost[5-i].not_before)){activate(i,now);st.next_poll=now+2000;return;}
  }
 }
 if(!on_map)return;
 for(int j=0;j<4;++j){
  Boost &b=st.boost[j];
  const ItemRule &rule=c.rules[j];
  if(active[j]){if(b.pending&&left[j]!=0)status("used",std::string(b.name)+" active");b.pending=false;b.misses=0;continue;}
  if(b.pending&&now>=b.not_before){
   b.pending=false;
   if(++b.misses>=kMaxMisses){b.misses=0;b.not_before=now+kBackoffMs;status("warning",std::string(b.name)+" did not start; trying again in 10 minutes");continue;}
  }
  if(!rule.enabled||b.pending)continue;
  if(b.is_incense&&st.boost[5-j].pending&&now<st.boost[5-j].not_before)continue;
  if(should_use_rule(true,false,dashboard?counts[j]:stock(b),rule.reserve,now,b.not_before,b.last_used_ms,rule.interval_min)){
   activate(j,now);return;
  }
 }
}
}  // namespace

void pgr_auto_boost_tick(uint64_t tid,const PgrSharedMetadataOutput *metadata){
 if(busy||faulted||!tid||tid!=uint64_t(gettid())||(owner&&owner!=tid))return;
 struct Guard{Guard(){busy=true;}~Guard(){busy=false;}}guard;
 bool on_map=false,dashboard=false;int request=0;uint64_t serial=0;
 const Config c=configured(on_map,dashboard,request,serial);const uint64_t now=clock_ms();
 const bool new_request=dashboard&&on_map&&request>0&&serial>st.last_request&&now>=serial&&now-serial<12000;
 const bool refresh_observer=dashboard&&(!st.observing||on_map!=st.observed_on_map);
 st.observing=dashboard;
 st.observed_on_map=on_map;
 try{
  if(!dashboard&&((!c.egg&&!c.star&&!c.incense&&!c.daily_incense)||!on_map))return;
  if(now<st.next_poll&&!new_request&&!refresh_observer)return;
  st.next_poll=now+kPollMs;
  ensure_init(metadata,tid);
  require(fn<void*(*)()>(boot.runtime.thread_current)()!=nullptr,"owner thread not attached");
  tick(c,now,on_map,dashboard,request,serial);
 }catch(const Failure &f){
  st.buffs_service.reset();st.items.reset();st.daily_service.reset();st.next_poll=now+kPollMs*6;
  if(new_request)st.last_request=serial;
  status("error",std::string("Auto boosts paused: ")+f.where);
 }catch(...){faulted=true;status("error","Auto boosts stopped after an unexpected error");}
}

bool pgr_auto_boost_both_active(uint64_t tid,const PgrSharedMetadataOutput *metadata){
 if(busy||!tid||tid!=uint64_t(gettid())||(owner&&owner!=tid))return false;
 try{
  ensure_init(metadata,tid);
  prepare_buff_types();
  // Use the current map container even if boost automation has a cached service.
  Root service=resolve(st.buff_service_class);
  if(!service)return false;
  bool active[4]{};
  running_buffs(service.get(),-1,0,active,nullptr);
  return active[0]&&active[1];
 }catch(const Failure&){return false;}
}

void pgr_auto_boost_stop(uint64_t tid){
 if(!initialized||tid!=owner||tid!=uint64_t(gettid()))return;
 st.buffs_service.reset();st.items.reset();st.daily_service.reset();
 st.observing=false;
 for(auto &b:st.boost){b.pending=false;b.misses=0;b.not_before=0;b.last_used_ms=0;}
}
