package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Electricity bought each day, split by price. Touch a day to choose it. Sizes are in dp. */
final class EnergyChart extends View {

    interface Listener {
        void onDay(JSONObject day, boolean today);
    }

    // Checked for contrast on the dark panel and for colour blindness.
    static final int PEAK = 0xFFD9853B;
    static final int OFF_PEAK = 0xFF7C8AF5;

    private static final int LEFT = 34;
    private static final int TOP = 24;
    private static final int BOTTOM = 26;
    private static final int LABEL_EVERY = 5;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF();
    private JSONArray days = new JSONArray();
    private String chosen; // null follows today
    private Listener listener;

    EnergyChart(Context context) {
        super(context);
        setContentDescription("Electricity bought in the last 30 days");
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    void show(JSONArray days) throws JSONException {
        this.days = days;
        notifyChosen();
        invalidate();
    }

    private int chosenIndex() {
        for (int i = 0; chosen != null && i < days.length(); i++) {
            if (chosen.equals(days.optJSONObject(i).optString("date"))) return i;
        }
        return days.length() - 1;
    }

    private void notifyChosen() {
        int index = chosenIndex();
        if (listener != null && index >= 0) listener.onDay(days.optJSONObject(index), index == days.length() - 1);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getAction();
        if (days.length() == 0 || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            return true;
        }
        float density = getResources().getDisplayMetrics().density;
        float slot = (getWidth() / density - LEFT) / days.length();
        int index = Math.max(0, Math.min(days.length() - 1, (int) ((event.getX() / density - LEFT) / slot)));
        if (index != chosenIndex()) {
            chosen = index == days.length() - 1 ? null : days.optJSONObject(index).optString("date");
            notifyChosen();
            invalidate();
        }
        return true;
    }

    /** A round step that gives about four lines. */
    static double step(double max) {
        double[] steps = {0.5, 1, 2, 5, 10, 20, 50, 100};
        for (double step : steps) {
            if (max / step <= 4.5) return step;
        }
        return 200;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int count = days.length();
        if (count == 0) return;
        float density = getResources().getDisplayMetrics().density;
        float w = getWidth() / density;
        float bottom = getHeight() / density - BOTTOM;
        canvas.save();
        canvas.scale(density, density);

        double max = 0;
        for (int i = 0; i < count; i++) {
            JSONObject day = days.optJSONObject(i);
            max = Math.max(max, day.optDouble("peak", 0) + day.optDouble("offPeak", 0));
        }
        double step = step(Math.max(max, 1));
        double top = Math.ceil(Math.max(max, 1) / step) * step;
        float scale = (float) ((bottom - TOP) / top);

        paint.setTextSize(12);
        for (double value = 0; value <= top + 1e-9; value += step) {
            float y = bottom - (float) value * scale;
            paint.setColor(0x1FFFFFFF);
            canvas.drawRect(LEFT, y, w, y + 1, paint);
            paint.setColor(Style.TEXT_DIM);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(step < 1 ? String.valueOf(value) : String.valueOf(Math.round(value)), LEFT - 8, y + 4, paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("kWh", 0, 8, paint);

        float slot = (w - LEFT) / count;
        float bar = Math.min(24, slot * 0.66f);
        int selected = chosenIndex();
        for (int i = 0; i < count; i++) {
            JSONObject day = days.optJSONObject(i);
            float center = LEFT + slot * (i + 0.5f);
            if (i == selected) {
                paint.setColor(0x1AFFFFFF);
                box.set(center - slot / 2, TOP - 6, center + slot / 2, bottom);
                canvas.drawRoundRect(box, 6, 6, paint);
            }
            float low = (float) day.optDouble("offPeak", 0) * scale;
            float high = (float) day.optDouble("peak", 0) * scale;
            float left = center - bar / 2;
            if (low > 0) drawBar(canvas, OFF_PEAK, left, bottom - low, left + bar, bottom, high <= 2);
            // A gap separates the two parts.
            if (high > 2) drawBar(canvas, PEAK, left, bottom - low - high, left + bar, bottom - low - (low > 0 ? 2 : 0), true);
            // Labels count back from today, which always has one.
            if ((count - 1 - i) % LABEL_EVERY == 0) {
                paint.setColor(i == selected ? Style.TEXT : Style.TEXT_DIM);
                paint.setTextAlign(i == count - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
                canvas.drawText(i == count - 1 ? "Today" : EnergyPage.formatDate(day.optString("date")),
                        i == count - 1 ? w : center, bottom + 19, paint);
            }
        }
        canvas.restore();
    }

    /** Round only at the end of the data. */
    private void drawBar(Canvas canvas, int color, float left, float top, float right, float bottom, boolean round) {
        paint.setColor(color);
        float radius = round ? Math.min(4, bottom - top) : 0;
        path.reset();
        box.set(left, top, right, bottom);
        path.addRoundRect(box, new float[]{radius, radius, radius, radius, 0, 0, 0, 0}, Path.Direction.CW);
        canvas.drawPath(path, paint);
    }
}
