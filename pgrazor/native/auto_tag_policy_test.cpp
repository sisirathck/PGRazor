#include "auto_tag_policy.h"

#include <cassert>
#include <cstdio>
#include <string>
#include <vector>

namespace {

bool has_tag(const std::vector<pgr_auto_tag::TagSpec> &tags, const std::string &name) {
  for (const auto &t : tags) {
    if (t.name == name) return true;
  }
  return false;
}

}  // namespace

int main() {
  using namespace pgr_auto_tag;

  // 1. Parse config wire format (including country name with spaces).
  Config cfg;
  const char *wire = "T1|1|262143|2000|90|35|50|50|0|United States";
  assert(parse_config(wire, std::strlen(wire), cfg));
  assert(cfg.enabled);
  assert(cfg.mask == 262143);
  assert(cfg.gym_min_cp == 2000);
  assert(cfg.keep_iv_pct == 90);
  assert(cfg.keep_level == 35);
  assert(cfg.pvp_keep_rank[0] == 50);
  assert(cfg.pvp_keep_rank[1] == 50);
  assert(cfg.pvp_keep_rank[2] == 0);
  assert(cfg.country == "United States");

  // Disabled or invalid payloads.
  assert(!parse_config("T0|1|1|2000|90|0|0|0|0|", 22, cfg));
  assert(!parse_config("T1|2|1|2000|90|0|0|0|0|", 22, cfg));
  assert(!parse_config("T1|1|262143|2000|101|0|0|0|0|", 29, cfg));

  // Empty country allowed.
  const char *no_country = "T1|1|262143|2000|90|0|0|0|0|";
  assert(parse_config(no_country, std::strlen(no_country), cfg));
  assert(cfg.country.empty());

  // 2. User example: 93% IV (14/14/14 = 42/45 = 93%), Shiny, XXL, Costume, BG, Evolve, CP 2250, GL #7, Japan.
  const char *jp = "T1|1|262143|2000|90|35|50|50|10|Japan";
  assert(parse_config(jp, std::strlen(jp), cfg));
  Facts f;
  f.attack = 14;
  f.defense = 14;
  f.stamina = 14;
  f.species = 25;
  f.cp = 2250;
  f.level_half = 70; // Lv 35
  f.flags = PGR_TF_FLAG_SHINY | PGR_TF_FLAG_XXL | PGR_TF_FLAG_COSTUME | PGR_TF_FLAG_BACKGROUND;
  f.can_evolve = true;
  f.pvp_rank[0] = 7;  // GL Top 10
  f.pvp_rank[1] = 22; // UL Top 25
  auto tags = evaluate_tags(cfg, f);
  assert(has_tag(tags, "90+ IV"));
  assert(!has_tag(tags, "80+ IV"));
  assert(!has_tag(tags, "100 IV"));
  assert(has_tag(tags, "Lv 35+"));
  assert(has_tag(tags, "GL Top 10"));
  assert(has_tag(tags, "UL Top 25"));
  assert(has_tag(tags, "Shiny"));
  assert(has_tag(tags, "XXL"));
  assert(has_tag(tags, "Costume"));
  assert(has_tag(tags, "BG"));
  assert(has_tag(tags, "evolve"));
  assert(has_tag(tags, "Gym"));
  assert(has_tag(tags, "Japan"));

  // 3. Hundo (100 IV only, not 90+ IV) + Dynamax + Shadow + Raid + Legendary.
  const char *custom="T2|1|8388607|2000|90|35|50|50|10||0|123|Raid|Raids";
  Config storage;
  assert(parse_config(custom,std::strlen(custom),storage));
  assert(!storage.create && storage.scan==123);
  Facts kyogre;
  kyogre.species=382;
  kyogre.flags=PGR_TF_FLAG_RAID | PGR_TF_FLAG_SHADOW;
  kyogre.mighty=true;
  auto matches=evaluate_tags(storage,kyogre);
  assert(has_tag(matches,"Raids") && has_tag(matches,"Shadow"));
  assert(has_tag(matches,"Legendary") && has_tag(matches,"Primal-capable"));
  assert(has_tag(matches,"Mighty") && !has_tag(matches,"Mythical"));
  Facts hundo;
  hundo.species=150;
  hundo.attack = 15; hundo.defense = 15; hundo.stamina = 15;
  hundo.flags = PGR_TF_FLAG_DYNAMAX | PGR_TF_FLAG_SHADOW | PGR_TF_FLAG_RAID | PGR_TF_FLAG_RARE;
  Config hcfg = cfg;
  hcfg.mask |= RULE_HUNDO;
  auto htags = evaluate_tags(hcfg, hundo);
  assert(has_tag(htags, "100 IV"));
  assert(!has_tag(htags, "90+ IV"));
  assert(has_tag(htags, "Dynamax"));
  assert(has_tag(htags, "Shadow"));
  assert(has_tag(htags, "Raid"));
  assert(has_tag(htags, "Legendary"));
  // With RULE_HUNDO off and RULE_IV_TIERS on, 15/15/15 does not emit 100 IV or 90+ IV.
  auto htags_off = evaluate_tags(cfg, hundo);
  assert(!has_tag(htags_off, "100 IV"));
  assert(!has_tag(htags_off, "90+ IV"));
  // Shundo tags depend on trade_known and permanent blockers.
  hcfg.mask = RULE_HUNDO | RULE_SHUNDO;
  hundo.flags = PGR_TF_FLAG_SHINY;
  hundo.trade_known = true;
  auto st_ok = evaluate_tags(hcfg, hundo);
  assert(has_tag(st_ok, "100 IV") && has_tag(st_ok, "Shundo - Tradable") && !has_tag(st_ok, "Shundo - Non Tradable"));
  hundo.flags |= PGR_TF_FLAG_SHADOW;
  auto st_no = evaluate_tags(hcfg, hundo);
  assert(has_tag(st_no, "100 IV") && has_tag(st_no, "Shundo - Non Tradable") && !has_tag(st_no, "Shundo - Tradable"));
  hundo.trade_known = false;
  auto st_unk = evaluate_tags(hcfg, hundo);
  assert(has_tag(st_unk, "100 IV") && !has_tag(st_unk, "Shundo - Tradable") && !has_tag(st_unk, "Shundo - Non Tradable"));

  // 4. IV tiers respect keep_iv_pct (90% default skips 80+ IV; 80% tags 80+ IV; 0% tags 10+..90+ IV), plus 0% IV nundo.
  Facts f80;
  f80.attack = 12; f80.defense = 12; f80.stamina = 12;
  assert(!has_tag(evaluate_tags(cfg, f80), "80+ IV"));
  Config cfg80 = cfg;
  cfg80.keep_iv_pct = 80;
  auto t80 = evaluate_tags(cfg80, f80);
  assert(has_tag(t80, "80+ IV"));
  assert(!has_tag(t80, "70+ IV"));
  Config cfg0 = cfg;
  cfg0.keep_iv_pct = 0;
  Facts f15;
  f15.attack = 2; f15.defense = 2; f15.stamina = 3; // 15%
  assert(has_tag(evaluate_tags(cfg0, f15), "10+ IV"));

  Facts nundo;
  nundo.attack = 0; nundo.defense = 0; nundo.stamina = 0;
  auto tn = evaluate_tags(cfg, nundo);
  assert(has_tag(tn, "0% IV"));
  assert(!has_tag(tn, "10+ IV"));

  // 5. Location rule unchecked skips country tag; Hatched multi-tags cleanly.
  cfg.mask = RULE_ALL & ~RULE_LOCATION;
  f.hatched = true;
  auto no_loc = evaluate_tags(cfg, f);
  assert(!has_tag(no_loc, "Japan"));
  assert(has_tag(no_loc, "Shiny"));
  assert(has_tag(no_loc, "Hatched"));
  cfg.mask = RULE_ALL & ~RULE_HATCHED;
  auto no_hatch = evaluate_tags(cfg, f);
  assert(!has_tag(no_hatch, "Hatched"));
  assert(has_tag(no_hatch, "Shiny"));

  // 6. Master switch off produces no tags.
  cfg.enabled = false;
  assert(evaluate_tags(cfg, f).empty());

  // 7. Sanitization strips pipe/control chars and caps UTF-8 length cleanly.
  assert(sanitize_country("Bad|Name", 8).empty());
  assert(sanitize_country("  India  ", 9) == "India");
  assert(sanitize_country("A\nB", 3).empty());

  // 8. PvP tier boundaries respect keep_rank (including disabled leagues = 0).
  assert(pvp_tier_tag("GL", 1, 0).empty());
  assert(pvp_tier_tag("GL", 1, 10) == "GL Top 10");
  assert(pvp_tier_tag("GL", 11, 10).empty());
  assert(pvp_tier_tag("GL", 1, 50) == "GL Top 10");
  assert(pvp_tier_tag("UL", 11, 50) == "UL Top 25");
  assert(pvp_tier_tag("GL", 50, 50) == "GL Top 50");
  assert(pvp_tier_tag("UL", 99, 50).empty());
  assert(pvp_tier_tag("UL", 99, 100) == "UL Top 100");
  assert(pvp_tier_tag("GL", 120, 150) == "GL Top 150");
  assert(pvp_tier_tag("GL", 120, 50).empty());

  // Stale lower-tier IV and higher-rank PvP tags stay in managed_tag_keys for cleanup.
  Config cleanup_cfg = cfg;
  cleanup_cfg.enabled = true;
  cleanup_cfg.mask = RULE_IV_TIERS | RULE_PVP;
  cleanup_cfg.keep_iv_pct = 90;
  cleanup_cfg.pvp_keep_rank[0] = 10;
  cleanup_cfg.pvp_keep_rank[1] = 0;
  cleanup_cfg.pvp_keep_rank[2] = 0;
  Facts cleanup_f{};
  cleanup_f.species = 25;
  cleanup_f.attack = 12; cleanup_f.defense = 12; cleanup_f.stamina = 12;
  auto cleanup_keys = managed_tag_keys(cleanup_cfg, cleanup_f, true);
  auto has_ck = [&](const std::string &k) {
    return std::find(cleanup_keys.begin(), cleanup_keys.end(), normalize(k)) != cleanup_keys.end();
  };
  assert(has_ck("40+ IV") && has_ck("80+ IV") && has_ck("GL Top 25") && has_ck("UL Top 100"));

  // 9. Eggs are never auto-tagged.
  cfg.enabled = true;
  cfg.mask = RULE_ALL;
  Facts egg = f;
  egg.is_egg = true;
  assert(evaluate_tags(cfg, egg).empty());

  // 10. Custom Gym CP threshold.
  cfg.gym_min_cp = 2500;
  assert(!has_tag(evaluate_tags(cfg, f), "Gym"));
  f.cp = 2500;
  assert(has_tag(evaluate_tags(cfg, f), "Gym"));

  // 11. Trade eligibility (permanent blockers only) + Can be traded - Special + Meltan/Melmetal + Zygarde/Eternatus.
  cfg.mask = RULE_TRADABLE | RULE_SPECIAL_TRADE | RULE_EVOLVE | RULE_CANT_EVOLVE | RULE_MAXED;
  Facts normal;
  normal.species = 25;
  normal.trade_known = true;
  normal.evolve_known = true;
  normal.can_evolve = true;
  normal.power_up_known = true;
  normal.can_power_up = true;
  auto nt = evaluate_tags(cfg, normal);
  assert(has_tag(nt, "Can be traded - Regular") && !has_tag(nt, "Untradable") && !has_tag(nt, "Can be traded - Special"));
  assert(has_tag(nt, "evolve") && !has_tag(nt, "Can't evolve") && !has_tag(nt, "Maxed"));

  // Evolving swaps evolve -> Can't evolve, and maxing adds Maxed.
  normal.can_evolve = false;
  normal.can_power_up = false;
  auto evolved = evaluate_tags(cfg, normal);
  assert(!has_tag(evolved, "evolve") && has_tag(evolved, "Can't evolve") && has_tag(evolved, "Maxed"));

  // Permanent blockers mark Untradable and suppress Can be traded - Special.
  Facts traded = normal;
  traded.already_traded = true;
  traded.flags = PGR_TF_FLAG_SHINY;
  auto tt = evaluate_tags(cfg, traded);
  assert(has_tag(tt, "Untradable") && !has_tag(tt, "Can be traded - Regular") && !has_tag(tt, "Can be traded - Special"));

  Facts shadow = normal;
  shadow.flags = PGR_TF_FLAG_SHADOW | PGR_TF_FLAG_BACKGROUND;
  assert(has_tag(evaluate_tags(cfg, shadow), "Untradable"));
  assert(!has_tag(evaluate_tags(cfg, shadow), "Can be traded - Special"));

  Facts purified = normal;
  purified.is_purified = true;
  auto pt = evaluate_tags(cfg, purified);
  assert(has_tag(pt, "Can be traded - Regular") && has_tag(pt, "Can be traded - Special"));

  Facts meltan = normal;
  meltan.species = 808;
  meltan.is_mythical = true;
  meltan.mythical_known = true;
  auto mt = evaluate_tags(cfg, meltan);
  assert(has_tag(mt, "Can be traded - Regular") && has_tag(mt, "Can be traded - Special"));

  Facts mew = meltan;
  mew.species = 151;
  auto mewt = evaluate_tags(cfg, mew);
  assert(has_tag(mewt, "Untradable") && !has_tag(mewt, "Can be traded - Special"));

  Facts zygarde = normal;
  zygarde.species = 718;
  assert(has_tag(evaluate_tags(cfg, zygarde), "Untradable"));
  assert(!has_tag(evaluate_tags(cfg, zygarde), "Can be traded - Special"));

  Facts eternatus = normal;
  eternatus.species = 890;
  assert(has_tag(evaluate_tags(cfg, eternatus), "Untradable"));

  Facts fused = normal;
  fused.is_fused = true;
  assert(has_tag(evaluate_tags(cfg, fused), "Untradable"));

  Facts bad = normal;
  bad.is_bad = true;
  assert(has_tag(evaluate_tags(cfg, bad), "Untradable"));

  // Unknown trade/evolve/power-up facts do not emit tags or removable keys.
  Facts unknown;
  unknown.species = 25;
  auto unk_tags = evaluate_tags(cfg, unknown);
  assert(!has_tag(unk_tags, "Can be traded - Regular") && !has_tag(unk_tags, "Untradable"));
  assert(!has_tag(unk_tags, "Can't evolve") && !has_tag(unk_tags, "Maxed"));
  auto unk_keys = managed_tag_keys(cfg, unknown, false);
  assert(unk_keys.empty());

  // Known facts produce normalized removable keys respecting aliases and enabled rules only.
  cfg.names["Can be traded - Regular"] = "TradeOK";
  cfg.names["Can't evolve"] = "FinalStage";
  auto keys = managed_tag_keys(cfg, normal, false);
  auto has_key = [&](const std::string &k) {
    return std::find(keys.begin(), keys.end(), normalize(k)) != keys.end();
  };
  assert(has_key("TradeOK") && has_key("Untradable") && has_key("Can be traded - Special"));
  assert(has_key("evolve") && has_key("FinalStage") && has_key("Maxed"));
  assert(!has_key("Shiny") && !has_key("Japan"));

  std::puts("PASS auto_tag_policy");
  return 0;
}
