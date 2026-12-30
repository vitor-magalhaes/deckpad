package com.deckpad.tablet;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Simple icons drawn on a 24x24 grid, sharp at any size (vector drawables need Android 5). */
final class Glyph extends Drawable {

    enum Kind { HOME, APPS, SETTINGS, PLAY, PAUSE, STOP, PREVIOUS, NEXT, VOLUME_DOWN, VOLUME_UP, MUTE, NOTE,
        MICROPHONE_OFF, CAMERA, MOON, LOCK, KEYBOARD, BLINDS, UP, DOWN, SUN, EXIT, BOLT }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private Kind kind;
    private float unit = 1f; // pixels per grid unit
    // The shape, drawn once in software: the GPU does not always smooth the edges of small paths.
    private Bitmap mask;
    private final Paint maskPaint = new Paint();

    Glyph(Kind kind, int color) {
        this.kind = kind;
        // A thin round stroke around filled shapes softens their corners.
        fill.setStyle(Paint.Style.FILL_AND_STROKE);
        fill.setStrokeJoin(Paint.Join.ROUND);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        setColor(color);
    }

    void setColor(int color) {
        maskPaint.setColor(color);
        invalidateSelf();
    }

    void setKind(Kind kind) {
        if (this.kind != kind) {
            this.kind = kind;
            mask = null;
            invalidateSelf();
        }
    }

    @Override
    public void draw(Canvas canvas) {
        int size = Math.min(getBounds().width(), getBounds().height());
        if (size <= 0) return;
        if (mask == null || mask.getWidth() != size) {
            mask = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
            drawShape(new Canvas(mask), size);
        }
        // An alpha-only bitmap is painted with the colour of the paint.
        canvas.drawBitmap(mask, getBounds().left, getBounds().top, maskPaint);
    }

