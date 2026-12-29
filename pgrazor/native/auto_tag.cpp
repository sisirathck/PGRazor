#include "auto_tag.h"

#include "auto_tag_policy.h"
#include "evolve_transfer_policy.h"
#include "game_bindings.h"
#include "pvp_keep.h"
#include "runtime_bootstrap.h"
#include "runtime_metadata.h"
#include "runtime_transport.h"
#include "scene_cache.h"
#include "shared_metadata.h"
#include "transfer_facts.h"
#include "transfer_policy.h"

#include <android/log.h>
#include <dlfcn.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <deque>
#include <map>
#include <unordered_set>
#include <string>
#include <vector>

namespace {

using namespace pgr_shared_meta;
using namespace pgr_auto_tag;

constexpr size_t kMaxQueueSize = 30000; // Same bound as the storage snapshot.
constexpr uint64_t kCacheWaitTimeoutMs = 20000;
constexpr uint64_t kRpcTimeoutMs = 15000;
constexpr uint64_t kFailCooldownMs = 60000;
constexpr uint64_t kMinRetryGapMs = 1000;
constexpr uint64_t kAutoScanIntervalMs = 900000;  // 15 minutes
constexpr uint64_t kNewWatchIntervalMs = 10000;   // 10 seconds
constexpr uint64_t kNewCatchGraceMs = 15000;      // Wait for transfer RPC (15 s timeout) before checking
constexpr int kNewWatchBatchLimit = 5;
constexpr int kScanBatchSize = 20;

struct Failure {
  const char *where;
};
void require(bool ok, const char *where) {
  if (!ok) throw Failure{where};
}

PgrBootBinding g_boot{};
const PgrSharedMetadataOutput *g_md = nullptr;
bool g_initialized = false;
uint64_t g_owner = 0;
void *g_ref_setter = nullptr;
thread_local bool g_busy = false;
struct BusyGuard {
  bool entered = false;
  BusyGuard() : entered(!g_busy) {
    if (entered) g_busy = true;
  }
  ~BusyGuard() {
    if (entered) g_busy = false;
  }
};

uint64_t clock_ms() {
  timespec t{};
  if (clock_gettime(CLOCK_BOOTTIME, &t) != 0) return 0;
  return uint64_t(t.tv_sec) * 1000 + uint64_t(t.tv_nsec) / 1000000;
}

template <class F>
F fn(void *p) {
  require(p != nullptr, "missing runtime export");
  return reinterpret_cast<F>(p);
}

void *dl_exp(const char *name) {
  std::string full = "il2cpp_";
  full += name;
  void *p = dlsym(g_boot.handle, full.c_str());
  require(p != nullptr, name);
  return p;
}

struct Root {
  uintptr_t h = 0;
  Root() = default;
  explicit Root(void *v) {
    if (v) {
      h = fn<uintptr_t (*)(void *, int)>(g_boot.runtime.gchandle_new)(v, 0);
      require(h != 0, "GC root");
    }
  }
  Root(const Root &) = delete;
  Root &operator=(const Root &) = delete;
  Root(Root &&r) noexcept : h(r.h) { r.h = 0; }
  Root &operator=(Root &&r) noexcept {
    if (this != &r) {
      reset();
      h = r.h;
      r.h = 0;
    }
    return *this;
  }
  ~Root() { reset(); }
  void reset() {
    if (h) {
      fn<void (*)(uintptr_t)>(g_boot.runtime.gchandle_free)(h);
      h = 0;
    }
  }
  void *get() const {
    return h ? fn<void *(*)(uintptr_t)>(g_boot.runtime.gchandle_get_target)(h) : nullptr;
  }
  explicit operator bool() const { return get() != nullptr; }
};

void *klass_of(void *o) {
  require(o != nullptr, "null object");
  return fn<void *(*)(void *)>(g_boot.runtime.object_get_class)(o);
}

void *cls(const char *ns, const char *name) {
  static std::map<std::string, void *> cache;
  std::string key = std::string(ns) + "." + name;
  auto it = cache.find(key);
  if (it != cache.end()) return it->second;
  const auto *api = static_cast<const PgrMetaApi *>(pgrazor_runtime_metadata_api(1));
  require(api != nullptr, "metadata API");
  PgrMetaClassQuery q{};
  q.version = 1;
  q.size = sizeof(q);
  q.name_space = ns;
  q.name = name;
  q.canonical_match = PGR_MD_MATCH_EXACT;
  PgrMetaClassResult out{};
  require(api->resolve_class(&q, &out) == 0 && out.klass != nullptr, name);
  return cache[key] = const_cast<void *>(out.klass);
}

std::string typename_of(void *type) {
  require(type != nullptr, "null type");
  char *p = fn<char *(*)(void *)>(g_boot.meta.type_get_name)(type);
  require(p != nullptr, "type name");
  std::string s = p;
  fn<void (*)(void *)>(g_boot.meta.mem_free)(p);
  for (size_t pos = 0; (pos = s.find("`1<", pos)) != std::string::npos;) s.erase(pos, 2);
  return s;
}

void *field_info(void *k, const char *name, const char *type = nullptr) {
  void *f = fn<void *(*)(void *, const char *)>(g_boot.meta.class_get_field_from_name)(k, name);
  require(f != nullptr, name);
  require(!(fn<int (*)(void *)>(g_boot.meta.field_get_flags)(f) & 0x10), "instance field required");
  if (type) {
    require(typename_of(fn<void *(*)(void *)>(g_boot.meta.field_get_type)(f)) == type, name);
  }
  return f;
}

template <class T>
T field(void *o, const char *name, const char *type = nullptr) {
  T val{};
  fn<void (*)(void *, void *, void *)>(g_boot.runtime.field_get_value)(o, field_info(klass_of(o), name, type), &val);
  return val;
}

void set_ref(void *o, void *f, void *val) {
  require(g_ref_setter != nullptr, "il2cpp_field_set_value_object");
  fn<void (*)(void *, void *, void *)>(g_ref_setter)(o, f, val);
}

void *method_of(void *k, const char *name, int count) {
  void *m = fn<void *(*)(void *, const char *, int)>(g_boot.meta.class_get_method_from_name)(k, name, count);
  require(m != nullptr, name);
  require(fn<unsigned (*)(void *)>(g_boot.meta.method_get_param_count)(m) == unsigned(count), name);
  return m;
}

void *invoke(void *m, void *o, void **args = nullptr) {
  void *ex = nullptr;
  void *v = fn<void *(*)(void *, void *, void **, void **)>(g_boot.runtime.runtime_invoke)(m, o, args, &ex);
  if (ex) {
    char detail[256]{};
    auto format = reinterpret_cast<void (*)(void *, char *, int)>(dlsym(g_boot.handle, "il2cpp_format_exception"));
    if (format) format(ex, detail, sizeof(detail));
    __android_log_print(ANDROID_LOG_WARN, "PGRazorAutoTag", "managed exception: %s", detail);
    throw Failure{"managed call failed"};
  }
  return v;
}

void *call(void *o, const char *name, int n = 0, void **args = nullptr) {
  return invoke(method_of(klass_of(o), name, n), o, args);
}

template <class T>
T boxed(void *o, const char *type) {
  require(o && typename_of(fn<void *(*)(void *)>(g_boot.meta.class_get_type)(klass_of(o))) == type, type);
  T v{};
  void *p = fn<void *(*)(void *)>(g_boot.runtime.object_unbox)(o);
  require(p != nullptr, "boxed value");
  std::memcpy(&v, p, sizeof(v));
  return v;
}

std::string read_str(void *o) {
  if (!o) return {};
  require(klass_of(o) == cls("System", "String"), "string identity");
  int n = fn<int (*)(void *)>(dl_exp("string_length"))(o);
  require(n >= 0 && n <= 512, "string bound");
  auto p = fn<const uint16_t *(*)(void *)>(g_boot.runtime.string_chars)(o);
  std::string s;
  for (int i = 0; i < n; i++) {
    uint32_t c = p[i];
    if (c >= 0xD800 && c <= 0xDBFF) {
      require(i + 1 < n && p[i + 1] >= 0xDC00 && p[i + 1] <= 0xDFFF, "invalid UTF16");
      c = 0x10000 + ((c - 0xD800) << 10) + (p[++i] - 0xDC00);
    } else {
      require(c < 0xDC00 || c > 0xDFFF, "invalid UTF16");
    }
    if (c < 128) s += char(c);
    else if (c < 2048) { s += char(0xC0 | (c >> 6)); s += char(0x80 | (c & 63)); }
    else if (c < 65536) { s += char(0xE0 | (c >> 12)); s += char(0x80 | ((c >> 6) & 63)); s += char(0x80 | (c & 63)); }
    else { s += char(0xF0 | (c >> 18)); s += char(0x80 | ((c >> 12) & 63)); s += char(0x80 | ((c >> 6) & 63)); s += char(0x80 | (c & 63)); }
  }
  return s;
}

Root new_instance(void *k) {
  Root val(fn<void *(*)(void *)>(g_boot.runtime.object_new)(k));
  require(bool(val), "alloc");
  call(val.get(), ".ctor");
  return val;
}

Root new_typed_list(void *list_type, const char *expected) {
  require(typename_of(list_type) == expected, "list type mismatch");
  return new_instance(fn<void *(*)(void *)>(g_boot.meta.class_from_type)(list_type));
}

bool enum_literal(void *enum_class, const char *name, int &out) {
  if (!enum_class || !fn<bool (*)(void *)>(g_boot.meta.class_is_enum)(enum_class)) return false;
  void *f = fn<void *(*)(void *, const char *)>(g_boot.meta.class_get_field_from_name)(enum_class, name);
  if (!f) return false;
  if ((fn<int (*)(void *)>(g_boot.meta.field_get_flags)(f) & 0x8050) != 0x8050) return false;
  int v = 0;
  fn<void (*)(void *, void *)>(g_boot.runtime.field_static_get_value)(f, &v);
  out = v;
  return true;
}

void *h(unsigned id) {
  return const_cast<void *>(g_md->opt_handles[id]);
}

Root resolve_service(const char *ns, const char *name) {
  Root map(pgr_scene_map(h(H_IL_MAP), h(H_IL_FIND_M)));
  if (!map) return {};
  Root container(invoke(h(H_IL_CONTAINER_M), map.get()));
  if (!container) return {};
  void *k = cls(ns, name);
  Root type_obj(fn<void *(*)(void *)>(dl_exp("type_get_object"))(fn<void *(*)(void *)>(g_boot.meta.class_get_type)(k)));
  void *args[] = {type_obj.get()};
  return Root(invoke(h(H_IL_RESOLVE_M), container.get(), args));
}

Root bag_game_master(void *bag) {
  return Root(field<void *>(bag, PGR_GAME_SHARED_METADATA_MAP_INC_H_VGP_F_BAG_GM_NAME,
                            "IGameMasterData"));
}

std::string json_escape(const std::string &s) {
  std::string out;
  out.reserve(s.size());
  for (unsigned char c : s) {
    if (c == '"' || c == '\\') out += '\\';
    if (c >= 32) out += char(c);
  }
  return out;
}

void emit_status(const char *phase, const std::string &msg) {
  __android_log_print(ANDROID_LOG_INFO, "PGRazorAutoTag", "[%s] %s", phase, msg.c_str());
  const auto *tr = static_cast<const PgrRuntimeTransportApi *>(pgrazor_runtime_transport_api(1));
  if (!tr) return;
  std::string json = "{\"phase\":\"" + std::string(phase) + "\",\"message\":\"" + json_escape(msg) + "\"}";
  PgrRuntimeTransportString strs[] = {{"auto-tag", 8}, {json.c_str(), uint32_t(json.size())}};
  tr->emit(19, nullptr, 0, strs, 2);
}

bool read_config(Config &out) {
  out = Config{};
  const auto *tr = static_cast<const PgrRuntimeTransportApi *>(pgrazor_runtime_transport_api(1));
  if (!tr) return false;
  PgrRuntimeTransportSample a{}, z{};
  char buf[4096]{};
  uint32_t len = 0;
  if (tr->sample(&a) || !a.snapshot_fresh || a.fault) return false;
  if (tr->get_string(32, buf, sizeof(buf) - 1, &len) || len >= sizeof(buf)) return false;
  if (tr->sample(&z) || !z.snapshot_fresh || z.fault || a.snapshot_seq != z.snapshot_seq) return false;
  return parse_config(buf, len, out);
}

struct TransferPolicySnapshot {
  bool valid = false;
  bool auto_transfer = false;
  bool transfer_hatched = true;
  int32_t protect = 0;
  uint32_t keep_iv = 0;
  std::vector<int32_t> keep_ids;
};

bool read_transfer_policy(TransferPolicySnapshot &out) {
  out = TransferPolicySnapshot{};
  const auto *tr = static_cast<const PgrRuntimeTransportApi *>(pgrazor_runtime_transport_api(1));
  if (!tr) return false;
  PgrRuntimeTransportSample a{}, z{};
  static char text[10001];
  uint32_t len = 0;
  int allowed = 0, hatched = 1;
  int32_t protect = 0;
  if (tr->sample(&a) || !a.snapshot_fresh || a.fault) return false;
  if (tr->get_bool(5, &allowed) ||
      tr->get_int(8, &protect) || protect < 0 || protect > 16383) return false;
  hatched = (protect & PGR_TRANSFER_KEEP_HATCHED) == 0;
  std::set<int> keep;
  if (tr->get_string(4, text, sizeof(text) - 1, &len) || len >= sizeof(text) ||
      !pgr_evolve_transfer::species_list(text, len, keep)) return false;
  uint32_t keep_iv = 0;
  if (tr->get_string(25, text, sizeof(text) - 1, &len) == 0 && len < sizeof(text))
    keep_iv = pgr_transfer_keep_iv_parse(text, len);
  if (tr->sample(&z) || !z.snapshot_fresh || z.fault || a.snapshot_seq != z.snapshot_seq) return false;
  out.valid = true;
  out.auto_transfer = allowed != 0;
  out.transfer_hatched = hatched != 0;
  out.protect = protect;
  out.keep_iv = keep_iv;
  out.keep_ids.assign(keep.begin(), keep.end());
  return true;
}

bool optional_bool(void *o, const char *name) {
  try { return field<bool>(o, name, "System.Boolean"); } catch (...) { return false; }
}

bool optional_has_text(void *o, const char *name) {
  try { return !read_str(field<void *>(o, name, "System.String")).empty(); } catch (...) { return false; }
}

bool is_held_by_game(void *pokemon, uint64_t id, void *buddy) {
  if (optional_bool(pokemon, "favorite_")) return true;
  if (optional_bool(pokemon, "isBad_") || optional_bool(pokemon, "isComponent_") ||
      optional_bool(pokemon, "isFusion_") || optional_bool(pokemon, "isActivelyTraining_") ||
      optional_bool(pokemon, "inEscrow_")) return true;
  if (optional_has_text(pokemon, "deployedFortId_") || optional_has_text(pokemon, "deployedStationId_")) return true;
  try { if (field<int64_t>(pokemon, "tradedTimeMs_", "System.Int64") != 0) return true; } catch (...) {}
  if (buddy) {
    try {
      uint64_t lookup = id;
      void *args[] = {&lookup};
      if (boxed<bool>(call(buddy, "GetIsBuddy", 1, args), "System.Boolean")) return true;
    } catch (...) {}
  }
  return false;
}

bool kept_by_transfer_policy(const TransferPolicySnapshot &tp, uint64_t id, void *pokemon,
                             const PgrTransferFactsOut &facts, uint64_t owner, void *buddy,
                             bool newly_retained) {
  if (!tp.valid) return false;
  // Newly retained catches already survived the transfer grace period. If auto-transfer
  // is off, they need no keep rule. Existing storage still uses its keep-rule filter.
  if (newly_retained && !tp.auto_transfer) return true;
  if (is_held_by_game(pokemon, id, buddy)) return true;
  if (!tp.transfer_hatched && optional_bool(pokemon, "hatchedFromEgg_")) return true;
  const auto *policy = static_cast<const PgrTransferApi *>(pgrazor_transfer_policy_api(1));
  if (!policy || !policy->decide) return false;
  PgrTransferInput input{1, sizeof(input), facts.attack, facts.defense, facts.stamina, facts.species,
                         uint32_t(tp.protect), facts.known, facts.flags, 0,
                         uint32_t(tp.keep_ids.size()), tp.keep_iv, tp.keep_ids.data()};
  if (policy->decide(&input) != 0) return true;
  char why[96]{};
  if (pgr_level_keep && pgr_level_keep(pokemon, tp.keep_iv, facts.species, owner, why, sizeof(why)) > 0) return true;
  if (pgr_pvp_keep && pgr_pvp_keep(pokemon, facts.attack, facts.defense, facts.stamina, facts.species, owner, why, sizeof(why)) > 0) return true;
  return false;
}

void ensure_init(const PgrSharedMetadataOutput *md) {
  if (g_initialized) return;
  const auto *api = static_cast<const PgrBootApi *>(pgrazor_runtime_bootstrap_api(1));
  require(api && api->snapshot(&g_boot) == 0 && g_boot.handle != nullptr, "bootstrap unavailable");
  require(md != nullptr, "metadata unavailable");
  g_ref_setter = dlsym(g_boot.handle, "il2cpp_field_set_value_object");
  require(g_ref_setter != nullptr, "il2cpp_field_set_value_object unavailable");
  g_md = md;
  g_owner = uint64_t(gettid());
  g_initialized = true;
}

// Returns 1 = can evolve, 0 = cannot evolve, -1 = unknown.
int check_can_evolve(void *pokemon, void *gm) {
  if (!pokemon || !gm) return -1;
  try {
    void *gm_args[] = {gm};
    if (boxed<bool>(call(pokemon, "IsNoEvolvePokemon", 1, gm_args), "System.Boolean")) return 0;
    bool flag = false;
    void *args[] = {gm, &flag};
    Root settings(call(pokemon, "GetPokemonSettings", 2, args));
    if (!settings) return -1;
    Root branches(call(settings.get(), "get_EvolutionBranch"));
    if (!branches) return 0;
    int n = boxed<int>(call(branches.get(), "get_Count"), "System.Int32");
    if (n < 0 || n > 100) return -1;
    return n > 0 ? 1 : 0;
  } catch (...) {
    return -1;
  }
}

bool check_mythical(void *pokemon, void *gm, bool &known) {
  known = false;
  if (!pokemon || !gm) return false;
  try {
    void *m = fn<void *(*)(void *, const char *, int)>(g_boot.meta.class_get_method_from_name)(
        klass_of(pokemon), "IsMythic", 1);
    if (!m) return false;
    void *gm_args[] = {gm};
    bool val = boxed<bool>(invoke(m, pokemon, gm_args), "System.Boolean");
    known = true;
    return val;
  } catch (...) {
    return false;
  }
}

int read_trainer_level() {
  try {
    Root player = resolve_service("Niantic.Holoholo", "IPlayerService");
    if (!player) return 0;
    Root progress(call(player.get(), "get_LevelProgress"));
    if (!progress) return 0;
    int n = boxed<int>(call(progress.get(), "get_CurrLevel"), "System.Int32");
    return (n >= 1 && n <= 100) ? n : 0;
  } catch (...) {
    return 0;
  }
}

bool check_can_power_up(int level_half, int trainer_level, bool &known) {
  known = false;
  if (level_half <= 0) return true;
  if (level_half >= 100) {
    known = true;
    return false;
  }
  if (trainer_level >= 1 && trainer_level <= 100) {
    const int max_half = std::min(100, (trainer_level + 10) * 2);
    known = true;
    return level_half < max_half;
  }
  return true;
}

struct CachedTag {
  uint64_t id = 0;
  std::string name;
  Root proto;
};

struct Job {
  unsigned failures = 0;
  bool stored = false;
  bool silent = false;
  uint64_t pokemon_id = 0;
  int species = 0;
  std::vector<TagSpec> tags;
  std::vector<std::string> remove_keys;
  std::vector<std::string> attempted_create;
};

enum class Phase { IDLE, WAIT_CACHE, CREATE_TAG, SET_TAGS };

struct State {
  std::string account;
  std::deque<Job> queue;
  std::unordered_set<uint64_t> queued;
  void complete_front(){
    if(queue.empty())return;
    queued.erase(queue.front().pokemon_id);
    queue.pop_front();
  }
  std::map<std::string, CachedTag> cache;
  std::map<std::string, uint64_t> failed_until;
  std::unordered_set<uint64_t> known_bag_ids;
  std::map<uint64_t, uint64_t> pending_new;
  bool bag_baseline_ready = false;
  uint64_t next_new_watch_ms = 0;
  bool cache_loaded = false;
  Phase phase = Phase::IDLE;
  uint64_t started_ms = 0;
  uint64_t next_ms = 0;
  uint64_t next_auto_scan_ms = 0;
  std::string pending_key;
  std::string pending_name;
  std::vector<std::string> pending_applied;
  std::vector<std::string> pending_removed;
  Root tag_service;
  Root promise;
} g_state;

void reset_state(bool clear_queue) {
  g_state.promise.reset();
  g_state.tag_service.reset();
  g_state.cache.clear();
  g_state.cache_loaded = false;
  g_state.phase = Phase::IDLE;
  g_state.started_ms = 0;
  g_state.next_ms = 0;
  g_state.pending_key.clear();
  g_state.pending_name.clear();
  g_state.pending_applied.clear();
  g_state.pending_removed.clear();
  if (clear_queue) {
    g_state.queue.clear();
    g_state.queued.clear();
    g_state.failed_until.clear();
    g_state.known_bag_ids.clear();
    g_state.pending_new.clear();
    g_state.bag_baseline_ready = false;
    g_state.next_new_watch_ms = 0;
    g_state.account.clear();
    g_state.next_auto_scan_ms = 0;
  }
}

void load_tag_cache(void *service) {
  g_state.cache.clear();
  int n = boxed<int>(call(service, "get_NumberOfTags"), "System.Int32");
  require(n >= 0 && n <= 1000, "tag count");
  for (int i = 0; i < n; ++i) {
    void *args[] = {&i};
    Root row(call(service, "GetCachedTagToPokemonBindingForIndex", 1, args));
    if (!row) continue;
    Root tag(field<void *>(row.get(), "TagProto", "Holoholo.Rpc.PokemonTagProto"));
    if (!tag) continue;
    uint64_t id = field<uint64_t>(tag.get(), "Id", "System.UInt64");
    std::string name = read_str(field<void *>(tag.get(), "Name", "System.String"));
    std::string key = normalize(name);
    if (!id || key.empty()) continue;
    CachedTag entry;
    entry.id = id;
    entry.name = std::move(name);
    entry.proto = std::move(tag);
    g_state.cache[key] = std::move(entry);
  }
  g_state.cache_loaded = true;
}

std::vector<uint64_t> read_pokemon_tag_ids(void *pokemon) {
  std::vector<uint64_t> ids;
  void *f = field_info(klass_of(pokemon), "pokemonTagIds_");
  void *raw = nullptr;
  fn<void (*)(void *, void *, void *)>(g_boot.runtime.field_get_value)(pokemon, f, &raw);
  Root list(raw);
  if (!list) return ids;
  int n = boxed<int>(call(list.get(), "get_Count"), "System.Int32");
  if (n < 0 || n > 1000) return ids;
  ids.reserve(static_cast<size_t>(n));
  for (int i = 0; i < n; ++i) {
    void *args[] = {&i};
    Root item(call(list.get(), "get_Item", 1, args));
    if (item) ids.push_back(boxed<uint64_t>(item.get(), "System.UInt64"));
  }
  return ids;
}

bool contains_id(const std::vector<uint64_t> &ids, uint64_t tag_id) {
  return std::find(ids.begin(), ids.end(), tag_id) != ids.end();
}

void start_create_tag(void *service, const TagSpec &spec) {
  void *svc_class = klass_of(service);
  void *add = method_of(svc_class, "AddTag", 2);
  require(typename_of(fn<void *(*)(void *)>(g_boot.meta.method_get_return_type)(add)) ==
              "Niantic.Promises.IPromise<Holoholo.Rpc.CreatePokemonTagOutProto>",
          "AddTag return mismatch");
  require(typename_of(fn<void *(*)(void *, unsigned)>(g_boot.meta.method_get_param)(add, 0)) == "System.String",
          "AddTag name mismatch");
  require(typename_of(fn<void *(*)(void *, unsigned)>(g_boot.meta.method_get_param)(add, 1)) ==
              "Holoholo.Rpc.PokemonTagColor",
          "AddTag color mismatch");

  void *color_class = cls("Holoholo.Rpc", "PokemonTagColor");
  int color_val = 0;
  if (!enum_literal(color_class, spec.color, color_val) && !enum_literal(color_class, "Yellow", color_val)) {
    color_val = 0;
  }
  Root name_str(fn<void *(*)(const char *)>(g_boot.runtime.string_new)(spec.name.c_str()));
  require(bool(name_str), "tag string alloc");
  void *args[] = {name_str.get(), &color_val};
  Root promise(invoke(add, service, args));
  require(bool(promise), "AddTag returned null");
  g_state.promise = std::move(promise);
  g_state.pending_key = normalize(spec.name);
  g_state.pending_name = spec.name;
  g_state.phase = Phase::CREATE_TAG;
  g_state.started_ms = clock_ms();
}

void start_set_tags(void *service, Root &pokemon,
                    const std::vector<std::string> &add_keys,
                    const std::vector<std::string> &remove_keys) {
  void *svc_class = klass_of(service);
  void *set = method_of(svc_class, "SetPokemonTags", 1);
  require(typename_of(fn<void *(*)(void *)>(g_boot.meta.method_get_return_type)(set)) ==
              "Niantic.Promises.IPromise<System.Boolean>",
          "SetPokemonTags return mismatch");
  void *param_type = fn<void *(*)(void *, unsigned)>(g_boot.meta.method_get_param)(set, 0);
  Root changes_list = new_typed_list(param_type,
                                     "System.Collections.Generic.List<Niantic.Holoholo.Tagging.PokemonTagChanges>");
  void *change_class = cls("Niantic.Holoholo.Tagging", "PokemonTagChanges");
  Root change = new_instance(change_class);
  void *f_pk = field_info(change_class, "PokemonProto", "Holoholo.Rpc.PokemonProto");
  void *f_add = field_info(change_class, "TagsToAdd", "System.Collections.Generic.List<Holoholo.Rpc.PokemonTagProto>");
  void *f_rem = field_info(change_class, "TagsToRemove", "System.Collections.Generic.List<Holoholo.Rpc.PokemonTagProto>");
  Root add_list = new_typed_list(fn<void *(*)(void *)>(g_boot.meta.field_get_type)(f_add),
                                 "System.Collections.Generic.List<Holoholo.Rpc.PokemonTagProto>");
  Root rem_list = new_typed_list(fn<void *(*)(void *)>(g_boot.meta.field_get_type)(f_rem),
                                 "System.Collections.Generic.List<Holoholo.Rpc.PokemonTagProto>");

  g_state.pending_applied.clear();
  for (const auto &key : add_keys) {
    auto it = g_state.cache.find(key);
    if (it == g_state.cache.end() || !it->second.proto) continue;
    void *add_args[] = {it->second.proto.get()};
    call(add_list.get(), "Add", 1, add_args);
    g_state.pending_applied.push_back(it->second.name);
  }
  g_state.pending_removed.clear();
  for (const auto &key : remove_keys) {
    auto it = g_state.cache.find(key);
    if (it == g_state.cache.end() || !it->second.proto) continue;
    void *rem_args[] = {it->second.proto.get()};
    call(rem_list.get(), "Add", 1, rem_args);
    g_state.pending_removed.push_back(it->second.name);
  }
  require(!g_state.pending_applied.empty() || !g_state.pending_removed.empty(), "no tag changes to apply");
  set_ref(change.get(), f_pk, pokemon.get());
  set_ref(change.get(), f_add, add_list.get());
  set_ref(change.get(), f_rem, rem_list.get());
  void *c_args[] = {change.get()};
  call(changes_list.get(), "Add", 1, c_args);

  void *s_args[] = {changes_list.get()};
  Root promise(invoke(set, service, s_args));
  require(bool(promise), "SetPokemonTags returned null");
  g_state.promise = std::move(promise);
  g_state.phase = Phase::SET_TAGS;
  g_state.started_ms = clock_ms();
}

struct StorageScan {
  uint64_t token = 0;
  bool auto_mode = false;
  int trainer_level = 0;
  Root rows, gm, buddy;
  int total = 0, index = 0, errors = 0, consecutive = 0;
  bool finished = false;
};
StorageScan scan;

void poll_create_tag(uint64_t now) {
  if (!g_state.promise) {
    g_state.phase = Phase::IDLE;
    return;
  }
  bool errored = field<bool>(g_state.promise.get(), "errorCalled", "System.Boolean");
  bool done = field<bool>(g_state.promise.get(), "completeCalled", "System.Boolean");
  if (errored || (!done && now - g_state.started_ms > kRpcTimeoutMs)) {
    if(!g_state.queue.empty() && g_state.queue.front().stored)++scan.errors;
    g_state.failed_until[g_state.pending_key] = now + kFailCooldownMs;
    emit_status("error", "Could not create tag: " + g_state.pending_name);
    g_state.promise.reset();
    g_state.phase = Phase::IDLE;
    g_state.next_ms = now + kMinRetryGapMs;
    return;
  }
  if (!done) return;

  Root out_proto(field<void *>(g_state.promise.get(), "completedValue", "Holoholo.Rpc.CreatePokemonTagOutProto"));
  g_state.promise.reset();
  g_state.phase = Phase::IDLE;
  if (!out_proto) {
    if(!g_state.queue.empty() && g_state.queue.front().stored)++scan.errors;
    g_state.failed_until[g_state.pending_key] = now + kFailCooldownMs;
    emit_status("error", "Empty create-tag response: " + g_state.pending_name);
    return;
  }
  void *out_class = klass_of(out_proto.get());
  void *f_result = field_info(out_class, "Result");
  void *res_enum = fn<void *(*)(void *)>(g_boot.meta.class_from_type)(fn<void *(*)(void *)>(g_boot.meta.field_get_type)(f_result));
  int ok_val = 0, got = 0;
  fn<void (*)(void *, void *, void *)>(g_boot.runtime.field_get_value)(out_proto.get(), f_result, &got);
  bool matched = enum_literal(res_enum, "Success", ok_val) && got == ok_val;
  if (!matched) {
    // Refresh tag cache in case server reported TAG_ALREADY_EXISTS.
    g_state.cache_loaded = false;
    if(!g_state.queue.empty() && g_state.queue.front().stored)++scan.errors;
    g_state.failed_until[g_state.pending_key] = now + kFailCooldownMs;
    emit_status("error", "Tag create declined: " + g_state.pending_name);
    return;
  }
  Root created(field<void *>(out_proto.get(), "CreatedTag", "Holoholo.Rpc.PokemonTagProto"));
  if (created) {
    uint64_t id = field<uint64_t>(created.get(), "Id", "System.UInt64");
    if (id != 0) {
      CachedTag entry;
      entry.id = id;
      entry.name = g_state.pending_name;
      entry.proto = std::move(created);
      g_state.cache[g_state.pending_key] = std::move(entry);
      emit_status("created", "Created tag: " + g_state.pending_name);
      return;
    }
  }
  g_state.cache_loaded = false;
}

void poll_set_tags(uint64_t now) {
  if (!g_state.promise) {
    g_state.phase = Phase::IDLE;
    return;
  }
  bool errored = field<bool>(g_state.promise.get(), "errorCalled", "System.Boolean");
  bool done = field<bool>(g_state.promise.get(), "completeCalled", "System.Boolean");
  if (errored || (!done && now - g_state.started_ms > kRpcTimeoutMs)) {
    if(!g_state.queue.empty() && g_state.queue.front().stored)++scan.errors;
    emit_status("error", "Tag update failed or timed out");
    g_state.promise.reset();
    g_state.phase = Phase::IDLE;
    if (!g_state.queue.empty()) g_state.complete_front();
    g_state.next_ms = now + kMinRetryGapMs;
    return;
  }
  if (!done) return;

  bool accepted = field<bool>(g_state.promise.get(), "completedValue", "System.Boolean");
  g_state.promise.reset();
  g_state.phase = Phase::IDLE;
  if(!accepted&&!g_state.queue.empty()&&g_state.queue.front().stored)++scan.errors;
  int species = g_state.queue.empty() ? 0 : g_state.queue.front().species;
  if (!g_state.queue.empty()) g_state.complete_front();
  if (accepted) {
    std::string summary;
    for (const auto &name : g_state.pending_applied) {
      if (!summary.empty()) summary += ", ";
      summary += "+" + name;
    }
    for (const auto &name : g_state.pending_removed) {
      if (!summary.empty()) summary += ", ";
      summary += "-" + name;
    }
    emit_status("tagged", "Updated #" + std::to_string(species) + ": " + summary);
  } else {
    emit_status("error", "Game declined tags for #" + std::to_string(species));
  }
  g_state.pending_applied.clear();
  g_state.pending_removed.clear();
  g_state.next_ms = now + 250;
}

void queue_matches(const Config &cfg, uint64_t caught_id, void *pokemon, void *gm,
                   const PgrTransferFactsOut *facts, uint64_t owner, bool stored,
                   bool silent, int trainer_level,
                   bool keep_only = false, bool is_kept = true,
                   bool remove_stale_when_unkept = false) {
    if (g_state.queued.count(caught_id)) return;
    const bool research_only = keep_only && !is_kept;
    const bool research_tag = (cfg.mask & RULE_RESEARCH) && (facts->flags & PGR_TF_FLAG_RESEARCH);
    if (research_only && !research_tag && !remove_stale_when_unkept) return;
    Facts f;
    f.attack = facts->attack;
    f.defense = facts->defense;
    f.stamina = facts->stamina;
    f.species = facts->species;
    f.flags = facts->flags;
    f.is_egg = field<bool>(pokemon, "isEgg_", "System.Boolean");
    if (f.is_egg) return;
    if (cfg.mask & RULE_MIGHTY) {
      try {
        Root display(call(pokemon, "get_PokemonDisplay"));
        if (display) {
          f.mighty = field<bool>(display.get(), "IsStrongPokemon", "System.Boolean");
          f.mighty_known = true;
        }
      } catch (const Failure &) {}
    }
    if (cfg.mask & RULE_HATCHED) {
      try {
        f.hatched = field<bool>(pokemon, "hatchedFromEgg_", "System.Boolean");
        f.hatched_known = true;
      } catch (const Failure &) {}
    }
    if (cfg.mask & (RULE_TRADABLE | RULE_SPECIAL_TRADE | RULE_SHUNDO)) {
      try {
        f.already_traded = field<int64_t>(pokemon, "tradedTimeMs_", "System.Int64") != 0;
        f.is_bad = field<bool>(pokemon, "isBad_", "System.Boolean");
        f.is_fused = field<bool>(pokemon, "isFusion_", "System.Boolean")
                  || field<bool>(pokemon, "isComponent_", "System.Boolean");
        f.is_purified = boxed<bool>(call(pokemon, "get_IsPurifiedPokemon"), "System.Boolean");
        f.trade_known = true;
      } catch (const Failure &) {}
    }
    if (cfg.mask & (RULE_MYTHICAL | RULE_TRADABLE | RULE_SPECIAL_TRADE | RULE_SHUNDO)) {
      f.is_mythical = check_mythical(pokemon, gm, f.mythical_known);
    }
    f.cp = field<int>(pokemon, "cp_", "System.Int32");
    if (cfg.mask & (RULE_EVOLVE | RULE_CANT_EVOLVE)) {
      int evo = check_can_evolve(pokemon, gm);
      if (evo >= 0) {
        f.can_evolve = evo == 1;
        f.evolve_known = true;
      }
    }
    bool pvp_known = false;
    if ((cfg.mask & (RULE_LEVEL | RULE_PVP | RULE_MAXED)) && pgr_pvp_ranks) {
      pgr_pvp_ranks(pokemon, f.attack, f.defense, f.stamina, f.species, owner,
                    (cfg.mask & RULE_PVP) ? f.pvp_rank : nullptr, &f.level_half);
      pvp_known = f.level_half > 0;
    }
    if (cfg.mask & RULE_MAXED) {
      int lv = trainer_level > 0 ? trainer_level : read_trainer_level();
      f.can_power_up = check_can_power_up(f.level_half, lv, f.power_up_known);
    }

    std::vector<TagSpec> desired;
    if (!research_only) {
      desired = evaluate_tags(cfg, f);
    } else if (research_tag) {
      // A confirmed research reward that stayed in the bag qualifies for its source tag
      // independently of the transfer keep rules.
      Config source_cfg = cfg;
      source_cfg.mask = RULE_RESEARCH;
      desired = evaluate_tags(source_cfg, f);
    }
    std::vector<std::string> desired_keys;
    desired_keys.reserve(desired.size());
    for (const auto &spec : desired) desired_keys.push_back(normalize(spec.name));

    std::vector<std::string> remove_keys;
    auto managed = (!research_only || remove_stale_when_unkept)
        ? managed_tag_keys(cfg, f, pvp_known) : std::vector<std::string>{};
    for (const auto &key : managed) {
      if (std::find(desired_keys.begin(), desired_keys.end(), key) == desired_keys.end()) {
        remove_keys.push_back(key);
      }
    }

    // When the tag cache is loaded, skip unchanged Pokemon so 60s dynamic rescans send zero wasted RPCs.
    if (g_state.cache_loaded) {
      auto existing = read_pokemon_tag_ids(pokemon);
      bool changed = false;
      for (const auto &spec : desired) {
        std::string key = normalize(spec.name);
        auto it = g_state.cache.find(key);
        if (it != g_state.cache.end()) {
          if (!contains_id(existing, it->second.id)) { changed = true; break; }
        } else if (cfg.create) {
          changed = true;
          break;
        }
      }
      if (!changed) {
        for (const auto &key : remove_keys) {
          auto it = g_state.cache.find(key);
          if (it != g_state.cache.end() && contains_id(existing, it->second.id)) {
            changed = true;
            break;
          }
        }
      }
      if (!changed) return;
    } else if (desired.empty() && remove_keys.empty()) {
      return;
    }

    if (g_state.queue.size() >= kMaxQueueSize) {
      if (!silent) emit_status("error", "Tag queue full, skipped #" + std::to_string(f.species));
      return;
    }
    Job job;
    job.stored = stored;
    job.silent = silent;
    job.pokemon_id = caught_id;
    job.species = f.species;
    job.tags = std::move(desired);
    job.remove_keys = std::move(remove_keys);
    if (!stored) {
      auto pos = g_state.queue.begin();
      if (g_state.phase != Phase::IDLE && !g_state.queue.empty()) ++pos;
      g_state.queue.insert(pos, std::move(job));
    } else {
      g_state.queue.push_back(std::move(job));
    }
    g_state.queued.insert(caught_id);
}

void watch_new_pokemon(Config cfg, uint64_t tid, uint64_t now) {
  if (!cfg.enabled || !g_state.cache_loaded || now < g_state.next_new_watch_ms) return;
  g_state.next_new_watch_ms = now + kNewWatchIntervalMs;
  Root bag = resolve_service("Niantic.Holoholo", "IPokemonBag");
  if (!bag) return;
  Root all(call(bag.get(), "get_AllPokemon"));
  if (!all) return;
  int n = boxed<int>(call(all.get(), "get_Count"), "System.Int32");
  if (n < 0 || n > 30000) return;
  std::unordered_set<uint64_t> current_ids;
  if (n > 0) {
    Root rows(fn<void *(*)(void *, uintptr_t)>(dl_exp("array_new"))(cls("Holoholo.Rpc", "PokemonProto"), n));
    if (!rows) return;
    int zero = 0;
    void *args[] = {rows.get(), &zero};
    call(all.get(), "CopyTo", 2, args);
    auto *array = static_cast<char *>(rows.get());
    current_ids.reserve(static_cast<size_t>(n));
    for (int i = 0; i < n; ++i) {
      Root pk(*reinterpret_cast<void **>(array + 0x20 + sizeof(void *) * i));
      if (!pk || field<bool>(pk.get(), "isEgg_", "System.Boolean")) continue;
      uint64_t id = field<uint64_t>(pk.get(), "id_", "System.UInt64");
      if (id) current_ids.insert(id);
    }
  }
  if (!g_state.bag_baseline_ready) {
    g_state.known_bag_ids = std::move(current_ids);
    g_state.pending_new.clear();
    g_state.bag_baseline_ready = true;
    return;
  }

  for (auto it = g_state.pending_new.begin(); it != g_state.pending_new.end();) {
    if (!current_ids.count(it->first)) it = g_state.pending_new.erase(it);
    else ++it;
  }
  for (uint64_t id : current_ids) {
    if (g_state.known_bag_ids.count(id)) continue;
    if (g_state.queued.count(id)) {
      g_state.known_bag_ids.insert(id);
      g_state.pending_new.erase(id);
      continue;
    }
    g_state.pending_new.emplace(id, now);
  }
  // Drop transferred IDs so known_bag_ids stays bounded by current bag size.
  for (auto it = g_state.known_bag_ids.begin(); it != g_state.known_bag_ids.end();) {
    if (!current_ids.count(*it)) it = g_state.known_bag_ids.erase(it);
    else ++it;
  }

  const auto *api = static_cast<const PgrTransferFactsApi *>(pgrazor_transfer_facts_api(PGR_TF_API_VERSION));
  if (!api || !api->inspect) return;
  TransferPolicySnapshot tp;
  if (!read_transfer_policy(tp)) return;
  Root gm, buddy;
  int trainer_level = 0;
  cfg.country.clear();
  int queued_now = 0;
  for (auto it = g_state.pending_new.begin();
       it != g_state.pending_new.end() && queued_now < kNewWatchBatchLimit;) {
    const uint64_t id = it->first;
    if (now < it->second || now - it->second < kNewCatchGraceMs) { ++it; continue; }
    if (!gm) {
      gm = bag_game_master(bag.get());
      if (!gm) break;
      try { buddy = resolve_service("Niantic.Holoholo.Buddy", "IBuddyPokemonService"); } catch (...) {}
      trainer_level = read_trainer_level();
    }
    uint64_t lookup = id;
    void *id_args[] = {&lookup};
    Root pk(call(bag.get(), "GetPokemon", 1, id_args));
    if (!pk || field<bool>(pk.get(), "isEgg_", "System.Boolean")) {
      it = g_state.pending_new.erase(it);
      continue;
    }
    PgrTransferFactsRequest req{};
    req.version = PGR_TF_REQUEST_VERSION;
    req.size = sizeof(req);
    req.owner_tid = tid;
    req.lease_ms = 2500;
    req.caught_id = id;
    req.pokemon = pk.get();
    req.gm = gm.get();
    req.protect = uint32_t(tp.protect) | PGR_TF_PROTECT_SIZE;
    PgrTransferFactsOut facts{};
    if (api->inspect(&req, &facts) == PGR_TF_VALID) {
      const bool kept = kept_by_transfer_policy(tp, id, pk.get(), facts, tid, buddy.get(), true);
      const size_t before = g_state.queue.size();
      queue_matches(cfg, id, pk.get(), gm.get(), &facts, tid, false, false, trainer_level, true, kept, false);
      if (g_state.queue.size() > before) {
        __android_log_print(ANDROID_LOG_INFO, "PGRazorAutoTag",
                            "bag-watch queued #%d (%llu)", facts.species,
                            static_cast<unsigned long long>(id));
      }
      g_state.known_bag_ids.insert(id);
      it = g_state.pending_new.erase(it);
      ++queued_now;
    } else {
      ++it;
    }
  }
}

void finish_scan(const char *message) {
  bool was_auto = scan.auto_mode;
  scan.rows.reset();
  scan.gm.reset();
  scan.buddy.reset();
  scan.finished = true;
  if (was_auto) {
    g_state.next_auto_scan_ms = clock_ms() + kAutoScanIntervalMs;
  } else {
    emit_status("storage", std::string(message) + " · " + std::to_string(scan.index) + " checked · " +
                std::to_string(scan.errors) + " errors");
  }
}

void scan_storage(Config cfg, uint64_t tid) {
  TransferPolicySnapshot tp;
  if (!read_transfer_policy(tp)) return;
  if (!scan.rows) {
    Root bag = resolve_service("Niantic.Holoholo", "IPokemonBag");
    require(bool(bag), "Storage unavailable");
    Root all(call(bag.get(), "get_AllPokemon"));
    require(bool(all), "Storage loading");
    int n = boxed<int>(call(all.get(), "get_Count"), "System.Int32");
    require(n > 0 && n <= 30000, "Storage count unavailable");
    scan.gm = bag_game_master(bag.get());
    require(bool(scan.gm), "Game master unavailable");
    try { scan.buddy = resolve_service("Niantic.Holoholo.Buddy", "IBuddyPokemonService"); } catch (...) {}
    scan.trainer_level = read_trainer_level();
    Root rows(fn<void *(*)(void *, uintptr_t)>(dl_exp("array_new"))(cls("Holoholo.Rpc", "PokemonProto"), n));
    require(bool(rows), "Storage snapshot unavailable");
    int zero = 0;
    void *args[] = {rows.get(), &zero};
    call(all.get(), "CopyTo", 2, args);
    scan.rows = std::move(rows);
    scan.total = n;
    if (!scan.auto_mode) emit_status("storage", "Checking " + std::to_string(n) + " stored Pokémon");
  }
  if (scan.index >= scan.total) {
    finish_scan("Storage complete");
    return;
  }
  cfg.country.clear();
  const auto *api = static_cast<const PgrTransferFactsApi *>(pgrazor_transfer_facts_api(PGR_TF_API_VERSION));
  require(api && api->inspect, "Storage facts unavailable");
  auto *array = static_cast<char *>(scan.rows.get());
  int batch = scan.auto_mode ? kScanBatchSize : 1;
  for (int i = 0; i < batch && scan.index < scan.total; ++i) {
    Root pk(*reinterpret_cast<void **>(array + 0x20 + sizeof(void *) * scan.index));
    ++scan.index;
    if (!pk || field<bool>(pk.get(), "isEgg_", "System.Boolean")) continue;
    PgrTransferFactsRequest req{};
    req.version = PGR_TF_REQUEST_VERSION;
    req.size = sizeof(req);
    req.owner_tid = tid;
    req.lease_ms = 2500;
    req.caught_id = field<uint64_t>(pk.get(), "id_", "System.UInt64");
    req.pokemon = pk.get();
    req.gm = scan.gm.get();
    req.protect = uint32_t(tp.protect) | PGR_TF_PROTECT_SIZE;
    PgrTransferFactsOut facts{};
    require(api->inspect(&req, &facts) == PGR_TF_VALID, "Cannot read stored Pokémon");
    const bool kept = kept_by_transfer_policy(tp, req.caught_id, pk.get(), facts, tid,
                                              scan.buddy.get(), false);
    queue_matches(cfg, req.caught_id, pk.get(), req.gm, &facts, tid, true, scan.auto_mode, scan.trainer_level,
                  true, kept, true);
    if (!scan.auto_mode && scan.index % 100 == 0) {
      emit_status("storage", "Checked " + std::to_string(scan.index) + " / " + std::to_string(scan.total));
    }
    if (!g_state.queue.empty()) break;
  }
}

void recover_tag_failure(const char *reason) {
  g_state.promise.reset();
  g_state.phase = Phase::IDLE;
  g_state.next_ms = clock_ms() + 2000;
  if (!g_state.queue.empty()) {
    Job &job = g_state.queue.front();
    if (++job.failures >= 3) {
      if (job.stored && !job.silent) ++scan.errors;
      g_state.complete_front();
      emit_status("error", std::string("Skipped after three failures · ") + reason);
      return;
    }
  } else if (scan.token && !scan.finished) {
    if (!scan.auto_mode) ++scan.errors;
    if (++scan.consecutive >= 3) {
      finish_scan("Storage stopped");
      return;
    }
  }
  emit_status("error", std::string("Auto-tag error · ") + reason);
}

}  // namespace

