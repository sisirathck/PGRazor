package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Per-step Shiny Sniper configuration editor for Automation Manager plans. */
final class ShundoSniperStepDialog {
    interface StepSaver { void save(ShundoSniperPreferences value); }

    private ShundoSniperStepDialog() {}

    static void show(Activity activity, ShundoSniperPreferences initial, StepSaver onSave) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || onSave == null) return;
        Context ui = Theme.wrap(activity);
        final ShundoSniperPreferences draft = initial == null ? ShundoSniper.snapshotPreferences() : initial.copy();
        final org.json.JSONObject[] names = {null};

        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16);
        body.setPadding(pad, pad, pad, pad);

        TextView desc = new TextView(ui);
        desc.setText("Configure this Shiny Sniper step independently. Sources, Discord sign-in, and Live share use the main Sniper settings.");
        body.addView(desc);

        final TextView exitMode = button(body, "");
        final TextView targetCount = button(body, "");
        final TextView maxMinutes = button(body, "");
        final TextView minIv = button(body, "");
        final TextView species = button(body, "");
        final TextView excluded = button(body, "");
        final TextView gap = button(body, "");
        final TextView maxKm = button(body, "");

        final CheckBox catchAll = new CheckBox(ui);
        catchAll.setText("Catch non-shiny too");
        body.addView(catchAll);
        final CheckBox backgrounds = new CheckBox(ui);
        backgrounds.setText("Backgrounds only");
        body.addView(backgrounds);
        final CheckBox excludeCaught = new CheckBox(ui);
        excludeCaught.setText("Exclude a species family after catching it");
        body.addView(excludeCaught);
        final CheckBox walk = new CheckBox(ui);
        walk.setText("Walk to each Pokémon");
        body.addView(walk);
        final CheckBox returnStart = new CheckBox(ui);
        returnStart.setText("Return to start point when step finishes");
        body.addView(returnStart);

        final Button fullSettings = new Button(ui);
        fullSettings.setAllCaps(false);
        fullSettings.setText("Full Sniper settings (sources & sign-in)...");
        body.addView(fullSettings);

        final boolean[] refreshing = {false};
        final Runnable update = () -> {
            refreshing[0] = true;
            exitMode.setText("Stop condition: " + ShundoSniperPreferences.EXIT_LABELS[draft.exitMode]);
            targetCount.setText("Target " + (draft.catchAll ? "catches" : "shinies") + ": " + draft.targetShinies);
            targetCount.setVisibility(draft.exitMode == ShundoSniperPreferences.EXIT_SHINIES ? View.VISIBLE : View.GONE);
            maxMinutes.setText("Duration: " + draft.maxMinutes + " min");
            maxMinutes.setVisibility(draft.exitMode == ShundoSniperPreferences.EXIT_MINUTES ? View.VISIBLE : View.GONE);
            minIv.setText("Min IV: " + (draft.minIv <= 0 ? "Any IV" : draft.minIv + "% or more"));
            species.setText("Species: " + AutoMaxDialog.bossSummary(draft.species, names[0]));
            excluded.setText("Exclude: " + (draft.excluded.isEmpty() ? "None" : AutoMaxDialog.bossSummary(draft.excluded, names[0])));
            gap.setText("Time between teleports: " + (draft.gapSeconds == 0 ? "Right away" : draft.gapSeconds + " seconds"));
            gap.setEnabled(!draft.walkToTargets);
            gap.setAlpha(draft.walkToTargets ? 0.45f : 1f);
            maxKm.setText("Max distance from start: " + (draft.maxKm <= 0 ? "No limit" : draft.maxKm + " km"));
            catchAll.setChecked(draft.catchAll);
            backgrounds.setChecked(draft.backgroundsOnly);
            excludeCaught.setChecked(draft.excludeCaught);
            walk.setChecked(draft.walkToTargets);
            returnStart.setChecked(draft.returnToStart);
            refreshing[0] = false;
        };

        exitMode.setOnClickListener(v -> choose(activity, "Stop condition", ShundoSniperPreferences.EXIT_LABELS, i -> {
            draft.exitMode = i; update.run();
        }));
        targetCount.setOnClickListener(v -> intInput(activity, "Target count ("
            + ShundoSniperPreferences.TARGET_MIN + "-" + ShundoSniperPreferences.TARGET_MAX + ")",
            ShundoSniperPreferences.TARGET_MIN, ShundoSniperPreferences.TARGET_MAX, draft.targetShinies, n -> {
                draft.targetShinies = n; update.run();
            }));
        maxMinutes.setOnClickListener(v -> intInput(activity, "Duration in minutes ("
            + ShundoSniperPreferences.MINUTES_MIN + "-" + ShundoSniperPreferences.MINUTES_MAX + ")",
            ShundoSniperPreferences.MINUTES_MIN, ShundoSniperPreferences.MINUTES_MAX, draft.maxMinutes, n -> {
                draft.maxMinutes = n; update.run();
            }));
        minIv.setOnClickListener(v -> choose(activity, "Min IV", ShundoSniper.MIN_IV_LABELS, i -> {
            draft.minIv = ShundoSniper.MIN_IVS[i]; update.run();
        }));
        species.setOnClickListener(v -> PokemonSpeciesDialog.show(activity, "Shiny Sniper species", "species",
            ShundoSniper.MAX_SPECIES, () -> draft.species, value -> {
                draft.species = ShundoSpeciesFilter.list(ShundoSniper.parseSpecies(value));
                update.run();
            }, null, "All species", null));
        excluded.setOnClickListener(v -> PokemonSpeciesDialog.show(activity, "Exclude species", "species",
            ShundoSniper.MAX_SPECIES, () -> draft.excluded, value -> {
                draft.excluded = ShundoSpeciesFilter.list(ShundoSniper.parseSpecies(value));
                update.run();
            }, null, "None excluded", null));
        gap.setOnClickListener(v -> choose(activity, "Time between teleports", ShundoSniper.GAP_LABELS, i -> {
            draft.gapSeconds = ShundoSniper.GAPS[i]; update.run();
        }));
        maxKm.setOnClickListener(v -> choose(activity, "Max distance from start", ShundoSniper.MAX_KM_LABELS, i -> {
            draft.maxKm = ShundoSniper.MAX_KMS[i]; update.run();
        }));
        catchAll.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.catchAll = on; update.run(); } });
        backgrounds.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.backgroundsOnly = on; update.run(); } });
        excludeCaught.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.excludeCaught = on; update.run(); } });
        walk.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.walkToTargets = on; update.run(); } });
        returnStart.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.returnToStart = on; update.run(); } });
        fullSettings.setOnClickListener(v -> ShundoSniper.show(activity));

        update.run();
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(body);
        AlertDialog dialog = Theme.builder(ui).setTitle("Shiny Sniper step").setView(scroll)
            .setPositiveButton("Save step", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(d -> {
            Theme.style(body); Theme.chrome(dialog); Theme.card(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(btn -> {
                try { draft.validate(); onSave.save(draft.copy()); dialog.dismiss(); }
                catch (IllegalArgumentException refused) {
                    Toast.makeText(activity, refused.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        });
        dialog.show();
        new Thread(() -> {
            org.json.JSONObject loaded = PokemonSpeciesDialog.readNames(activity);
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                names[0] = loaded;
                update.run();
            });
        }, "pgrazor-sniper-names").start();
    }

    private interface Chosen { void pick(int index); }
    private interface IntSetter { void set(int value); }

    private static void choose(Activity a, String title, String[] labels, Chosen chosen) {
        Context ui = Theme.wrap(a);
        AlertDialog d = Theme.builder(ui).setTitle(title).setNegativeButton("Cancel", null).create();
        ChoiceList.attach(d, labels, chosen::pick);
        DialogLifecycle.bind(a, d, null);
        d.setOnShowListener(x -> { Theme.chrome(d); Theme.card(d); });
        d.show();
    }

    private static void intInput(Activity a, String title, int min, int max, int current, IntSetter save) {
        Context ui = Theme.wrap(a);
        EditText edit = new EditText(ui);
        edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_NUMBER);
        edit.setText(String.valueOf(current));
        AlertDialog d = Theme.builder(ui).setTitle(title).setView(edit)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(a, d, null);
        d.setOnShowListener(x -> {
            Theme.style(edit); Theme.chrome(d);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
                try {
                    int n = Integer.parseInt(edit.getText().toString().trim());
                    if (n < min || n > max) throw new NumberFormatException();
                    save.set(n);
                    d.dismiss();
                } catch (NumberFormatException e) {
                    edit.setError("Enter a whole number from " + min + " to " + max + ".");
                }
            });
        });
        d.show();
    }

    private static TextView button(LinearLayout body, String text) {
        Button b = new Button(body.getContext());
        b.setText(text);
        b.setAllCaps(false);
        body.addView(b);
        return b;
    }
}
