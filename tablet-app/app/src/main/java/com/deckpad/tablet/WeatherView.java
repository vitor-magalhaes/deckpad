package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** The weather in one line: icon, temperature, description and the limits of the day. */
final class WeatherView extends LinearLayout {

    /** Only the drawing. */
    static final class Icon extends View {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int code;
        private boolean day = true;

        Icon(Context context) {
            super(context);
        }

        void show(int code, boolean day) {
            this.code = code;
            this.day = day;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Weather.draw(canvas, paint, code, day, Math.min(getWidth(), getHeight()));
        }
    }

    private final Icon icon;
    private final TextView text;

    WeatherView(Context context, float textSize) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        icon = new Icon(context);
        int size = Style.dp(context, textSize * 1.7f);
        addView(icon, new LayoutParams(size, size));
        text = new TextView(context);
        text.setTextSize(textSize);
        text.setTextColor(Style.TEXT);
        text.setTypeface(Style.LIGHT);
        text.setIncludeFontPadding(false);
        text.setSingleLine(true);
        LayoutParams params = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = Style.dp(context, 10);
        addView(text, params);
        Style.addPressEffect(this);
    }

    void show(JSONObject weather) {
        icon.show(weather.optInt("code"), weather.optBoolean("day", true));
        String line = weather.optInt("temperature") + "\u00b0  " + Weather.describe(weather.optInt("code"));
        JSONArray days = weather.optJSONArray("days");
        JSONObject today = days == null ? null : days.optJSONObject(0);
        if (today != null) {
            line += "  \u00b7  " + today.optInt("min") + "\u00b0 / " + today.optInt("max") + "\u00b0";
        }
        text.setText(line);
    }
}
