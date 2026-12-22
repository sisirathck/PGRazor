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
                travel(p.walk, AutoRocketPreferences.DISTANCE_CHOICES_KM, p.maxDistanceKm,
                    (walk, km) -> { p.walk = walk; p.maxDistanceKm = km; });
                flag("Apply transfer rules to shadow catches", p.useTransferRules, v -> p.useTransferRules = v);
                serialize = count -> {
                    p.maxBattles = count;
                    p.targets = target.getAsInt();
                    int bits = typesMask.getAsInt() << 1;
                    p.gruntTypes = bits == 0 || bits == AutoRocketPreferences.GRUNTS_ALL - 1
                        ? AutoRocketPreferences.GRUNTS_ALL : bits;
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
                EditText bosses = field("Boss Dex IDs, comma separated · blank for any", p.bosses);
                EditText limits = field("Optional caps within the raid limit (Dex:count)", p.bossLimits);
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
                    p.bosses = AutoRaidPreferences.normalizeBosses(bosses.getText().toString());
                    p.bossLimits = AutoRaidPreferences.normalizeBossLimits(limits.getText().toString(), p.bosses);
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
