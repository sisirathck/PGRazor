package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.PopupMenu;
import android.widget.Toast;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Versioned local preset store for Automation Manager (schema v1).
 *
 * <p>Stores named snapshots of saved {@link AutomationManager} properties in SharedPreferences.
 * Includes forward-compatible JSON slots for upcoming rules and step types while continuing to
 * read legacy flat JSON entries cleanly.
 */
final class ManagerPresets {
    static final int SCHEMA_VERSION = 1;
    static final String PRESET_BALANCED = "Balanced Automation";
    static final String PRESET_CATCH = "Catch Priority";
    static final String PRESET_SPIN = "Spin Priority";
    static final String PRESET_BEGINNER = "Beginner";
    static final String PRESET_ZERO_TOUCH = "complete";
    static final String PRESET_CUSTOM = "Custom Sequence";

    static final String PREFS_PREFIX = "am-presets";

    static String prefsName(String profileId) {
        return AccountProfileStore.DEFAULT_ID.equals(profileId) ? PREFS_PREFIX : PREFS_PREFIX + "-" + profileId;
    }

    private final SharedPreferences store;
    private final LinkedHashMap<String, Properties> plans = new LinkedHashMap<>();
    private final Set<String> builtIn = new TreeSet<>();
    private final Properties defaults = new Properties();
    private final String beginnerName;
    private static final String BEGINNER_OPTIONS_LEVEL = "beginnerLevelCutoff";
    private static final String BEGINNER_OPTIONS_GIFTS = "beginnerGifts";
    private String selected;

    ManagerPresets(Context context) {
        this(context.getSharedPreferences(prefsName(AccountProfiles.amOwnerId()), Context.MODE_PRIVATE));
    }

    ManagerPresets(SharedPreferences store) {
        this.store = store;
        if (!"1".equals(store.getString("zeroTouchDefaultV1", ""))) {
            selected = PRESET_ZERO_TOUCH;
            store.edit().putString("selected", selected).putString("zeroTouchDefaultV1", "1").apply();
        } else {
            selected = store.getString("selected", PRESET_ZERO_TOUCH);
            if ("Balanced".equals(selected)) selected = PRESET_BALANCED;
            else if ("Zero-Touch A-to-Z".equals(selected)) selected = PRESET_ZERO_TOUCH;
        }

        new AutomationManagerPreferences().write(defaults);
        plans.put(PRESET_BALANCED, copyOf(defaults));
        builtIn.add(PRESET_BALANCED);

        Properties catchPlan = copyOf(defaults);
        catchPlan.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_CATCH_M, "50");
        plans.put(PRESET_CATCH, catchPlan);
        builtIn.add(PRESET_CATCH);

