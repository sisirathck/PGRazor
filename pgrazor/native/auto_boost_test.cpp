#include "auto_boost.h"
#include <cassert>
#include <cstdio>
using namespace pgr_auto_boost;
int main(){
 // Masked rendering must still allow boosts on a clear map, and only there.
 assert(map_ready(true,false,0));
 assert(!map_ready(false,false,500));
 assert(map_ready(false,true,350));
 assert(!map_ready(false,true,349));
 assert(!map_ready(true,true,0));   // covered, stale or unobserved
 assert(!map_ready(true,true,-1));  // unsupported observer

 // Legacy B1 parsing stays intact.
 const Config both=parse("B1|1|1"),egg=parse("B1|1|0"),star=parse("B1|0|1"),off=parse("B1|0|0");
 assert(both.valid&&both.egg&&both.star&&!both.incense&&!both.daily_incense);
 assert(egg.valid&&egg.egg&&!egg.star);
 assert(star.valid&&!star.egg&&star.star);
 assert(off.valid&&!off.egg&&!off.star);
 const char *const bads[]={nullptr,"","B1|1","B1|2|0","B1|1|0|1","B2|1|1","B1|1|1x","b1|1|1",
  "B2|2|0|0|0|0|0|0|0|0|0|0","B2|1|100001|0|0|0|0|0|0|0|0|0","B2|1|0|1441|0|0|0|0|0|0|0|0","B2|1|0|0|0|0|0|0|0|0|0|0x"};
 for(const char *bad:bads){const Config c=parse(bad);assert(!c.valid&&!c.egg&&!c.star&&!c.incense&&!c.daily_incense);}

 // Extended B2 parsing.
 const Config b2=parse("B2|1|5|30|1|2|60|1|10|45|1|0");
 assert(b2.valid&&b2.egg&&b2.star&&b2.incense&&b2.daily_incense);
 assert(b2.rules[0].reserve==5&&b2.rules[0].interval_min==30);
 assert(b2.rules[1].reserve==2&&b2.rules[1].interval_min==60);
 assert(b2.rules[2].reserve==10&&b2.rules[2].interval_min==45);
 assert(b2.rules[3].reserve==0&&b2.rules[3].interval_min==0);
 const Config large=parse("B2|1|12000|15|1|25|30|1|3000|60|1|0");
 assert(large.valid&&large.rules[0].reserve==12000&&large.rules[2].reserve==3000);
 assert(!parse("B2|1|100001|15|1|25|30|1|3000|60|1|0").valid);

 // Use the exact slot 26 snapshot format sent by Java, including its request prefix.
 bool observe=false;
 int request=0;
 uint64_t serial=0;
 const Config dashboard=parse_snapshot("B4|0|0|B1|0|0",observe,request,serial);
 assert(dashboard.valid&&observe&&request==0&&serial==0);
 observe=false;
 const Config activity=parse_snapshot("B5|4|4294967310|B2|1|5|30|1|2|60|1|10|45|1|0",observe,request,serial);
 assert(activity.valid&&observe&&request==4&&serial==4294967310ULL);
 assert(activity.daily_incense&&activity.rules[0].reserve==5&&activity.rules[2].interval_min==45);
 observe=false;request=0;serial=0;
 assert(parse_snapshot("B1|1|0",observe,request,serial).egg&&!observe);
 assert(!parse_snapshot("B4|2|1|B2|1|1",observe,request,serial).valid);
 assert(!parse_snapshot("B5|5|1|B1|1|0",observe,request,serial).valid);
 assert(!parse_snapshot("B4|0|0B1|0|0",observe,request,serial).valid);
 assert(!observe&&request==0&&serial==0);

 // Legacy decision helper.
 assert(should_use(true,false,3,100,100));
 assert(!should_use(false,false,3,100,0));
 assert(!should_use(true,true,3,100,0));
 assert(!should_use(true,false,0,100,0));
 assert(!should_use(true,false,3,99,100));

 // Reserve + interval rule helper.
 assert(should_use_rule(true,false,6,5,1000,0,0,30));          // stock > reserve, first use
 assert(!should_use_rule(true,false,5,5,1000,0,0,30));         // stock == reserve -> keep
 assert(!should_use_rule(true,false,3,5,1000,0,0,30));         // stock < reserve -> keep
 assert(!should_use_rule(true,false,10,0,1800000,0,1000,30));  // interval not elapsed
 assert(should_use_rule(true,false,10,0,1801000,0,1000,30));   // interval elapsed
 assert(!should_use_rule(true,true,10,0,9999999,0,0,0));       // already active
 assert(!should_use_rule(false,false,10,0,9999999,0,0,0));     // disabled
 assert(!should_use_rule(true,false,10,0,99,100,0,0));         // settle/backoff wait
 std::puts("PASS auto boost: B1/B2/B4/B5 parsing, reserve, interval, and use decisions");
 return 0;
}
