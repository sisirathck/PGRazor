package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * "Auto Rocket" dialog in Automation. Edits a detached {@link AutoRocketPreferences} draft; every change
 * is saved through {@link AutoRocket#configure}, and Start freezes it for the session. Settings are
 * locked while a session runs.
 */
public final class AutoRocketDialog {
    private AutoRocketDialog() {}

    interface StepSaver { void save(AutoRocketPreferences value); }

    public static void show(Activity activity) {
        showInternal(activity, null, null);
    }

    /** Opens the full Auto Rocket editor bound to a single Activity Plan step draft. */
    static void showForStep(Activity activity, AutoRocketPreferences initial, StepSaver onSave) {
        AutoRocketPreferences seed = initial == null ? AutoRocket.preferences() : initial.copy();
        showInternal(activity, seed, onSave);
    }

    private static void showInternal(Activity activity, AutoRocketPreferences stepDraft, StepSaver onSave) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final boolean stepMode = stepDraft != null && onSave != null;
        Context ui = Theme.wrap(activity);
        LinearLayout body = new LinearLayout(ui); body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16); body.setPadding(pad, pad, pad, pad);

        final AutoRocketPreferences draft = stepMode ? stepDraft.copy() : AutoRocket.preferences();

        TextView description = new TextView(ui);
        description.setText(stepMode
            ? "Configure this Auto Rocket activity step independently. These tweaks only affect this row in the plan."
            : "Goes to the nearest Team GO Rocket stop the game has loaded, battles, catches the shadow Pokémon "
            + "with its Premier Balls, then moves on to the next. Battles use the Rocket auto attack and shield, Smart battling "
            + "and Smart healing if they are on. Stops at the battle limit, on a shiny shadow if selected, or after two losses in a row.");
        body.addView(description);

        TextView status = new TextView(ui);
        if (stepMode) status.setVisibility(View.GONE);
        body.addView(status);

        final TextView targets = button(body, "");
        final TextView grunts = button(body, "");
        final TextView maxBattles = button(body, "");
        final TextView travel = button(body, "");
        final TextView distance = button(body, "");
        final TextView catches = button(body, "");
        final TextView berry = button(body, "");
        final TextView species = button(body, "");
        final TextView idleSkip = button(body, "");
        final CheckBox stopShiny = new CheckBox(ui);
        stopShiny.setText("Stop after catching a shiny shadow Pokémon");
        body.addView(stopShiny);
        final org.json.JSONObject[] names = {null};
        TextView note = new TextView(ui);
        note.setText("Rocket Radar prompts are confirmed automatically for leaders. Giovanni is never battled automatically.");
        body.addView(note);

        final MultiAccountUi multi = stepMode ? null : MultiAccountUi.add(activity, body, MultiAccount.Kind.ROCKET);
        final Button start = new Button(ui); start.setAllCaps(false); start.setText("Start");
        final Button stop = new Button(ui); stop.setAllCaps(false); stop.setText("Stop");
        if (!stepMode) { body.addView(start); body.addView(stop); }

        final boolean[] refreshing = {false};
        final View[] config = {targets, grunts, maxBattles, travel, distance, catches, berry, species, idleSkip, stopShiny};
        final Runnable[] saveRef = new Runnable[1];
        final Runnable update = () -> {
            refreshing[0] = true;
            boolean running = !stepMode && (AutoRocket.running() || (multi != null && multi.running()));
            if (!stepMode && multi != null) {
                status.setText(multi.status(AutoRocket.status()));
                multi.refresh(running);
            }
            targets.setText("Battle: " + AutoRocketPreferences.TARGET_LABELS[draft.targets]);
            grunts.setText("Grunts: " + AutoRocketPreferences.gruntSummary(draft.gruntTypes));
            maxBattles.setText("Maximum battles: " + draft.maxBattles);
            travel.setText("Travel to stops: " + (draft.walk ? "Walk" : "Teleport"));
            distance.setText("Stay within: " + AutoRocketPreferences.distanceSummary(draft.maxDistanceKm));
            catches.setText("Caught Pokémon: " + (draft.useTransferRules ? "Use my transfer rules" : "Keep all"));
            berry.setText("Bonus berry: " + AutoRocketPreferences.berrySummary(draft.berryMode));
            species.setText("Catch only: " + AutoMaxDialog.bossSummary(draft.species, names[0]));
            idleSkip.setText("No-target skip (AM): " + (draft.idleSkipSeconds <= 0 ? "Wait" : draft.idleSkipSeconds + " s"));
            stopShiny.setChecked(draft.stopOnShiny);
            for (View v : config) SettingsUi.enabled(v, !running);
            if (!stepMode) {
                start.setEnabled(!running);
                stop.setEnabled(running);
            }
            refreshing[0] = false;
        };
        saveRef[0] = () -> {
            if (stepMode) update.run();
            else apply(activity, draft, update);
        };

        targets.setOnClickListener(v -> choose(activity, "Battle", new String[]{
            "Grunts only\nRegular grunts at invaded PokéStops",
            "Grunts and leaders\nAlso Arlo, Cliff and Sierra (auto-uses Rocket Radar prompt)"
        }, i -> { draft.targets = i; saveRef[0].run(); }));
        grunts.setOnClickListener(v -> chooseGrunts(activity, draft, saveRef[0], stepMode));
        maxBattles.setOnClickListener(v -> intInput(activity, draft, saveRef[0], stepMode, "Maximum battles ("
            + AutoRocketPreferences.MAX_BATTLES_MIN + "-" + AutoRocketPreferences.MAX_BATTLES_MAX + ")",
            AutoRocketPreferences.MAX_BATTLES_MIN, AutoRocketPreferences.MAX_BATTLES_MAX, draft.maxBattles));
        travel.setOnClickListener(v -> choose(activity, "Travel to stops", new String[]{
            "Walk\nMove there at walking speed",
            "Teleport\nJump straight to the stop (waits for cooldown before battling)"
        }, i -> { draft.walk = i == 0; saveRef[0].run(); }));
        distance.setOnClickListener(v -> {
            final int[] choices = AutoRocketPreferences.DISTANCE_CHOICES_KM;
            String[] labels = new String[choices.length];
            for (int i = 0; i < choices.length; i++)
                labels[i] = choices[i] == 0 ? "No limit\nGo to the nearest Rocket stop wherever it is"
                    : choices[i] + " km\nOnly stops within " + choices[i] + " km of where you press Start";
            choose(activity, "Stay within", labels, i -> { draft.maxDistanceKm = choices[i]; saveRef[0].run(); });
        });
        catches.setOnClickListener(v -> choose(activity, "Caught Pokémon", new String[]{
            "Keep all\nEvery shadow Pokémon caught is kept",
            "Use my transfer rules\nEach catch goes through your Auto transfer rules (Auto transfer must be on). "
                + "With Keep shadow Pokémon on in those rules, shadows are always kept"
        }, i -> { draft.useTransferRules = i == 1; saveRef[0].run(); }));
        berry.setOnClickListener(v -> choose(activity, "Bonus berry", AutoRocketPreferences.BERRY_LABELS,
            i -> { draft.berryMode = AutoRocketPreferences.BERRY_CHOICES[i]; saveRef[0].run(); }));
        idleSkip.setOnClickListener(v -> {
            final int[] choices = AutoRocketPreferences.IDLE_SKIP_CHOICES;
            String[] labels = new String[choices.length];
            for (int i = 0; i < choices.length; i++)
                labels[i] = choices[i] == 0 ? "Wait indefinitely\nKeep scanning until a Rocket stop appears"
                    : choices[i] + " seconds\nAdvance to the next AM step if no Rocket stop is found";
            choose(activity, "No-target skip timeout (AM)", labels, i -> { draft.idleSkipSeconds = choices[i]; saveRef[0].run(); });
        });
        stopShiny.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.stopOnShiny = on; saveRef[0].run(); } });

        species.setOnClickListener(v -> PokemonSpeciesDialog.show(activity, "Pokémon to catch", "Pokémon",
            AutoRocketPreferences.MAX_SPECIES, () -> draft.species, value -> {
                draft.species = AutoRocketPreferences.normalizeSpecies(value);
                saveRef[0].run();
            }, null, "Any (no selection)", null));

        if (!stepMode && multi != null) {
            start.setOnClickListener(v -> {
                try { java.util.Properties settings = new java.util.Properties(); draft.write(settings); multi.start(settings, () -> AutoRocket.start(draft)); }
                catch (IllegalArgumentException | IllegalStateException refused) { toast(activity, refused.getMessage()); }
                update.run();
            });
            stop.setOnClickListener(v -> { multi.stop(AutoRocket::stop); update.run(); });
        }

        update.run();
        ScrollView scroll = new ScrollView(ui); scroll.addView(body);
        AlertDialog.Builder builder = Theme.builder(ui).setTitle(stepMode ? "Auto Rocket step" : "Auto Rocket").setView(scroll);
        if (stepMode) builder.setPositiveButton("Save step", null).setNegativeButton("Cancel", null);
        else builder.setPositiveButton("Done", null);
        AlertDialog dialog = builder.create();
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable refresh = new Runnable() {
            public void run() { if (dialog.isShowing() && !stepMode) { update.run(); handler.postDelayed(this, 1000); } }
        };
        DialogLifecycle.bind(activity, dialog, () -> handler.removeCallbacks(refresh));
        dialog.setOnShowListener(d -> {
            Theme.style(body); Theme.chrome(dialog);
            Theme.card(dialog);
            if (stepMode) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(btn -> {
                    try { draft.validate(); onSave.save(draft.copy()); dialog.dismiss(); }
                    catch (IllegalArgumentException refused) { toast(activity, refused.getMessage()); }
                });
            } else {
                handler.post(refresh);
            }
        });
        dialog.show();
        new Thread(() -> {
            org.json.JSONObject loaded = PokemonSpeciesDialog.readNames(activity);
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                names[0] = loaded;
                update.run();
            });
        }, "pgrazor-rocket-names").start();
    }

    /** Saves the draft through the controller, reverting it and reporting any rejection. */
    private static void apply(Activity activity, AutoRocketPreferences draft, Runnable update) {
        try { AutoRocket.configure(draft); }
        catch (IllegalArgumentException | IllegalStateException refused) {
            java.util.Properties saved = new java.util.Properties();
            AutoRocket.preferences().write(saved); draft.read(saved);
            toast(activity, refused.getMessage());
        }
        update.run();
    }

    private interface Chosen { void pick(int index); }

    private static void choose(Activity a, String title, String[] labels, Chosen chosen) {
        Context ui = Theme.wrap(a);
        AlertDialog d = Theme.builder(ui).setTitle(title).setNegativeButton("Cancel", null).create();
        ChoiceList.attach(d, labels, chosen::pick);
        DialogLifecycle.bind(a, d, null);
        d.setOnShowListener(x -> { Theme.chrome(d);
            Theme.card(d);
        });
        d.show();
    }

    /** Ticks for each grunt type; at least one must stay ticked. */
    private static void chooseGrunts(Activity a, AutoRocketPreferences draft, Runnable update, boolean stepMode) {
        Context ui = Theme.wrap(a);
        LinearLayout list = new LinearLayout(ui); list.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16); list.setPadding(pad, Theme.dp(ui, 4), pad, 0);
        // Typed grunts only; none picked (or all picked) battles every grunt, untyped ones included.
        final boolean all = (draft.gruntTypes & AutoRocketPreferences.GRUNTS_ALL) == AutoRocketPreferences.GRUNTS_ALL;
        final boolean[] ticks = new boolean[19];
        final LinearLayout[] tiles = new LinearLayout[19];
        TextView note = new TextView(ui); note.setTextSize(13); note.setTextColor(Theme.muted());
        note.setPadding(0, 0, 0, Theme.dp(ui, 8));
        final Runnable refresh = () -> {
            int picked = 0;
            for (int t = 1; t <= 18; t++) { styleTile(ui, tiles[t], ticks[t]); if (ticks[t]) picked++; }
            note.setText(picked == 0 ? "None picked: battles every grunt" : picked + " picked");
        };
        list.addView(note);
        LinearLayout row = null;
        for (int t = 1; t <= 18; t++) {
            if ((t - 1) % 3 == 0) {
                row = new LinearLayout(ui); row.setOrientation(LinearLayout.HORIZONTAL);
                list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            final int type = t;
            ticks[t] = !all && (draft.gruntTypes >> t & 1) != 0;
            LinearLayout tile = typeTile(ui, t);
            tile.setOnClickListener(v -> { ticks[type] = !ticks[type]; refresh.run(); });
            tiles[t] = tile;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            int gap = Theme.dp(ui, 4); lp.setMargins(gap, gap, gap, gap);
            row.addView(tile, lp);
        }
        refresh.run();
        ScrollView scroll = new ScrollView(ui); scroll.addView(list);
        AlertDialog d = Theme.builder(ui).setTitle("Grunts (none = all)").setView(scroll)
            .setPositiveButton("Save", null).setNeutralButton("Clear", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(a, d, null);
        d.setOnShowListener(x -> { Theme.chrome(d);
            Theme.card(d);
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(w -> { java.util.Arrays.fill(ticks, false); refresh.run(); });
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
                draft.gruntTypes = AutoRocketPreferences.gruntMask(ticks);
                if (stepMode) update.run(); else apply(a, draft, update);
                d.dismiss();
            });
        });
        d.show();
    }

    /** A grunt-type tile: the game's type icon above its name. */
    private static LinearLayout typeTile(Context ui, int type) {
        LinearLayout tile = new LinearLayout(ui); tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        int p = Theme.dp(ui, 8); tile.setPadding(p, p, p, p);
        tile.setClickable(true); tile.setFocusable(true);
        tile.setContentDescription(PokemonTypes.name(type) + " grunts");
        android.widget.ImageView icon = new android.widget.ImageView(ui);
        try (java.io.InputStream in = PgAssets.open(ui, "pgrazor/map-icons/type-" + type + ".png")) {
            icon.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in));
        } catch (Exception missing) {
            android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
            dot.setShape(android.graphics.drawable.GradientDrawable.OVAL); dot.setColor(PokemonTypes.color(type));
            icon.setImageDrawable(dot);
        }
        int size = Theme.dp(ui, 40);
        tile.addView(icon, new LinearLayout.LayoutParams(size, size));
        TextView name = new TextView(ui); name.setText(PokemonTypes.name(type)); name.setTextSize(13);
        name.setGravity(android.view.Gravity.CENTER); name.setSingleLine(true);
        name.setPadding(0, Theme.dp(ui, 4), 0, 0);
        tile.addView(name, new LinearLayout.LayoutParams(-1, -2));
        return tile;
    }

    /** Picked: accent outline, tinted fill, full colour. Not picked: faint outline, dimmed. */
    private static void styleTile(Context ui, LinearLayout tile, boolean picked) {
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(Theme.dp(ui, 12));
        int accent = Theme.accent();
        if (picked) { bg.setColor((accent & 0x00ffffff) | 0x26000000); bg.setStroke(Theme.dp(ui, 2), accent); }
        else { bg.setColor(0x00000000); bg.setStroke(Theme.dp(ui, 1), (Theme.muted() & 0x00ffffff) | 0x40000000); }
        tile.setBackground(bg);
        tile.getChildAt(0).setAlpha(picked ? 1f : 0.45f);
        TextView name = (TextView) tile.getChildAt(1);
        name.setTextColor(picked ? Theme.ink() : Theme.muted());
        name.setTypeface(null, picked ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        tile.setSelected(picked);
    }

    private static void intInput(Activity a, AutoRocketPreferences draft, Runnable update, boolean stepMode, String title, int min, int max, int current) {
        Context ui = Theme.wrap(a);
        EditText edit = new EditText(ui); edit.setSingleLine(true); edit.setText(String.valueOf(current));
        edit.setInputType(InputType.TYPE_CLASS_NUMBER);
        AlertDialog d = Theme.builder(ui).setTitle(title).setView(edit)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(a, d, null);
        d.setOnShowListener(x -> { Theme.style(edit); Theme.chrome(d);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
                try {
                    int n = Integer.parseInt(edit.getText().toString().trim());
                    if (n < min || n > max) throw new NumberFormatException();
                    draft.maxBattles = n;
                    if (stepMode) update.run(); else apply(a, draft, update);
                    d.dismiss();
                } catch (NumberFormatException e) { edit.setError("Enter a whole number from " + min + " to " + max + "."); }
            });
        });
        d.show();
    }

    private static TextView button(LinearLayout body, String text) {
        Button b = new Button(body.getContext()); b.setText(text); b.setAllCaps(false); body.addView(b); return b;
    }

    private static void toast(Activity activity, String message) {
        Toast.makeText(activity, message == null || message.isEmpty() ? "Could not update Auto Rocket." : message,
            Toast.LENGTH_SHORT).show();
    }
}
