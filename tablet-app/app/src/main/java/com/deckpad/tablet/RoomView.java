package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A room of the house, with its furniture and a window for each blind. Drawing sizes are in dp. */
final class RoomView extends LinearLayout {

    interface Actions {
        void command(String id, String command);

        void rename(String id);

        void climate(String id, String room);
    }

    private static final int[] WALLS = {0xFF4B4468, 0xFF37546B, 0xFF6A465C, 0xFF3F5A55, 0xFF6B5843, 0xFF4C4F70};
    private static final int[] FABRICS = {0xFF8E7CC3, 0xFF5B9BC8, 0xFFD9839F, 0xFF62A88F, 0xFFD29A5B, 0xFF7F88C9};
    private static final int WOOD = 0xFF9A7250;
    private static final int WOOD_DARK = 0xFF76553B;
    private static final int FLOOR = 12;

    final List<String> devices;
    private final String climate;
    private final String name;
    private final TextView title;
    private AirView air;
    private final String scene;
    private final int wall;
    private final int fabric;
    private final List<Window> windows = new ArrayList<Window>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    private static final class Window {
        WindowView view;
        TextView caption;
        ImageView up;
        ImageView down;
        String state = "none";
    }

    RoomView(Context context, String name, String scene, String climate, int index, List<String> devices,
            final Actions actions) {
        super(context);
        this.devices = devices;
        this.scene = scene;
        this.climate = climate;
        this.name = name;
        wall = WALLS[index % WALLS.length];
        fabric = FABRICS[index % FABRICS.length];
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        setPadding(dp(12), dp(6), dp(10), 0);

        LinearLayout top = new LinearLayout(context);
        title = text(16, Style.TEXT, Typeface.DEFAULT_BOLD);
        title.setText(name);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, dp(6), 0, 0);
        top.addView(title, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!climate.isEmpty()) {
            air = new AirView(context);
            air.setOnClickListener(v -> actions.climate(climate, name));
            top.addView(air, new LayoutParams(dp(AirView.WIDTH), dp(AirView.HEIGHT)));
        }
        addView(top, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(AirView.HEIGHT)));
        LinearLayout row = new LinearLayout(context);
        for (String id : devices) {
            row.addView(buildWindow(id, actions), new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        LayoutParams params = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(3);
        addView(row, params);
    }

    private LinearLayout buildWindow(final String id, final Actions actions) {
        final Window window = new Window();
        windows.add(window);
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);

        LinearLayout line = new LinearLayout(getContext());
        window.view = new WindowView(getContext());
        window.view.setOnLongClickListener(v -> {
            actions.rename(id);
            return true;
        });
        line.addView(window.view, new LayoutParams(dp(112), dp(96)));
        LinearLayout buttons = new LinearLayout(getContext());
        buttons.setOrientation(VERTICAL);
        window.up = addButton(buttons, "Open");
        window.down = addButton(buttons, "Close");
        // While a blind moves, both buttons stop it.
        window.up.setOnClickListener(v -> actions.command(id, HousePage.isMoving(window.state) ? "stop" : "open"));
        window.down.setOnClickListener(v -> actions.command(id, HousePage.isMoving(window.state) ? "stop" : "close"));
        LayoutParams buttonsParams = new LayoutParams(dp(58), dp(96));
        buttonsParams.leftMargin = dp(10);
        line.addView(buttons, buttonsParams);
        cell.addView(line, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        window.caption = text(13, 0xD9FFFFFF, Typeface.DEFAULT);
        window.caption.setSingleLine(true);
        window.caption.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams captionParams = new LayoutParams(dp(180), ViewGroup.LayoutParams.WRAP_CONTENT);
        captionParams.topMargin = dp(5);
        cell.addView(window.caption, captionParams);
        return cell;
    }

    private ImageView addButton(LinearLayout column, String description) {
        ImageView button = new ImageView(getContext());
        button.setScaleType(ImageView.ScaleType.FIT_XY);
        button.setPadding(dp(16), dp(9), dp(16), dp(10));
        button.setContentDescription(description);
        button.setBackground(Style.pressable(Style.rounded(0x4D0B0C11, dp(14)), Style.rounded(0x66FFFFFF, dp(14))));
        Style.addPressEffect(button);
        LayoutParams params = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        params.topMargin = column.getChildCount() == 0 ? 0 : dp(6);
        column.addView(button, params);
        return button;
    }

    /** Null when the PC is gone. */
    void show(Map<String, JSONObject> byId) {
        for (int i = 0; i < devices.size(); i++) {
            Window window = windows.get(i);
            JSONObject cover = byId == null ? null : byId.get(devices.get(i));
            String state = cover == null ? "" : cover.optString("state");
            int position = cover == null ? -1 : cover.optInt("position", -1);
            window.view.show(state, position);
            String text = state.isEmpty() ? "Not available" : HousePage.describe(state, position);
            boolean named = devices.size() > 1 && cover != null;
            window.caption.setText(named ? cover.optString("name") + "  \u00b7  " + text : text);
            if (!state.equals(window.state)) {
                window.state = state;
                boolean moving = HousePage.isMoving(state);
                int color = moving ? Style.WAITING : Style.TEXT;
                window.up.setImageDrawable(new Glyph(moving ? Glyph.Kind.STOP : Glyph.Kind.UP, color));
                window.down.setImageDrawable(new Glyph(moving ? Glyph.Kind.STOP : Glyph.Kind.DOWN, color));
                window.caption.setTextColor(moving ? Style.WAITING : 0xD9FFFFFF);
                window.up.setAlpha(state.isEmpty() ? 0.35f : 1f);
                window.down.setAlpha(state.isEmpty() ? 0.35f : 1f);
            }
        }
    }

    /** Null when the PC is gone. */
    void showClimate(Map<String, JSONObject> units) {
        if (air == null) {
            return;
        }
        JSONObject unit = units == null ? null : units.get(climate);
        air.show(unit);
        boolean known = AirView.isAvailable(unit) && unit.has("temperature");
        title.setText(known ? name + "  " + unit.optInt("temperature") + "\u00b0" : name);
    }

    // ---- Drawing ----

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float w = getWidth() / density;
        float h = getHeight() / density;
        float floor = h - FLOOR;
        canvas.save();
        canvas.scale(density, density);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(0, 0, 0, h, wall, darker(wall), Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        rect(canvas, 0x30FFFFFF, 0, floor - 4, w, floor, 0);
        rect(canvas, WOOD_DARK, 0, floor, w, h, 0);
        paint.setColor(0x30000000);
        paint.setStrokeWidth(1);
        for (float x = 24; x < w; x += 46) {
            canvas.drawLine(x, floor, x - 8, h, paint);
        }
        if ("bedroom".equals(scene)) {
            drawBedroom(canvas, w, floor);
        } else if ("studio".equals(scene)) {
            drawStudio(canvas, w, floor);
        } else if ("kitchen".equals(scene)) {
            drawKitchen(canvas, w, floor);
        } else if ("living".equals(scene)) {
            drawLiving(canvas, w, floor);
        }
        // Inner walls and ceiling
        rect(canvas, 0xFFD9CDBB, 0, 0, w, 3, 0);
        rect(canvas, 0xFFD9CDBB, 0, 0, 2, h, 0);
        rect(canvas, 0xFFD9CDBB, w - 2, 0, w, h, 0);
        canvas.restore();
    }

    private void drawBedroom(Canvas canvas, float w, float floor) {
        float left = w / 2 - 78;
        rect(canvas, WOOD, left, floor - 42, left + 8, floor, 3);
        rect(canvas, WOOD, left + 4, floor - 14, left + 122, floor - 6, 2);
        rect(canvas, WOOD_DARK, left + 114, floor - 20, left + 121, floor, 2);
        rect(canvas, 0xFFEDE8DF, left + 8, floor - 24, left + 116, floor - 13, 4);
        rect(canvas, 0xFFFFFFFF, left + 11, floor - 33, left + 38, floor - 22, 5);
        rect(canvas, fabric, left + 42, floor - 29, left + 117, floor - 12, 6);
        rect(canvas, 0x40FFFFFF, left + 42, floor - 29, left + 52, floor - 12, 4);
        float table = left + 130;
        rect(canvas, WOOD, table, floor - 20, table + 26, floor, 2);
        rect(canvas, WOOD_DARK, table + 3, floor - 12, table + 23, floor - 10, 0);
        drawLamp(canvas, table + 13, floor - 20, 18);
    }

    private void drawStudio(Canvas canvas, float w, float floor) {
        float left = w / 2 - 70;
        rect(canvas, WOOD, left, floor - 24, left + 140, floor - 19, 2);
        rect(canvas, WOOD_DARK, left + 6, floor - 19, left + 11, floor, 0);
        rect(canvas, WOOD_DARK, left + 129, floor - 19, left + 134, floor, 0);
        rect(canvas, 0xFF15171F, left + 34, floor - 49, left + 80, floor - 27, 3);
        rect(canvas, Style.ACCENT, left + 37, floor - 46, left + 77, floor - 30, 1);
        rect(canvas, 0x60FFFFFF, left + 41, floor - 42, left + 62, floor - 40, 0);
        rect(canvas, 0x60FFFFFF, left + 41, floor - 37, left + 70, floor - 35, 0);
        rect(canvas, 0xFF15171F, left + 54, floor - 27, left + 60, floor - 24, 0);
        rect(canvas, 0xFF20232E, left + 88, floor - 42, left + 98, floor - 24, 2);
        rect(canvas, 0xFF20232E, left + 16, floor - 42, left + 26, floor - 24, 2);
        paint.setColor(0xFF6B7083);
        canvas.drawCircle(left + 93, floor - 31, 3.5f, paint);
        canvas.drawCircle(left + 21, floor - 31, 3.5f, paint);
        rect(canvas, fabric, left + 48, floor - 20, left + 72, floor - 9, 4);
        rect(canvas, 0xFF15171F, left + 58, floor - 9, left + 62, floor - 2, 0);
        rect(canvas, 0xFF15171F, left + 48, floor - 3, left + 72, floor, 1);
        drawPlant(canvas, left + 118, floor - 24, 0.6f);
    }

    private void drawKitchen(Canvas canvas, float w, float floor) {
        float left = 22;
        float right = w - 74;
        rect(canvas, 0xFFE6E0D4, left, floor - 34, right, floor, 2);
        rect(canvas, 0xFF4A4E5C, left - 3, floor - 38, right + 3, floor - 33, 2);
        paint.setColor(0x40000000);
        for (float x = left + 44; x < right - 10; x += 44) {
            canvas.drawLine(x, floor - 33, x, floor, paint);
            rect(canvas, 0xFF8B8578, x - 14, floor - 27, x - 5, floor - 25, 1);
        }
        // Oven, with a pan on top
        rect(canvas, 0xFF2A2D38, left + 90, floor - 32, left + 130, floor - 2, 2);
        rect(canvas, 0xFFE9A04F, left + 95, floor - 22, left + 125, floor - 7, 2);
        rect(canvas, 0xFFB9574A, left + 98, floor - 48, left + 122, floor - 38, 3);
        rect(canvas, 0xFFB9574A, left + 120, floor - 46, left + 133, floor - 43, 1);
        // Tap, fruit and fridge
        rect(canvas, 0xFFC9CDD8, left + 200, floor - 50, left + 203, floor - 38, 0);
        rect(canvas, 0xFFC9CDD8, left + 200, floor - 51, left + 213, floor - 48, 1);
        paint.setColor(0xFFE2574C);
        canvas.drawCircle(left + 262, floor - 43, 5, paint);
        paint.setColor(0xFFF0A63C);
        canvas.drawCircle(left + 272, floor - 43, 5, paint);
        paint.setColor(0xFF7FB861);
        canvas.drawCircle(left + 267, floor - 49, 5, paint);
        rect(canvas, 0xFFCBD0DA, w - 62, floor - 54, w - 22, floor, 4);
        rect(canvas, 0xFF8F95A3, w - 62, floor - 36, w - 22, floor - 34.5f, 0);
        rect(canvas, 0xFF8F95A3, w - 57, floor - 49, w - 54, floor - 39, 1);
        rect(canvas, 0xFF8F95A3, w - 57, floor - 31, w - 54, floor - 16, 1);
    }

    private void drawLiving(Canvas canvas, float w, float floor) {
        drawPlant(canvas, 26, floor, 1f);
        // Sofa
        float sofa = 50;
        rect(canvas, fabric, sofa + 6, floor - 38, sofa + 114, floor - 10, 8);
        rect(canvas, 0x30000000, sofa + 59, floor - 36, sofa + 61, floor - 12, 0);
        rect(canvas, darker(fabric), sofa + 6, floor - 18, sofa + 114, floor - 5, 4);
        rect(canvas, fabric, sofa, floor - 27, sofa + 14, floor - 4, 6);
        rect(canvas, fabric, sofa + 106, floor - 27, sofa + 120, floor - 4, 6);
        rect(canvas, 0xFFF0C36A, sofa + 20, floor - 32, sofa + 36, floor - 17, 4);
        // Floor lamp
        rect(canvas, 0xFF2A2D38, sofa + 141, floor - 40, sofa + 143, floor, 0);
        rect(canvas, 0xFF2A2D38, sofa + 133, floor - 2, sofa + 151, floor, 1);
        drawLamp(canvas, sofa + 142, floor - 34, 20);
        // Dining table with two chairs and a vase
        float table = w * 0.75f;
        rect(canvas, WOOD, table - 62, floor - 31, table + 62, floor - 26, 2);
        rect(canvas, WOOD_DARK, table - 50, floor - 26, table - 45, floor, 0);
        rect(canvas, WOOD_DARK, table + 45, floor - 26, table + 50, floor, 0);
        for (int side = -1; side <= 1; side += 2) {
            float back = table + side * 84;
            float front = table + side * 60;
            rect(canvas, WOOD_DARK, Math.min(back, back - side * 4), floor - 46, Math.max(back, back - side * 4), floor, 1);
            rect(canvas, WOOD, Math.min(back, front), floor - 19, Math.max(back, front), floor - 15, 1);
            rect(canvas, WOOD_DARK, Math.min(front, front + side * 4), floor - 15, Math.max(front, front + side * 4), floor, 0);
        }
        drawPlant(canvas, table, floor - 31, 0.6f);
    }

    /** The shade starts at the given height above the base. */
    private void drawLamp(Canvas canvas, float x, float base, float height) {
        if (HouseView.isNight()) {
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new RadialGradient(x, base - height, 42, 0x66FFD98A, 0x00FFD98A, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, base - height, 42, paint);
            paint.setShader(null);
        }
        rect(canvas, 0xFF2A2D38, x - 1, base - height, x + 1, base, 0);
        rect(canvas, 0xFFFFD98A, x - 9, base - height - 3, x + 9, base - height + 9, 4);
    }

    private void drawPlant(Canvas canvas, float x, float base, float size) {
        paint.setColor(0xFF4F9E63);
        canvas.drawCircle(x - 7 * size, base - 24 * size, 8 * size, paint);
        canvas.drawCircle(x + 7 * size, base - 25 * size, 8 * size, paint);
        paint.setColor(0xFF66B87A);
        canvas.drawCircle(x, base - 34 * size, 9 * size, paint);
        rect(canvas, 0xFFC9785A, x - 9 * size, base - 17 * size, x + 9 * size, base, 3 * size);
    }

    private void rect(Canvas canvas, int color, float left, float top, float right, float bottom, float radius) {
        paint.setColor(color);
        box.set(left, top, right, bottom);
        canvas.drawRoundRect(box, radius, radius, paint);
    }

    private static int darker(int color) {
        return 0xFF000000 | (color >> 16 & 0xFF) * 7 / 10 << 16 | (color >> 8 & 0xFF) * 7 / 10 << 8 | (color & 0xFF) * 7 / 10;
    }

    private TextView text(float size, int color, Typeface typeface) {
        TextView view = new TextView(getContext());
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(typeface);
        view.setIncludeFontPadding(false);
        return view;
    }

    private int dp(float value) {
        return Style.dp(getContext(), value);
    }
}