        Properties spinPlan = copyOf(defaults);
        spinPlan.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_SPIN_M, "80");
        plans.put(PRESET_SPIN, spinPlan);
        builtIn.add(PRESET_SPIN);

        plans.put(PRESET_ZERO_TOUCH, buildZeroTouchPlan());
        builtIn.add(PRESET_ZERO_TOUCH);

        for (String key : new TreeSet<>(store.getAll().keySet())) {
            if (!key.startsWith("plan/")) continue;
            try {
                Properties plan = decodePresetJson(store.getString(key, "{}"));
                plans.put(key.substring(5), plan);
            } catch (JSONException ignored) {
                // Damaged entry must not hide other saved presets.
            }
        }

        String name = PRESET_BEGINNER;
        for (int copy = 1; plans.containsKey(name); copy++) {
            name = PRESET_BEGINNER + (copy == 1 ? " (built-in)" : " (built-in " + copy + ")");
        }
        beginnerName = name;
        plans.put(beginnerName, buildBeginnerPlan());
        builtIn.add(beginnerName);
    }

    private Properties copyOf(Properties src) {
        Properties out = new Properties();
        out.putAll(src);
        return out;
    }

    private Properties buildBeginnerPlan() {
        Properties out = copyOf(defaults);
        out.setProperty(AutomationManagerPreferences.KEY_BEGINNER_LEVEL_CUTOFF,
            store.getString(BEGINNER_OPTIONS_LEVEL,
                String.valueOf(AutomationManagerPreferences.BEGINNER_LEVEL_DEFAULT)));
        out.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_CATCH_M, "50");
        out.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_SPIN_M, "80");
        out.setProperty(AutomationManagerPreferences.KEY_PRIO_CATCH_ENABLED, "false");
        java.util.List<AutomationManagerPlan.Step> steps = new java.util.ArrayList<>();
        if (Boolean.parseBoolean(store.getString(BEGINNER_OPTIONS_GIFTS, "false"))) {
            steps.add(AutomationManagerPlan.Step.daily("beginner-gifts", EzDailies.Step.GIFTS.bit(), true)
                .withTimeLimit(3));
        }
        steps.add(AutomationManagerPlan.Step.walk("beginner-walk", 8, 2, false).withTimeLimit(3));
        AutomationManagerPlan.write(out, steps);
        return out;
    }

    /**
     * Built-in one-button preset ("complete"):
     * front-loads 1× daily tasks (Gifts → EZ Dailies → Daily Adventure Incense → Route Map → fallback Auto-walk),
     * repeats a 3× "Daily Core Loop" Activity Set (Auto Gym → 5★ Free-Pass Auto Raid → Auto Max → Auto Rocket →
     * resupply Auto-walk → Break), and finishes with an end-of-day Auto-walk tail step.
     */
    private Properties buildZeroTouchPlan() {
        Properties out = copyOf(defaults);
        AutomationManagerPlan.applyZeroTouchDefaults(out);
        return out;
    }

    private Properties current() {
        Properties settings = new Properties();
        AutomationManager.write(settings);
        return settings;
    }

    boolean isBuiltIn(String name) {
        return name != null && builtIn.contains(name);
    }

    String selectedName() {
        return selected;
    }

    /** True whenever the selected preset is an existing custom preset (even after edits). */
    boolean canModifySelected() {
        return !isBuiltIn(selected) && plans.containsKey(selected);
    }

    /** Overwrites the currently selected custom preset with {@code current()}. */
    boolean replaceSelected() {
        return replacePreset(selected, current());
    }

    boolean replacePreset(String name, Properties settings) {
        if (name == null || isBuiltIn(name) || !plans.containsKey(name) || settings == null) return false;
        try {
            Properties copy = copyOf(settings);
            String encoded = encodePresetJson(name, copy).toString();
            plans.put(name, copy);
            selected = name;
            store.edit().putString("plan/" + name, encoded).putString("selected", name).apply();
            return true;
        } catch (JSONException e) {
            return false;
        }
    }

    /** Deletes the currently selected custom preset (even if live settings were edited). */
    boolean deleteSelectedPreset() {
        if (!canModifySelected()) return false;
        String target = selected;
        plans.remove(target);
        selected = PRESET_BALANCED;
        store.edit().remove("plan/" + target).putString("selected", selected).apply();
        return true;
    }

    String activeName() {
        Properties settings = current();
        Properties saved = plans.get(selected);
        return saved != null && settings.equals(saved) ? selected : PRESET_CUSTOM;
    }

    /** True when live AM settings differ from the currently selected preset snapshot. */
    boolean isDirty() {
        return !PRESET_CUSTOM.equals(selected) && PRESET_CUSTOM.equals(activeName());
    }

    /** Keeps the selected preset name visible with a dirty dot instead of dropping to "Custom Sequence". */
    String displayName() {
        if (plans.containsKey(selected)) {
            return isDirty() ? selected + " •" : selected;
        }
        return PRESET_CUSTOM;
    }

    /** Restores live AM settings back to the currently selected preset snapshot. */
    boolean revertSelected() {
        Properties saved = plans.get(selected);
        if (saved == null) return false;
        synchronized (AutomationManager.class) {
            if (AutomationManager.active()) return false;
            AutomationManager.read(copyOf(saved));
        }
        Control.saveSettings();
        return true;
    }

    /** Returns the matching existing custom preset name (case-insensitive) for overwrite confirmation, or null. */
    String overwriteTarget(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.equalsIgnoreCase(PRESET_CUSTOM)) return null;
        for (String existing : plans.keySet()) {
            if (existing.equalsIgnoreCase(trimmed)) {
                return isBuiltIn(existing) ? null : existing;
            }
        }
        return null;
    }

    boolean isBuiltInConflict(String name) {
        if (name == null) return false;
        String trimmed = name.trim();
        for (String existing : builtIn) {
            if (existing.equalsIgnoreCase(trimmed)) return true;
        }
        return false;
    }

    void refresh(Button picker) {
        picker.setEnabled(!AutomationManager.active());
        String label = displayName() + "   ▾";
        if (!TextUtils.equals(picker.getText(), label)) picker.setText(label);
    }

    /** Encodes a Properties snapshot into a versioned JSON envelope with forward-compatible slots. */
    private JSONObject encodePresetJson(String name, Properties props) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("name", name == null ? PRESET_CUSTOM : name);
        JSONObject settings = new JSONObject();
        for (String key : new TreeSet<>(props.stringPropertyNames())) {
            settings.put(key, props.getProperty(key));
        }
        root.put("settings", settings);
        return root;
    }

    /** Decodes either v1 envelope JSON or legacy flat key/value JSON. */
    private Properties decodePresetJson(String raw) throws JSONException {
        JSONObject data = new JSONObject(raw);
        JSONObject settings = data.has("settings") && data.optJSONObject("settings") != null
            ? data.getJSONObject("settings")
            : data;
        Properties plan = new Properties();
        Iterator<String> keys = settings.keys();
        while (keys.hasNext()) {
            String field = keys.next();
            if ("automationManagerBackgroundCatch".equals(field)
                || "automationManagerBackgroundSpin".equals(field)
                || "schemaVersion".equals(field)
                || "extensions".equals(field)
                || "name".equals(field)) {
                continue;
            }
            Object v = settings.opt(field);
            if (v != null && v != JSONObject.NULL) {
                plan.setProperty(field, String.valueOf(v));
            }
        }
        for (String field : defaults.stringPropertyNames()) {
            if (!plan.containsKey(field)) plan.setProperty(field, defaults.getProperty(field));
        }
        return plan;
    }

    void open(Button picker, Runnable update) {
        openMenu(picker, update);
    }

    void openMenu(android.view.View anchor, Runnable update) {
        if (AutomationManager.active()) {
            Toast.makeText(anchor.getContext(), "Stop the active session before switching presets.", Toast.LENGTH_SHORT).show();
            return;
        }
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        for (String name : plans.keySet()) {
            String label = name.equals(activeName()) ? "✓  " + name : name;
            menu.getMenu().add(label).setOnMenuItemClickListener(item -> {
                synchronized (AutomationManager.class) {
                    if (AutomationManager.active()) return true;
                    AutomationManager.read(plans.get(name));
                }
                Control.saveSettings();
                selected = name;
                store.edit().putString("selected", name).apply();
                Toast.makeText(anchor.getContext(), "Preset: " + name, Toast.LENGTH_SHORT).show();
                if (update != null) update.run();
                return true;
            });
        }
        menu.show();
    }

    void openOverflow(android.view.View anchor, Activity activity, Context ui, Runnable update) {
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        boolean locked = AutomationManager.active();
        boolean canModify = canModifySelected();
        boolean dirty = isDirty();

        if (beginnerName.equals(selected)) {
            int cutoff = AutomationManagerPreferences.readBeginnerLevelCutoff(plans.get(beginnerName));
            boolean gifts = Boolean.parseBoolean(store.getString(BEGINNER_OPTIONS_GIFTS, "false"));
            menu.getMenu().add("Beginner level cutoff · " + cutoff).setEnabled(!locked)
                .setOnMenuItemClickListener(item -> {
                    editBeginnerCutoff(activity, ui, cutoff, update);
                    return true;
                });
            menu.getMenu().add("Beginner Gifts · " + (gifts ? "On" : "Off")).setEnabled(!locked)
                .setOnMenuItemClickListener(item -> {
                    updateBeginner(BEGINNER_OPTIONS_GIFTS, String.valueOf(!gifts), update);
                    return true;
                });
        }

        menu.getMenu().add("Save named copy…").setOnMenuItemClickListener(item -> {
            saveAs(activity, ui, update);
            return true;
        });
        menu.getMenu().add("Revert changes").setEnabled(dirty && !locked).setOnMenuItemClickListener(item -> {
            if (revertSelected()) {
                Toast.makeText(ui, "Reverted to \"" + selected + "\".", Toast.LENGTH_SHORT).show();
            }
            if (update != null) update.run();
            return true;
        });
        String replaceLabel = canModify
            ? "Replace / Update \"" + selected + "\"…"
            : "Replace / Update selected…";
        menu.getMenu().add(replaceLabel).setEnabled(canModify && !locked).setOnMenuItemClickListener(item -> {
            confirmReplaceSelected(activity, ui, update);
            return true;
        });
        menu.getMenu().add("Rename preset…").setEnabled(canModify && !locked).setOnMenuItemClickListener(item -> {
            renameSelected(activity, ui, update);
            return true;
        });
        menu.getMenu().add("Restore defaults").setEnabled(!locked).setOnMenuItemClickListener(item -> {
            if (AutomationManager.active()) return true;
            synchronized (AutomationManager.class) {
                AutomationManager.read(defaults);
            }
            Control.saveSettings();
            selected = PRESET_BALANCED;
            store.edit().putString("selected", selected).apply();
            Toast.makeText(ui, "Restored default preset.", Toast.LENGTH_SHORT).show();
            update.run();
            return true;
        });
        menu.getMenu().add("Delete custom copy").setEnabled(canModify && !locked).setOnMenuItemClickListener(item -> {
            deleteSelected(activity, ui, update);
            return true;
        });
        menu.getMenu().add("Copy preset JSON").setOnMenuItemClickListener(item -> {
            copyJson(ui);
            return true;
        });
        menu.getMenu().add("Import preset JSON…").setEnabled(!locked).setOnMenuItemClickListener(item -> {
            importJson(activity, ui, update);
            return true;
        });
        menu.getMenu().add("Export all presets (JSON)").setOnMenuItemClickListener(item -> {
            exportAllJson(ui);
            return true;
        });
        menu.getMenu().add("Universal Backup…").setOnMenuItemClickListener(item -> {
            if (PgAssets.rooted()) new SettingsBackup(activity, true).show();
            else activity.startActivity(new android.content.Intent(activity, LogActivity.class)
                .putExtra("universalBackup", true));
            return true;
        });
        menu.show();
    }

    private void confirmReplaceSelected(Activity activity, Context ui, Runnable update) {
        if (!canModifySelected()) return;
        final String target = selected;
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Replace preset")
            .setMessage("Overwrite custom preset \"" + target + "\" with your current settings and activities?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Replace", (d, w) -> {
                if (AutomationManager.active()) return;
                if (replaceSelected()) {
                    Toast.makeText(ui, "Updated preset: " + target, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(ui, "Could not update preset.", Toast.LENGTH_SHORT).show();
                }
                if (update != null) update.run();
            })
            .create();
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
    }

    private void editBeginnerCutoff(Activity activity, Context ui, int cutoff, Runnable update) {
        EditText input = new EditText(ui);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(cutoff));
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Beginner level cutoff")
            .setMessage("Enter a trainer level from 1 to 50. Accounts at or above this level are skipped.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Properties level = new Properties();
            level.setProperty(AutomationManagerPreferences.KEY_BEGINNER_LEVEL_CUTOFF, input.getText().toString());
            int value = AutomationManagerPreferences.readBeginnerLevelCutoff(level);
            if (value == 0) {
                input.setError("Enter a level from 1 to 50");
                return;
            }
            updateBeginner(BEGINNER_OPTIONS_LEVEL, String.valueOf(value), update);
            dialog.dismiss();
        });
    }

    private void updateBeginner(String key, String value, Runnable update) {
        synchronized (AutomationManager.class) {
            if (AutomationManager.active() || !beginnerName.equals(selected)) return;
            Properties live = current();
            store.edit().putString(key, value).apply();
            Properties builtInPlan = buildBeginnerPlan();
            plans.put(beginnerName, builtInPlan);
            if (BEGINNER_OPTIONS_LEVEL.equals(key)) {
                live.setProperty(AutomationManagerPreferences.KEY_BEGINNER_LEVEL_CUTOFF, value);
            } else {
                java.util.List<AutomationManagerPlan.Step> steps = AutomationManagerPlan.read(live);
                steps.removeIf(step -> "beginner-gifts".equals(step.id));
                if (Boolean.parseBoolean(value)) steps.add(0, AutomationManagerPlan.read(builtInPlan).get(0));
                AutomationManagerPlan.write(live, steps);
            }
            AutomationManager.read(live);
        }
        Control.saveSettings();
        if (update != null) update.run();
    }

    void saveAs(Activity activity, Context ui, Runnable update) {
        EditText input = new EditText(ui);
        input.setSingleLine();
        input.setHint("Preset name");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Save named preset")
            .setMessage("Save a versioned snapshot (v" + SCHEMA_VERSION + ") of your global settings and ordered activities on this device.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty() || name.equalsIgnoreCase(PRESET_CUSTOM)) {
                input.setError("Choose a preset name");
                return;
            }
            if (isBuiltInConflict(name)) {
                input.setError("Built-in preset names are protected");
                return;
            }
            String existingCustom = overwriteTarget(name);
            if (existingCustom != null) {
                AlertDialog confirm = new AlertDialog.Builder(ui)
                    .setTitle("Overwrite preset?")
                    .setMessage("Custom preset \"" + existingCustom + "\" already exists. Overwrite it with your current settings and activities?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Overwrite", (d, w) -> {
                        if (replacePreset(existingCustom, current())) {
                            Toast.makeText(ui, "Overwrote preset: " + existingCustom, Toast.LENGTH_SHORT).show();
                            dialog.dismiss();
                            if (update != null) update.run();
                        } else {
                            Toast.makeText(ui, "Could not overwrite preset.", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .create();
                DialogLifecycle.bind(activity, confirm, () -> {});
                confirm.show();
                Theme.chrome(confirm);
                return;
            }
            Properties settings = current();
            try {
                String encoded = encodePresetJson(name, settings).toString();
                plans.put(name, settings);
                selected = name;
                store.edit().putString("plan/" + name, encoded).putString("selected", name).apply();
                dialog.dismiss();
                update.run();
            } catch (JSONException e) {
                input.setError("Could not encode preset");
            }
        });
    }

    private void renameSelected(Activity activity, Context ui, Runnable update) {
        final String oldName = selected;
        EditText input = new EditText(ui);
        input.setSingleLine();
        input.setText(oldName);
        input.setSelection(oldName.length());
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Rename preset")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Rename", null)
            .create();
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String next = input.getText().toString().trim();
            if (next.isEmpty() || next.equalsIgnoreCase(PRESET_CUSTOM)) {
                input.setError("Choose a preset name");
                return;
            }
            if (!next.equals(oldName)) {
                for (String existing : plans.keySet()) {
                    if (existing.equalsIgnoreCase(next)) {
                        input.setError("That name is already in use");
                        return;
                    }
                }
            }
            Properties props = plans.remove(oldName);
            if (props != null) {
                try {
                    plans.put(next, props);
                    selected = next;
                    store.edit().remove("plan/" + oldName)
                        .putString("plan/" + next, encodePresetJson(next, props).toString())
                        .putString("selected", next)
                        .apply();
                } catch (JSONException ignored) {}
            }
            dialog.dismiss();
            update.run();
        });
    }

    private void deleteSelected(Activity activity, Context ui, Runnable update) {
        if (!canModifySelected()) return;
        final String target = selected;
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Delete preset")
            .setMessage("Delete custom preset \"" + target + "\" from this device? Your current live settings will stay unchanged.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete", (d, w) -> {
                if (deleteSelectedPreset()) {
                    Toast.makeText(ui, "Deleted preset: " + target, Toast.LENGTH_SHORT).show();
                }
                if (update != null) update.run();
            })
            .create();
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
    }

    private void copyJson(Context ui) {
        try {
            String json = encodePresetJson(activeName(), current()).toString(2);
            ClipboardManager cm = (ClipboardManager) ui.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("PGRazor Automation Preset", json));
            Toast.makeText(ui, "Copied preset JSON to clipboard.", Toast.LENGTH_SHORT).show();
        } catch (JSONException e) {
            Toast.makeText(ui, "Could not export preset JSON.", Toast.LENGTH_SHORT).show();
        }
    }

    private void exportAllJson(Context ui) {
        try {
            JSONObject bundle = new JSONObject();
            bundle.put("schemaVersion", SCHEMA_VERSION);
            JSONArray items = new JSONArray();
            for (String name : plans.keySet()) {
                if (isBuiltIn(name)) continue;
                items.put(encodePresetJson(name, plans.get(name)));
            }
            bundle.put("presets", items);
            ClipboardManager cm = (ClipboardManager) ui.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("PGRazor Presets", bundle.toString(2)));
            Toast.makeText(ui, "Copied " + items.length() + " custom preset(s) to clipboard.", Toast.LENGTH_SHORT).show();
        } catch (JSONException e) {
            Toast.makeText(ui, "Could not export presets.", Toast.LENGTH_SHORT).show();
        }
    }

    private void importJson(Activity activity, Context ui, Runnable update) {
        EditText input = new EditText(ui);
        input.setHint("Paste preset JSON here");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(4);
        input.setMaxLines(8);
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Import preset JSON")
            .setMessage("Paste a single preset or an exported presets bundle (schema v" + SCHEMA_VERSION + ").")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Import", null)
            .create();
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (AutomationManager.active()) {
                input.setError("Stop the session first");
                return;
            }
            String raw = input.getText().toString().trim();
            if (raw.isEmpty()) {
                input.setError("Paste JSON first");
                return;
            }
            try {
                JSONObject obj = new JSONObject(raw);
                if (obj.has("presets") && obj.optJSONArray("presets") != null) {
                    JSONArray arr = obj.getJSONArray("presets");
                    int count = 0;
                    SharedPreferences.Editor ed = store.edit();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        String name = item.optString("name", "").trim();
                        if (name.isEmpty() || isBuiltIn(name) || name.equalsIgnoreCase(PRESET_CUSTOM)) continue;
                        Properties decoded = decodePresetJson(item.toString());
                        plans.put(name, decoded);
                        ed.putString("plan/" + name, encodePresetJson(name, decoded).toString());
                        count++;
                    }
                    ed.apply();
                    Toast.makeText(ui, "Imported " + count + " preset(s).", Toast.LENGTH_SHORT).show();
                } else {
                    Properties decoded = decodePresetJson(raw);
                    synchronized (AutomationManager.class) {
                        AutomationManager.read(decoded);
                    }
                    Control.saveSettings();
                    String name = obj.optString("name", "").trim();
                    if (!name.isEmpty() && !isBuiltIn(name) && !name.equalsIgnoreCase(PRESET_CUSTOM)) {
                        plans.put(name, decoded);
                        selected = name;
                        store.edit().putString("plan/" + name, encodePresetJson(name, decoded).toString())
                            .putString("selected", name).apply();
                    }
                    Toast.makeText(ui, "Imported preset settings.", Toast.LENGTH_SHORT).show();
                }
                dialog.dismiss();
                update.run();
            } catch (JSONException e) {
                input.setError("Invalid JSON format");
            }
        });
    }
}
