package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** A window whose shutter is drawn as far down as the real one. Sizes are in dp. */
final class WindowView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean known;
    private boolean moving;
    private boolean night;
    private float open;

    WindowView(Context context) {
        super(context);
    }

    void show(String state, int position) {
        boolean nowKnown = !state.isEmpty();
        // Without calibration only the two ends are known. Anything else is drawn half way.
        float nowOpen = position >= 0 ? position / 100f : "open".equals(state) ? 1f : "closed".equals(state) ? 0f : 0.5f;
        boolean nowMoving = HousePage.isMoving(state);
        boolean nowNight = HouseView.isNight();
        if (nowKnown != known || nowOpen != open || nowMoving != moving || nowNight != night) {
            known = nowKnown;
            open = nowOpen;
            moving = nowMoving;
            night = nowNight;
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
        paint.setStyle(Paint.Style.FILL);
        // Frame and sill
        paint.setColor(moving ? Style.WAITING : 0xFFE8E4DC);
        canvas.drawRect(4, 0, w - 4, h - 5, paint);
        paint.setColor(0xFFBDB6AA);
        canvas.drawRect(0, h - 6, w, h, paint);

        float left = 8;
        float top = 11;
        float right = w - 8;
        float bottom = h - 9;
        if (known) {
            paint.setShader(HouseView.sky(night, bottom));
            canvas.drawRect(left, top, right, bottom, paint);
            paint.setShader(null);
            canvas.save();
            canvas.clipRect(left, top, right, bottom);
            paint.setColor(night ? 0xFFF3EBCB : 0xFFFFD970);
            canvas.drawCircle(right - 17, top + 22, 6, paint);
            paint.setColor(night ? 0xFF1F4034 : 0xFF5E9A68);
            canvas.drawCircle(left + w * 0.25f, bottom + 34, 48, paint);
            paint.setColor(night ? 0xFF285546 : 0xFF74B07A);
            canvas.drawCircle(right - 8, bottom + 30, 40, paint);
            canvas.restore();
        } else {
            paint.setColor(0xFF2A2C38);
            canvas.drawRect(left, top, right, bottom, paint);
        }
        paint.setColor(0xFFE8E4DC);
        canvas.drawRect(w / 2 - 2, top, w / 2 + 2, bottom, paint);

        if (known) {
            float edge = top + (bottom - top) * (1 - open);
            if (edge > top) {
                paint.setColor(0xFFFFFFFF);
                paint.setShader(new LinearGradient(left, 0, right, 0, 0xFFA9AEBB, 0xFF858B9C, Shader.TileMode.CLAMP));
                canvas.drawRect(left, top, right, edge, paint);
                paint.setShader(null);
                paint.setColor(0x50000000);
                paint.setStrokeWidth(1);
                for (float y = edge - 7; y > top; y -= 7) {
                    canvas.drawLine(left, y, right, y, paint);
                }
                paint.setColor(0xFF62677A);
                canvas.drawRect(left, edge - 3, right, edge, paint);
            }
        }
        // Box where the shutter rolls up
        paint.setColor(0xFFCFC9BD);
        canvas.drawRect(4, 0, w - 4, top, paint);
        paint.setColor(0x30000000);
        canvas.drawRect(4, top - 1.5f, w - 4, top, paint);
        canvas.restore();
    }
}
