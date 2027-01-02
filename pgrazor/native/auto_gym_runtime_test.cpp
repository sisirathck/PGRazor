// Exercise the production target selection and placement transitions without a live game.
#include "auto_gym.cpp"
#include <cassert>

static PgrGymDeployNote reported;
PgrGymDeployNote pgr_gym_last_deploy(){return reported;}
void pgr_gym_battle_won(const char*){}
void pgr_gym_allow_neutral(bool){}
extern "C" const void *pgrazor_runtime_transport_api(uint32_t){return nullptr;}
extern "C" const void *pgrazor_runtime_metadata_api(uint32_t){assert(false);return nullptr;}

int main(){
 const int64_t now=10000;
 Gym a;a.fort_id="A";a.enabled=a.friendly=true;a.slots=5;a.lat=37;a.lon=-122;
 Gym b=a;b.fort_id="B";b.lat+=0.0004;
 defenders.done_ms=1;
 session.command.deploy=true;session.command.token=1;session.command.radius_m=1000;
 session.target=a;session.stage=Stage::Deploy;session.deploy_from=session.deploy_started=now;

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
 auto pick=[&](int64_t t){
  return select_target({a,b},a.lat,a.lon,session.command,quarantine,t,1000000,a.lat,a.lon,deploy_possible());
 };
 assert(pick(now+5)==1&&pick(now+4+pgr_gym::kNoMatchMs-1)==1);
 assert(pick(now+4+pgr_gym::kNoMatchMs)==0);
 assert(pgr_gym::choose(candidates,{},false)==1);

 // A recently won gym must still enter placement. Only its own success counts.
 session.target=b;after_clear(now+10,true);
 assert(session.stage==Stage::Deploy&&session.tally.defeated==1);
 reported={"A",1,now+11};step_deploy(Permission{},now+11);
 assert(session.stage==Stage::Deploy&&session.tally.deployed==0);
 reported={"B",1,now+12};step_deploy(Permission{},now+12);
 assert(session.tally.deployed==1&&defenders.forts.count("B"));

 // A server refusal still uses the longer deployment retry interval and marks skipped_gyms.
 session.target=a;after_clear(now+20,false);
 reported={"A",-1,now+21};step_deploy(Permission{},now+21);
 assert(session.stage==Stage::Settle&&quarantine.at("A")==now+21+kDeployDeclinedSkipMs&&session.skipped_gyms.count("A"));
 assert(session.tally.deployed==1&&deploy_possible());

 // Max 20 defenders (-3) finishes cleanly; empty bag (-4) stops with error.
 session.active=true;session.target=b;after_clear(now+30,false);
 reported={"B",-3,now+31};step_deploy(Permission{},now+31);
 assert(!session.active);
 session.active=true;defenders.done_ms=1;session.command.deploy=true;session.command.token=2;session.target=b;after_clear(now+40,false);
 reported={"B",-4,now+41};step_deploy(Permission{},now+41);
 assert(!session.active);

 // P1 skips locked gyms immediately instead of waiting out the lockout.
 session.active=true;session.command.deploy=true;session.command.token=3;session.priority=1;
 session.target=a;session.stage=Stage::Deploy;session.lockout_end=wall_ms()+60000;session.won=false;
 session.skipped_gyms.clear();
 step_deploy(Permission{},now+50);
 assert(session.stage==Stage::Settle&&session.skipped_gyms.count("A"));

 // Deploy-as-you-go: record_discovered tracks unique free gyms monotonically; pick_discovered_free picks nearest to action coords.
 session=Session{};session.active=true;defenders.done_ms=1;defenders.forts.clear();quarantine.clear();
 session.command.deploy=true;session.command.radius_m=10000;session.command.max_run_minutes=12;
 session.session_started_ms=now;session.anchor_lat=37.0;session.anchor_lon=-122.0;
 session.action_lat=37.0;session.action_lon=-122.0;
 Gym c=a;c.fort_id="C";c.lat=37.01;c.lon=-122.0;
 Gym d=a;d.fort_id="D";d.lat=37.002;d.lon=-122.0;
 record_discovered({c,d},1000000);
 assert(session.free_found_total==2&&session.discovered_free.size()==2);
 Permission perm{};perm.lat=37.05;perm.lon=-122.0;
 Gym picked;
 assert(pick_discovered_free(perm,now,1000000,&picked)>=0&&picked.fort_id=="D");
 defenders.forts.insert("D");session.discovered_free.erase("D");
 record_discovered({c,d},1000000);
 assert(session.free_found_total==2&&session.discovered_free.size()==1);
 assert(pick_discovered_free(perm,now,1000000,&picked)>=0&&picked.fort_id=="C");
 session.command.max_run_minutes=1;session.session_started_ms=1;
 assert(pick_discovered_free(perm,60000,1000000,&picked)<0);

 // Return to starting point when finishing far from the anchor.
 session=Session{};session.active=true;session.command.token=4;session.command.deploy=true;
 session.anchor_lat=37.0;session.anchor_lon=-122.0;
 session.cur_lat=37.01;session.cur_lon=-122.0;
 complete_session("P1 complete: 2 free found, 2 placed",now);
 assert(session.active&&session.returning_to_start&&session.stage==Stage::Travel);
 assert(session.target.lat==37.0&&session.target.lon==-122.0&&session.target.fort_id.empty());
 Permission far{};far.lat=37.01;far.lon=-122.0;
 step_travel(far,now+1000);
 assert(session.active&&session.returning_to_start);
 Permission home{};home.lat=37.0;home.lon=-122.0;
 step_travel(home,now+2000);
 assert(!session.active);

 // Finishing already at the anchor completes immediately without extra travel.
 session=Session{};session.active=true;session.command.token=5;session.command.deploy=true;
 session.anchor_lat=37.0;session.anchor_lon=-122.0;
 session.cur_lat=37.0;session.cur_lon=-122.0;
 complete_session("P1 complete",now);
 assert(!session.active);

 session.command.deploy=false;assert(!deploy_possible());

 // Coin cap respects skip_on_coin_cap and checks actual earned coins only (ignores expected coins).
 session=Session{};session.active=true;session.today_ready=true;session.today_degraded=false;
 session.today_earned=49;session.today_expected=50;
 session.today_ages_sec={600};session.today_at_ms=10000;
 session.command.skip_on_coin_cap=false;
 assert(!session_coin_cap_reached(11000));
 session.command.skip_on_coin_cap=true;
 assert(!session_coin_cap_reached(11000));
 session.today_earned=50;
 assert(session_coin_cap_reached(11000));
 session.command.skip_on_coin_cap=false;
 assert(!session_coin_cap_reached(11000));
 assert(expected_coins_at({599,599},0)==0);
 assert(expected_coins_at({599,599},1000)==2);
 assert(expected_coins_at({30000,600},0)==50);

 // P1 placement cap honors max_place_defenders; free_neutral_only skips enemy discovery and stops at cap.
 session=Session{};session.active=true;defenders.done_ms=1;defenders.forts.clear();
 session.command.deploy=true;session.command.max_place_defenders=4;session.command.target_defenders=5;
 session.command.free_neutral_only=true;session.command.radius_m=10000;
 session.anchor_lat=37.0;session.anchor_lon=-122.0;
 assert(p1_defender_cap()==4);
 Gym enemy_g;enemy_g.fort_id="E";enemy_g.enabled=true;enemy_g.friendly=false;enemy_g.neutral=false;
 enemy_g.slots=2;enemy_g.lat=37.001;enemy_g.lon=-122.0;
 record_discovered({enemy_g},1000000);
 assert(session.discovered_enemy.empty());
 defenders.forts={"X1","X2","X3","X4"};
 assert(pick_discovered_free(perm,now,1000000,&picked)<0);

 // Degraded Today telemetry does not clamp max_place_defenders when skip_on_coin_cap is false.
 session.today_degraded=true;session.command.skip_on_coin_cap=false;session.command.max_place_defenders=12;
 assert(p1_defender_cap()==12);
 session.command.skip_on_coin_cap=true;
 assert(p1_defender_cap()==5);

 auto start_free_only=[&](bool walk){
  session=Session{};session.active=true;session.command.token=finished_token+1;
  session.command.deploy=true;session.command.free_neutral_only=true;session.command.walk=walk;
  session.session_started_ms=now;
  session.anchor_lat=a.lat;session.anchor_lon=a.lon;
  session.cur_lat=a.lat+0.001;session.cur_lon=a.lon;
 };
 for(bool walk:{false,true}){
  start_free_only(walk);
  const int64_t deadline=now+45000;
  enter(walk?Stage::Travel:Stage::Sweep,now);
  assert(!finish_if_placement_idle(now+30000));
  next(now+35000,"That gym changed; looking again");
  enter(Stage::Travel,now+40000);
  next(now+44000,"That gym changed; looking again");
  enter(Stage::Travel,deadline-1);
  assert(!finish_if_placement_idle(deadline-1));
  const uint64_t token=session.command.token;
  assert(finish_if_placement_idle(deadline));
  assert(!session.active&&finished_token==token&&!pgr_auto_gym_deploy_window());
 }

 // An extended cooldown can span stages and the original deadline. Its first clear pulse
 // starts a fresh window and the cooldown also leaves the activity's run budget intact.
 for(bool walk:{false,true}){
  start_free_only(walk);
  session.command.max_run_minutes=1;
  enter(walk?Stage::Travel:Stage::Sweep,now);
  session.command.cooldown_ms=90000;
  assert(!finish_if_placement_idle(now+2000));
  enter(Stage::Deploy,now+5000);
  assert(!finish_if_placement_idle(now+91000));
  assert(remaining_budget_ms(now+91000)==58000);
  session.command.cooldown_ms=0;
  const int64_t cleared=now+92000;
  assert(!finish_if_placement_idle(cleared));
  assert(remaining_budget_ms(cleared)==58000);
  enter(Stage::Travel,cleared+10000);
  assert(!finish_if_placement_idle(cleared+44999));
  assert(finish_if_placement_idle(cleared+45000)&&!session.active);
 }

 // The response timestamp, including a confirmation at the deadline, starts the next window.
 start_free_only(true);
 const int64_t confirmed=now+45000;
 session.target=a;session.stage=Stage::Deploy;session.deploy_from=session.deploy_started=confirmed-5000;
 reported={"A",1,confirmed};
 assert(finish_if_placement_idle(confirmed+100));
 assert(session.active&&session.tally.deployed==1&&session.last_placement_ms==confirmed);
 session.target=b;session.stage=Stage::Deploy;session.deploy_from=session.deploy_started=confirmed+10000;
 reported={"B",-1,confirmed+12000};
 step_deploy(Permission{},confirmed+12000);
 assert(session.stage==Stage::Settle&&session.last_placement_ms==confirmed);
 session.target=b;session.stage=Stage::Deploy;session.deploy_from=session.deploy_started=confirmed+40000;
 reported={"A",1,confirmed+43000};
 assert(!finish_if_placement_idle(confirmed+44999));
 assert(finish_if_placement_idle(confirmed+45000)&&!session.active);

 start_free_only(false);
 session.command.free_neutral_only=false;
 assert(!finish_if_placement_idle(now+45000)&&session.active);

 std::puts("PASS Auto Gym: placement, caps, retries, returns, and free/neutral placement timeout");
}

// Isolated fixture runs without the optional live service.
extern "C" const void *pgrazor_vgp_controller_api(uint32_t){return nullptr;}