extern "C" void pgr_auto_tag_enqueue(uint64_t caught_id, void *pokemon, void *gm,
                                     const PgrTransferFactsOut *facts, uint64_t owner) {
  if (!caught_id || !pokemon || !facts || !g_initialized || !g_md) return;
  if (!owner || owner != g_owner || owner != uint64_t(gettid())) return;
  BusyGuard guard;
  if (!guard.entered) return;

  Config cfg;
  static bool s_logged_disabled = false, s_logged_bad_cfg = false;
  static std::string s_last_enqueue_err;
  try {
    if (!read_config(cfg)) {
      if (!s_logged_bad_cfg) {
        s_logged_bad_cfg = true;
        __android_log_print(ANDROID_LOG_WARN, "PGRazorAutoTag", "enqueue skipped: unreadable config");
      }
      return;
    }
    s_logged_bad_cfg = false;
    if (!cfg.enabled) {
      if (!s_logged_disabled) {
        s_logged_disabled = true;
        __android_log_print(ANDROID_LOG_INFO, "PGRazorAutoTag", "enqueue skipped: Auto-tag catches disabled (or AM inactive)");
      }
      return;
    }
    s_logged_disabled = false;
    queue_matches(cfg, caught_id, pokemon, gm, facts, owner, false, false, 0);
    s_last_enqueue_err.clear();
  } catch (const Failure &e) {
    if (s_last_enqueue_err != e.where) {
      s_last_enqueue_err = e.where;
      __android_log_print(ANDROID_LOG_WARN, "PGRazorAutoTag", "enqueue failed for #%d: %s", facts->species, e.where);
    }
    // Never disturb catch/transfer flow on a tagging fact read error.
  } catch (...) {
    __android_log_print(ANDROID_LOG_WARN, "PGRazorAutoTag", "enqueue failed for #%d: unexpected error", facts->species);
  }
}

