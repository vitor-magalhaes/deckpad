package com.deckpad.tablet;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Ring with a value in the middle and a label below. It turns amber and red near the limit. */
final class GaugeView extends View {

    private static final int WARNING = 80;
    private static final int CRITICAL = 92;

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final String label;
    private final String unit;
    private int accent = Style.ACCENT;
    private int value = 0;
    private float shown = 0;
    private ValueAnimator animator;

    GaugeView(Context context, String label, String unit) {
        super(context);
        this.label = label;
        this.unit = unit;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        valuePaint.setColor(Style.TEXT);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTypeface(Typeface.DEFAULT_BOLD);
        labelPaint.setColor(Style.TEXT_DIM);
        labelPaint.setTextAlign(Paint.Align.CENTER);
    }

    void setAccent(int color) {
        accent = color;
        invalidate();
    }

    /** From 0 to 100: a percentage or degrees Celsius. */
    void setValue(int newValue) {
        if (newValue == value) return;
        value = newValue;
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(shown, Math.max(0, Math.min(100, newValue)));
        animator.setDuration(500);
        animator.addUpdateListener(a -> {
            shown = (Float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float size = getWidth();
        float stroke = size * 0.075f;
        oval.set(stroke, stroke, size - stroke, size - stroke);
        ring.setStrokeWidth(stroke);
        ring.setColor(0x26FFFFFF);
        canvas.drawArc(oval, 0, 360, false, ring);
        if (shown >= 0.5f) {
            ring.setColor(value >= CRITICAL ? Style.ERROR : value >= WARNING ? Style.WAITING : accent);
            canvas.drawArc(oval, -90, 3.6f * shown, false, ring);
        }
        valuePaint.setTextSize(size * 0.25f);
        canvas.drawText(value + unit, size / 2, size / 2 + size * 0.09f, valuePaint);
        labelPaint.setTextSize(size * 0.15f);
        canvas.drawText(label, size / 2, getHeight() - size * 0.04f, labelPaint);
    }
}
