package dev.pgrazor;

import java.util.Properties;

/**
 * Pure-Java configuration and wire formatter for Automation Manager's Auto-tag catches feature.
 *
 * <p>Persisted under dedicated {@code automationManagerAutoTag*} keys so standalone transfer rules
 * remain untouched. Every rule (including {@link #RULE_LOCATION} for country tagging) is checked
 * by default; the master switch {@link #enabled()} defaults to {@code true} until the user
 * turns auto-tagging off.
 */
public final class AutoTagPreferences {
    public static final int RULE_IV_TIERS   = 1 << 0;  // 90+ IV, 80+ IV, ..., 10+ IV
    public static final int RULE_NUNDO      = 1 << 1;  // 0% IV
    public static final int RULE_LEVEL      = 1 << 2;  // Lv <keepLevel>+
    public static final int RULE_PVP        = 1 << 3;  // GL/UL/ML Top 10 / 25 / 50 / 100
    public static final int RULE_SHINY      = 1 << 4;  // Shiny
    public static final int RULE_SHADOW     = 1 << 5;  // Shadow
    public static final int RULE_DYNAMAX    = 1 << 6;  // Dynamax
    public static final int RULE_GIGANTAMAX = 1 << 7;  // Gigantamax
    public static final int RULE_RAID       = 1 << 8;  // Raid
    public static final int RULE_RESEARCH   = 1 << 9;  // Research
    public static final int RULE_BACKGROUND = 1 << 10; // BG
    public static final int RULE_COSTUME    = 1 << 11; // Costume
    public static final int RULE_EVENT      = 1 << 12; // Event
    public static final int RULE_RARE       = 1 << 13; // Legendary
    public static final int RULE_SIZE       = 1 << 14; // XXL / XXS
    public static final int RULE_EVOLVE     = 1 << 15; // evolve
    public static final int RULE_GYM        = 1 << 16; // Gym
    public static final int RULE_LOCATION   = 1 << 17; // Country tag (default ON)
    public static final int RULE_HATCHED       = 1 << 23; // Hatched
    public static final int RULE_TRADABLE      = 1 << 24; // Can be traded - Regular / Untradable (permanent blockers)
    public static final int RULE_SPECIAL_TRADE = 1 << 25; // Can be traded - Special
    public static final int RULE_CANT_EVOLVE   = 1 << 26; // Can't evolve (swaps with evolve)
    public static final int RULE_MAXED         = 1 << 27; // Maxed out (no power-up available)
    public static final int RULE_HUNDO         = 1 << 28; // 100 IV (15/15/15)
    public static final int RULE_SHUNDO        = 1 << 29; // Shundo - Tradable / Shundo - Non Tradable
    public static final int RULE_ALL           = (1 << 30) - 1;

    public static final int DEFAULT_GYM_MIN_CP = 2000;
    public static final int MIN_GYM_CP = 100;
    public static final int MAX_GYM_CP = 6000;
    public static final int MAX_COUNTRY_CHARS = 32;

    static final String KEY_ENABLED = "automationManagerAutoTagEnabled";
    static final String KEY_MASK = "automationManagerAutoTagMask";
    static final String KEY_GYM_MIN_CP = "automationManagerAutoTagGymMinCp";

    static final int[] RULE_FLAGS = {
        RULE_IV_TIERS, RULE_NUNDO, RULE_LEVEL, RULE_PVP,
        RULE_SHINY, RULE_SHADOW, RULE_DYNAMAX, RULE_GIGANTAMAX,
        RULE_RAID, RULE_RESEARCH, RULE_RARE,
        RULE_BACKGROUND, RULE_COSTUME, RULE_EVENT, RULE_SIZE,
        RULE_EVOLVE, RULE_GYM, RULE_LOCATION, 1<<18, 1<<19, 1<<20, 1<<21, 1<<22, RULE_HATCHED,
        RULE_TRADABLE, RULE_SPECIAL_TRADE, RULE_CANT_EVOLVE, RULE_MAXED, RULE_HUNDO, RULE_SHUNDO
    };