extern "C" void pgr_auto_tag_tick(uint64_t tid, const PgrSharedMetadataOutput *metadata) {
  if (!tid || !metadata) return;
  BusyGuard guard;
  if (!guard.entered) return;

  try {
    ensure_init(metadata);
    if (tid != g_owner) return;

    Config cfg;
    if (!read_config(cfg)) return;
    if (scan.token != cfg.scan && !scan.auto_mode) {
      if (g_state.phase == Phase::IDLE && !g_state.queue.empty() && g_state.queue.front().stored)
        g_state.complete_front();
      scan = StorageScan{};
      scan.token = cfg.scan;
      if (scan.token) g_state.cache_loaded = false;
    } else if (scan.auto_mode && cfg.scan != 0) {
      // Manual scan preempts automatic 60s dynamic scan.
      scan = StorageScan{};
      scan.token = cfg.scan;
      g_state.cache_loaded = false;
    }
    const bool manual_scanning = scan.token && !scan.auto_mode && !scan.finished;
    if (!cfg.enabled && !manual_scanning) {
      if (g_state.phase != Phase::IDLE || !g_state.queue.empty() || g_state.cache_loaded || scan.auto_mode) {
        scan = StorageScan{};
        reset_state(true);
      }
      return;
    }

    const uint64_t now = clock_ms();
    if (!now || now < g_state.next_ms) return;

    // Schedule an automatic dynamic re-scan every 60s while AM is active and Auto-tag is enabled.
    if (cfg.enabled && !manual_scanning && (!scan.auto_mode || scan.finished)
        && g_state.queue.empty() && g_state.phase == Phase::IDLE
        && now >= g_state.next_auto_scan_ms) {
      scan = StorageScan{};
      scan.auto_mode = true;
      scan.token = 0;
    }
    const bool scanning = (manual_scanning || (scan.auto_mode && !scan.finished));

    const bool watch_due = cfg.enabled && now >= g_state.next_new_watch_ms;
    if (!scanning && !watch_due && g_state.queue.empty() && g_state.phase == Phase::IDLE) return;
    g_state.next_ms = now + 100;
    // Verify account consistency before touching tags.
    Root player = resolve_service("Niantic.Holoholo", "IPlayerService");
    if (!player) { g_state.next_ms = now + 1000; return; }
    std::string account = read_str(call(player.get(), "get_PlayerId"));
    if (account.empty()) { g_state.next_ms = now + 1000; return; }
    if (!g_state.account.empty() && g_state.account != account) {
      reset_state(true);
      if (scanning) finish_scan("Storage stopped");
      return;
    }
    g_state.account = account;

    if (g_state.phase == Phase::CREATE_TAG) {
      poll_create_tag(now);
      return;
    }
    if (g_state.phase == Phase::SET_TAGS) {
      poll_set_tags(now);
      return;
    }

    // Ensure tag cache is loaded before running dynamic diff scans.
    if (!g_state.tag_service) {
      g_state.tag_service = resolve_service("Niantic.Holoholo.Tagging", "ITaggingRpcService");
      require(bool(g_state.tag_service), "Tag service unavailable");
    }
    if (!g_state.cache_loaded) {
      Root ready(call(g_state.tag_service.get(), "WaitForTagCacheInitialized"));
      require(bool(ready), "Tag cache unavailable");
      bool errored = field<bool>(ready.get(), "errorCalled", "System.Boolean");
      bool done = field<bool>(ready.get(), "completeCalled", "System.Boolean");
      if (errored) {
        g_state.tag_service.reset();
        throw Failure{"Tag cache failed"};
      }
      if (!done) {
        if (!g_state.started_ms) g_state.started_ms = now;
        if (now - g_state.started_ms > kCacheWaitTimeoutMs) {
          g_state.started_ms = 0;
          g_state.tag_service.reset();
          throw Failure{"Tag cache timed out"};
        }
        g_state.next_ms = now + 500;
        return;
      }
      g_state.started_ms = 0;
      load_tag_cache(g_state.tag_service.get());
    }

    try {
      watch_new_pokemon(cfg, tid, now);
    } catch (...) {}

    if (g_state.queue.empty() && scanning) {
      Config scan_cfg = cfg;
      if (manual_scanning) scan_cfg.enabled = true;
      scan_storage(scan_cfg, tid);
      scan.consecutive = 0;
    }
    if (g_state.queue.empty()) return;
    if (!scanning && g_state.queue.front().stored) {
      g_state.complete_front();
      return;
    }

    Job &job = g_state.queue.front();
    Root bag = resolve_service("Niantic.Holoholo", "IPokemonBag");
    require(bool(bag), "Pokémon bag unavailable");
    uint64_t id = job.pokemon_id;
    void *id_args[] = {&id};
    Root pokemon(call(bag.get(), "GetPokemon", 1, id_args));
    if (!pokemon) {
      g_state.complete_front();
      return;
    }

    auto existing = read_pokemon_tag_ids(pokemon.get());

    // Create any missing tags first, one per tick.
    std::vector<std::string> to_add;
    for (const auto &spec : job.tags) {
      std::string key = normalize(spec.name);
      auto cached = g_state.cache.find(key);
      if (cached != g_state.cache.end()) {
        if (!contains_id(existing, cached->second.id)) {
          if (std::find(to_add.begin(), to_add.end(), key) == to_add.end()) to_add.push_back(key);
        }
        continue;
      }
      if (!cfg.create) continue;
      auto fail_it = g_state.failed_until.find(key);
      if (fail_it != g_state.failed_until.end() && now < fail_it->second) continue;
      if (std::find(job.attempted_create.begin(), job.attempted_create.end(), key) != job.attempted_create.end()) {
        continue;
      }
      job.attempted_create.push_back(key);
      start_create_tag(g_state.tag_service.get(), spec);
      return;
    }

    std::vector<std::string> to_remove;
    for (const auto &key : job.remove_keys) {
      auto cached = g_state.cache.find(key);
      if (cached != g_state.cache.end() && contains_id(existing, cached->second.id)) {
        if (std::find(to_remove.begin(), to_remove.end(), key) == to_remove.end()) to_remove.push_back(key);
      }
    }

    if (to_add.empty() && to_remove.empty()) {
      g_state.complete_front();
      return;
    }
    start_set_tags(g_state.tag_service.get(), pokemon, to_add, to_remove);
  } catch (const Failure &e) {
    recover_tag_failure(e.where);
  } catch (...) {
    recover_tag_failure("Unexpected failure");
  }
}
