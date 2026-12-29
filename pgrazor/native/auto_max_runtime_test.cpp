// Run the real result/leave state machine against a fake Max Battle defeat UI.
#include <cassert>
#include <dlfcn.h>

static void *fixture_symbol(void *,const char *name);
#define dlsym fixture_symbol
#include "auto_max.cpp"
#undef dlsym

namespace {
struct Object {
 const char *kind;
 const char16_t *label=nullptr;
 int state=2;
 bool enabled=true;
};
Object defeat{"DefeatGui"},other{"OtherGui"},ack{"PgoButton"},tips{"PgoButton"};
Object ack_label{"TMP_Text",u"OK"},tips_label{"TMP_Text",u"Battle Tips"};
Object title{"TMP_Text",u"Everyone’s Pokémon have fainted!"};
Object body{"TMP_Text",u"You didn’t defeat the Power Spot Boss.\nPlease try again."};
Object other_body{"TMP_Text",u"All your Pokémon have fainted!"};
struct Array {uintptr_t header[4]{};Object *items[10]{};} array, children[5];
PgrMetaApi metadata{};
PgrRuntimeTransportApi transport_api{};
std::string last_event;
Object *top=nullptr;
unsigned roots=0,ok_presses=0,tips_presses=0;
int64_t map_clear_ms=0;
bool camera_visible=false,foreground=true,item_ready=true;

bool is(void *p,const char *s){return !std::strcmp(static_cast<const char*>(p),s);}
uintptr_t pin(void *o,int){++roots;return reinterpret_cast<uintptr_t>(o);}
void *get(uintptr_t h){return reinterpret_cast<void*>(h);}
void release(uintptr_t){assert(roots);--roots;}
void *identity(void *p){return p;}
void *class_of(void *p){return const_cast<char*>(static_cast<Object*>(p)->kind);}
void *named(void *,const char *name){return const_cast<char*>(name);}
void *named_method(void *,const char *name,int){return const_cast<char*>(name);}
void *boxed(bool b){static bool values[]={false,true};return &values[b];}
void *method_list(void *,void **iter){
 if(*iter)return nullptr;
 return *iter=const_cast<char*>("GetComponentsInChildren");
}
void *parameter(void *,unsigned index){return const_cast<char*>(index==0?"System.Type":"System.Boolean");}
char *type_name(void *p){return ::strdup(static_cast<const char*>(p));}

void *dispatch(void *m,void *self,void **args,void**){
 auto *o=static_cast<Object*>(self);
 if(is(m,"op_Implicit"))return boxed(args[0]!=nullptr);
 if(is(m,"FindObjectsOfTypeAll")||is(m,"FindObjectsOfType")){
  array={};
  return &array;  // no leftover Power Spot, lobby, combat or reward GUI
 }
 if(is(m,"GetComponentsInChildren")){
  assert(!*static_cast<bool*>(args[1]));
  Array &out=children[is(args[0],"PgoButton")?0:o==&defeat?1:o==&other?2:o==&ack?3:4];
  out={};
  if(is(args[0],"PgoButton")&&o==&defeat){
   out.items[0]=&tips;out.items[1]=&ack; // Tips precedes OK in the hierarchy.
  }else if(is(args[0],"TMP_Text")){
   if(o==&defeat){out.items[0]=&title;out.items[1]=&body;}
   else if(o==&other)out.items[0]=&other_body;
   else if(o==&ack)out.items[0]=&ack_label;
   else if(o==&tips)out.items[0]=&tips_label;
  }
  return &out;
 }
 if(is(m,"get_IsFullyDismissed"))return boxed(o->state==0);
 if(is(m,"get_IsTopGui"))return boxed(top==o);
 if(is(m,"get_isActiveAndEnabled")||is(m,"get_Interactable"))return boxed(o->enabled);
 if(is(m,"get_text"))return const_cast<char16_t*>(o->label);
 if(is(m,"get_OnClick"))return o;
 if(is(m,"Invoke")){
  if(o==&ack)++ok_presses;
  else if(o==&tips)++tips_presses;
  else assert(false);
  return nullptr;  // Leave the acknowledgement animation open until the fixture closes it.
 }
 assert(false);
 return nullptr;
}
void setup(){
 boot.handle=RTLD_DEFAULT;
 boot.runtime.gchandle_new=(void*)pin;
 boot.runtime.gchandle_get_target=(void*)get;
 boot.runtime.gchandle_free=(void*)release;
 boot.runtime.object_unbox=(void*)identity;
 boot.runtime.object_get_class=(void*)class_of;
 boot.runtime.runtime_invoke=(void*)dispatch;
 boot.runtime.field_get_value=(void*)+[](void *o,void *f,void *out){
  assert(is(f,"currentState"));*static_cast<int*>(out)=static_cast<Object*>(o)->state;
 };
 boot.runtime.string_chars=(void*)identity;
 boot.meta.class_get_type=(void*)identity;
 boot.meta.class_get_method_from_name=(void*)named_method;
 boot.meta.class_get_field_from_name=(void*)named;
 boot.meta.method_get_name=(void*)identity;
 boot.meta.method_get_param_count=(void*)+[](void*){return 2u;};
 boot.meta.type_get_name=(void*)type_name;
 boot.meta.mem_free=(void*)std::free;
 boot.meta.field_get_flags=(void*)+[](void*){return 0;};
 transport_api.emit=[](uint32_t op,const int64_t*,uint32_t,const PgrRuntimeTransportString *args,uint32_t n){
  assert(op==19&&n==2);last_event.assign(args[1].ptr,args[1].len);return 0;
 };
 metadata.resolve_class=[](const PgrMetaClassQuery *q,PgrMetaClassResult *r){r->klass=q->name;return 0;};
}
void check_map_readiness(){
 transport_api.sample=[](PgrRuntimeTransportSample *out){*out={};out->snapshot_fresh=1;return 0;};
 transport_api.get_string=[](uint32_t,char*,uint32_t,uint32_t *len){*len=0;return 0;};
 transport_api.get_double=[](uint32_t id,double *value,int *has){*value=id==0?37.0:-122.0;*has=1;return 0;};
 transport_api.get_bool=[](uint32_t id,int *value){
  assert(id==3||id==16||id==38||id==41);
  *value=id==3?foreground:id==16?item_ready:id==38?camera_visible:false;
  return 0;
 };
 map_clear_ms=349;assert(!read_permission().map_ready);
 map_clear_ms=350;assert(read_permission().map_ready);
 foreground=false;assert(!read_permission().map_ready);foreground=true;
 item_ready=false;assert(!read_permission().map_ready);item_ready=true;
 camera_visible=true;map_clear_ms=0;assert(!read_permission().map_ready);
 map_clear_ms=-1;assert(read_permission().map_ready);
 camera_visible=false;assert(!read_permission().map_ready);
 map_clear_ms=0;
}
void start(Stage s,int64_t now,int max=3){
 session=Session{};
 session.active=true;session.command.token=1;session.command.max_battles=max;
 session.target.key="spot#battle";session.readied=true;
 defeat.state=2;ack.enabled=true;top=&defeat;
 ok_presses=tips_presses=0;
 quarantine.clear();
 enter(s,now);
}
} // namespace

