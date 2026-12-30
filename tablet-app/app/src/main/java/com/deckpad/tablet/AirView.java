package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import org.json.JSONObject;

/** The air conditioner on the wall of a room. Air comes out while it is on. Sizes are in dp. */
final class AirView extends View {

    static final int WIDTH = 84;
    static final int HEIGHT = 34;
    static final int HEAT = 0xFFFF9A5C;
    static final int COOL = 0xFF6CC4FF;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Path path = new Path();
    private boolean known;
    private boolean on;
    private String label = "";
    private int color = Style.TEXT;

    AirView(Context context) {
        super(context);
        setContentDescription("Air conditioner");
        Style.addPressEffect(this);
    }

    static int colorOf(String mode) {
        return "heat".equals(mode) ? HEAT : "cool".equals(mode) ? COOL : Style.OK;
    }

    static boolean isAvailable(JSONObject unit) {
        return unit != null && unit.optBoolean("online");
    }

    void show(JSONObject unit) {
        known = isAvailable(unit);
        on = known && unit.optBoolean("on");
        label = !known ? "--" : !on ? "Off" : unit.has("target") ? unit.optInt("target") + "\u00b0" : "On";
        color = known ? colorOf(unit.optString("mode")) : Style.TEXT;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        canvas.save();
        canvas.scale(density, density);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(known ? 0xFFF1F3F7 : 0xFF9A9DAA);
        box.set(2, 1, WIDTH - 2, 23);
        canvas.drawRoundRect(box, 6, 6, paint);
        paint.setColor(0xFFC3C8D3);
        canvas.drawRect(8, 18.5f, WIDTH - 8, 20.5f, paint);
        paint.setColor(on ? color : 0xFF8D93A3);
        canvas.drawCircle(12, 10, 2.5f, paint);
        paint.setColor(0xFF23262F);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(14);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(label, WIDTH - 9, 15, paint);
        if (on) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(color);
            for (int x = 20; x <= WIDTH - 20; x += 15) {
                path.reset();
                path.moveTo(x, 25);
                path.quadTo(x + 4, 27.5f, x, 29.5f);
                path.quadTo(x - 4, 31.5f, x, 33);
                canvas.drawPath(path, paint);
            }
        }
        canvas.restore();
    }
}
