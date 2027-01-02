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
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * "Auto Max" dialog in Automation. Edits a detached {@link AutoMaxPreferences} draft; every change is
 * saved through {@link AutoMax#configure}, and Start freezes it for the session. Settings are locked
 * while a session runs.
 */
public final class AutoMaxDialog {
    private AutoMaxDialog() {}

    interface StepSaver { void save(AutoMaxPreferences value); }

    public static void show(Activity activity) {
        showInternal(activity, null, null);
    }

    /** Opens the full Auto Max editor bound to a single Activity Plan step draft. */
    static void showForStep(Activity activity, AutoMaxPreferences initial, StepSaver onSave) {
        AutoMaxPreferences seed = initial == null ? AutoMax.preferences() : initial.copy();
        showInternal(activity, seed, onSave);
    }

    private static void showInternal(Activity activity, AutoMaxPreferences stepDraft, StepSaver onSave) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final boolean stepMode = stepDraft != null && onSave != null;
        Context ui = Theme.wrap(activity);
        LinearLayout body = new LinearLayout(ui); body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16); body.setPadding(pad, pad, pad, pad);

        final AutoMaxPreferences draft = stepMode ? stepDraft.copy() : AutoMax.preferences();
        final org.json.JSONObject[] names = {null};

        if (stepMode) {
            TextView desc = new TextView(ui);
            desc.setText("Configure this Auto Max activity step independently. These tweaks only affect this row in the plan.");
            body.addView(desc);
        }

        TextView status = new TextView(ui);
        if (stepMode) status.setVisibility(View.GONE);
        body.addView(status);

        TextView liveMp = new TextView(ui);
        liveMp.setTextSize(13f);
        liveMp.setPadding(0, Theme.dp(ui, 4), 0, Theme.dp(ui, 2));
        body.addView(liveMp);

        TextView liveSpots = new TextView(ui);
        liveSpots.setTextSize(12f);
        liveSpots.setTextColor(Theme.muted());
        liveSpots.setPadding(0, 0, 0, Theme.dp(ui, 8));
        body.addView(liveSpots);

        final TextView tiers = button(body, "");
        final TextView bosses = button(body, "");
        final TextView bossLimits = button(body, "");
        final TextView maxBattles = button(body, "");
        final TextView minPlayers = button(body, "");
        final TextView waitSeconds = button(body, "");
        final TextView travel = button(body, "");
        final TextView distance = button(body, "");
        final TextView berry = button(body, "");
        final TextView idleSkip = button(body, "");
        final CheckBox station = new CheckBox(ui);
        station.setText("Add a Pokémon to the Power Spot"); body.addView(station);
        final CheckBox collect = new CheckBox(ui);
        collect.setText("Collect Max Particles"); body.addView(collect);
        final CheckBox stopLowMp = new CheckBox(ui);
        stopLowMp.setText("Stop / advance when out of Max Particles"); body.addView(stopLowMp);
        final CheckBox skipOutsideHours = new CheckBox(ui);
        skipOutsideHours.setText("Skip outside Max Battle hours (9 PM–6 AM)"); body.addView(skipOutsideHours);

        final MultiAccountUi multi = stepMode ? null : MultiAccountUi.add(activity, body, MultiAccount.Kind.MAX);
        final Button start = new Button(ui); start.setAllCaps(false); start.setText("Start");
        final Button stop = new Button(ui); stop.setAllCaps(false); stop.setText("Stop");
        if (!stepMode) { body.addView(start); body.addView(stop); }

        final boolean[] refreshing = {false};
        final View[] config = {tiers, bosses, bossLimits, maxBattles, minPlayers, waitSeconds, travel, distance, berry, idleSkip, station, collect, stopLowMp, skipOutsideHours};
        final Runnable[] saveRef = new Runnable[1];
        final Runnable update = () -> {
            refreshing[0] = true;
            boolean running = !stepMode && (AutoMax.running() || (multi != null && multi.running()));
            if (!stepMode && multi != null) {
                status.setText(multi.status(AutoMax.status()));
                multi.refresh(running);
            }
            liveMp.setText(AutoMax.mpSummary());
            liveSpots.setText(nearbyStationsSummary(names[0]));
            tiers.setText("Battles: " + AutoMaxPreferences.tierSummary(draft.tierMask));
            bosses.setText("Bosses: " + bossSummary(draft.bosses, names[0]));
            int limited = AutoRaidPreferences.bossLimitMap(draft.bossLimits).size();
            bossLimits.setText("Per-boss limits: " + (limited == 0 ? "None" : limited + " set"));
            bossLimits.setVisibility(draft.bosses.isEmpty() ? View.GONE : View.VISIBLE);
            maxBattles.setText("Maximum battles: " + draft.maxBattles);
            minPlayers.setText("Minimum trainers: " + draft.minPlayers);
            waitSeconds.setText("Lobby wait: " + draft.waitSeconds + " s");
            travel.setText("Travel to Power Spots: " + (draft.walk ? "Walk" : "Teleport"));
            distance.setText("Stay within: " + AutoMaxPreferences.distanceSummary(draft.maxDistanceKm));
            berry.setText("Bonus berry: " + AutoRocketPreferences.berrySummary(draft.berryMode));
            idleSkip.setText("No-target skip (AM): " + (draft.idleSkipSeconds <= 0 ? "Wait" : draft.idleSkipSeconds + " s"));
            station.setChecked(draft.station);
            collect.setChecked(draft.collect);
            stopLowMp.setChecked(draft.stopWhenOutOfMp);
            skipOutsideHours.setChecked(draft.skipOutsideBattleHours);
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

        tiers.setOnClickListener(v -> tierPicker(activity, draft, saveRef[0], stepMode));
        bosses.setOnClickListener(v -> PokemonSpeciesDialog.showMaxLineup(activity, "Max Battle bosses", "bosses",
            AutoRaidPreferences.MAX_BOSSES, draft.tierMask, () -> draft.bosses, value -> {
                draft.bosses = AutoRaidPreferences.normalizeBosses(value);
                draft.bossLimits = AutoRaidPreferences.normalizeBossLimits(draft.bossLimits, draft.bosses);
                saveRef[0].run();
            }, null, "Any boss (no selection)"));
        bossLimits.setOnClickListener(v -> bossLimitsInput(activity, draft, saveRef[0], names[0]));
        maxBattles.setOnClickListener(v -> intInput(activity, draft, saveRef[0], stepMode, "Maximum battles ("
            + AutoMaxPreferences.MAX_BATTLES_MIN + "-" + AutoMaxPreferences.MAX_BATTLES_MAX + ")",
            AutoMaxPreferences.MAX_BATTLES_MIN, AutoMaxPreferences.MAX_BATTLES_MAX, draft.maxBattles, n -> draft.maxBattles = n));
        minPlayers.setOnClickListener(v -> intInput(activity, draft, saveRef[0], stepMode, "Minimum trainers in the lobby, including you ("
            + AutoMaxPreferences.MIN_PLAYERS_MIN + "-" + AutoMaxPreferences.MIN_PLAYERS_MAX + ")",
            AutoMaxPreferences.MIN_PLAYERS_MIN, AutoMaxPreferences.MIN_PLAYERS_MAX, draft.minPlayers, n -> draft.minPlayers = n));
        waitSeconds.setOnClickListener(v -> intInput(activity, draft, saveRef[0], stepMode, "Lobby wait in seconds ("
            + AutoMaxPreferences.WAIT_MIN + "-" + AutoMaxPreferences.WAIT_MAX + ")",
            AutoMaxPreferences.WAIT_MIN, AutoMaxPreferences.WAIT_MAX, draft.waitSeconds, n -> draft.waitSeconds = n));
        travel.setOnClickListener(v -> choose(activity, "Travel to Power Spots", new String[]{
            "Walk\nMove there at walking speed",
            "Teleport\nJump straight to the Power Spot (waits for cooldown before battling)"
        }, i -> { draft.walk = i == 0; saveRef[0].run(); }));
        distance.setOnClickListener(v -> {
            final int[] choices = AutoMaxPreferences.DISTANCE_CHOICES_KM;
            String[] labels = new String[choices.length];
            for (int i = 0; i < choices.length; i++)
                labels[i] = choices[i] == 0 ? "No limit\nGo to the nearest Power Spot wherever it is"
                    : choices[i] + " km\nOnly Power Spots within " + choices[i] + " km of where you press Start";
            choose(activity, "Stay within", labels, i -> { draft.maxDistanceKm = choices[i]; saveRef[0].run(); });
        });
        berry.setOnClickListener(v -> choose(activity, "Bonus berry", AutoRocketPreferences.BERRY_LABELS,
            i -> { draft.berryMode = AutoRocketPreferences.BERRY_CHOICES[i]; saveRef[0].run(); }));
        idleSkip.setOnClickListener(v -> {
            final int[] choices = AutoMaxPreferences.IDLE_SKIP_CHOICES;
            String[] labels = new String[choices.length];
            for (int i = 0; i < choices.length; i++)
                labels[i] = choices[i] == 0 ? "Wait indefinitely\nKeep scanning until a Power Spot appears"
                    : choices[i] + " seconds\nAdvance to the next AM step if no Power Spot is found";
            choose(activity, "No-target skip timeout (AM)", labels, i -> { draft.idleSkipSeconds = choices[i]; saveRef[0].run(); });
        });
        station.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.station = on; saveRef[0].run(); } });
        collect.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.collect = on; saveRef[0].run(); } });
        stopLowMp.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.stopWhenOutOfMp = on; saveRef[0].run(); } });
        skipOutsideHours.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) { draft.skipOutsideBattleHours = on; saveRef[0].run(); } });

        if (!stepMode && multi != null) {
            start.setOnClickListener(v -> {
                try { java.util.Properties settings = new java.util.Properties(); draft.write(settings); multi.start(settings, () -> AutoMax.start(draft)); }
                catch (IllegalArgumentException | IllegalStateException refused) { toast(activity, refused.getMessage()); }
                update.run();
            });
            stop.setOnClickListener(v -> { multi.stop(AutoMax::stop); update.run(); });
        }

        update.run();
        ScrollView scroll = new ScrollView(ui); scroll.addView(body);
        AlertDialog.Builder builder = Theme.builder(ui).setTitle(stepMode ? "Auto Max step" : "Auto Max").setView(scroll);
        if (stepMode) builder.setPositiveButton("Save step", null).setNegativeButton("Cancel", null);
        else builder.setPositiveButton("Done", null);
        AlertDialog dialog = builder.create();
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable refresh = new Runnable() {
            public void run() {
                if (dialog.isShowing()) {
                    Control.leaseMapPoi();
                    if (stepMode) {
                        liveMp.setText(AutoMax.mpSummary());
                        liveSpots.setText(nearbyStationsSummary(names[0]));
                    } else {
                        update.run();
                    }
                    handler.postDelayed(this, 1000);
                }
            }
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
            }
            handler.post(refresh);
        });
        dialog.show();
        new Thread(() -> {
            org.json.JSONObject loaded = PokemonSpeciesDialog.readNames(activity);
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                names[0] = loaded;
                update.run();
            });
        }, "pgrazor-max-names").start();
    }

    /** Saves the draft through the controller, reverting it and reporting any rejection. */
    private static void apply(Activity activity, AutoMaxPreferences draft, Runnable update) {
        try { AutoMax.configure(draft); }
        catch (IllegalArgumentException | IllegalStateException refused) {
            java.util.Properties saved = new java.util.Properties();
            AutoMax.preferences().write(saved); draft.read(saved);
            toast(activity, refused.getMessage());
        }
        update.run();
    }

    static String bossSummary(String bosses, org.json.JSONObject names) {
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

    private static String nearbyStationsSummary(org.json.JSONObject names) {
        try {
            String raw = Control.mapPoiSnapshot();
            if (raw == null || raw.isEmpty()) return "Available Power Spots: waiting for map data";
            JSONArray arr = new JSONObject(raw).getJSONArray("points");
            java.util.LinkedHashMap<String, Integer> counts = new java.util.LinkedHashMap<>();
            int total = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || !"station".equals(o.optString("kind"))) continue;
                total++;
                int level = o.optInt("level", 0);
                int boss = o.optInt("boss", 0);
                String tier = level == 6 ? "G-Max" : level > 0 ? level + "★" : "Spot";
                String name = boss > 0 && names != null ? names.optString(String.valueOf(boss), "") : "";
                String mon = boss > 0 ? (name.isEmpty() ? "#" + boss : name) : "No boss";
                String key = tier + " " + mon;
                counts.put(key, counts.getOrDefault(key, 0) + 1);
            }
            if (total == 0) return "Available Power Spots: none loaded nearby";
            StringBuilder out = new StringBuilder("Available now (" + total + "): ");
            int shown = 0;
            for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
                if (shown > 0) out.append(", ");
                out.append(e.getKey());
                if (e.getValue() > 1) out.append(" ×").append(e.getValue());
                if (++shown >= 8) {
                    if (counts.size() > shown) out.append(" +").append(counts.size() - shown).append(" more");
                    break;
                }
            }
            return out.toString();
        } catch (JSONException ignored) {
            return "Available Power Spots: unavailable";
        }
    }

    private static void bossLimitsInput(Activity a, AutoMaxPreferences draft, Runnable update, org.json.JSONObject names) {
        if (draft.bosses.isEmpty()) return;
        Context ui = Theme.wrap(a);
        LinearLayout body = new LinearLayout(ui); body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16); body.setPadding(pad, Theme.dp(ui, 8), pad, 0);
        TextView help = new TextView(ui);
        help.setText("Battles per boss. Blank = no limit.");
        body.addView(help);
        java.util.TreeMap<Integer, Integer> limits = AutoRaidPreferences.bossLimitMap(draft.bossLimits);
        java.util.List<Integer> ids = new java.util.ArrayList<>();
        java.util.List<EditText> edits = new java.util.ArrayList<>();
        for (String token : draft.bosses.split(",")) {
            int id = Integer.parseInt(token);
            LinearLayout row = new LinearLayout(ui); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView label = new TextView(ui);
            String name = names == null ? "" : names.optString(token, "");
            label.setText(name.isEmpty() ? "#" + id : name);
            EditText edit = new EditText(ui); edit.setSingleLine(true); edit.setHint("No limit");
            edit.setInputType(InputType.TYPE_CLASS_NUMBER);
            Integer n = limits.get(id); if (n != null) edit.setText(String.valueOf(n));
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(edit, new LinearLayout.LayoutParams(Theme.dp(ui, 110), -2));
            body.addView(row);
            ids.add(id); edits.add(edit);
        }
        ScrollView scroll = new ScrollView(ui); scroll.addView(body);
        AlertDialog d = Theme.builder(ui).setTitle("Per-boss limits").setView(scroll)
            .setPositiveButton("Save", null).setNeutralButton("Clear", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(a, d, null);
        d.setOnShowListener(x -> { Theme.style(body); Theme.chrome(d);
            Theme.card(d);
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(w -> { for (EditText e : edits) e.setText(""); });
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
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
                draft.bossLimits = out.toString();
                update.run();
                d.dismiss();
            });
        });
        d.show();
    }

    private static void tierPicker(Activity a, AutoMaxPreferences draft, Runnable update, boolean stepMode) {
        Context ui = Theme.wrap(a);
        LinearLayout body = new LinearLayout(ui); body.setOrientation(LinearLayout.VERTICAL);
        final int[] mask = {draft.tierMask};
        for (int i = 0; i < AutoMaxPreferences.TIER_LABELS.length; i++) {
            final int bit = 1 << i;
            CheckBox row = new CheckBox(ui); row.setText(AutoMaxPreferences.TIER_LABELS[i]);
            row.setChecked((mask[0] & bit) != 0);
            row.setOnCheckedChangeListener((v, on) -> { if (on) mask[0] |= bit; else mask[0] &= ~bit; });
            body.addView(row);
        }
        ScrollView scroll = new ScrollView(ui); scroll.addView(body);
        AlertDialog d = Theme.builder(ui).setTitle("Max Battles").setView(scroll)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(a, d, null);
        d.setOnShowListener(x -> { Theme.style(body); Theme.chrome(d);
            Theme.card(d);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (mask[0] == 0) { toast(a, "Choose at least one kind of Max Battle."); return; }
                draft.tierMask = mask[0];
                if (stepMode) update.run(); else apply(a, draft, update);
                d.dismiss();
            });
        });
        d.show();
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

    private interface IntSetter { void set(int value); }

    private static void intInput(Activity a, AutoMaxPreferences draft, Runnable update, boolean stepMode, String title, int min, int max,
                                 int current, IntSetter save) {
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
                    save.set(n);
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
        Toast.makeText(activity, message == null || message.isEmpty() ? "Could not update Auto Max." : message,
            Toast.LENGTH_SHORT).show();
    }
}
