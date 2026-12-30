package com.deckpad.tablet;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

/** Weather of the next hours and days. */
final class WeatherDialog extends Dialog {

    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    WeatherDialog(Context context, JSONObject weather) {
        super(context);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout form = column();
        form.setPadding(dp(28), dp(26), dp(28), dp(26));
        form.setBackground(Style.rounded(Style.DIALOG, dp(28)));

        LinearLayout now = new LinearLayout(context);
        now.setGravity(Gravity.CENTER_VERTICAL);
        now.addView(icon(weather), new LinearLayout.LayoutParams(dp(84), dp(84)));
        TextView temperature = text(64, Style.TEXT, Style.LIGHT);
        temperature.setText(weather.optInt("temperature") + "\u00b0");
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, WRAP);
        params.setMargins(dp(20), 0, dp(24), 0);
        now.addView(temperature, params);
        LinearLayout names = column();
        TextView description = text(22, Style.TEXT, Typeface.DEFAULT_BOLD);
        description.setText(Weather.describe(weather.optInt("code")));
        names.addView(description);
        TextView place = text(15, Style.TEXT_DIM, Typeface.DEFAULT);
        place.setText(weather.optString("place"));
        place.setPadding(0, dp(8), 0, 0);
        names.addView(place);
        now.addView(names);
        form.addView(now);

        addRow(form, "Next hours", weather.optJSONArray("hours"), true);
        addRow(form, "Next days", weather.optJSONArray("days"), false);

        setContentView(form);
        setCanceledOnTouchOutside(true);
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(dp(820), WRAP);
    }

    private void addRow(LinearLayout form, String title, JSONArray items, boolean hours) {
        if (items == null || items.length() == 0) {
            return;
        }
        TextView caption = text(14, Style.TEXT_DIM, Typeface.DEFAULT_BOLD);
        caption.setText(title);
        caption.setPadding(dp(4), dp(24), 0, dp(10));
        form.addView(caption);
        LinearLayout row = new LinearLayout(getContext());
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            LinearLayout cell = column();
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0, dp(12), 0, dp(12));
            cell.setBackground(Style.panel(getContext(), 18));
            TextView when = text(14, Style.TEXT_DIM, Typeface.DEFAULT);
            when.setText(hours ? item.optString("time") : i == 0 ? "Today" : weekday(item.optString("date")));
            cell.addView(when, new LinearLayout.LayoutParams(WRAP, WRAP));
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(42), dp(42));
            iconParams.setMargins(0, dp(8), 0, dp(8));
            cell.addView(icon(item), iconParams);
            TextView degrees = text(17, Style.TEXT, Typeface.DEFAULT_BOLD);
            degrees.setText(hours ? item.optInt("temperature") + "\u00b0"
                    : item.optInt("min") + "\u00b0 / " + item.optInt("max") + "\u00b0");
            cell.addView(degrees, new LinearLayout.LayoutParams(WRAP, WRAP));
            TextView rain = text(13, Style.TEXT_DIM, Typeface.DEFAULT);
            rain.setText("Rain " + item.optInt("rain") + "%");
            rain.setPadding(0, dp(6), 0, 0);
            cell.addView(rain, new LinearLayout.LayoutParams(WRAP, WRAP));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP, 1f);
            params.leftMargin = i == 0 ? 0 : dp(8);
            row.addView(cell, params);
        }
        form.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private View icon(JSONObject item) {
        WeatherView.Icon icon = new WeatherView.Icon(getContext());
        icon.show(item.optInt("code"), item.optBoolean("day", true));
        return icon;
    }

    /** "2026-12-30" as "Wed". */
    static String weekday(String date) {
        if (!date.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return date;
        }
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(Integer.parseInt(date.substring(0, 4)), Integer.parseInt(date.substring(5, 7)) - 1,
                Integer.parseInt(date.substring(8)));
        return new String[]{"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"}[calendar.get(Calendar.DAY_OF_WEEK) - 1];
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
