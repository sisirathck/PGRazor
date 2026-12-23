#pragma once

#include <algorithm>
#include <cctype>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>
#include <map>
#include <iterator>

#include "batch_evolution_policy.h"
#include "transfer_facts.h"

namespace pgr_auto_tag {

enum RuleBit : uint32_t {
  RULE_IV_TIERS   = 1u << 0,   // 100 IV, 90+ IV, 80+ IV, ..., 10+ IV
  RULE_NUNDO      = 1u << 1,   // 0% IV (0/0/0)
  RULE_LEVEL      = 1u << 2,   // Lv <keepLevel>+
  RULE_PVP        = 1u << 3,   // GL/UL/ML Top 10 / 25 / 50 / 100 (or keepRank)
  RULE_SHINY      = 1u << 4,   // Shiny
  RULE_SHADOW     = 1u << 5,   // Shadow
  RULE_DYNAMAX    = 1u << 6,   // Dynamax
  RULE_GIGANTAMAX = 1u << 7,   // Gigantamax
  RULE_RAID       = 1u << 8,   // Raid
  RULE_RESEARCH   = 1u << 9,   // Research
  RULE_BACKGROUND = 1u << 10,  // BG
  RULE_COSTUME    = 1u << 11,  // Costume
  RULE_EVENT      = 1u << 12,  // Event
  RULE_RARE       = 1u << 13,  // Legendary
  RULE_SIZE       = 1u << 14,  // XXL / XXS
  RULE_EVOLVE     = 1u << 15,  // evolve
  RULE_GYM        = 1u << 16,  // Gym (cp >= gym_min_cp)
  RULE_LOCATION   = 1u << 17,  // Country name (default ON)
  RULE_MYTHICAL = 1u << 18,
  RULE_ULTRA = 1u << 19,
  RULE_MEGA = 1u << 20,
  RULE_PRIMAL = 1u << 21,
  RULE_MIGHTY = 1u << 22,
  RULE_HATCHED = 1u << 23,
  RULE_ALL        = (1u << 24) - 1u
};

constexpr int kDefaultGymMinCp = 2000;
constexpr int kMaxGymMinCp = 6000;
constexpr size_t kMaxCountryBytes = 32;

struct Config {
  bool enabled = false;
  uint32_t mask = RULE_ALL;
  int gym_min_cp = kDefaultGymMinCp;
  int keep_iv_pct = 90;
  int keep_level = 0;
  int pvp_keep_rank[3] = {0, 0, 0};  // GL, UL, ML
  std::string country;
  bool create = true;
  uint64_t scan = 0;
  std::map<std::string,std::string> names;
};

struct Facts {
  int attack = -1;
  int defense = -1;
  int stamina = -1;
  int species = 0;
  int cp = 0;
  int level_half = 0;          // 2 = level 1 .. 100 = level 50; 0 = unknown
  uint32_t flags = 0;          // PgrTransferFactsFlag
  bool can_evolve = false;
  bool is_egg = false;
  bool hatched = false;
  bool mighty = false;
  int pvp_rank[3] = {0, 0, 0}; // 1..4096 for GL, UL, ML; 0 = unranked / unavailable
};

struct TagSpec {
  std::string name;
  const char *color;  // Holoholo.Rpc.PokemonTagColor literal name (fallback to Yellow)
};

inline std::string sanitize_country(const char *data, size_t len) {
  if (!data || len == 0) return {};
  size_t start = 0;
  while (start < len && (data[start] == ' ' || data[start] == '\t')) ++start;
  size_t end = len;
  while (end > start && (data[end - 1] == ' ' || data[end - 1] == '\t')) --end;
  if (start >= end) return {};
  std::string out;
  out.reserve(std::min<size_t>(end - start, kMaxCountryBytes));
  for (size_t i = start; i < end && out.size() < kMaxCountryBytes; ++i) {
    unsigned char c = static_cast<unsigned char>(data[i]);
    if (c < 0x20 || c == 0x7F || c == '|') return {};
    out.push_back(static_cast<char>(c));
  }
  while (!out.empty() && out.back() == ' ') out.pop_back();
  // Trim trailing incomplete UTF-8 continuation bytes if truncated.
  while (!out.empty() && (static_cast<unsigned char>(out.back()) & 0xC0) == 0x80) {
    // Only drop if sequence is actually incomplete.
    size_t seq_start = out.size() - 1;
    while (seq_start > 0 && (static_cast<unsigned char>(out[seq_start]) & 0xC0) == 0x80) --seq_start;
    unsigned char lead = static_cast<unsigned char>(out[seq_start]);
    size_t expected = lead >= 0xF0 ? 4 : lead >= 0xE0 ? 3 : lead >= 0xC0 ? 2 : 1;
    if (out.size() - seq_start >= expected) break;
    out.resize(seq_start);
  }
  if (!out.empty() && static_cast<unsigned char>(out.back()) >= 0xC0) out.pop_back();
  if (!pgr_evolution::valid_tag(out.data(), out.size())) return {};
  return out;
}

inline bool parse_uint_field(const char *&cur, const char *end, uint32_t max_val, uint32_t &out) {
  if (cur >= end || *cur < '0' || *cur > '9') return false;
  uint64_t v = 0;
  int digits = 0;
  while (cur < end && *cur >= '0' && *cur <= '9') {
    if (++digits > 10) return false;
    v = v * 10 + uint64_t(*cur - '0');
    if (v > max_val) return false;
    ++cur;
  }
  out = static_cast<uint32_t>(v);
  return true;
}

inline bool expect_bar(const char *&cur, const char *end) {
  if (cur >= end || *cur != '|') return false;
  ++cur;
  return true;
}

// Wire format (slot 32):
// T1|enabled|mask|gymMinCp|keepIvPct|keepLevel|glRank|ulRank|mlRank|country
inline bool parse_config(const char *data, size_t len, Config &out) {
  out = Config{};
  if (!data || len < 18 || data[0] != 'T' || (data[1] != '1' && data[1] != '2') || data[2] != '|') return false;
  const char *cur = data + 3;
  const char *end = data + len;
  uint32_t enabled = 0, mask = 0, gym_cp = 0, keep_iv = 0, keep_lv = 0;
  uint32_t pvp[3] = {0, 0, 0};
  if (!parse_uint_field(cur, end, 1, enabled) || !expect_bar(cur, end)) return false;
  if (!parse_uint_field(cur, end, RULE_ALL, mask) || !expect_bar(cur, end)) return false;
  if (!parse_uint_field(cur, end, kMaxGymMinCp, gym_cp) || !expect_bar(cur, end)) return false;
  if (!parse_uint_field(cur, end, 100, keep_iv) || !expect_bar(cur, end)) return false;
  if (!parse_uint_field(cur, end, 50, keep_lv) || !expect_bar(cur, end)) return false;
  for (int i = 0; i < 3; ++i) {
    if (!parse_uint_field(cur, end, 4096, pvp[i]) || !expect_bar(cur, end)) return false;
  }
  out.enabled = enabled == 1;
  out.mask = mask;
  out.gym_min_cp = gym_cp > 0 ? static_cast<int>(gym_cp) : kDefaultGymMinCp;
  out.keep_iv_pct = static_cast<int>(keep_iv);
  out.keep_level = static_cast<int>(keep_lv);
  for (int i = 0; i < 3; ++i) out.pvp_keep_rank[i] = static_cast<int>(pvp[i]);
  if (data[1]=='2') {
    const char *separator=std::find(cur,end,'|');
    if(separator==end)return false;
    out.country=sanitize_country(cur,separator-cur);
    cur=separator+1;
    uint32_t create=0;
    if(!parse_uint_field(cur,end,1,create)||!expect_bar(cur,end))return false;
    out.create=create!=0;
    if(cur==end||*cur<'0'||*cur>'9')return false;
    while(cur<end&&*cur>='0'&&*cur<='9'){
      if(out.scan>1000000000000000ULL)return false;
      out.scan=out.scan*10+(*cur++-'0');
    }
    while(cur<end){
      if(!expect_bar(cur,end))return false;
      separator=std::find(cur,end,'|');
      if(separator==end||separator==cur)return false;
      std::string key(cur,separator);
      cur=separator+1;
      separator=std::find(cur,end,'|');
      if(cur==separator)return false;
      out.names[key]=std::string(cur,separator);
      cur=separator;
    }
  } else if (cur < end) {
    out.country = sanitize_country(cur, static_cast<size_t>(end - cur));
  }
  return true;
}

inline std::string normalize(const std::string &name) {
  return pgr_evolution::normalize_tag(name);
}

inline void add_unique(std::vector<TagSpec> &out, std::vector<std::string> &seen,
                       const std::string &name, const char *color) {
  if (name.empty() || !pgr_evolution::valid_tag(name.data(), name.size())) return;
  std::string key = normalize(name);
  if (key.empty()) return;
  for (const auto &k : seen) {
    if (k == key) return;
  }
  seen.push_back(std::move(key));
  out.push_back(TagSpec{name, color});
}

inline std::string pvp_tier_tag(const char *league, int rank, int keep_rank) {
  if (rank <= 0) return {};
  char buf[24];
  if (rank <= 10) {
    std::snprintf(buf, sizeof(buf), "%s Top 10", league);
    return buf;
  }
  if (rank <= 25) {
    std::snprintf(buf, sizeof(buf), "%s Top 25", league);
    return buf;
  }
  if (rank <= 50) {
    std::snprintf(buf, sizeof(buf), "%s Top 50", league);
    return buf;
  }
  if (rank <= 100) {
    std::snprintf(buf, sizeof(buf), "%s Top 100", league);
    return buf;
  }
  if (keep_rank > 0 && rank <= keep_rank) {
    std::snprintf(buf, sizeof(buf), "%s Top %d", league, keep_rank);
    return buf;
  }
  return {};
}

// Compute every applicable tag for a kept Pokemon. Does not affect transfer decisions.
inline std::vector<TagSpec> evaluate_tags(const Config &cfg, const Facts &f) {
  std::vector<TagSpec> out;
  if (!cfg.enabled || f.is_egg) return out;
  std::vector<std::string> seen;

  const bool valid_iv = f.attack >= 0 && f.attack <= 15 &&
                        f.defense >= 0 && f.defense <= 15 &&
                        f.stamina >= 0 && f.stamina <= 15;
  if (valid_iv) {
    const int sum = f.attack + f.defense + f.stamina;
    const int iv_pct = (sum * 100) / 45;
    if ((cfg.mask & RULE_NUNDO) && sum == 0) {
      add_unique(out, seen, "0% IV", "Green");
    }
    if (cfg.mask & RULE_IV_TIERS) {
      if (sum == 45) {
        add_unique(out, seen, "100 IV", "Red");
      } else if (iv_pct >= 10) {
        const int bucket = (iv_pct / 10) * 10;
        char buf[16];
        std::snprintf(buf, sizeof(buf), "%d+ IV", bucket);
        add_unique(out, seen, buf, bucket >= 90 ? "Red" : bucket >= 80 ? "Orange" : "Yellow");
      }
    }
  }

  if ((cfg.mask & RULE_LEVEL) && cfg.keep_level > 0 && f.level_half >= cfg.keep_level * 2) {
    char buf[16];
    std::snprintf(buf, sizeof(buf), "Lv %d+", cfg.keep_level);
    add_unique(out, seen, buf, "Green");
  }

  if (cfg.mask & RULE_PVP) {
    static const char *const kLeagues[3] = {"GL", "UL", "ML"};
    for (int i = 0; i < 3; ++i) {
      std::string label = pvp_tier_tag(kLeagues[i], f.pvp_rank[i], cfg.pvp_keep_rank[i]);
      if (!label.empty()) add_unique(out, seen, label, "Blue");
    }
  }

  if ((cfg.mask & RULE_SHINY) && (f.flags & PGR_TF_FLAG_SHINY)) add_unique(out, seen, "Shiny", "Yellow");
  if ((cfg.mask & RULE_SHADOW) && (f.flags & PGR_TF_FLAG_SHADOW)) add_unique(out, seen, "Shadow", "Purple");
  if ((cfg.mask & RULE_DYNAMAX) && (f.flags & PGR_TF_FLAG_DYNAMAX)) add_unique(out, seen, "Dynamax", "Purple");
  if ((cfg.mask & RULE_GIGANTAMAX) && (f.flags & PGR_TF_FLAG_GIGANTAMAX)) add_unique(out, seen, "Gigantamax", "Purple");
  if ((cfg.mask & RULE_RAID) && (f.flags & PGR_TF_FLAG_RAID)) add_unique(out, seen, "Raid", "Purple");
  if ((cfg.mask & RULE_RESEARCH) && (f.flags & PGR_TF_FLAG_RESEARCH)) add_unique(out, seen, "Research", "Purple");
  if ((cfg.mask & RULE_HATCHED) && f.hatched) add_unique(out, seen, "Hatched", "Yellow");
  // Species lists mirror PokemonCategories, including overlapping categories.
  static constexpr int LEGENDARY[] = {
        144, 145, 146, 150, 243, 244, 245, 249, 250, 377, 378, 379, 380, 381, 382, 383,
        384, 480, 481, 482, 483, 484, 485, 486, 487, 488, 638, 639, 640, 641, 642, 643,
        644, 645, 646, 716, 717, 718, 772, 773, 785, 786, 787, 788, 789, 790, 791, 792,
        800, 888, 889, 890, 891, 892, 894, 895, 896, 897, 898, 905, 1001, 1002, 1003, 1004,
        1007, 1008, 1009, 1010, 1014, 1015, 1016, 1017, 1020, 1021, 1022, 1023, 1024
    };
  if ((cfg.mask & RULE_RARE) && std::binary_search(std::begin(LEGENDARY),std::end(LEGENDARY),f.species))
    add_unique(out, seen, "Legendary", "Purple");
  static constexpr int MYTHICAL[] = {
        151, 251, 385, 386, 489, 490, 491, 492, 493, 494, 647, 648, 649, 719, 720, 721,
        801, 802, 807, 808, 809, 893, 1025
    };
  if ((cfg.mask & RULE_MYTHICAL) && std::binary_search(std::begin(MYTHICAL),std::end(MYTHICAL),f.species))
    add_unique(out, seen, "Mythical", "Purple");
  static constexpr int ULTRA_BEAST[] = {
        793, 794, 795, 796, 797, 798, 799, 803, 804, 805, 806
    };
  if ((cfg.mask & RULE_ULTRA) && std::binary_search(std::begin(ULTRA_BEAST),std::end(ULTRA_BEAST),f.species))
    add_unique(out, seen, "Ultra Beasts", "Purple");
  static constexpr int MEGA[] = {
        3, 6, 9, 15, 18, 26, 65, 71, 80, 94, 115, 121, 127, 130, 142, 149,
        150, 181, 208, 212, 214, 227, 229, 248, 254, 257, 260, 282, 302, 303, 306, 308,
        310, 319, 323, 334, 354, 359, 362, 373, 376, 380, 381, 384, 428, 445, 448, 460,
        475, 531, 652, 655, 658, 687, 719, 870
    };
  if ((cfg.mask & RULE_MEGA) && std::binary_search(std::begin(MEGA),std::end(MEGA),f.species))
    add_unique(out, seen, "Mega-capable", "Purple");
  static constexpr int PRIMAL[] = {
        382, 383
    };
  if ((cfg.mask & RULE_PRIMAL) && std::binary_search(std::begin(PRIMAL),std::end(PRIMAL),f.species))
    add_unique(out, seen, "Primal-capable", "Purple");
  if ((cfg.mask & RULE_MIGHTY) && f.mighty) add_unique(out, seen, "Mighty", "Red");
  if ((cfg.mask & RULE_BACKGROUND) && (f.flags & PGR_TF_FLAG_BACKGROUND)) add_unique(out, seen, "BG", "Yellow");
  if ((cfg.mask & RULE_COSTUME) && (f.flags & PGR_TF_FLAG_COSTUME)) add_unique(out, seen, "Costume", "Yellow");
  if ((cfg.mask & RULE_EVENT) && (f.flags & PGR_TF_FLAG_EVENT)) add_unique(out, seen, "Event", "Yellow");
  if (cfg.mask & RULE_SIZE) {
    if (f.flags & PGR_TF_FLAG_XXL) add_unique(out, seen, "XXL", "Green");
    if (f.flags & PGR_TF_FLAG_XXS) add_unique(out, seen, "XXS", "Green");
  }
  if ((cfg.mask & RULE_EVOLVE) && f.can_evolve) add_unique(out, seen, "evolve", "Green");
  if ((cfg.mask & RULE_GYM) && cfg.gym_min_cp > 0 && f.cp >= cfg.gym_min_cp) add_unique(out, seen, "Gym", "Green");
  if ((cfg.mask & RULE_LOCATION) && !cfg.country.empty()) add_unique(out, seen, cfg.country, "Gray");

  for(auto &tag:out){
    auto name=cfg.names.find(tag.name);
    if(name!=cfg.names.end())tag.name=name->second;
    else if(tag.name.size()>3 && tag.name[2]==' '){
      auto prefix=cfg.names.find(tag.name.substr(0,2));
      if(prefix!=cfg.names.end())tag.name=prefix->second+tag.name.substr(2);
    }
  }
  return out;
}

}  // namespace pgr_auto_tag
