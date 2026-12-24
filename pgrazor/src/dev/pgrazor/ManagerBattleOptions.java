package dev.pgrazor;

import android.content.Context;
import android.text.InputType;
import android.widget.*;
import dev.pgrazor.AutomationManagerPlan.Kind;
import java.util.ArrayList;
import java.util.Properties;
import java.util.function.IntSupplier;

/** Detached activity draft. Only the step editor's Save commits these options. */
final class ManagerBattleOptions {
    private final android.app.Activity activity;
    private final LinearLayout box;
    private final Context ui;
    private final ArrayList<Runnable> edits = new ArrayList<>();
    private final java.util.function.IntFunction<Properties> serialize;

    static boolean supports(Kind kind) {
        return kind == Kind.RAID || kind == Kind.ROCKET || kind == Kind.GYM || kind == Kind.MAX;
    }

    ManagerBattleOptions(android.app.Activity activity, LinearLayout box, AutomationManagerPlan.Step step) {
        this.activity = activity;
        this.box = box;
        ui = box.getContext();
        Properties saved = step.battleOptions();
        switch (step.kind) {
            case ROCKET: {
                AutoRocketPreferences p = AutoRocket.preferences();
                if (!saved.isEmpty()) p.read(saved);
                int[] targets = {0, 1};
                IntSupplier target = choice("Battle", AutoRocketPreferences.TARGET_LABELS, targets, p.targets);
                String[] types = new String[18];
                for (int i = 0; i < types.length; i++) types[i] = PokemonTypes.name(i + 1);
                IntSupplier typesMask = mask("Grunt types", types, p.gruntTypes >> 1);
                final org.json.JSONObject[] names = {null};
                Button species = new Button(ui);
                species.setAllCaps(false);
                Runnable refreshSpecies = () ->
                    species.setText("Catch only: " + AutoMaxDialog.bossSummary(p.species, names[0]));
                species.setOnClickListener(v -> PokemonSpeciesDialog.show(
                    activity, "Pokémon to catch", "Pokémon",
                    AutoRocketPreferences.MAX_SPECIES, () -> p.species, value -> {
                        p.species = AutoRocketPreferences.normalizeSpecies(value);
                        refreshSpecies.run();
                    }, null, "Any (no selection)", null));
                box.addView(species);
                refreshSpecies.run();
                new Thread(() -> {
                    org.json.JSONObject loaded = PokemonSpeciesDialog.readNames(activity);
                    activity.runOnUiThread(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        names[0] = loaded;
                        refreshSpecies.run();
                    });
                }, "pgrazor-am-rocket-names").start();
                travel(p.walk, AutoRocketPreferences.DISTANCE_CHOICES_KM, p.maxDistanceKm,
                    (walk, km) -> { p.walk = walk; p.maxDistanceKm = km; });
                flag("Apply transfer rules to shadow catches", p.useTransferRules, v -> p.useTransferRules = v);
                serialize = count -> {
                    p.maxBattles = count;
                    p.targets = target.getAsInt();
                    int bits = typesMask.getAsInt() << 1;
                    p.gruntTypes = bits == 0 || bits == AutoRocketPreferences.GRUNTS_ALL - 1
                        ? AutoRocketPreferences.GRUNTS_ALL : bits;
                    p.species = AutoRocketPreferences.normalizeSpecies(p.species);
                    p.validate();
                    Properties out = new Properties();
                    p.write(out);
                    return out;
                };
                break;
            }
            case GYM: {
                AutoGymPreferences p = AutoGym.preferences();
                if (!saved.isEmpty()) p.read(saved);
                int[] radii = AutoGymPreferences.RADIUS_CHOICES_M;
                String[] labels = new String[radii.length];
                for (int i = 0; i < radii.length; i++) labels[i] = AutoGymPreferences.radiusSummary(radii[i]);
                IntSupplier radius = choice("Gym radius", labels, radii, p.radiusM);
                IntSupplier mode = movement(p.walk);
                flag("Place defenders", p.deploy, v -> p.deploy = v);
                flag("Feed berries to defenders", p.feed, v -> p.feed = v);
                flag("Maintain five defenders", p.maintainFiveDefenders, v -> p.maintainFiveDefenders = v);
                flag("Skip Auto Gym at 50 earned or projected PokéCoins today", p.skipAtCoinCap, v -> p.skipAtCoinCap = v);
                serialize = count -> {
                    p.maxGyms = count;
                    p.radiusM = radius.getAsInt();
                    p.walk = mode.getAsInt() == 1;
                    p.validate();
                    Properties out = new Properties();
                    p.write(out);
                    return out;
                };
                break;
            }
            case MAX: {
                AutoMaxPreferences p = AutoMax.preferences();
                if (!saved.isEmpty()) p.read(saved);
                IntSupplier tiers = mask("Max Battle tiers", AutoMaxPreferences.TIER_LABELS, p.tierMask);
                EditText bosses = field("Boss Dex IDs, comma separated · blank for any", p.bosses);
                IntSupplier players = number("Minimum players", p.minPlayers);
                travel(p.walk, AutoMaxPreferences.DISTANCE_CHOICES_KM, p.maxDistanceKm,
                    (walk, km) -> { p.walk = walk; p.maxDistanceKm = km; });
                flag("Station a Pokémon after winning", p.station, v -> p.station = v);
                flag("Collect Max Particles", p.collect, v -> p.collect = v);
                serialize = count -> {
                    p.maxBattles = count;
                    p.tierMask = tiers.getAsInt();
                    p.bosses = AutoRaidPreferences.normalizeBosses(bosses.getText().toString());
                    p.minPlayers = players.getAsInt();
                    p.validate();
                    Properties out = new Properties();
                    p.write(out);
                    return out;
                };
                break;
            }
            case RAID: {
                AutoRaidPreferences p = AutoRaid.preferences();
                if (!saved.isEmpty()) p.read(saved);
                IntSupplier tiers = mask("Raid tiers · none selects any", AutoRaidPreferences.TIER_LABELS, p.tierMask);
                final org.json.JSONObject[] names = {null};
                Button bosses = new Button(ui);
                bosses.setAllCaps(false);
                Button limits = new Button(ui);
                limits.setAllCaps(false);
                Runnable refreshBosses = () -> {
                    bosses.setText("Raid bosses: " + raidBossSummary(p.bosses, names[0]));
                    int limited = AutoRaidPreferences.bossLimitMap(p.bossLimits).size();
                    limits.setText("Per-boss limits: " + (limited == 0 ? "None" : limited + " set"));
                    limits.setVisibility(p.bosses == null || p.bosses.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
                };
                bosses.setOnClickListener(v -> PokemonSpeciesDialog.showRaidLineup(
                    activity, "Raid bosses", "bosses", AutoRaidPreferences.MAX_BOSSES, tiers.getAsInt(),
                    () -> p.bosses, value -> {
                        p.bosses = AutoRaidPreferences.normalizeBosses(value);
                        p.bossLimits = AutoRaidPreferences.normalizeBossLimits(p.bossLimits, p.bosses);
                        refreshBosses.run();
                    }, null, "Any boss (no selection)"));
                limits.setOnClickListener(v -> showRaidBossLimits(p, names[0], refreshBosses));
                box.addView(bosses);
                box.addView(limits);
                refreshBosses.run();
                new Thread(() -> {
                    org.json.JSONObject loaded = PokemonSpeciesDialog.readNames(activity);
                    activity.runOnUiThread(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        names[0] = loaded;
                        refreshBosses.run();
                    });
                }, "pgrazor-am-raid-names").start();
                IntSupplier players = number("Minimum players", p.minPlayers);
                IntSupplier wait = number("Lobby wait (seconds)", p.waitSeconds);
                travel(p.walk, AutoRaidPreferences.DISTANCE_CHOICES_KM, p.maxDistanceKm,
                    (walk, km) -> { p.walk = walk; p.maxDistanceKm = km; });
                flag("Stop after catching a shiny", p.stopOnShiny, v -> p.stopOnShiny = v);
                flag("Use free daily pass", p.freePass, v -> p.freePass = v);
                flag("Use Premium Battle Passes", p.premiumPass, v -> p.premiumPass = v);
                flag("Use Razz Berries", p.razzBerry, v -> p.razzBerry = v);
                flag("Prefer Golden Razz Berries", p.goldenRazzBerry, v -> p.goldenRazzBerry = v);
                serialize = count -> {
                    p.maxRaids = count;
                    p.tierMask = tiers.getAsInt();
                    p.bosses = AutoRaidPreferences.normalizeBosses(p.bosses);
                    p.bossLimits = AutoRaidPreferences.normalizeBossLimits(p.bossLimits, p.bosses);
                    p.minPlayers = players.getAsInt();
                    p.waitSeconds = wait.getAsInt();
                    p.validate();
                    Properties out = new Properties();
                    p.write(out);
                    return out;
                };
                break;
            }
            default: throw new IllegalArgumentException("Unknown battle activity");
        }
    }

    Properties save(int count) {
        for (Runnable edit : edits) edit.run();
        return serialize.apply(count);
    }

    private void label(String text) {
        TextView label = new TextView(ui);
        label.setText(text);
        label.setTextColor(AutomationDesign.textPrimary());
        label.setPadding(0, Theme.dp(ui, 8), 0, 0);
        box.addView(label);
    }

    private EditText field(String title, String value) {
        label(title);
        EditText input = new EditText(ui);
        input.setSingleLine(true);
        input.setContentDescription(title);
        input.setText(value);
        box.addView(input);
        return input;
    }

    private IntSupplier number(String title, int value) {
        EditText input = field(title, String.valueOf(value));
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        return () -> {
            try { return Integer.parseInt(input.getText().toString().trim()); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("Enter a number for " + title); }
        };
    }

    private void flag(String text, boolean value, java.util.function.Consumer<Boolean> change) {
        CheckBox check = new CheckBox(ui);
        check.setText(text);
        check.setChecked(value);
        box.addView(check);
        edits.add(() -> change.accept(check.isChecked()));
    }

    private IntSupplier movement(boolean walk) {
        return choice("Travel", new String[]{"Walk", "Teleport"}, new int[]{1, 0}, walk ? 1 : 0);
    }

    private void travel(boolean walk, int[] distances, int km, java.util.function.BiConsumer<Boolean, Integer> change) {
        IntSupplier mode = movement(walk);
        String[] labels = new String[distances.length];
        for (int i = 0; i < labels.length; i++) labels[i] = distances[i] == 0 ? "No limit" : distances[i] + " km";
        IntSupplier distance = choice("Stay within", labels, distances, km);
        edits.add(() -> change.accept(mode.getAsInt() == 1, distance.getAsInt()));
    }

    private IntSupplier choice(String title, String[] labels, int[] values, int current) {
        label(title);
        Spinner spinner = new Spinner(ui);
        spinner.setAdapter(new ArrayAdapter<String>(ui, android.R.layout.simple_spinner_dropdown_item, labels));
        for (int i = 0; i < values.length; i++) if (values[i] == current) spinner.setSelection(i);
        box.addView(spinner);
        return () -> values[spinner.getSelectedItemPosition()];
    }

    private static String raidBossSummary(String bosses, org.json.JSONObject names) {
        if (bosses == null || bosses.isEmpty()) return "Any";
        String[] ids = bosses.split(",");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(3, ids.length); i++) {
            if (i > 0) out.append(", ");
            String name = names == null ? "" : names.optString(ids[i], "");
            out.append(name.isEmpty() ? "#" + ids[i] : name);
        }
        if (ids.length > 3) out.append(" +").append(ids.length - 3).append(" more");
        return out.toString();
    }

    private void showRaidBossLimits(AutoRaidPreferences p, org.json.JSONObject names, Runnable refresh) {
        if (p.bosses == null || p.bosses.isEmpty()) return;
        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16);
        body.setPadding(pad, Theme.dp(ui, 8), pad, 0);
        TextView help = new TextView(ui);
        help.setText("Raids per boss. Blank = no limit.");
        body.addView(help);
        java.util.TreeMap<Integer, Integer> limits = AutoRaidPreferences.bossLimitMap(p.bossLimits);
        java.util.List<Integer> ids = new java.util.ArrayList<>();
        java.util.List<EditText> edits = new java.util.ArrayList<>();
        for (String token : p.bosses.split(",")) {
            int id = Integer.parseInt(token);
            LinearLayout row = new LinearLayout(ui);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView label = new TextView(ui);
            String name = names == null ? "" : names.optString(token, "");
            label.setText(name.isEmpty() ? "#" + id : name);
            EditText edit = new EditText(ui);
            edit.setSingleLine(true);
            edit.setHint("No limit");
            edit.setInputType(InputType.TYPE_CLASS_NUMBER);
            Integer n = limits.get(id);
            if (n != null) edit.setText(String.valueOf(n));
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(edit, new LinearLayout.LayoutParams(Theme.dp(ui, 110), -2));
            body.addView(row);
            ids.add(id);
            edits.add(edit);
        }
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(body);
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(ui)
            .setTitle("Per-boss limits").setView(scroll)
            .setPositiveButton("Save", null).setNeutralButton("Clear", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(activity, d, null);
        d.setOnShowListener(x -> {
            Theme.style(body);
            Theme.chrome(d);
            Theme.card(d);
            d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(w -> {
                for (EditText e : edits) e.setText("");
            });
            d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
                StringBuilder out = new StringBuilder();
                for (int i = 0; i < ids.size(); i++) {
                    String text = edits.get(i).getText().toString().trim();
                    if (text.isEmpty()) continue;
                    int n;
                    try { n = Integer.parseInt(text); } catch (NumberFormatException e) { n = 0; }
                    if (n < AutoRaidPreferences.MAX_RAIDS_MIN || n > AutoRaidPreferences.MAX_RAIDS_MAX) {
                        edits.get(i).setError(AutoRaidPreferences.MAX_RAIDS_MIN + "-" + AutoRaidPreferences.MAX_RAIDS_MAX);
                        return;
                    }
                    if (out.length() > 0) out.append(',');
                    out.append(ids.get(i)).append(':').append(n);
                }
                p.bossLimits = out.toString();
                refresh.run();
                d.dismiss();
            });
        });
        d.show();
    }

    private IntSupplier mask(String title, String[] labels, int initial) {
        Button button = new Button(ui);
        button.setAllCaps(false);
        int[] selected = {initial};
        Runnable refresh = () -> button.setText(title + " · " + Integer.bitCount(selected[0]) + " selected");
        refresh.run();
        button.setOnClickListener(v -> {
            boolean[] checked = new boolean[labels.length];
            for (int i = 0; i < checked.length; i++) checked[i] = (selected[0] & (1 << i)) != 0;
            android.app.AlertDialog picker = new android.app.AlertDialog.Builder(ui).setTitle(title)
                .setMultiChoiceItems(labels, checked, (d, i, on) -> checked[i] = on)
                .setNegativeButton("Cancel", null).setPositiveButton("Done", (d, which) -> {
                    selected[0] = 0;
                    for (int i = 0; i < checked.length; i++) if (checked[i]) selected[0] |= 1 << i;
                    refresh.run();
                }).create();
            DialogLifecycle.bind(activity, picker, () -> {});
            picker.show();
            Theme.chrome(picker);
        });
        box.addView(button);
        return () -> selected[0];
    }
}
