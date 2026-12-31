package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Per-step Auto Route configuration editor for Automation Manager plans. */
final class AutoRouteStepDialog {
    interface StepSaver { void save(AutoRoutePreferences value); }

    private AutoRouteStepDialog() {}

    static void show(Activity activity, AutoRoutePreferences initial, StepSaver onSave) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || onSave == null) return;
        Context ui = Theme.wrap(activity);
        final AutoRoutePreferences draft = initial == null ? new AutoRoutePreferences() : initial.copy();

        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16);
        body.setPadding(pad, pad, pad, pad);

        TextView desc = new TextView(ui);
        desc.setText("Configure this Auto Route step independently. Catch & Spin stay active while walking routes.");
        body.addView(desc);

        final TextView maxRoutes = button(body, "");
        final TextView pickMode = button(body, "");
        final TextView maxStartKm = button(body, "");

        final CheckBox exchangeGifts = new CheckBox(ui);
        exchangeGifts.setText("Exchange gifts with Mateo at Route end");
        body.addView(exchangeGifts);

        final CheckBox avoidRepeat = new CheckBox(ui);
        avoidRepeat.setText("Avoid repeating completed routes (either direction) in this AM session");
        body.addView(avoidRepeat);

        final CheckBox forwardOnly = new CheckBox(ui);
        forwardOnly.setText("Forward only (never walk a reversible route in reverse)");
        body.addView(forwardOnly);

        final CheckBox returnStart = new CheckBox(ui);
        returnStart.setText("Return to start point when step finishes");
        body.addView(returnStart);

        if (draft.boosts == null) draft.boosts = new StepBoostPreferences();
        AutomationManagerDialog.addStepBoostCheckboxes(ui, body, draft.boosts);

        final Button openRoutes = new Button(ui);
        openRoutes.setAllCaps(false);
        openRoutes.setText("Open Game Routes (nearby list)...");
        body.addView(openRoutes);

        final boolean[] refreshing = {false};
        final Runnable update = () -> {
            refreshing[0] = true;
            maxRoutes.setText("Routes to complete: " + draft.maxRoutes);
            pickMode.setText("Pick mode: " + AutoRoutePreferences.PICK_LABELS[draft.pickMode]);
            maxStartKm.setText("Max start distance: " + draft.maxStartKm + " km");
            exchangeGifts.setChecked(draft.exchangeGifts);
            avoidRepeat.setChecked(draft.avoidRepeatInSession);
            forwardOnly.setChecked(draft.forwardOnly);
            returnStart.setChecked(draft.returnToStart);
            refreshing[0] = false;
        };

        maxRoutes.setOnClickListener(v -> intInput(activity, "Routes to complete ("
            + AutoRoutePreferences.MAX_ROUTES_MIN + "-" + AutoRoutePreferences.MAX_ROUTES_MAX + ")",
            AutoRoutePreferences.MAX_ROUTES_MIN, AutoRoutePreferences.MAX_ROUTES_MAX, draft.maxRoutes, n -> {
                draft.maxRoutes = n; update.run();
            }));
        pickMode.setOnClickListener(v -> choose(activity, "Route selection", AutoRoutePreferences.PICK_LABELS, i -> {
            draft.pickMode = i; update.run();
        }));
        maxStartKm.setOnClickListener(v -> {
            final int[] choices = AutoRoutePreferences.DISTANCE_CHOICES_KM;
            String[] labels = new String[choices.length];
            for (int i = 0; i < choices.length; i++) labels[i] = choices[i] + " km";
            choose(activity, "Max start distance", labels, i -> { draft.maxStartKm = choices[i]; update.run(); });
        });
        exchangeGifts.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) draft.exchangeGifts = on; });
        avoidRepeat.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) draft.avoidRepeatInSession = on; });
        forwardOnly.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) draft.forwardOnly = on; });
        returnStart.setOnCheckedChangeListener((v, on) -> { if (!refreshing[0]) draft.returnToStart = on; });
        openRoutes.setOnClickListener(v -> GameRoutesDialog.show(activity));

        update.run();
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(body);
        AlertDialog dialog = Theme.builder(ui).setTitle("Auto Route step").setView(scroll)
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
