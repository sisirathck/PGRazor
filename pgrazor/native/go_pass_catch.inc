// GO Pass rank rewards use QuestMapPokemon, whose EncounterType getter reports
// ChallengeQuest even for a pass. Its retained quest proto carries the real source.
constexpr const char* kGoPassEncounterNs="Niantic.Holoholo.Encounter";
constexpr const char* kGoPassQuestProto="Holoholo.Rpc.QuestPokemonEncounterProto";

uint64_t go_pass_encounter_id(void* pokemon) {
    try {
        if(obj_klass(pokemon)!=resolve_class("Niantic.Holoholo.Quests","QuestMapPokemon"))return 0;
        void* getter=require_map_method(obj_klass(pokemon),"bdhi",0,kGoPassQuestProto);
        Root proto(invoke_method(getter,pokemon));
        if(!proto||obj_klass(proto.get())!=resolve_class("Holoholo.Rpc","QuestPokemonEncounterProto"))return 0;
        void* source=find_field_by_name_checked(obj_klass(proto.get()),"EncounterType","Holoholo.Rpc.EncounterType");
        const int event_pass=read_enum_literal(resolve_class("Holoholo.Rpc","EncounterType"),"EventPassReward");
        if(read_field_val<int32_t>(proto.get(),source)!=event_pass)return 0;
        return unbox_val<uint64_t>(call_obj(pokemon,"get_EncounterId"));
    } catch(const Failure&) { return 0; }
}

bool go_pass_catch_enabled() {
    auto tr=transport();
    if(!tr||!tr->sample||!tr->get_string||!tr->get_bool)return false;
    PgrRuntimeTransportSample before{},after{};
    static char raw[pgr_research::kMaxTemplates*(pgr_research::kMaxTemplateBytes+1)+16];
    uint32_t length=0;
    int account_ready=0,foreground=0;
    if(tr->sample(&before)||!before.snapshot_fresh||before.fault||
       tr->get_bool(3,&foreground)||foreground!=1||tr->get_bool(16,&account_ready)||account_ready!=1||
       tr->get_string(13,raw,sizeof(raw),&length)||length>=sizeof(raw)||
       tr->sample(&after)||!after.snapshot_fresh||after.fault||before.snapshot_seq!=after.snapshot_seq)return false;
    pgr_research::Config config;
    return pgr_research::parse(raw,length,config)&&(config.story&pgr_research::kStoryOther);
}

struct GoPassCatch {
    Root state, pokemon;
    std::string account;
    uint64_t encounter=0;
    int64_t launched_ms=0,next_result_check=0;
    bool summary_pressed=false,details_pressed=false;
};
GoPassCatch go_pass_catch;
Root go_pass_modal_pressed;
Root go_pass_modal_action;
int64_t go_pass_modal_check=0;

void step_go_pass_modal(uint64_t tid) {
    const int64_t now=clock_ms();
    if(now<go_pass_modal_check)return;
    go_pass_modal_check=now+250;
    Root gui(pgr_menu_open_top_gui());
    if(!gui||obj_klass(gui.get())!=resolve_class("Niantic.Holoholo.Quests","EventPassRewardsGuiController")){
        go_pass_modal_pressed.reset();
        go_pass_modal_action.reset();
        return;
    }
    const auto field=[&](const char* name,const char* type){
        return find_field_by_name_checked(obj_klass(gui.get()),name,type);
    };
    // The rank rewards controller's open action is supplied by the stock GO
    // Pass page. If it is still showing granted items, advance to that preview.
    Root open_action(read_field_val<void*>(gui.get(),field("dfde","System.Action")));
    if(!open_action)return;
    Root visibility(read_field_val<void*>(gui.get(),
        field("encounterModalVisibilityController","Niantic.Holoholo.UI.VisibilityController")));
    const bool preview=visibility&&unbox_val<bool>(call_obj(visibility.get(),"get_IsVisible"));
    Root action(preview?open_action.get():read_field_val<void*>(gui.get(),field("dfdd","System.Action")));
    if(!action||(gui.get()==go_pass_modal_pressed.get()&&action.get()==go_pass_modal_action.get()))return;
    if(preview){
        Root canvas(read_field_val<void*>(visibility.get(),find_field_by_name_checked(obj_klass(visibility.get()),
            "canvasGroup","UnityEngine.CanvasGroup")));
        if(!canvas||!unbox_val<bool>(call_obj(canvas.get(),"get_interactable"))||
           !(unbox_val<float>(call_obj(canvas.get(),"get_alpha"))>=0.99f))return;
    }else{
        Root button(read_field_val<void*>(gui.get(),field("itemSkipButton","UnityEngine.UI.Button")));
        if(!button||!unbox_val<bool>(call_obj(button.get(),"get_isActiveAndEnabled"))||
           !unbox_val<bool>(call_obj(button.get(),"IsInteractable")))return;
    }
    void* open=require_map_method(obj_klass(gui.get()),preview?"OnOpenEncounterButton":"OnItemRewardsClaimedButton",0,"System.Void");
    if(pgr_menu_open_top_gui()!=gui.get()||!go_pass_catch_enabled()||!pgr_auto_boost_both_active(tid,md))return;
    go_pass_modal_pressed=Root(gui.get());
    go_pass_modal_action=std::move(action);
    invoke_method(open,gui.get());
}

