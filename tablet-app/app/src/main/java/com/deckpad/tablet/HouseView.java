package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.util.Calendar;
import java.util.Random;

/** The garden, the sky and the roof around the floors of the house. Sizes are in dp. */
final class HouseView extends LinearLayout {

    static final int SIDE = 76;
    static final int ROOF = 106;
    static final int GROUND = 26;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final Path path = new Path();
    private final RectF box = new RectF();
    // From the weather, or guessed from the hour while there is none.
    private static Boolean dark;
    private boolean night = isNight();
    private JSONObject weather;

    HouseView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(Style.dp(context, SIDE), Style.dp(context, ROOF), Style.dp(context, SIDE), Style.dp(context, GROUND));
        setWillNotDraw(false);
    }

    /** Good enough for a drawing: days are shorter from November to February. */
    static boolean isNight() {
        if (dark != null) return dark;
        Calendar now = Calendar.getInstance();
        int month = now.get(Calendar.MONTH);
        int hour = now.get(Calendar.HOUR_OF_DAY);
        boolean winter = month >= Calendar.NOVEMBER || month <= Calendar.FEBRUARY;
        return winter ? hour < 8 || hour >= 18 : hour < 7 || hour >= 20;
    }

    static LinearGradient sky(boolean night, float bottom) {
        return new LinearGradient(0, 0, 0, bottom, night ? 0xFF11152E : 0xFF3A72AE, night ? 0xFF343B70 : 0xFF9CC8E8,
                Shader.TileMode.CLAMP);
    }

    /** Null when it is not known. */
    void setWeather(JSONObject weather) {
        this.weather = weather;
        dark = weather == null ? null : (Boolean) !weather.optBoolean("day", true);
        night = isNight();
        invalidate();
    }

    // Only the sky opens the forecast: the rooms have their own buttons.
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (weather == null || event.getAction() == MotionEvent.ACTION_DOWN && event.getY() > Style.dp(getContext(), ROOF)) {
            return false;
        }
        return super.onTouchEvent(event);
    }

    void refresh() {
        if (night != isNight()) {
            night = !night;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float w = getWidth() / density;
        float h = getHeight() / density;
        canvas.save();
        canvas.scale(density, density);
        box.set(0, 0, w, h);
        clip.reset();
        clip.addRoundRect(box, 28, 28, Path.Direction.CW);
        canvas.clipPath(clip);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(sky(night, h));
        canvas.drawRect(box, paint);
        paint.setShader(null);
        Weather.Kind kind = weather == null ? Weather.Kind.PARTLY : Weather.kindOf(weather.optInt("code"));
        boolean covered = kind != Weather.Kind.CLEAR && kind != Weather.Kind.PARTLY;
        if (covered) {
            paint.setColor(night ? 0x702A2D38 : 0xA0808A98);
            canvas.drawRect(box, paint);
        } else if (night) {
            drawNight(canvas, w);
        } else {
            paint.setColor(0x30FFE9A0);
            canvas.drawCircle(w - 52, 48, 40, paint);
            paint.setColor(0xFFFFD970);
            canvas.drawCircle(w - 52, 48, 24, paint);
        }
        if (kind != Weather.Kind.CLEAR && (weather != null || !night)) {
            int cloud = covered ? night ? 0xFF565C70 : 0xFFD3DAE3 : night ? 0xFF7C84A6 : 0xFFE4EFF8;
            drawCloud(canvas, cloud, 36, 170, 0.8f);
            drawCloud(canvas, cloud, w - 36, 190, 0.8f);
            if (covered) {
                drawCloud(canvas, cloud, w - 60, 52, 1.2f);
                drawCloud(canvas, cloud, w - 30, 110, 0.9f);
                drawCloud(canvas, cloud, 28, 110, 0.9f);
                drawCloud(canvas, cloud, w * 0.34f, 26, 0.8f);
                drawCloud(canvas, cloud, w * 0.6f, 24, 0.9f);
            }
        }
        drawFalling(canvas, kind, w, h);

        float ground = h - GROUND;
        drawHill(canvas, night ? 0xFF1D2B40 : 0xFF6FA083, w, h, ground - 90, ground - 150);
        drawHill(canvas, night ? 0xFF1A3337 : 0xFF558C66, w, h, ground - 30, ground - 80);
        paint.setColor(night ? 0xFF1F4034 : 0xFF4A8050);
        canvas.drawRect(0, ground, w, h, paint);
        paint.setColor(night ? 0xFF2A5241 : 0xFF63A063);
        canvas.drawRect(0, ground, w, ground + 4, paint);

        drawTree(canvas, 36, ground + 8, 1f);
        drawTree(canvas, w - 40, ground + 8, 1.15f);
        drawBush(canvas, 62, ground + 6);
        drawBush(canvas, w - 14, ground + 8);
        drawRoof(canvas, w);
        drawTemperature(canvas);
        // Outer walls, a little wider than the rooms.
        paint.setColor(0xFFD9CDBB);
        canvas.drawRect(SIDE - 6, ROOF, w - SIDE + 6, ground, paint);
        paint.setColor(0xFF8D8578);
        canvas.drawRect(SIDE - 12, ground, w - SIDE + 12, ground + 7, paint);
        canvas.restore();
    }

    private void drawNight(Canvas canvas, float w) {
        Random random = new Random(7); // always the same stars
        for (int i = 0; i < 70; i++) {
            paint.setColor(Style.withAlpha(0xFFFFFFFF, 60 + random.nextInt(160)));
            canvas.drawCircle(random.nextFloat() * w, random.nextFloat() * 260, 0.6f + random.nextFloat(), paint);
        }
        paint.setColor(0x18FFF4D0);
        canvas.drawCircle(w - 52, 48, 40, paint);
        paint.setColor(0xFFF3EBCB);
        canvas.drawCircle(w - 52, 48, 23, paint);
        paint.setColor(0xFFDDD3AE);
        canvas.drawCircle(w - 59, 42, 5, paint);
        canvas.drawCircle(w - 45, 54, 4, paint);
        canvas.drawCircle(w - 46, 38, 2.5f, paint);
    }

    /** Rain, snow or lightning. */
    private void drawFalling(Canvas canvas, Weather.Kind kind, float w, float h) {
        boolean snow = kind == Weather.Kind.SNOW;
        if (!snow && kind != Weather.Kind.RAIN && kind != Weather.Kind.DRIZZLE && kind != Weather.Kind.STORM) {
            return;
        }
        Random random = new Random(3);
        paint.setColor(snow ? 0xE0FFFFFF : 0x99BFD9F5);
        paint.setStrokeWidth(1.6f);
        int drops = kind == Weather.Kind.DRIZZLE ? 110 : 240;
        for (int i = 0; i < drops; i++) {
            float x = random.nextFloat() * w;
            float y = random.nextFloat() * h;
            if (snow) {
                canvas.drawCircle(x, y, 1.4f + random.nextFloat(), paint);
            } else {
                canvas.drawLine(x, y, x - 3, y + 11, paint);
            }
        }
        if (kind == Weather.Kind.STORM) {
            path.reset();
            path.moveTo(w - 56, 66);
            path.lineTo(w - 72, 92);
            path.lineTo(w - 60, 92);
            path.lineTo(w - 66, 114);
            path.lineTo(w - 44, 84);
            path.lineTo(w - 56, 84);
            path.close();
            paint.setColor(0xFFFFD970);
            canvas.drawPath(path, paint);
        }
    }

    private void drawTemperature(Canvas canvas) {
        if (weather == null) {
            return;
        }
        paint.setColor(0xFFFFFFFF);
        paint.setShadowLayer(3, 0, 1, 0x80000000);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(28);
        canvas.drawText(weather.optInt("temperature") + "\u00b0", 20, 42, paint);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(13);
        canvas.drawText(Weather.describe(weather.optInt("code")), 20, 61, paint);
        paint.clearShadowLayer();
    }

    private void drawCloud(Canvas canvas, int color, float x, float y, float size) {
        paint.setColor(color);
        canvas.drawCircle(x - 18 * size, y, 11 * size, paint);
        canvas.drawCircle(x, y - 6 * size, 16 * size, paint);
        canvas.drawCircle(x + 19 * size, y, 12 * size, paint);
        canvas.drawRect(x - 18 * size, y, x + 19 * size, y + 11 * size, paint);
    }

    private void drawHill(Canvas canvas, int color, float w, float h, float edge, float top) {
        path.reset();
        path.moveTo(0, h);
        path.lineTo(0, edge);
        path.quadTo(w * 0.1f, top, w * 0.3f, edge);
        path.lineTo(w * 0.7f, edge);
        path.quadTo(w * 0.9f, top, w, edge + 14);
        path.lineTo(w, h);
        path.close();
        paint.setColor(color);
        canvas.drawPath(path, paint);
    }

    private void drawTree(Canvas canvas, float x, float ground, float size) {
        paint.setColor(night ? 0xFF3A2C2A : 0xFF6E4B37);
        canvas.drawRect(x - 5 * size, ground - 62 * size, x + 5 * size, ground, paint);
        int[] leaves = night ? new int[]{0xFF1C4038, 0xFF245045, 0xFF2D6051} : new int[]{0xFF2F6E45, 0xFF3C8553, 0xFF4F9E63};
        paint.setColor(leaves[0]);
        canvas.drawCircle(x - 13 * size, ground - 72 * size, 21 * size, paint);
        canvas.drawCircle(x + 14 * size, ground - 74 * size, 20 * size, paint);
        paint.setColor(leaves[1]);
        canvas.drawCircle(x, ground - 96 * size, 25 * size, paint);
        paint.setColor(leaves[2]);
        canvas.drawCircle(x - 6 * size, ground - 103 * size, 12 * size, paint);
    }

    private void drawBush(Canvas canvas, float x, float ground) {
        paint.setColor(night ? 0xFF285546 : 0xFF45935A);
        canvas.drawCircle(x - 9, ground - 7, 10, paint);
        canvas.drawCircle(x + 7, ground - 9, 12, paint);
        paint.setColor(0xFFE58FA8);
        canvas.drawCircle(x - 9, ground - 10, 2, paint);
        canvas.drawCircle(x + 4, ground - 13, 2, paint);
        canvas.drawCircle(x + 12, ground - 6, 2, paint);
    }

    private void drawRoof(Canvas canvas, float w) {
        float top = 38;
        float left = SIDE - 26;
        float right = w - SIDE + 26;
        float slope = 110;
        // Chimney with smoke
        float chimney = w * 0.74f;
        for (int i = 0; i < 3; i++) {
            paint.setColor(Style.withAlpha(0xFFFFFFFF, 50 - i * 12));
            canvas.drawCircle(chimney + 20 + i * 13, 14 - i * 4, 4 + i * 1.5f, paint);
        }
        paint.setColor(0xFF7A4A40);
        canvas.drawRect(chimney, 22, chimney + 32, 60, paint);
        paint.setColor(0xFF9B6355);
        canvas.drawRect(chimney - 4, 18, chimney + 36, 25, paint);

        path.reset();
        path.moveTo(left, ROOF);
        path.lineTo(left + slope, top);
        path.lineTo(right - slope, top);
        path.lineTo(right, ROOF);
        path.close();
        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(0, top, 0, ROOF, 0xFFA65A48, 0xFF7C3F36, Shader.TileMode.CLAMP));
        canvas.drawPath(path, paint);
        paint.setShader(null);

        // Rows of tiles, each half a tile away from the one above
        paint.setColor(0x38000000);
        paint.setStrokeWidth(1.2f);
        float row = (ROOF - top) / 6;
        for (int i = 0; i < 6; i++) {
            float y = top + row * i;
            float inset = slope * (ROOF - y - row) / (ROOF - top);
            canvas.drawLine(left + inset, y + row, right - inset, y + row, paint);
            for (float x = left + inset + slope / 6 + (i % 2) * 11; x < right - inset - slope / 6; x += 22) {
                canvas.drawLine(x, y, x, y + row, paint);
            }
        }
        paint.setColor(0xFFC07562);
        box.set(left + slope - 6, top - 4, right - slope + 6, top + 4);
        canvas.drawRoundRect(box, 4, 4, paint);

        // Round attic window
        float x = w / 2;
        paint.setColor(0xFFE8DECB);
        canvas.drawCircle(x, 71, 21, paint);
        paint.setColor(night ? 0xFFFFD98A : 0xFF8FC3E8);
        canvas.drawCircle(x, 71, 16, paint);
        paint.setColor(0xFFE8DECB);
        canvas.drawRect(x - 1.5f, 55, x + 1.5f, 87, paint);
        canvas.drawRect(x - 16, 69.5f, x + 16, 72.5f, paint);

        paint.setColor(0xFFE8DECB);
        box.set(left - 4, ROOF - 5, right + 4, ROOF + 4);
        canvas.drawRoundRect(box, 4, 4, paint);
    }
}
