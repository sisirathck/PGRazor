// Exercise Today promise binding, target selection and placement without a live game.
#include <dlfcn.h>
static void *fixture_symbol(void *,const char *name);
#define dlsym fixture_symbol
#include "auto_gym.cpp"
#undef dlsym
#include <cassert>

static PgrGymDeployNote reported;
PgrGymDeployNote pgr_gym_last_deploy(){return reported;}
void pgr_gym_battle_won(const char*){}
void pgr_gym_allow_neutral(bool){}
extern "C" const void *pgrazor_runtime_transport_api(uint32_t){return nullptr;}
extern "C" const void *pgrazor_runtime_metadata_api(uint32_t){assert(false);return nullptr;}

namespace {
struct TestClass {const char *name,*ns;bool value_type=false;};
TestClass inner_class{"Promise`1","Niantic.Promises"};
TestClass keeper_class{"PromiseKeeper`1","Niantic.Holoholo"};
TestClass unrelated_class{"PromiseKeeper`1","Other"};
TestClass bool_class{"Boolean","System",true};
struct TestObject {TestClass *klass;TestObject *promise=nullptr;};
TestClass *promise_field_type=&inner_class;
int roots=0;
void *fixture_class(void *obj){return static_cast<TestObject*>(obj)->klass;}
const char *fixture_class_name(void *k){return static_cast<TestClass*>(k)->name;}
const char *fixture_class_namespace(void *k){return static_cast<TestClass*>(k)->ns;}
bool fixture_value_type(void *k){return static_cast<TestClass*>(k)->value_type;}
void *fixture_field(void *k,const char *name){
 return k==&keeper_class&&std::strcmp(name,"promise")==0?&promise_field_type:nullptr;
}
int fixture_field_flags(void *){return 0;}
void *fixture_field_type(void *f){return *static_cast<TestClass**>(f);}
void *fixture_class_from_type(void *t){return t;}
void fixture_read_field(void *o,void *f,void *out){
 assert(f==&promise_field_type&&promise_field_type==&inner_class);
 *static_cast<void**>(out)=static_cast<TestObject*>(o)->promise;
}
uintptr_t fixture_root(void *o,int){++roots;return reinterpret_cast<uintptr_t>(o);}
void *fixture_target(uintptr_t handle){assert(roots>0);return reinterpret_cast<void*>(handle);}
void fixture_unroot(uintptr_t){assert(roots>0);--roots;}

void test_today_promise(){
 boot.runtime.object_get_class=reinterpret_cast<void*>(fixture_class);
 boot.runtime.gchandle_new=reinterpret_cast<void*>(fixture_root);
 boot.runtime.gchandle_get_target=reinterpret_cast<void*>(fixture_target);
 boot.runtime.gchandle_free=reinterpret_cast<void*>(fixture_unroot);
 boot.runtime.field_get_value=reinterpret_cast<void*>(fixture_read_field);
 boot.meta.class_get_field_from_name=reinterpret_cast<void*>(fixture_field);
 boot.meta.field_get_flags=reinterpret_cast<void*>(fixture_field_flags);
 boot.meta.field_get_type=reinterpret_cast<void*>(fixture_field_type);
 boot.meta.class_from_type=reinterpret_cast<void*>(fixture_class_from_type);
 {
  TestObject inner{&inner_class},keeper{&keeper_class,&inner},unrelated{&unrelated_class};
  Root direct(&inner),wrapped(&keeper),other(&unrelated);
  assert(today_promise(direct)==&inner);
  assert(today_promise(wrapped)==&inner&&wrapped.get()==&keeper);
  assert(today_promise(other)==&unrelated);
  keeper.promise=nullptr;
  try{today_promise(wrapped);assert(false);}catch(const Failure &f){assert(f.where=="Today inner promise");}
  promise_field_type=&bool_class;
  try{today_promise(wrapped);assert(false);}catch(const Failure &f){assert(f.where=="Today list type");}
 }
 assert(roots==0);
 boot={};
}
}

static void *fixture_symbol(void *,const char *name){
 if(std::strcmp(name,"il2cpp_class_get_name")==0)return reinterpret_cast<void*>(fixture_class_name);
 if(std::strcmp(name,"il2cpp_class_get_namespace")==0)return reinterpret_cast<void*>(fixture_class_namespace);
 if(std::strcmp(name,"il2cpp_class_is_valuetype")==0)return reinterpret_cast<void*>(fixture_value_type);
 return nullptr;
}

int main(){
 test_today_promise();
 const int64_t now=10000;
 Gym a;a.fort_id="A";a.enabled=a.friendly=true;a.slots=5;a.lat=37;a.lon=-122;
 Gym b=a;b.fort_id="B";b.lat+=0.0004;
 defenders.done_ms=1;
 session.command.deploy=true;session.command.token=1;session.command.radius_m=1000;
 session.target=a;session.stage=Stage::Deploy;session.deploy_from=session.deploy_started=now;
 record_completed_rounds(2);
 assert(session.completed_rounds==2&&session.activity_completed_rounds==2);

 // A different gym can report first. Neither that result nor an older attempt at A owns this step.
 reported={"B",-2,now+1};step_deploy(Permission{},now+2);
 assert(session.stage==Stage::Deploy&&quarantine.empty()&&deploy_possible());
 reported={"A",-2,now-1};step_deploy(Permission{},now+3);
 assert(session.stage==Stage::Deploy&&quarantine.empty());

 // All tagged defenders have the same species. Only A already has it.
 std::vector<pgr_gym::Defender> candidates;
 for(int i=1;i<=25;++i)candidates.push_back({uint64_t(i),242,500+i,true,true,false});
 assert(!pgr_gym::choose(candidates,{242},false));
 reported={"A",-2,now+4};step_deploy(Permission{},now+4);
 assert(session.stage==Stage::Settle&&deploy_possible()&&quarantine.size()==1);
 assert(session.completed_rounds==0&&session.activity_completed_rounds==2);
 auto pick=[&](int64_t t){
  return select_target({a,b},a.lat,a.lon,session.command,quarantine,t,1000000,a.lat,a.lon,deploy_possible());
 };
 assert(pick(now+5)==1&&pick(now+4+pgr_gym::kNoMatchMs-1)==1);
 assert(pick(now+4+pgr_gym::kNoMatchMs)==0);
 assert(pgr_gym::choose(candidates,{},false)==1);

 // A recently won gym must still enter placement. Only its own success counts.
 session.target=b;record_completed_rounds(1);after_clear(now+10,true);
 assert(session.completed_rounds==1&&session.activity_completed_rounds==3);
 assert(session.stage==Stage::Deploy&&session.tally.defeated==1);
 reported={"A",1,now+11};step_deploy(Permission{},now+11);
 assert(session.stage==Stage::Deploy&&session.tally.deployed==0);
 reported={"B",1,now+12};step_deploy(Permission{},now+12);
 assert(session.tally.deployed==1&&defenders.forts.count("B"));

 // A server refusal still uses the longer deployment retry interval.
 session.target=a;after_clear(now+20,false);
 reported={"A",-1,now+21};step_deploy(Permission{},now+21);
 assert(session.stage==Stage::Settle&&quarantine.at("A")==now+21+kDeployDeclinedSkipMs);
 assert(session.tally.deployed==1&&deploy_possible());
 session.command.deploy=false;assert(!deploy_possible());
 finish("done","Done");
 assert(session.completed_rounds==0&&session.activity_completed_rounds==0);
 std::puts("PASS Auto Gym: round totals across gyms, next placement and post-battle deployment");
}