Root go_pass_details_view(void* gui) {
    auto read=[&](void* object,unsigned id){
        void* field=const_cast<void*>(md->opt_handles[id]);
        return field?Root(read_field_val<void*>(object,field)):Root{};
    };
    Root data=read(gui,H_DET_DATA);
    if(!data||obj_klass(data.get())!=resolve_class("Niantic.Holoholo.UI.Pokemon","PokemonInfoData"))return {};
    Root callback=read(data.get(),H_DET_ON_DISMISSED);
    if(!callback||obj_klass(callback.get())!=resolve_class("System","Action")||
       read(gui,H_DET_CALLBACK).get()!=callback.get())return {};
    return read(callback.get(),H_DET_DELEGATE_TARGET);
}

uint64_t go_pass_view_caught_id(void* view) {
    if(!view||obj_klass(view)!=resolve_class(kGoPassEncounterNs,"EncounterViewPokemonState")||
       call_obj(view,"bvxj")!=go_pass_catch.state.get())return 0;
    void* field=const_cast<void*>(md->opt_handles[H_DET_VIEW_RESP]);
    Root result(field?read_field_val<void*>(view,field):nullptr);
    if(!result||!md->fields[0]||!md->fields[5]||obj_klass(result.get())!=resolve_class("Holoholo.Rpc","CatchPokemonOutProto")||
       read_field_val<int32_t>(result.get(),const_cast<void*>(md->fields[5]))!=md->success)return 0;
    return read_field_val<uint64_t>(result.get(),const_cast<void*>(md->fields[0]));
}

bool go_pass_result_owner(void* object) {
    if(!object||!md||!go_pass_catch.state||clock_ms()-go_pass_catch.launched_ms>60000||
       real_read_account_id()!=go_pass_catch.account||
       go_pass_encounter_id(go_pass_catch.pokemon.get())!=go_pass_catch.encounter)return false;
    const std::string type=obj_class_name(object);
    if(type=="EncounterSummaryGuiController"&&
       obj_klass(object)==resolve_class(kGoPassEncounterNs,"EncounterSummaryGuiController")){
        return call_obj(object,"bvdq")==go_pass_catch.state.get();
    }
    if(type=="EncounterViewPokemonState")return go_pass_view_caught_id(object)!=0;
    if(type!="PokemonInfoGuiController"||
       obj_klass(object)!=resolve_class("Niantic.Holoholo.UI.Pokemon","PokemonInfoGuiController"))return false;
    Root view=go_pass_details_view(object);
    const uint64_t caught=go_pass_view_caught_id(view.get());
    Root pokemon(call_obj(object,"get_CurrentPokemon"));
    return caught&&pokemon&&obj_klass(pokemon.get())==resolve_class("Holoholo.Rpc","PokemonProto")&&
           read_field_val<uint64_t>(pokemon.get(),find_field_by_name_checked(obj_klass(pokemon.get()),
               PGR_GAME_SHARED_METADATA_CPP_H_DET_ID_NAME,"System.UInt64"))==caught;
}

bool step_go_pass_summary() {
    if(!go_pass_catch.state)return false;
    const int64_t now=clock_ms();
    if(now<go_pass_catch.next_result_check)return false;
    go_pass_catch.next_result_check=now+250;
    int ready=0;
    auto tr=transport();
    if(now-go_pass_catch.launched_ms>60000||!tr||!tr->get_bool||tr->get_bool(16,&ready)||ready!=1||
       real_read_account_id()!=go_pass_catch.account){
        go_pass_catch={};
        return false;
    }
    Root gui(pgr_menu_open_top_gui());
    if(!gui||!go_pass_result_owner(gui.get()))return false;
    if(obj_class_name(gui.get())=="PokemonInfoGuiController"){
        void* close=const_cast<void*>(md->opt_handles[H_DET_CLICK]);
        if(close&&!go_pass_catch.details_pressed&&pgr_menu_open_top_gui()==gui.get()){
            go_pass_catch.details_pressed=true;
            invoke_method(close,gui.get());
        }
        return true;
    }
    if(go_pass_catch.summary_pressed)return true;
    Root rect(read_field_val<void*>(gui.get(),find_field_by_name_checked(obj_klass(gui.get()),"okButtonRect","UnityEngine.RectTransform")));
    if(!rect)return true;
    void* lookup=require_map_method(obj_klass(rect.get()),"GetComponentInChildren",1,
                                    "UnityEngine.Component","System.Type");
    Root button;
    bool pgo=false;
    if(void* type=resolve_class_optional("Niantic.Holoholo.UI","PgoButton")){
        Root reflected=type_object_of(type);
        void* args[]={reflected.get()};
        button=Root(invoke_method(lookup,rect.get(),args));
        pgo=bool(button);
    }
    if(!button){
        Root reflected=type_object_of(resolve_class("UnityEngine.UI","Button"));
        void* args[]={reflected.get()};
        button=Root(invoke_method(lookup,rect.get(),args));
    }
    if(!button||!unbox_val<bool>(call_obj(button.get(),"get_isActiveAndEnabled"))||
       !unbox_val<bool>(call_obj(button.get(),pgo?"get_Interactable":"IsInteractable")))return true;
    Root click(call_obj(button.get(),pgo?"get_OnClick":"get_onClick"));
    if(click&&pgr_menu_open_top_gui()==gui.get()&&go_pass_result_owner(gui.get())){
        go_pass_catch.summary_pressed=true;
        call_obj(click.get(),"Invoke");
    }
    return true;
}

