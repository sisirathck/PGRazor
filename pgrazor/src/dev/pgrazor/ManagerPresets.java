package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.EditText;
import android.widget.PopupMenu;
import java.util.LinkedHashMap;
import java.util.Properties;
import java.util.TreeSet;
import org.json.JSONObject;
import org.json.JSONException;

final class ManagerPresets {
    private final SharedPreferences store;
    private final LinkedHashMap<String, Properties> plans = new LinkedHashMap<>();
    private String selected;

    ManagerPresets(Context context) {
        store = context.getSharedPreferences("default".equals(AccountProfiles.currentId()) ? "am-presets" : "am-presets-" + AccountProfiles.currentId(), Context.MODE_PRIVATE);
        selected = store.getString("selected", "Balanced");
        Properties defaults = new Properties();
        new AutomationManagerPreferences().write(defaults);
        plans.put("Balanced", defaults);
        Properties catchPlan = new Properties();
        catchPlan.putAll(defaults);
        catchPlan.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_CATCH_M, "50");
        plans.put("Catch Priority", catchPlan);
        Properties spinPlan = new Properties();
        spinPlan.putAll(defaults);
        spinPlan.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_SPIN_M, "80");
        plans.put("Spin Priority", spinPlan);
        for (String key : new TreeSet<>(store.getAll().keySet())) {
            if (!key.startsWith("plan/")) continue;
            try {
                JSONObject data = new JSONObject(store.getString(key, "{}"));
                Properties plan = new Properties();
                java.util.Iterator<String> keys = data.keys();
                while (keys.hasNext()) {
                    String field = keys.next();
                    if (!field.equals("automationManagerBackgroundCatch") && !field.equals("automationManagerBackgroundSpin"))
                        plan.setProperty(field, data.getString(field));
                }
                for (String field : defaults.stringPropertyNames()) {
                    if (!plan.containsKey(field)) plan.setProperty(field, defaults.getProperty(field));
                }
                plans.put(key.substring(5), plan);
            } catch (JSONException ignored) {
                // A damaged entry must not prevent access to other plans.
            }
        }
    }

    private Properties current() {
        Properties settings = new Properties();
        AutomationManager.write(settings);
        return settings;
    }

    void refresh(Button picker) {
        picker.setEnabled(!AutomationManager.active());
        Properties settings = current();
        String label = settings.equals(plans.get(selected)) ? selected : "Custom settings";
        picker.setText(label + "  ▾");
    }

    void open(Button picker, Runnable update) {
        PopupMenu menu = new PopupMenu(picker.getContext(), picker);
        for (String name : plans.keySet()) {
            menu.getMenu().add(name).setOnMenuItemClickListener(item -> {
                synchronized (AutomationManager.class) {
                    if (AutomationManager.active()) return true;
                    AutomationManager.read(plans.get(name));
                }
                Control.saveSettings();
                selected = name;
                store.edit().putString("selected", name).apply();
                update.run();
                return true;
            });
        }
        menu.show();
    }

    void saveAs(Activity activity, Context ui, Runnable update) {
        EditText input = new EditText(ui);
        input.setSingleLine();
        input.setHint("Preset name");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        AlertDialog dialog = new AlertDialog.Builder(ui).setTitle("New preset")
            .setMessage("Save a copy of the global settings and ordered activities on this device.")
            .setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty() || name.equalsIgnoreCase("Custom settings")) {
                input.setError("Choose a preset name");
                return;
            }
            for (String existing : plans.keySet()) {
                if (existing.equalsIgnoreCase(name)) {
                    input.setError("That name is already in use");
                    return;
                }
            }
            Properties settings = current();
            plans.put(name, settings);
            selected = name;
            store.edit().putString("plan/" + name, new JSONObject(settings).toString())
                .putString("selected", name).apply();
            dialog.dismiss();
            update.run();
        });
    }
}
