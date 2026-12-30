package com.deckpad.tablet;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Names and icons of the weather codes of the WMO, as used by Open-Meteo. */
final class Weather {

    enum Kind { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM }

    private static final int SUN = 0xFFFFD970;
    private static final int MOON = 0xFFF3EBCB;
    private static final int CLOUD = 0xFFDDE3EE;
    private static final int CLOUD_DARK = 0xFFA9B1C4;
    private static final int WATER = 0xFF6CB6F5;

    private Weather() {
    }

    static Kind kindOf(int code) {
        if (code == 0) return Kind.CLEAR;
        if (code <= 2) return Kind.PARTLY;
        if (code == 3) return Kind.CLOUDY;
        if (code <= 48) return Kind.FOG;
        if (code <= 57) return Kind.DRIZZLE;
        if (code <= 67) return Kind.RAIN;
        if (code <= 77) return Kind.SNOW;
        if (code <= 82) return Kind.RAIN;
        if (code <= 86) return Kind.SNOW;
        return Kind.STORM;
    }

    static String describe(int code) {
        switch (kindOf(code)) {
            case CLEAR: return "Clear";
            case PARTLY: return "Partly cloudy";
            case CLOUDY: return "Cloudy";
            case FOG: return "Fog";
            case DRIZZLE: return "Drizzle";
            case RAIN: return code >= 80 ? "Showers" : "Rain";
            case SNOW: return "Snow";
            default: return "Thunderstorm";
        }
    }

    /** Fills a square of the given size. */
    static void draw(Canvas canvas, Paint paint, int code, boolean day, float size) {
        Kind kind = kindOf(code);
        canvas.save();
        canvas.scale(size / 48, size / 48);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(3);
        if (kind == Kind.CLEAR) {
            drawSky(canvas, paint, day, 24, 24, 11);
        } else if (kind == Kind.PARTLY) {
            drawSky(canvas, paint, day, 31, 17, 8);
            drawCloud(canvas, paint, CLOUD, 21, 30);
        } else {
            boolean falling = kind != Kind.CLOUDY && kind != Kind.FOG;
            if (kind == Kind.CLOUDY) drawCloud(canvas, paint, CLOUD_DARK, 29, 19);
            drawCloud(canvas, paint, kind == Kind.STORM ? CLOUD_DARK : CLOUD, 23, falling || kind == Kind.FOG ? 21 : 29);
            if (kind == Kind.FOG) {
                paint.setColor(CLOUD_DARK);
                canvas.drawLine(10, 36, 38, 36, paint);
                canvas.drawLine(15, 43, 33, 43, paint);
            } else if (kind == Kind.SNOW) {
                paint.setColor(0xFFFFFFFF);
                canvas.drawCircle(14, 38, 2.4f, paint);
                canvas.drawCircle(24, 43, 2.4f, paint);
                canvas.drawCircle(34, 38, 2.4f, paint);
            } else if (kind == Kind.STORM) {
                paint.setColor(SUN);
                canvas.drawLine(26, 32, 20, 39, paint);
                canvas.drawLine(20, 39, 27, 39, paint);
                canvas.drawLine(27, 39, 21, 46, paint);
            } else if (falling) {
                paint.setColor(WATER);
                canvas.drawLine(16, 36, 13, 42, paint);
                canvas.drawLine(34, 36, 31, 42, paint);
                if (kind == Kind.RAIN) canvas.drawLine(25, 37, 22, 44, paint);
            }
        }
        canvas.restore();
    }

    private static void drawSky(Canvas canvas, Paint paint, boolean day, float x, float y, float radius) {
        paint.setColor(day ? SUN : MOON);
        canvas.drawCircle(x, y, radius, paint);
        if (!day) {
            paint.setColor(0xFFD6CCA6);
            canvas.drawCircle(x - radius * 0.3f, y - radius * 0.25f, radius * 0.2f, paint);
            canvas.drawCircle(x + radius * 0.35f, y + radius * 0.3f, radius * 0.16f, paint);
            return;
        }
        for (int i = 0; i < 8; i++) {
            float dx = (float) Math.cos(i * Math.PI / 4);
            float dy = (float) Math.sin(i * Math.PI / 4);
            canvas.drawLine(x + dx * radius * 1.45f, y + dy * radius * 1.45f,
                    x + dx * radius * 1.8f, y + dy * radius * 1.8f, paint);
        }
    }

    private static void drawCloud(Canvas canvas, Paint paint, int color, float x, float y) {
        paint.setColor(color);
        canvas.drawCircle(x - 9, y + 2, 7, paint);
        canvas.drawCircle(x, y - 4, 10, paint);
        canvas.drawCircle(x + 11, y + 1, 8, paint);
        canvas.drawRect(x - 9, y, x + 11, y + 9, paint);
    }
}