    static final String[] RULE_LABELS = {
        "IV tiers (90+ IV, 80+ IV…)",
        "0% IV (nundo)",
        "Keep level (Lv N+)",
        "PvP ranks (GL/UL/ML Top 10/25/50/100)",
        "Shiny",
        "Shadow",
        "Dynamax",
        "Gigantamax",
        "Raid",
        "Research",
        "Legendary",
        "Background (BG)",
        "Costume",
        "Event",
        "Size (XXL / XXS)",
        "Can evolve (evolve)",
        "Gym CP threshold (Gym)",
        "Location (country)", "Mythical", "Ultra Beasts", "Mega-capable", "Primal-capable", "Mighty", "Hatched",
        "Can be traded - Regular / Untradable (permanent)", "Can be traded - Special", "Can't evolve", "Maxed out (Maxed)",
        "100 IV (hundo)", "Shundo (Tradable / Non Tradable)"
    };

    static final String[] TAGS = {"Shiny","Shadow","Raid","Legendary","Mythical","Ultra Beasts",
        "Mega-capable","Primal-capable","Mighty","Research","Hatched","Dynamax","Gigantamax","BG","Costume",
        "Event","XXL","XXS","evolve","Can't evolve","Maxed","Gym","Can be traded - Regular","Untradable","Can be traded - Special",
        "Shundo - Tradable","Shundo - Non Tradable",
        "0% IV","100 IV","90+ IV","80+ IV","70+ IV",
        "60+ IV","50+ IV","40+ IV","30+ IV","20+ IV","10+ IV","Lv","GL","UL","ML"};
    volatile boolean create = true;
    volatile long scan;
    private final Properties aliases = new Properties();
    synchronized String label(String key) { return aliases.getProperty(key,key); }
    synchronized void rename(String key,String name) {
        if(name.isEmpty() || name.equals(key)) aliases.remove(key);
        else aliases.setProperty(key,name);
    }
    private volatile boolean enabled = true;
    private volatile int mask = RULE_ALL;
    private volatile int gymMinCp = DEFAULT_GYM_MIN_CP;
    private volatile String status = "";

    public synchronized void read(Properties p) {
        enabled = true;
        mask = RULE_ALL;
        gymMinCp = DEFAULT_GYM_MIN_CP;
        status = "";
        scan = 0;
        aliases.clear();
        create = true;
        if (p == null) return;
        create = Boolean.parseBoolean(p.getProperty("automationManagerAutoTagCreate","true"));
        for(String key:TAGS) {
            String name=p.getProperty("automationManagerAutoTagName."+key,"").trim();
            if(name.isEmpty() && ("evolve".equals(key)||"Gym".equals(key))){
                String legacy=p.getProperty("automationManagerAutoTagName.#"+("evolve".equals(key)?"Evolve":"Gym"),"").trim();
                if(!legacy.isEmpty() && !legacy.equals("#Evolve") && !legacy.equals("#Gym")) name=legacy;
            }
            if(name.isEmpty() && "Can be traded - Regular".equals(key)){
                String legacy=p.getProperty("automationManagerAutoTagName.Tradable","").trim();
                if(!legacy.isEmpty() && !legacy.equals("Tradable")) name=legacy;
            }
            if(name.isEmpty() && "Can be traded - Special".equals(key)){
                String legacy=p.getProperty("automationManagerAutoTagName.Special Trade","").trim();
                if(!legacy.isEmpty() && !legacy.equals("Special Trade")) name=legacy;
            }
            if(validName(name)) rename(key,name);
        }
        String en = p.getProperty(KEY_ENABLED);
        if ("false".equalsIgnoreCase(en) || "0".equals(en)) enabled = false;
        else if ("true".equalsIgnoreCase(en) || "1".equals(en)) enabled = true;
        String rawMask = p.getProperty(KEY_MASK);
        if (rawMask != null) {
            try {
                int parsed = Integer.parseInt(rawMask.trim());
                if (parsed >= 0 && parsed <= RULE_ALL) {
                    if (parsed == 262143 && !p.containsKey("automationManagerAutoTagCreate")) mask = RULE_ALL;
                    else if (parsed == 8388607 && !p.containsKey("automationManagerAutoTagName.Hatched")) mask = RULE_ALL;
                    else if (parsed == 16777215 && !p.containsKey("automationManagerAutoTagName.Tradable") && !p.containsKey("automationManagerAutoTagName.Can be traded - Regular")) mask = RULE_ALL;
                    else if (parsed == 268435455 && !p.containsKey("automationManagerAutoTagName.Shundo - Tradable")) mask = RULE_ALL;
                    else mask = parsed;
                }
            } catch (NumberFormatException ignored) {}
        }
        String rawCp = p.getProperty(KEY_GYM_MIN_CP);
        if (rawCp != null) {
            try {
                int parsed = Integer.parseInt(rawCp.trim());
                if (parsed >= MIN_GYM_CP && parsed <= MAX_GYM_CP) gymMinCp = parsed;
            } catch (NumberFormatException ignored) {}
        }
    }

