package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.MotionEvent;
import android.view.View;

/** Colours, shapes and touch feedback. Android 4.4 has no Material theme, ripples or elevation. */
final class Style {

    static final int BACKGROUND = 0xFF0B0C11;
    static final int DIALOG = 0xFF1A1C25;
    static final int SURFACE = 0x14FFFFFF;
    static final int SURFACE_PRESSED = 0x30FFFFFF;
    static final int STROKE = 0x17FFFFFF;
    static final int TEXT = 0xFFF4F5FA;
    static final int TEXT_DIM = 0xA6FFFFFF;
    static final int GLYPH_DIM = 0xFFA6A9B8;
    static final int GLYPH_FAINT = 0xFF666A7D;
    static final int ON_ACCENT = 0xFF0B0C11;
    static final int ACCENT = 0xFF8E9BFF;
    static final int NEUTRAL = 0xFF9AA0B5;
    static final int OK = 0xFF4ADE80;
    static final int WAITING = 0xFFFBBF24;
    static final int ERROR = 0xFFF87171;

    static final Typeface THIN = Typeface.create("sans-serif-thin", Typeface.NORMAL);
    static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);

    private Style() {
    }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    static GradientDrawable rounded(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    /** Translucent panel with a hairline border. */
    static GradientDrawable panel(Context context, float radiusDp) {
        GradientDrawable drawable = rounded(SURFACE, dp(context, radiusDp));
        drawable.setStroke(Math.max(1, dp(context, 1)), STROKE);
        return drawable;
    }

    /** Invisible until pressed. */
    static Drawable ghost(Context context, float radiusDp) {
        return pressable(rounded(Color.TRANSPARENT, dp(context, radiusDp)),
                rounded(SURFACE_PRESSED, dp(context, radiusDp)));
    }

    /** Tile washed with the main colour of its icon. */
    static Drawable tile(Context context, int tint) {
        return pressable(tileState(context, tint, 0x46, 0x16), tileState(context, tint, 0x80, 0x40));
    }

    private static GradientDrawable tileState(Context context, int tint, int top, int bottom) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{withAlpha(tint, top), withAlpha(tint, bottom)});
        drawable.setCornerRadius(dp(context, 24));
        drawable.setStroke(Math.max(1, dp(context, 1)), STROKE);
        return drawable;
    }

    static Drawable pressable(Drawable normal, Drawable pressed) {
        StateListDrawable states = new StateListDrawable();
        states.setExitFadeDuration(180);
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, normal);
        return states;
    }

    /** Shrinks the view slightly while it is touched. */
    static void addPressEffect(View view) {
        view.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(180);
            }
            return false; // clicks still work as usual
        });
    }
}
