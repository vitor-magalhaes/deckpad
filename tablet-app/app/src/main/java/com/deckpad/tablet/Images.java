package com.deckpad.tablet;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

/** Bitmap work done once per image, off the UI thread. */
final class Images {

    private static final int BLUR_SIZE = 40;
    private static final int HUES = 12;

    private Images() {
    }

    /** Centre-cropped square with rounded corners. The radius is a fraction of the size. */
    static Bitmap roundedSquare(Bitmap source, float radius) {
        int size = Math.min(source.getWidth(), source.getHeight());
        Bitmap square = Bitmap.createBitmap(source,
                (source.getWidth() - size) / 2, (source.getHeight() - size) / 2, size, size);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        new Canvas(out).drawRoundRect(new RectF(0, 0, size, size), size * radius, size * radius, paint);
        return out;
    }

    /** Tiny blurred copy: stretched over the screen it becomes a smooth wash of colour. */
    static Bitmap blurred(Bitmap source) {
        int n = BLUR_SIZE;
        int[] pixels = smallPixels(source, n);
        for (int pass = 0; pass < 3; pass++) {
            pixels = blurRowsAndTranspose(pixels, n, 5);
            pixels = blurRowsAndTranspose(pixels, n, 5);
        }
        return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888);
    }

    private static int[] blurRowsAndTranspose(int[] in, int n, int radius) {
        int[] out = new int[in.length];
        int count = 2 * radius + 1;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int r = 0;
                int g = 0;
                int b = 0;
                for (int k = -radius; k <= radius; k++) {
                    int c = in[y * n + Math.max(0, Math.min(n - 1, x + k))];
                    r += Color.red(c);
                    g += Color.green(c);
                    b += Color.blue(c);
                }
                out[x * n + y] = Color.rgb(r / count, g / count, b / count);
            }
        }
        return out;
    }

    /** The most present vivid colour, or the fallback for greyscale images. */
    static int mainColor(Bitmap source, int fallback) {
        float[] weight = new float[HUES];
        float[][] sum = new float[HUES][3];
        float[] hsv = new float[3];
        float total = 0;
        for (int c : smallPixels(source, 32)) {
            if (Color.alpha(c) < 128) continue;
            total++;
            Color.colorToHSV(c, hsv);
            float w = hsv[1] * hsv[2];
            if (w < 0.12f) continue;
            int hue = (int) (hsv[0] / 360f * HUES) % HUES;
            weight[hue] += w;
            sum[hue][0] += Color.red(c) * w;
            sum[hue][1] += Color.green(c) * w;
            sum[hue][2] += Color.blue(c) * w;
        }
        int best = 0;
        for (int i = 1; i < HUES; i++) {
            if (weight[i] > weight[best]) best = i;
        }
        if (weight[best] < total * 0.02f || weight[best] == 0) return fallback;
        return Color.rgb((int) (sum[best][0] / weight[best]),
                (int) (sum[best][1] / weight[best]), (int) (sum[best][2] / weight[best]));
    }

    /** Lightens a colour until dark symbols on it, and it on a dark background, are readable. */
    static int readableAccent(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(hsv[1], 0.75f);
        hsv[2] = Math.max(hsv[2], 0.92f);
        int out = Color.HSVToColor(hsv);
        while (brightness(out) < 150 && hsv[1] > 0.05f) {
            hsv[1] -= 0.05f;
            out = Color.HSVToColor(hsv);
        }
        return out;
    }

    private static float brightness(int c) {
        return 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c);
    }

    private static int[] smallPixels(Bitmap source, int size) {
        // Two steps, because a single big reduction skips most of the pixels.
        Bitmap half = Bitmap.createScaledBitmap(source, size * 2, size * 2, true);
        Bitmap small = Bitmap.createScaledBitmap(half, size, size, true);
        int[] pixels = new int[size * size];
        small.getPixels(pixels, 0, size, 0, 0, size, size);
        return pixels;
    }
}
