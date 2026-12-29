#include "session_stats.h"
#include "items.h"
#include "scene_cache.h"
#include "shared_metadata.h"
#include "runtime_bootstrap.h"
#include "runtime_transport.h"
#include <dlfcn.h>
#include <time.h>
#include <unistd.h>
#include <atomic>
#include <cstdio>
#include <cstring>
#include <map>
#include <string>

// Session stats: the app keeps a rolling history of the player's lifetime counters to show what changed
// in the last hour and the last 24 hours. This reads them from the game's own PlayerService, the same
// numbers the profile page shows, so every catch and spin counts whoever made it. Nothing is sent to the
// game's servers.
namespace {
using namespace pgr_shared_meta;
struct Failure {const char *where;};
void require(bool ok,const char *where){if(!ok)throw Failure{where};}
template<class F>F fn(void *p){require(p,"missing runtime export");return reinterpret_cast<F>(p);}
PgrBootBinding boot{};const PgrSharedMetadataOutput *md=nullptr;
uint64_t owner=0,next_sample=0,services_at=0,sent_at=0;bool busy=false,ready=false;
std::atomic<uint64_t> amoled_request{0};
uint64_t attempted_baseline=0,sent_baseline=0;
bool amoled_followup=false;
std::string sent;
// Read every two seconds. The service lookup and unchanged-reading resend run once a minute.
constexpr uint64_t kSampleMs=2000,kServicesMs=60000,kResendMs=60000,kRetryMs=15000;
uint64_t clock_ms(){timespec t{};clock_gettime(CLOCK_BOOTTIME,&t);return uint64_t(t.tv_sec)*1000+t.tv_nsec/1000000;}
void *exp(const char *name){std::string n="il2cpp_";n+=name;void *p=dlsym(boot.handle,n.c_str());require(p,name);return p;}
struct Root {
 uintptr_t h=0;
 Root()=default;explicit Root(void *v){if(v){h=fn<uintptr_t(*)(void*,int)>(boot.runtime.gchandle_new)(v,0);require(h,"GC root");}}
 Root(const Root&)=delete;Root& operator=(const Root&)=delete;
 Root(Root &&r) noexcept:h(r.h){r.h=0;}
 Root& operator=(Root &&r) noexcept {if(this!=&r){reset();h=r.h;r.h=0;}return *this;}
 ~Root(){reset();}
 void reset(){if(h){fn<void(*)(uintptr_t)>(boot.runtime.gchandle_free)(h);h=0;}}
 void *get()const{return h?fn<void*(*)(uintptr_t)>(boot.runtime.gchandle_get_target)(h):nullptr;}
 explicit operator bool()const{return get()!=nullptr;}
};
void *klass(void *o){require(o,"null object");return fn<void*(*)(void*)>(boot.runtime.object_get_class)(o);}
std::string class_name(void *o){return fn<const char*(*)(void*)>(exp("class_get_name"))(klass(o));}
void *cls(const char *ns,const char *name){
 static std::map<std::string,void*> cache;std::string key=std::string(ns)+"."+name;auto it=cache.find(key);if(it!=cache.end())return it->second;
 const auto *api=static_cast<const PgrMetaApi*>(pgrazor_runtime_metadata_api(1));require(api,"metadata API");
 PgrMetaClassQuery q{};q.version=1;q.size=sizeof(q);q.name_space=ns;q.name=name;q.canonical_match=PGR_MD_MATCH_EXACT;
 PgrMetaClassResult out{};require(api->resolve_class(&q,&out)==0,name);return cache[key]=const_cast<void*>(out.klass);
}
std::string typename_of(void *type){char *p=fn<char*(*)(void*)>(boot.meta.type_get_name)(type);require(p,"type name");std::string s=p;fn<void(*)(void*)>(boot.meta.mem_free)(p);return s;}
template<class T>T field(void *o,const char *name,const char *type){
 void *f=fn<void*(*)(void*,const char*)>(boot.meta.class_get_field_from_name)(klass(o),name);require(f,name);
 require(!(fn<int(*)(void*)>(boot.meta.field_get_flags)(f)&0x10),name);
 require(typename_of(fn<void*(*)(void*)>(boot.meta.field_get_type)(f))==type,name);
 T v{};fn<void(*)(void*,void*,void*)>(boot.runtime.field_get_value)(o,f,&v);return v;
}
void *method(void *o,const char *name,int count){void *m=fn<void*(*)(void*,const char*,int)>(boot.meta.class_get_method_from_name)(klass(o),name,count);require(m,name);require(fn<unsigned(*)(void*)>(boot.meta.method_get_param_count)(m)==unsigned(count),name);return m;}
void *invoke(void *m,void *o,void **args=nullptr){void *ex=nullptr;void *v=fn<void*(*)(void*,void*,void**,void**)>(boot.runtime.runtime_invoke)(m,o,args,&ex);require(!ex,"managed call failed");return v;}
void *call(void *o,const char *name,int n=0,void **args=nullptr){return invoke(method(o,name,n),o,args);}
void *h(unsigned id){return const_cast<void*>(md->opt_handles[id]);}
Root type_object(void *k){return Root(fn<void*(*)(void*)>(exp("type_get_object"))(fn<void*(*)(void*)>(boot.meta.class_get_type)(k)));}
Root resolve(const char *ns,const char *name){
 Root map(pgr_scene_map(h(H_IL_MAP),h(H_IL_FIND_M)));if(!map)return {};
 Root container(invoke(h(H_IL_CONTAINER_M),map.get()));if(!container)return {};
 Root target=type_object(cls(ns,name));void *resolve_args[]={target.get()};return Root(invoke(h(H_IL_RESOLVE_M),container.get(),resolve_args));
}
bool event(const char *kind, const std::string &json){
 auto tr=static_cast<const PgrRuntimeTransportApi*>(pgrazor_runtime_transport_api(1));if(!tr)return false;
 PgrRuntimeTransportString strings[]={{kind,uint32_t(std::strlen(kind))},{json.c_str(),uint32_t(json.size())}};
 return tr->emit(19,nullptr,0,strings,2)==PGR_TRANSPORT_OK;
}
Root player,iap;  // cached game services
int32_t item_count(void *getter, void *self, void **args = nullptr) {
 void *box = invoke(getter, self, args);
 require(box && klass(box) == md->opt_classes[OC_INT], "Item bag count type");
 void *value = fn<void*(*)(void*)>(boot.runtime.object_unbox)(box);
 require(value, "Item bag count value");
 int32_t count;
 std::memcpy(&count, value, sizeof(count));
 return count;
}
int32_t read_item_count(Root &bag, int32_t item_id) {
 void *getter = h(H_IT_QUANTITY_M);
 if (!getter) return -1;
 try {
  void *self = bag.get();
  if (!self || klass(self) != md->opt_classes[OC_IBAG]) return -1;
  void *args[] = {&item_id};
  int32_t count = item_count(getter, self, args);
  return count >= 0 ? count : -1;
 } catch (...) {
  return -1;
 }
}
std::string json_escape(const std::string &s) {
 std::string out;
 out.reserve(s.size() + 8);
 for (unsigned char ch : s) {
  if (ch == '"' || ch == '\\') { out += '\\'; out += char(ch); }
  else if (ch < 32) { char b[7]; std::snprintf(b, sizeof(b), "\\u%04x", unsigned(ch)); out += b; }
  else out += char(ch);
 }
 return out;
}
void sample_all_bag_items(Root &bag, uint64_t now, bool total_changed) {
 constexpr uint64_t kAllRefreshMs = 3000, kHeartbeatMs = 5000;
 static uint64_t last_scan_at = 0, last_sent_at = 0;
 static std::string last_rows;
 if (!total_changed && last_scan_at != 0 && now - last_scan_at < kAllRefreshMs) return;
 if (!md || md->item_name_count == 0) return;
 last_scan_at = now;
 std::map<int32_t, std::pair<std::string, int32_t>> held;
 const uint32_t count = md->item_name_count < kItemNameMax ? md->item_name_count : uint32_t(kItemNameMax);
 for (uint32_t i = 0; i < count; ++i) {
  const int32_t id = md->item_names[i].value;
  if (id <= 0 || held.count(id) > 0) continue;
  const int32_t qty = read_item_count(bag, id);
  if (qty > 0) {
   const char *raw_name = md->item_names[i].name;
   std::string name = (raw_name && raw_name[0] != '\0') ? raw_name : ("Item " + std::to_string(id));
   held.emplace(id, std::make_pair(std::move(name), qty));
  }
 }
 std::string rows;
 for (const auto &entry : held) {
  if (!rows.empty()) rows += '\n';
  rows += std::to_string(entry.first);
  rows += '|';
  rows += entry.second.first;
  rows += '|';
  rows += std::to_string(entry.second.second);
 }
 if (rows == last_rows && last_sent_at != 0 && now - last_sent_at < kHeartbeatMs) return;
 last_rows = rows;
 last_sent_at = now;
 std::string payload = "{\"rows\":\"";
 payload += json_escape(rows);
 payload += "\"}";
 if (payload.size() < 65536) event("item-bag-items", payload);
}
void sample_item_bag() {
 constexpr uint64_t kRetryMs = 1000, kRefreshMs = 5000;
 static uint64_t next = 0, sent_at = 0;
 static int32_t last_total = -1, last_max = -1, last_poke = -1, last_great = -1, last_ultra = -1;
 const uint64_t now = clock_ms();
 if (now < next) return;
 next = now + kRetryMs;
 const auto *transport = static_cast<const PgrRuntimeTransportApi*>(pgrazor_runtime_transport_api(1));
 int32_t catalog_mode = 0;
 if (!player || !transport || transport->get_int(3, &catalog_mode) || catalog_mode != 2) return;
 if (!h(H_IT_BAG) || !h(H_VGP_M_TOTAL_ITEMS) || !h(H_VGP_M_MAX_ITEMS)) return;
 if (klass(player.get()) != md->opt_classes[OC_VGP_PLAYER]) return;

 // Reuse the live inventory service and exact game getters used by VGP discovery.
 // Reading total/max and item counts directly requires no bag-list filter delegates.
 const auto *items = static_cast<const pgrazor_items_api_v1*>(pgrazor_items_api(PGRAZOR_ITEMS_API_VERSION));
 if (!items) return;
 Root service;
 service.h = reinterpret_cast<uintptr_t>(items->service_acquire());
 if (!service || klass(service.get()) != md->opt_classes[OC_ISERVICE]) return;
 void *bag_ptr = nullptr;
 fn<void(*)(void*,void*,void*)>(boot.runtime.field_get_value)(service.get(), h(H_IT_BAG), &bag_ptr);
 Root bag(bag_ptr);
 if (!bag || klass(bag.get()) != md->opt_classes[OC_IBAG]) return;
 const int32_t total = item_count(h(H_VGP_M_TOTAL_ITEMS), bag.get());
 const int32_t max = item_count(h(H_VGP_M_MAX_ITEMS), player.get());
 if (total < 0 || max <= 0) return;
 const int32_t poke = read_item_count(bag, 1);
 const int32_t great = read_item_count(bag, 2);
 const int32_t ultra = read_item_count(bag, 3);
 const bool total_changed = total != last_total || max != last_max;
 const bool changed = total_changed
     || poke != last_poke || great != last_great || ultra != last_ultra;
 if (changed || sent_at == 0 || now - sent_at >= kRefreshMs) {
  last_total = total; last_max = max;
  last_poke = poke; last_great = great; last_ultra = ultra;
  sent_at = now;
  char json[128];
  if (poke >= 0 && great >= 0 && ultra >= 0) {
   std::snprintf(json, sizeof(json), "{\"total\":%d,\"max\":%d,\"poke\":%d,\"great\":%d,\"ultra\":%d}",
       total, max, poke, great, ultra);
  } else {
   std::snprintf(json, sizeof(json), "{\"total\":%d,\"max\":%d}", total, max);
  }
  event("item-bag", json);
 }
 try { sample_all_bag_items(bag, now, total_changed); } catch (...) {}
}
void step(){
 if(!ready){auto api=static_cast<const PgrBootApi*>(pgrazor_runtime_bootstrap_api(1));boot.version=1;boot.size=sizeof(boot);require(md&&api&&api->snapshot(&boot)==0,"Runtime unavailable");ready=true;}
 const uint64_t now=clock_ms();
 const uint64_t request=amoled_request.load(std::memory_order_relaxed);
 const uint64_t baseline=request!=sent_baseline?request:0;
 const bool regular=now>=next_sample;
 if(!regular&&(!baseline||baseline==attempted_baseline))return;
 if(baseline)attempted_baseline=baseline;
 if(regular)next_sample=now+kRetryMs;
 // Looked up again each minute: the game rebuilds its services after an account switch.
 if(!player||now-services_at>=kServicesMs){
  player=resolve("Niantic.Holoholo","IPlayerService");services_at=now;
  try{iap=resolve("Niantic.Holoholo.Storefront","IIapService");}catch(const Failure&){iap.reset();}
 }
 if(!player)return;
 Root stats(call(player.get(),"get_PlayerStats"));if(!stats)return;  // not loaded yet after sign-in
 require(class_name(stats.get())=="PlayerStatsProto","Player stats identity");
 const long long xp=field<int64_t>(stats.get(),"Experience","System.Int64");
 int level=0;
 try{level=field<int32_t>(stats.get(),"Level","System.Int32");}catch(const Failure&){}
 const int caught=field<int32_t>(stats.get(),"NumPokemonCaptured","System.Int32");
 const int seen=field<int32_t>(stats.get(),"NumPokemonEncountered","System.Int32");
 const int stops=field<int32_t>(stats.get(),"PokeStopVisits","System.Int32");
 const float km=field<float>(stats.get(),"KmWalked","System.Single");
 const int hatched=field<int32_t>(stats.get(),"NumEggsHatched","System.Int32");
 if(xp<=0)return;  // an empty proto before the player's data arrives
 // The stardust balance the game's own screens show; -1 when it cannot be read.
 long long dust=-1;
 try{
  if(iap){void *box=call(iap.get(),"get_Stardusts");
   if(box&&class_name(box)=="Int32"){
    void *p=fn<void*(*)(void*)>(boot.runtime.object_unbox)(box);int v=-1;
    if(p)std::memcpy(&v,p,sizeof(v));
    if(v>=0)dust=v;}}}
 catch(const Failure&){}
 char json[256];
 std::snprintf(json,sizeof(json),"{\"xp\":%lld,\"level\":%d,\"caught\":%d,\"seen\":%d,\"stops\":%d,\"km\":%.3f,\"hatched\":%d,\"dust\":%lld}",xp,level,caught,seen,stops,double(km),hatched,dust);
 if(baseline){
  std::string tagged(json);
  tagged.pop_back();
  tagged+=",\"amoledBaseline\":"+std::to_string(baseline)+"}";
  if(event("session-stats",tagged)){
   sent_baseline=baseline;
   amoled_followup=!regular;
  }
 }
 if(regular){
  next_sample=now+kSampleMs;
  // After an off-cycle baseline, reconcile even a return to the last regular wallet balance.
  if(sent!=json||now-sent_at>=kResendMs||(request&&amoled_followup)){
   event("session-stats",json);sent=json;sent_at=now;
  }
  amoled_followup=false;
 }
}
}  // namespace

void pgr_session_stats_request_baseline(uint64_t request){
 amoled_request.store(request,std::memory_order_relaxed);
}

void pgr_session_stats_tick(uint64_t tid,const PgrSharedMetadataOutput *metadata){
 if(busy||!tid||tid!=uint64_t(gettid())||(owner&&owner!=tid)||!metadata)return;
 struct Guard{Guard(){busy=true;}~Guard(){busy=false;}}guard;
 owner=tid;md=metadata;
 try{step();}
 catch(const Failure &f){next_sample=clock_ms()+kServicesMs;player.reset();iap.reset();event("session-stats",std::string("{\"error\":\"")+f.where+"\"}");}
 catch(...){next_sample=clock_ms()+kServicesMs;player.reset();iap.reset();}
 try{sample_item_bag();}catch(...){}
}