static void *fixture_symbol(void *,const char *name){
 if(is((void*)name,"il2cpp_class_get_methods"))return (void*)method_list;
 if(is((void*)name,"il2cpp_method_get_param"))return (void*)parameter;
 if(is((void*)name,"il2cpp_type_get_object"))return (void*)identity;
 if(is((void*)name,"il2cpp_array_length"))return (void*)+[](void *o){
  size_t n=0;while(static_cast<Array*>(o)->items[n])++n;return n;};
 if(is((void*)name,"il2cpp_string_length"))return (void*)+[](void *o){
  return int(std::char_traits<char16_t>::length(static_cast<const char16_t*>(o)));};
 return nullptr;
}
extern "C" const void *pgrazor_runtime_metadata_api(uint32_t){return &metadata;}
extern "C" const void *pgrazor_runtime_bootstrap_api(uint32_t){return nullptr;}
extern "C" const void *pgrazor_runtime_transport_api(uint32_t){return &transport_api;}
extern "C" const void *pgrazor_vgp_controller_api(uint32_t){return nullptr;}
extern "C" const void *pgrazor_vgp_results_api(uint32_t){return nullptr;}
int pgr_heal_busy(){return 0;}
void *pgr_menu_open_top_gui(){return top;}
int64_t pgr_menu_map_clear_ms(){return map_clear_ms;}

