// Exercise Today binding, gym placement, and battle recovery without a live game.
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
static int repeat_stops=0;
static void fixture_repeat_stop(uint64_t){++repeat_stops;}
extern "C" const void *pgrazor_gym_repeat_api(uint32_t version){
 static PgrGymRepeatApi api{};
 api.size=sizeof(api);
 api.stop=fixture_repeat_stop;
 return version==PGR_GYM_REPEAT_API_VERSION?&api:nullptr;
}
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

static void test_battle_recovery(){
 const int64_t start=10000, watch=start+kPrepStuckMs, timeout=watch+kBattleTransitionTimeoutMs;
 auto begin=[&](bool repeat){
  session=Session{};session.command.token=1;session.target.fort_id="stuck";
  session.battle_ms=start;session.repeat_armed=repeat;enter(Stage::Battle,start);
 };

 // A fighting screen can remain up well beyond the transition timeout.
 begin(true);
 assert(!watch_battle_transition(watch,false,true,false,false,true));
 assert(!watch_battle_transition(timeout+1,false,true,false,false,true));
 assert(session.stage==Stage::Battle&&repeat_stops==0);

 // A stale repeat session parked on a team screen gives way to normal exit handlers.
 assert(!watch_battle_transition(watch,false,false,true,false,true));
 assert(!watch_battle_transition(timeout-1,false,false,true,false,true));
 assert(watch_battle_transition(timeout,false,false,true,false,true));
 assert(session.stage==Stage::Leave&&session.why==Why::Failed&&!session.repeat_armed);
 assert(repeat_stops==1&&quarantine.at("stuck")==timeout+kFailSkipMs);

 // A map-ready sample interrupted by another UI cannot authorize a movement handoff.
 assert(!leave_map_confirmed(timeout+1,true));
 assert(!leave_map_confirmed(timeout+kActionMs,false));
 assert(!leave_map_confirmed(timeout+kActionMs+1,true));
 assert(leave_map_confirmed(timeout+2*kActionMs+1,true));

 // Both dimensions can be unavailable while the game is between screens.
 begin(false);
 assert(!watch_battle_transition(watch,false,false,false,false,false));
 assert(!watch_battle_transition(timeout-1,false,false,false,false,false));
 assert(watch_battle_transition(timeout,false,false,false,false,false));
 assert(session.stage==Stage::Leave&&repeat_stops==1);

 // A blocking dialog masks the combat screen underneath it. A transient one clearing
 // before the deadline resets the timer. A persistent one must leave the battle.
 begin(true);
 assert(!watch_battle_transition(watch,false,true,false,true,true));
 assert(!watch_battle_transition(timeout-1,false,true,false,false,true));
 assert(!watch_battle_transition(timeout,false,true,false,true,true));
 assert(watch_battle_transition(timeout+kBattleTransitionTimeoutMs,false,true,false,true,true));
 assert(session.stage==Stage::Leave&&repeat_stops==2);

 // Without repeat, the normal approach/prep/continue handlers own that screen.
 begin(false);
 assert(!watch_battle_transition(watch,false,false,true,false,false));
 assert(!watch_battle_transition(timeout,false,false,true,false,false));
 assert(session.stage==Stage::Battle);

 session=Session{};
 quarantine.clear();
}
static void test_leave_and_team_recovery(){
 // A covered modal must not block closing a foreground screen such as PickTeamUIController.
 assert(leave_modal_blocks(true,true,2,true));
 assert(!leave_modal_blocks(true,false,2,true));
 assert(!leave_modal_blocks(true,true,1,true));
 assert(!leave_modal_blocks(true,true,2,false));
 assert(!leave_modal_blocks(false,true,2,true));

 const std::string summary=leave_state_summary(false,true,true,false,false,false,false,false,false,false,
  true,false,false,false,true,true,false,false,false,"Niantic.Holoholo.Gym.PickTeamUIController");
 assert(summary.find("top=Niantic.Holoholo.Gym.PickTeamUIController")!=std::string::npos);
 assert(summary.find("gymActive=1 mapReady=0")!=std::string::npos);
 assert(summary.find("modal(covered)")!=std::string::npos);
 assert(summary.find("approach(covered)")!=std::string::npos);
 assert(summary.find("pickTeam")!=std::string::npos);

 // After leaving PickTeamUIController cleanly, Why::NoTeam finishes without cleanup failure.
 session=Session{};session.active=true;session.command.token=7;session.why=Why::NoTeam;
 left(20000);
 assert(!session.active&&finished_token==7);
 finished_token=0;
 session=Session{};
}
static void test_scout_results(){
 const int64_t now=10000;
 session=Session{};
 session.target.fort_id="enemy";
 session.target.slots=5;
 ScoutRequest request;
 request.fort="enemy";
 request.slots=5;
 request.started=now;
 record_scout(request,now+4000,PgrGymEstimate::Unavailable);
 assert(!session.assessments.at("enemy").can_battle(session.target,now+4000));
 assert(session.assessments.at("enemy").deferred(session.target,now+4000));
 record_scout(request,now+5000,PgrGymEstimate::Winnable,12);
 assert(session.assessments.at("enemy").can_battle(session.target,now+5000));
 assert(!session.assessments.at("enemy").can_battle(session.target,now+kScoutFreshMs));
 assert(session.stage==Stage::Idle);
 session=Session{};
}
int main(){
 test_today_promise();
 test_scout_results();
 test_battle_recovery();
 test_leave_and_team_recovery();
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
 // Recording a placement can start the location cooldown before Auto Gym reads the result.
 session.command.cooldown_ms=120000;
 reported={"A",1,now+11};step_deploy(Permission{},now+11);
 assert(session.stage==Stage::Deploy&&session.tally.deployed==0&&session.deploy_started==0);
 reported={"B",1,now+12};step_deploy(Permission{},now+12);
 assert(session.stage==Stage::Settle&&session.tally.deployed==1&&defenders.forts.count("B"));
 session.command.cooldown_ms=0;

 // A server refusal still uses the longer deployment retry interval.
 session.target=a;after_clear(now+20,false);
 reported={"A",-1,now+21};step_deploy(Permission{},now+21);
 assert(session.stage==Stage::Settle&&quarantine.at("A")==now+21+kDeployDeclinedSkipMs);
 assert(session.tally.deployed==1&&deploy_possible());

 // A refusal read in the same clock millisecond must not be handled twice.
 session.target=b;after_clear(now+30,true);
 session.winner_lock=wall_ms()+60000;
 reported={"B",-1,now+31};step_deploy(Permission{},now+31);
 assert(session.stage==Stage::Deploy&&!session.won&&session.lockout_end==session.winner_lock);
 step_deploy(Permission{},now+31+kStepMs);
 assert(session.stage==Stage::Deploy&&session.deploy_started==0&&!quarantine.count("B"));

 session.command.deploy=false;assert(!deploy_possible());
 finish("done","Done");
 assert(session.completed_rounds==0&&session.activity_completed_rounds==0);

 // Even at the win limit, finish the just-won gym's placement before ending the run.
 session.active=true;
 session.command.token=8;
 session.command.deploy=true;
 session.command.max_gyms=1;
 session.target=b;
 assert(!deploy_possible());  // The earlier defender inventory scan is unavailable.
 after_clear(now+40,true);
 assert(session.active&&session.stage==Stage::Deploy&&session.tally.defeated==1);
 reported={"A",1,now+41};step_deploy(Permission{},now+41);
 assert(session.active&&session.stage==Stage::Deploy&&session.tally.deployed==0);
 reported={"B",1,now+42};step_deploy(Permission{},now+42);
 assert(!session.active&&finished_token==8);
 session.active=true;session.command.token=9;session.target=a;session.stage=Stage::Deploy;session.deploy_from=now;
 reported={"B",kGymMissingDefenderTag,now+1};step_deploy(Permission{},now+1);
 assert(session.active);
 reported={"A",kGymMissingDefenderTag,now+2};step_deploy(Permission{},now+2);
 assert(!session.active&&finished_token==9);
 for(Stage phase:{Stage::Heal,Stage::Open,Stage::Approach,Stage::Prep,Stage::Battle}){
  session=Session{};session.target=a;session.gym_ms=now;session.stage=phase;session.repeat_armed=true;
  int stops=repeat_stops;
  assert(!leave_expired_gym(now+kGymTimeMs-1));
  assert(leave_expired_gym(now+kGymTimeMs));
  assert(session.stage==Stage::Leave&&repeat_stops==stops+1);
  assert(quarantine.at("A")==now+kGymTimeMs+kSlowGymSkipMs);
  assert(!leave_expired_gym(now+kGymTimeMs+1));
  session.stage=Stage::Deploy;assert(!leave_expired_gym(now+kGymTimeMs+2));
 }
 std::puts("PASS Auto Gym: battle recovery, round totals and defender placement");
}
