package com.deckpad.tablet;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** Controls of one air conditioner. */
final class ClimateDialog extends Dialog {

    interface Sender {
        void send(String command, String value);
    }

    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    /** Several touches on plus or minus become a single command. */
    private static final long TARGET_DELAY = 900;
    /** The cloud answers late, so older values are ignored for a while after a touch. */
    private static final long HOLD = 9000;

    final String id;
    private final Sender sender;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TextView room;
    private final TextView target;
    private final TextView power;
    private final LinearLayout settings;
    private final Map<String, TextView> modes = new LinkedHashMap<String, TextView>();
    private final Map<String, TextView> fans = new LinkedHashMap<String, TextView>();
    private final Runnable sendTarget;
    private boolean targetWaiting;
    private boolean available;
    private boolean on;
    private int degrees;
    private int min;
    private int max;
    private String mode = "";
    private String fan = "";
    private long holdUntil;

    ClimateDialog(Context context, String title, JSONObject unit, Sender sender) {
        super(context);
        this.id = unit.optString("id");
        this.sender = sender;
        sendTarget = () -> {
            targetWaiting = false;
            sender.send("target", String.valueOf(degrees));
        };
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout form = column();
        form.setPadding(dp(28), dp(26), dp(28), dp(28));
        form.setBackground(Style.rounded(Style.DIALOG, dp(28)));

        LinearLayout top = new LinearLayout(context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout names = column();
        TextView name = text(24, Style.TEXT, Typeface.DEFAULT_BOLD);
        name.setText(title);
        names.addView(name);
        room = text(15, Style.TEXT_DIM, Typeface.DEFAULT);
        room.setPadding(0, dp(8), 0, 0);
        names.addView(room);
        top.addView(names, new LinearLayout.LayoutParams(0, WRAP, 1f));
        power = button("", 18);
        power.setOnClickListener(v -> {
            if (!available) return;
            on = !on;
            touched();
            if (!on) cancelTarget();
            sender.send(on ? "on" : "off", "");
        });
        top.addView(power, new LinearLayout.LayoutParams(dp(130), dp(56)));
        form.addView(top);

        settings = column();
        LinearLayout temperature = new LinearLayout(context);
        temperature.setGravity(Gravity.CENTER);
        temperature.addView(step("\u2212", -1), new LinearLayout.LayoutParams(dp(76), dp(76)));
        target = text(72, Style.TEXT, Style.LIGHT);
        target.setGravity(Gravity.CENTER);
        temperature.addView(target, new LinearLayout.LayoutParams(dp(190), WRAP));
        temperature.addView(step("+", 1), new LinearLayout.LayoutParams(dp(76), dp(76)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.setMargins(0, dp(22), 0, dp(6));
        settings.addView(temperature, params);
        addOptions("Mode", "mode", unit.optJSONArray("modes"), modes);
        addOptions("Fan", "fan", unit.optJSONArray("fans"), fans);
        form.addView(settings);

        setContentView(form);
        setCanceledOnTouchOutside(true);
        // A temperature chosen just before closing is still sent.
        setOnDismissListener(d -> {
            if (targetWaiting) {
                cancelTarget();
                sender.send("target", String.valueOf(degrees));
            }
        });
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(dp(620), WRAP);
        update(unit);
    }

    /** Null when the PC is gone. */
    void update(JSONObject unit) {
        available = AirView.isAvailable(unit);
        if (!available) {
            cancelTarget(); // never sent later by surprise
        } else {
            room.setText(unit.has("temperature") ? "Room at " + unit.optInt("temperature") + "\u00b0" : "");
            if (SystemClock.uptimeMillis() >= holdUntil) {
                on = unit.optBoolean("on");
                degrees = unit.optInt("target", 22);
                mode = unit.optString("mode");
                fan = unit.optString("fan");
            }
            min = unit.optInt("min", 16);
            max = unit.optInt("max", 30);
        }
        draw();
    }

    /** The command was refused, so the real values are shown again. */
    void failed() {
        holdUntil = 0;
    }

    private void touched() {
        holdUntil = SystemClock.uptimeMillis() + HOLD;
        draw();
    }

    private void cancelTarget() {
        handler.removeCallbacks(sendTarget);
        targetWaiting = false;
    }

    private void draw() {
        int color = AirView.colorOf(mode);
        if (!available) room.setText("Not available");
        power.setText(on ? "Turn off" : "Turn on");
        power.setTextColor(on ? Style.TEXT : Style.ON_ACCENT);
        power.setBackground(on ? Style.panel(getContext(), 28) : Style.rounded(Style.ACCENT, dp(28)));
        power.setAlpha(available ? 1f : 0.35f);
        target.setText(degrees + "\u00b0");
        target.setTextColor(on ? color : Style.TEXT_DIM);
        settings.setAlpha(available && on ? 1f : 0.35f);
        paint(modes, mode, color);
        paint(fans, fan, Style.ACCENT);
    }

    private void paint(Map<String, TextView> options, String chosen, int color) {
        for (Map.Entry<String, TextView> option : options.entrySet()) {
            boolean active = option.getKey().equals(chosen);
            option.getValue().setTextColor(active ? Style.ON_ACCENT : Style.TEXT);
            option.getValue().setBackground(active ? Style.rounded(color, dp(18)) : Style.panel(getContext(), 18));
        }
    }

    private View step(String sign, final int change) {
        TextView button = button(sign, 34);
        button.setBackground(Style.pressable(Style.panel(getContext(), 38), Style.rounded(Style.SURFACE_PRESSED, dp(38))));
        button.setOnClickListener(v -> {
            int next = Math.max(min, Math.min(max, degrees + change));
            if (!available || !on || next == degrees) return;
            degrees = next;
            touched();
            cancelTarget();
            targetWaiting = true;
            handler.postDelayed(sendTarget, TARGET_DELAY);
        });
        return button;
    }

    private void addOptions(String title, final String command, JSONArray values, Map<String, TextView> buttons) {
        if (values == null || values.length() == 0) {
            return;
        }
        TextView caption = text(14, Style.TEXT_DIM, Typeface.DEFAULT_BOLD);
        caption.setText(title);
        caption.setPadding(dp(4), dp(18), 0, dp(10));
        settings.addView(caption);
        LinearLayout row = new LinearLayout(getContext());
        for (int i = 0; i < values.length(); i++) {
            final String value = values.optString(i);
            TextView button = button(labelOf(value), 16);
            button.setOnClickListener(v -> {
                if (!available || !on) return;
                if ("mode".equals(command)) mode = value;
                else fan = value;
                touched();
                sender.send(command, value);
            });
            buttons.put(value, button);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(54), 1f);
            params.leftMargin = i == 0 ? 0 : dp(8);
            row.addView(button, params);
        }
        settings.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    /** Samsung calls the fan mode "wind" on some models. */
    static String labelOf(String value) {
        if ("wind".equals(value)) return "Fan";
        return value.isEmpty() ? "" : Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private TextView button(String label, float size) {
        TextView button = text(size, Style.TEXT, Typeface.DEFAULT_BOLD);
        button.setText(label);
        button.setGravity(Gravity.CENTER);
        Style.addPressEffect(button);
        return button;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(float size, int color, Typeface typeface) {
        TextView view = new TextView(getContext());
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(typeface);
        view.setIncludeFontPadding(false);
        return view;
    }

    private int dp(float value) {
        return Style.dp(getContext(), value);
    }
}
