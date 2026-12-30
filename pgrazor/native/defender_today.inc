// Read the same Today data as the Research UI without changing the active tab.
// Ported from old_dev and adapted to PGR_VR_PHASE_ENCOUNTER.
struct TodayRefresh {
 Root request,service;
 int64_t next=0,started=0;
 int attempts=0;
 std::string player;
};
TodayRefresh today;
inline std::string today_class(void *o){
 require(o,"Today object");
 return fn<const char*(*)(void*)>(exp("class_get_name"))(klass(o));
}
inline void *today_field(void *o,const char *name,bool object){
 void *f=nullptr;
 try{f=field_info(klass(o),name);}
 catch(const Failure&){
  if(name[0]<'A'||name[0]>'Z')throw;
  std::string backing(name);
  backing[0]+='a'-'A';
  backing+="_";
  f=field_info(klass(o),backing.c_str());
 }
 void *t=fn<void*(*)(void*)>(boot.meta.field_get_type)(f);
 void *k=fn<void*(*)(void*)>(boot.meta.class_from_type)(t);
 require(k,"Today field type");
 if(object)require(!fn<bool(*)(void*)>(exp("class_is_valuetype"))(k),"Today list type");
 return f;
}
inline void *today_promise(const Root &request){
 if(today_class(request.get())!="PromiseKeeper`1")return request.get();
 auto class_namespace=fn<const char*(*)(void*)>(exp("class_get_namespace"));
 if(std::strcmp(class_namespace(klass(request.get())),"Niantic.Holoholo")!=0)return request.get();
 void *field=today_field(request.get(),"promise",true);
 void *promise=read<void*>(request.get(),field);
 require(promise,"Today inner promise");
 return promise;
}
template<class T>T today_number(void *o,const char *name,const char *expected){
 void *f=today_field(o,name,false);
 void *t=fn<void*(*)(void*)>(boot.meta.field_get_type)(f);
 require(fn<void*(*)(void*)>(boot.meta.class_from_type)(t)==cls("System",expected),name);
 return read<T>(o,f);
}
inline Root today_object(void *o,const char *name){
 try{return Root(read<void*>(o,today_field(o,name,true)));}
 catch(const Failure&){return Root(call(o,(std::string("get_")+name).c_str()));}
}
template<class Visit>void today_each(void *o,const char *name,int max,Visit visit){
 Root list=today_object(o,name);
 if(!list)return;
 int n=unbox<int>(call(list.get(),"get_Count"));
 require(n>=0&&n<=max,"Today list size");
 for(int i=0;i<n;i++){
  int index=i;void *args[]={&index};Root item(call(list.get(),"get_Item",1,args));
  if(item)visit(item.get());
 }
}
struct TodayData {
 int coins=-1;
 bool gyms=false;
 std::vector<int64_t> minutes_defended;
 std::string timers;
 std::map<uint64_t,int64_t> ages;
 std::vector<uint64_t> order;
 int active_count=0;
 void section(void *s){
  require(today_class(s)=="TodayViewSectionProto","Today section");
  try{
   Root coin=today_object(s,"Pokecoin");
   if(coin&&today_class(coin.get())=="PokecoinSectionProto"){
    int64_t value=0;
    try{value=today_number<int32_t>(coin.get(),"CoinsEarnedToday","Int32");}
    catch(const Failure&){
     Root boxed(call(coin.get(),"get_CoinsEarnedToday"));
     if(klass(boxed.get())==cls("System","Int32"))value=unbox<int32_t>(boxed.get());
     else if(klass(boxed.get())==cls("System","UInt32"))value=unbox<uint32_t>(boxed.get());
     else{require(klass(boxed.get())==cls("System","Int64"),"Today coin type");value=unbox<int64_t>(boxed.get());}
    }
    if(value>=0&&value<=50)coins=int(value);
   }
  }catch(const Failure&){}
  Root defs=today_object(s,"GymPokemon");
  if(!defs)return;
  if(gyms||today_class(defs.get())!="GymPokemonSectionProto")return;
  gyms=true;
  const int64_t now=wall_ms();
  today_each(defs.get(),"PokemonInGym",20,[&](void *pk){
   require(today_class(pk)=="GymPokemonProto","Today defender");
   int64_t stamp=today_number<int64_t>(pk,"DeployedTimestampMs","Int64");
   if(stamp>0&&stamp<=now){
    const int64_t age=(now-stamp)/1000;
    minutes_defended.push_back(age/60);
    uint64_t id=0;
    try{
     try{id=today_number<uint64_t>(pk,"PokemonId","UInt64");}
     catch(const Failure&){id=uint64_t(today_number<int64_t>(pk,"PokemonId","Int64"));}
     if(id)ages[id]=age;
    }catch(const Failure&){}
    order.push_back(id);
    char buf[40];
    std::snprintf(buf,sizeof(buf),"%lld:%02d:%02d",(long long)(age/3600),int(age/60%60),int(age%60));
    if(!timers.empty())timers+=",";
    timers+=buf;
   }
   ++active_count;
  });
 }
};
inline std::string today_player(){
 Root player=service("Niantic.Holoholo","IPlayerService");
 require(bool(player),"Today player");
 return text(call(player.get(),"get_PlayerId"));
}
// Returns: 1 = data ready, 0 = still in progress, -1 = failed this attempt.
inline int poll_today(int64_t now,TodayData &data){
 if(!today.request){
  if(now<today.next)return -1;
  today.next=now+15000;
  today.player=today_player();
  require(!today.player.empty(),"Today account");
  today.service=service("Niantic.Holoholo.UI.TodayView","IQuestListRpcService");
  require(today.service&&today_class(today.service.get())=="QuestListRpcService","Today service");
  today.started=now;
  ++today.attempts;
  today.request=Root(call(today.service.get(),"UpdateTodayView"));
  return 0;
 }
 auto api=static_cast<const PgrVgpResultsApi*>(pgrazor_vgp_results_api(1));
 require(api&&api->poll,"Today result observer");
 PgrVgpResultsResult out{};
 void *promise=today_promise(today.request);
 const int rc=api->poll(promise,PGR_VR_PHASE_ENCOUNTER,owner,&out);
 Root result;result.h=out.value_handle;
 if(rc==PGR_VR_PENDING&&now-today.started<15000)return 0;
 today.request=Root();
 if(rc!=PGR_VR_DONE)return -1;
 require(today_player()==today.player,"Today account changed");
 auto inner=[&](void *tab){
  if(!tab||today_class(tab)!="CustomizeQuestTabProto")return;
  today_each(tab,"Sections",200,[&](void *s){
   if(data.coins>=0&&data.gyms)return;
   TodayData part;
   try{part.section(s);}catch(const Failure&){part.gyms=false;}
   if(data.coins<0&&part.coins>=0&&part.coins<=50)data.coins=part.coins;
   if(!data.gyms&&part.gyms){
    data.gyms=true;
    data.minutes_defended=part.minutes_defended;
    data.timers=part.timers;
    data.ages=part.ages;
    data.order=part.order;
    data.active_count=part.active_count;
   }
  });
 };
 auto outer=[&](void *tab){
  if(tab&&today_class(tab)=="CustomizeQuestOuterTabProto")
   today_each(tab,"InnerTabs",20,inner);
 };
 if(result&&today_class(result.get())=="GetQuestUiOutProto"){
  try{Root tab=today_object(result.get(),"TodayView");inner(tab.get());}catch(const Failure&){}
  if(data.coins<0||!data.gyms)try{today_each(result.get(),"OuterTabs",12,outer);}catch(const Failure&){}
 }else if(result){
  inner(result.get());
  outer(result.get());
 }
 if(data.coins<0||!data.gyms){
  try{
   void *k=klass(today.service.get());void *want=cls("Holoholo.Rpc","CustomizeQuestOuterTabProto");
   auto next_f=fn<void*(*)(void*,void**)>(exp("class_get_fields"));
   void *iter=nullptr;
   for(int i=0;i<128;i++){
    void *ef=next_f(k,&iter);if(!ef)break;
    if(fn<int(*)(void*)>(boot.meta.field_get_flags)(ef)&0x10)continue;
    void *ft=fn<void*(*)(void*)>(boot.meta.field_get_type)(ef);
    if(fn<void*(*)(void*)>(boot.meta.class_from_type)(ft)==want){
     Root cached(read<void*>(today.service.get(),ef));outer(cached.get());break;
    }
   }
  }catch(const Failure&){}
 }
 if(data.coins>=0){today.next=now+600000;return 1;}
 return -1;
}
