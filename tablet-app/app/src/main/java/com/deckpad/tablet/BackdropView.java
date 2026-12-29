package com.deckpad.tablet;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;

/** Full screen background: a soft glow, or the blurred cover of what is playing. */
final class BackdropView extends View {

    private final Paint glow = new Paint();
    private final Paint scrim = new Paint();
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Rect source = new Rect();
    private final Rect target = new Rect();
    private Bitmap previous;
    private Bitmap current;
    private float progress = 1f;
    private ValueAnimator animator;

    BackdropView(Context context) {
        super(context);
        glow.setDither(true);
        scrim.setDither(true);
    }

    /** Fades to a new image. Null goes back to the plain glow. */
    void show(Bitmap bitmap) {
        if (bitmap == current) return;
        if (animator != null) animator.cancel();
        previous = current;
        current = bitmap;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(600);
        animator.addUpdateListener(a -> {
            progress = (Float) a.getAnimatedValue();
            if (progress == 1f) previous = null;
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w == 0 || h == 0) return;
        glow.setShader(new RadialGradient(w * 0.2f, 0, Math.max(w, h) * 0.85f,
                0xFF262B52, Style.BACKGROUND, Shader.TileMode.CLAMP));
        scrim.setShader(new LinearGradient(0, 0, 0, h, 0x700B0C11, 0xC80B0C11, Shader.TileMode.CLAMP));
        target.set(0, 0, w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawPaint(glow);
        // Going from one cover to another, the old one stays below so the glow does not flash.
        drawImage(canvas, previous, current == null ? 1f - progress : 1f);
        drawImage(canvas, current, progress);
    }

    private void drawImage(Canvas canvas, Bitmap bitmap, float alpha) {
        if (bitmap == null || alpha <= 0f) return;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        float scale = Math.max(getWidth() / (float) w, getHeight() / (float) h);
        int cropW = Math.round(getWidth() / scale);
        int cropH = Math.round(getHeight() / scale);
        source.set((w - cropW) / 2, (h - cropH) / 2, (w + cropW) / 2, (h + cropH) / 2);
        image.setAlpha(Math.round(alpha * 255));
        canvas.drawBitmap(bitmap, source, target, image);
        scrim.setAlpha(Math.round(alpha * 255));
        canvas.drawPaint(scrim);
    }
}
