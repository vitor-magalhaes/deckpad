package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Slim rounded progress bar with a dot at the current position. */
final class TrackProgressView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int color = Style.ACCENT;
    private float fraction = 0f;

    TrackProgressView(Context context) {
        super(context);
    }

    void setColor(int color) {
        this.color = color;
        invalidate();
    }

    void setFraction(float fraction) {
        if (this.fraction != fraction) {
            this.fraction = fraction;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float dot = getHeight() / 2f;
        float bar = getHeight() / 6f;
        float x = dot + (getWidth() - 2 * dot) * fraction;
        paint.setColor(0x2EFFFFFF);
        rect.set(0, dot - bar, getWidth(), dot + bar);
        canvas.drawRoundRect(rect, bar, bar, paint);
        paint.setColor(color);
        rect.set(0, dot - bar, x, dot + bar);
        canvas.drawRoundRect(rect, bar, bar, paint);
        canvas.drawCircle(x, dot, dot, paint);
    }
}