bool launch_go_pass_ball(uint64_t tid,Root& state,Root& interaction,Root& pokemon,
                        const std::string& account,uint64_t encounter) {
    Root gui(pgr_menu_open_top_gui());
    if(!gui||obj_klass(gui.get())!=resolve_class(kGoPassEncounterNs,"EncounterGuiController")||
       !unbox_val<bool>(call_obj(state.get(),"get_EncounterStrategyReady"))||
       unbox_val<bool>(call_obj(interaction.get(),"get_IsInPhotoMode"))||
       unbox_val<bool>(call_obj(interaction.get(),"get_PokeballInPlay")))return false;
    void* ar_mode=resolve_class("Niantic.Holoholo.AR","ArMode");
    if(unbox_val<int32_t>(call_obj(interaction.get(),"get_CurrentArMode"))!=read_enum_literal(ar_mode,"NONE"))return false;
    Root ball(call_obj(interaction.get(),"get_Pokeball"));
    if(!ball||!unity_obj_alive(ball.get())||obj_klass(ball.get())!=resolve_class(kGoPassEncounterNs,"Pokeball"))return false;
    int item=unbox_val<int32_t>(call_obj(ball.get(),"get_BallType"));
    Root bag=resolve_di_service("Niantic.Holoholo","IItemBag");
    void* count_args[]={&item};
    if(!bag||item<1||item>3||unbox_val<int32_t>(call_obj(bag.get(),"GetItemCount",1,count_args))<1)return false;
    void* drag=require_map_method(obj_klass(ball.get()),"Drag",1,"System.Boolean","UnityEngine.Vector2");
    void* launch=require_map_method(obj_klass(ball.get()),"Launch",1,"System.Void","UnityEngine.Vector2");
    void* release=require_map_method(obj_klass(ball.get()),"EndDrag",0,"System.Void");
    Root owned_state(state.get()),owned_interaction(interaction.get()),owned_pokemon(pokemon.get());
    const std::string owned_account=account;
    auto current=[&]{
        return state.get()==owned_state.get()&&interaction.get()==owned_interaction.get()&&
               pokemon.get()==owned_pokemon.get()&&pgr_menu_open_top_gui()==gui.get()&&
               call_obj(gui.get(),"bvpx")==owned_state.get()&&call_obj(gui.get(),"bvpy")==owned_interaction.get()&&
               call_obj(owned_interaction.get(),"get_Pokeball")==ball.get()&&
               go_pass_encounter_id(owned_pokemon.get())==encounter&&real_read_account_id()==owned_account;
    };
    if(!current()||!pgr_auto_boost_both_active(tid,md))return false;
    struct Vector2 {float x,y;};
    Vector2 start{0.5f,0.18f};
    void* args[]={&start};
    if(!unbox_val<bool>(invoke_method(drag,ball.get(),args)))return false;
    if(!current())return false;
    if(!go_pass_catch_enabled()||!pgr_auto_boost_both_active(tid,md)){
        invoke_method(release,ball.get());
        return false;
    }
    // A centered upward flick. The game resolves trajectory, collision, stock,
    // result and return through its own ball and encounter states.
    Vector2 flick{0.0f,12.0f};
    args[0]=&flick;
    go_pass_catch={Root(owned_state.get()),Root(owned_pokemon.get()),owned_account,encounter,clock_ms()};
    invoke_method(launch,ball.get(),args);
    if(current()&&unbox_val<bool>(call_obj(owned_interaction.get(),"get_PokeballInPlay")))return true;
    if(current()){
        invoke_method(release,ball.get());
        throw Failure{"GO Pass ball did not enter play"};
    }
    return true;
}