    private void drawShape(Canvas canvas, int size) {
        unit = size / 24f;
        fill.setStrokeWidth(1.4f * unit);
        line.setStrokeWidth(1.9f * unit);
        switch (kind) {
            case HOME:
                polygon(canvas, 4.5f, 11, 12, 4.5f, 19.5f, 11, 19.5f, 19.5f, 14.5f, 19.5f,
                        14.5f, 14, 9.5f, 14, 9.5f, 19.5f, 4.5f, 19.5f);
                break;
            case APPS:
                box(canvas, 4.5f, 4.5f, 10, 10);
                box(canvas, 14, 4.5f, 19.5f, 10);
                box(canvas, 4.5f, 14, 10, 19.5f);
                box(canvas, 14, 14, 19.5f, 19.5f);
                break;
            case SETTINGS:
                segment(canvas, 4, 8, 20, 8);
                segment(canvas, 4, 16, 20, 16);
                dot(canvas, 15, 8, 2.4f);
                dot(canvas, 9, 16, 2.4f);
                break;
            case PLAY:
                polygon(canvas, 8.5f, 5.5f, 18.5f, 12, 8.5f, 18.5f);
                break;
            case PAUSE:
                box(canvas, 7, 6, 9.4f, 18);
                box(canvas, 14.6f, 6, 17, 18);
                break;
            case STOP:
                box(canvas, 7, 7, 17, 17);
                break;
            case PREVIOUS:
                polygon(canvas, 17.5f, 6.5f, 9.5f, 12, 17.5f, 17.5f);
                segment(canvas, 6, 6.5f, 6, 17.5f);
                break;
            case NEXT:
                polygon(canvas, 6.5f, 6.5f, 14.5f, 12, 6.5f, 17.5f);
                segment(canvas, 18, 6.5f, 18, 17.5f);
                break;
            case VOLUME_DOWN:
                drawSpeaker(canvas);
                drawWave(canvas, 4);
                break;
            case VOLUME_UP:
                drawSpeaker(canvas);
                drawWave(canvas, 4);
                drawWave(canvas, 7.8f);
                break;
            case MUTE:
                drawSpeaker(canvas);
                segment(canvas, 15.5f, 9.5f, 20.5f, 14.5f);
                segment(canvas, 20.5f, 9.5f, 15.5f, 14.5f);
                break;
            case NOTE:
                dot(canvas, 7, 17.5f, 2.1f);
                dot(canvas, 16.5f, 15.5f, 2.1f);
                segment(canvas, 9.2f, 17.5f, 9.2f, 7);
                segment(canvas, 18.7f, 15.5f, 18.7f, 5);
                polygon(canvas, 9.2f, 6.6f, 18.7f, 4.6f, 18.7f, 6.6f, 9.2f, 8.6f);
                break;
            case MICROPHONE_OFF:
                rect.set(9.6f * unit, 4 * unit, 14.4f * unit, 13.5f * unit);
                canvas.drawRoundRect(rect, 2.4f * unit, 2.4f * unit, fill);
                arc(canvas, 12, 11, 5.8f, 0, 180);
                segment(canvas, 12, 16.8f, 12, 20);
                // Clears a gap next to the slash so it stands out from the microphone.
                line.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
                segment(canvas, 6.2f, 3.4f, 20.6f, 17.8f);
                line.setXfermode(null);
                segment(canvas, 4.8f, 4.8f, 19.2f, 19.2f);
                break;
            case CAMERA:
                box(canvas, 4, 8, 20, 18.5f);
                box(canvas, 9, 5.8f, 15, 8);
                fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
                dot(canvas, 12, 13.2f, 3);
                fill.setXfermode(null);
                dot(canvas, 12, 13.2f, 1.2f);
                break;
            case MOON:
                dot(canvas, 11.5f, 12.5f, 7);
                fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
                dot(canvas, 15.5f, 9, 5.6f);
                fill.setXfermode(null);
                break;
            case LOCK:
                box(canvas, 6, 11, 18, 19.5f);
                arc(canvas, 12, 9, 3.8f, 180, 180);
                segment(canvas, 8.2f, 9, 8.2f, 11);
                segment(canvas, 15.8f, 9, 15.8f, 11);
                break;
            case KEYBOARD:
                rect.set(3.5f * unit, 6.5f * unit, 20.5f * unit, 17.5f * unit);
                canvas.drawRoundRect(rect, 2 * unit, 2 * unit, line);
                segment(canvas, 7.5f, 10.5f, 7.6f, 10.5f);
                segment(canvas, 12, 10.5f, 12.1f, 10.5f);
                segment(canvas, 16.5f, 10.5f, 16.6f, 10.5f);
                segment(canvas, 8.5f, 14, 15.5f, 14);
                break;
            case BLINDS:
                segment(canvas, 4, 5, 20, 5);
                segment(canvas, 6, 9.2f, 18, 9.2f);
                segment(canvas, 6, 13.4f, 18, 13.4f);
                segment(canvas, 6, 17.6f, 18, 17.6f);
                segment(canvas, 12, 17.6f, 12, 20.5f);
                break;
            case SUN:
                dot(canvas, 12, 12, 3.6f);
                for (int i = 0; i < 8; i++) {
                    float x = (float) Math.cos(i * Math.PI / 4);
                    float y = (float) Math.sin(i * Math.PI / 4);
                    segment(canvas, 12 + 6.8f * x, 12 + 6.8f * y, 12 + 8.6f * x, 12 + 8.6f * y);
                }
                break;
            case EXIT:
                segment(canvas, 4.5f, 4.5f, 4.5f, 19.5f);
                segment(canvas, 4.5f, 4.5f, 11.5f, 4.5f);
                segment(canvas, 4.5f, 19.5f, 11.5f, 19.5f);
                segment(canvas, 9.5f, 12, 19.5f, 12);
                segment(canvas, 16, 8.5f, 19.5f, 12);
                segment(canvas, 16, 15.5f, 19.5f, 12);
                break;
            case BOLT:
                polygon(canvas, 13.5f, 3.5f, 6, 13.2f, 11.2f, 13.2f, 10.3f, 20.5f, 18, 10.5f, 12.7f, 10.5f);
                break;
            case UP:
                segment(canvas, 5.5f, 15, 12, 8.5f);
                segment(canvas, 12, 8.5f, 18.5f, 15);
                break;
            case DOWN:
                segment(canvas, 5.5f, 9, 12, 15.5f);
                segment(canvas, 12, 15.5f, 18.5f, 9);
                break;
        }
    }

    private void drawSpeaker(Canvas canvas) {
        polygon(canvas, 4, 10, 7, 10, 11, 6.5f, 11, 17.5f, 7, 14, 4, 14);
    }

    private void drawWave(Canvas canvas, float radius) {
        arc(canvas, 12, 12, radius, -42, 84);
    }

    private void arc(Canvas canvas, float x, float y, float radius, float start, float sweep) {
        rect.set((x - radius) * unit, (y - radius) * unit, (x + radius) * unit, (y + radius) * unit);
        canvas.drawArc(rect, start, sweep, false, line);
    }

    private void box(Canvas canvas, float left, float top, float right, float bottom) {
        rect.set(left * unit, top * unit, right * unit, bottom * unit);
        canvas.drawRoundRect(rect, 0.8f * unit, 0.8f * unit, fill);
    }

    private void dot(Canvas canvas, float x, float y, float radius) {
        canvas.drawCircle(x * unit, y * unit, radius * unit, fill);
    }

    private void segment(Canvas canvas, float x1, float y1, float x2, float y2) {
        canvas.drawLine(x1 * unit, y1 * unit, x2 * unit, y2 * unit, line);
    }

    private void polygon(Canvas canvas, float... points) {
        path.rewind();
        path.moveTo(points[0] * unit, points[1] * unit);
        for (int i = 2; i < points.length; i += 2) {
            path.lineTo(points[i] * unit, points[i + 1] * unit);
        }
        path.close();
        canvas.drawPath(path, fill);
    }

    @Override
    public void setAlpha(int alpha) {
        maskPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        maskPaint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
