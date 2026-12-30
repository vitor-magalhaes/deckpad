package com.deckpad.tablet;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

/** Shellys often have no name of their own, so a long press on them gives them one. */
final class RenameDialog {

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MAX_NAME = 30; // same limit as the agent

    private RenameDialog() {
    }

    static void show(final Context context, final HousePage.Sender sender, final String id, String current) {
        final Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(context, 28), dp(context, 28), dp(context, 28), dp(context, 24));
        form.setBackground(Style.rounded(Style.DIALOG, dp(context, 28)));
        TextView title = text(context, 24, Style.TEXT, Typeface.DEFAULT_BOLD);
        title.setText("Name");
        form.addView(title);

        final EditText field = new EditText(context);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_NAME)});
        field.setTextSize(18);
        field.setTextColor(Style.TEXT);
        field.setBackground(Style.panel(context, 16));
        field.setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14));
        field.setText(current);
        field.selectAll();
        LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        fieldParams.topMargin = dp(context, 20);
        form.addView(field, fieldParams);

        LinearLayout actions = new LinearLayout(context);
        actions.setGravity(Gravity.RIGHT);
        TextView cancel = dialogButton(context, "Cancel", Style.TEXT_DIM, Color.TRANSPARENT);
        cancel.setOnClickListener(v -> dialog.dismiss());
        TextView save = dialogButton(context, "Save", Style.ON_ACCENT, Style.ACCENT);
        save.setOnClickListener(v -> {
            String name = field.getText().toString().trim();
            if (name.isEmpty()) return;
            try {
                sender.send(new JSONObject().put("type", "rename").put("id", id).put("name", name));
            } catch (JSONException e) {
                // Cannot happen with plain text.
            }
            dialog.dismiss();
        });
        actions.addView(cancel, new LinearLayout.LayoutParams(WRAP, dp(context, 48)));
        actions.addView(save, new LinearLayout.LayoutParams(WRAP, dp(context, 48)));
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        actionsParams.topMargin = dp(context, 24);
        form.addView(actions, actionsParams);

        dialog.setContentView(form);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(dp(context, 440), WRAP);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
    }

    private static TextView dialogButton(Context context, String label, int color, int background) {
        TextView button = text(context, 16, color, Typeface.DEFAULT_BOLD);
        button.setText(label);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(context, 24), 0, dp(context, 24), 0);
        button.setBackground(Style.rounded(background, dp(context, 24)));
        Style.addPressEffect(button);
        return button;
    }

    private static TextView text(Context context, float size, int color, Typeface typeface) {
        TextView view = new TextView(context);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(typeface);
        view.setIncludeFontPadding(false);
        return view;
    }

    private static int dp(Context context, float value) {
        return Style.dp(context, value);
    }
}