    public synchronized void write(Properties p) {
        if (p == null) return;
        p.setProperty("automationManagerAutoTagCreate",Boolean.toString(create));
        for(String key:TAGS) p.setProperty("automationManagerAutoTagName."+key,label(key));
        p.remove("automationManagerAutoTagName.#Evolve");
        p.remove("automationManagerAutoTagName.#Gym");
        p.remove("automationManagerAutoTagName.Tradable");
        p.remove("automationManagerAutoTagName.Special Trade");
        p.setProperty(KEY_ENABLED, Boolean.toString(enabled));
        p.setProperty(KEY_MASK, Integer.toString(mask));
        p.setProperty(KEY_GYM_MIN_CP, Integer.toString(gymMinCp));
    }

    public boolean enabled() { return enabled; }
    public synchronized void setEnabled(boolean on) { enabled = on; }

    public int mask() { return mask; }
    public synchronized void setMask(int value) { mask = value & RULE_ALL; }

    public boolean ruleEnabled(int flag) { return (mask & flag) != 0; }
    public synchronized void setRuleEnabled(int flag, boolean on) {
        if (on) mask |= (flag & RULE_ALL);
        else mask &= ~flag;
    }

    public int gymMinCp() { return gymMinCp; }
    public synchronized void setGymMinCp(int cp) {
        if (cp < MIN_GYM_CP || cp > MAX_GYM_CP) throw new IllegalArgumentException("Invalid Gym CP");
        gymMinCp = cp;
    }

    public String status() { return status; }
    public void setStatus(String text) { status = text == null ? "" : text; }

    public int enabledRuleCount() {
        int m = mask;
        int n = 0;
        for (int flag : RULE_FLAGS) {
            if ((m & flag) != 0) n++;
        }
        return n;
    }

    public static String sanitizeCountry(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(Math.min(trimmed.length(), MAX_COUNTRY_CHARS));
        for (int i = 0; i < trimmed.length() && sb.length() < MAX_COUNTRY_CHARS; i++) {
            char c = trimmed.charAt(i);
            if (c < 0x20 || c == 0x7F || c == '|') return "";
            sb.append(c);
        }
        return sb.toString().trim();
    }

    static boolean validName(String name) {
        return name.length()<=24 && name.indexOf('|')<0 && name.chars().noneMatch(Character::isISOControl);
    }
    /** T2 extends the slot 32 settings with tag creation, a scan token and name pairs. */
    public synchronized String configString(boolean active, int keepIvPct, int keepLevel,
                               int glRank, int ulRank, int mlRank, String country) {
        boolean on = active && enabled;
        int iv = Math.max(0, Math.min(100, keepIvPct));
        int lv = Math.max(0, Math.min(50, keepLevel));
        int gl = Math.max(0, Math.min(4096, glRank));
        int ul = Math.max(0, Math.min(4096, ulRank));
        int ml = Math.max(0, Math.min(4096, mlRank));
        String loc = (mask & RULE_LOCATION) != 0 ? sanitizeCountry(country) : "";
        StringBuilder extra=new StringBuilder().append('|').append(create?1:0).append('|').append(scan);
        for(String key:TAGS) if(aliases.containsKey(key)) extra.append('|').append(key).append('|').append(label(key));
        return "T2|" + (on ? 1 : 0) + "|" + mask + "|" + gymMinCp
            + "|" + iv + "|" + lv + "|" + gl + "|" + ul + "|" + ml + "|" + loc + extra;
    }

    public String summaryText() {
        if (!enabled) return "Off";
        return enabledRuleCount() + " rules";
    }
}