int main(){
 setup();
 check_map_readiness();
 const int64_t started=100000;
 Permission p;
 for(Stage s:{Stage::Lobby,Stage::Leave,Stage::Battle,Stage::Resolve}){
  auto now=started;
  start(s,now);
  p.map_ready=false;
  step(p,now+=kStepMs);
  assert(session.stage==Stage::Defeat&&session.battles==1&&session.losses_in_row==1);
  assert(quarantine.at("spot#battle")==now+kLossSkipMs);
  ack.enabled=false;
  step(p,now+=kActionMs);
  assert(ok_presses==0&&tips_presses==0);
  ack.enabled=true;
  step(p,now+=kActionMs);
  assert(ok_presses==1&&tips_presses==0&&session.defeat_acknowledged);
  p.map_ready=true;  // A premature map flag is not permission to start another trip.
  step(p,now+=kActionMs);
  assert(session.stage==Stage::Defeat&&ok_presses==1);
  defeat.state=0;top=nullptr;p.map_ready=false;
  step(p,now+=kStepMs);
  assert(session.stage==Stage::Defeat&&roots==0);
  p.map_ready=true;
  step(p,now+=kStepMs);
  p.map_ready=false;step(p,now+=kStepMs);
  p.map_ready=true;step(p,now+=kStepMs);
  step(p,now+=kSettleMs);
  assert(session.stage==Stage::Settle&&session.battles==1&&session.losses_in_row==1&&roots==0);
 }
 p.map_ready=false;
 step(p,session.stage_ms+kSettleMs);
 assert(session.stage==Stage::Settle&&session.message=="Waiting for the map");
 p.map_ready=true;
 step(p,session.stage_ms+kSettleMs+kStepMs);
 assert(session.stage==Stage::Scan);
 // Do not tap a gym/raid result or double-count a loss already recorded by the resolver.
 start(Stage::Leave,started);
 top=&other;
 assert(!observe_defeat(started+kStepMs)&&session.battles==0&&roots==0);
 top=&defeat;
 record_loss(started);
 assert(observe_defeat(started+kActionMs+kStepMs)&&session.battles==1&&session.losses_in_row==1);
 p.map_ready=false;
 step(p,started+kActionMs+2*kStepMs);
 assert(ok_presses==1&&tips_presses==0);
 step(p,started+kActionMs+kStepMs+kLeaveTimeoutMs);
 assert(!session.active&&roots==0);
 assert(last_event.find("\"cleanupFailed\":true")!=std::string::npos);
 // Even at the configured battle limit, the notice and the map settle before reporting Done.
 start(Stage::Lobby,started,1);
 step(p,started+kStepMs);step(p,started+2*kStepMs);
 assert(session.active&&session.battles==1&&ok_presses==1);
 defeat.state=0;top=nullptr;p.map_ready=true;
 step(p,started+3*kStepMs);
 assert(session.active);
 step(p,started+3*kStepMs+kSettleMs);
 assert(!session.active&&roots==0);
 std::puts("auto_max_runtime_test: mapped defeat, exact OK, stable map handoff, bounded cleanup");
}
