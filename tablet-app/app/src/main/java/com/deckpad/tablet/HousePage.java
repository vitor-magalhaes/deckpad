package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The house drawn by rooms, buttons for all of it, and a card for each blind that is in no room. */
final class HousePage extends ScrollView {

    interface Sender {
        void send(JSONObject message);
    }

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int PADDING_DP = 24;
    private static final int MARGIN_DP = 8;
    private static final int CARD_MIN_WIDTH_DP = 250;
    private static final int CARD_HEIGHT_DP = 170;
    private static final int ROOM_HEIGHT_DP = 228;
    private static final int SCENES_HEIGHT_DP = 80;
    private static final int ARMED_MS = 3000;

    private final Sender sender;
    private final int columns;
    private LinearLayout scenes;
    private final LinearLayout grid;
    private final Map<String, Card> cards = new LinkedHashMap<String, Card>();
    private final HouseView house;
    private final List<RoomView> rooms = new ArrayList<RoomView>();
    private String floorPlan = "";
    private Map<String, JSONObject> units = new LinkedHashMap<String, JSONObject>();
    private ClimateDialog climateDialog;
    private Map<String, JSONObject> lastCovers = new LinkedHashMap<String, JSONObject>();

    private static final class Card {
        TextView name;
        TextView state;
        View controls;
        Glyph up;
        Glyph down;
    }

    HousePage(Context context, int widthDp, Sender sender) {
        super(context);
        this.sender = sender;
        columns = Math.max(1, (widthDp - 2 * PADDING_DP + 2 * MARGIN_DP) / (CARD_MIN_WIDTH_DP + 2 * MARGIN_DP));
        setVerticalScrollBarEnabled(false);
        setFillViewport(true);

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP));

        house = new HouseView(context);
        house.setVisibility(GONE);
        LinearLayout.LayoutParams houseParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        houseParams.setMargins(dp(MARGIN_DP), 0, dp(MARGIN_DP), dp(MARGIN_DP));
        content.addView(house, houseParams);

        content.addView(buildScenes(), new LinearLayout.LayoutParams(MATCH, dp(SCENES_HEIGHT_DP)));

        grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        content.addView(grid, new LinearLayout.LayoutParams(MATCH, WRAP));
        addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
    }

    /** Returns false when there is nothing to show. */
    boolean update(JSONObject msg) throws JSONException {
        JSONArray covers = msg.getJSONArray("covers");
        List<String> ids = idsOf(covers);
        Map<String, JSONObject> byId = new LinkedHashMap<String, JSONObject>();
        for (int i = 0; i < covers.length(); i++) {
            byId.put(ids.get(i), covers.getJSONObject(i));
        }
        lastCovers = byId;
        JSONArray floors = msg.optJSONArray("floors");
        String plan = floors == null ? "" : floors.toString();
        if (!plan.equals(floorPlan)) {
            buildHouse(floors);
            floorPlan = plan;
        }
        house.refresh();
        List<String> others = new ArrayList<String>(ids);
        for (RoomView room : rooms) {
            others.removeAll(room.devices);
            room.show(byId);
            room.showClimate(units);
        }
        // Cards are kept between updates, so a finger on a button is not interrupted.
        if (!others.equals(new ArrayList<String>(cards.keySet()))) {
            buildCards(others);
        }
        for (Map.Entry<String, Card> entry : cards.entrySet()) {
            showCover(entry.getValue(), byId.get(entry.getKey()));
        }
        scenes.setVisibility(ids.isEmpty() ? GONE : VISIBLE);
        return !ids.isEmpty();
    }

    private static List<String> idsOf(JSONArray devices) throws JSONException {
        List<String> ids = new ArrayList<String>();
        for (int i = 0; i < devices.length(); i++) {
            ids.add(devices.getJSONObject(i).getString("id"));
        }
        return ids;
    }

    /** The values on screen are old once the PC is gone. */
    void setOffline() {
        house.setWeather(null);
        for (Card card : cards.values()) {
            showCover(card, null);
        }
        for (RoomView room : rooms) {
            room.show(null);
            room.showClimate(null);
        }
        units.clear();
        if (climateDialog != null) climateDialog.update(null);
    }

    String nameOf(String id) {
        if (units.containsKey(id)) return units.get(id).optString("name");
        JSONObject cover = lastCovers.get(id);
        return cover != null ? cover.optString("name") : null;
    }

    private void buildHouse(JSONArray floors) throws JSONException {
        house.removeAllViews();
        rooms.clear();
        house.setVisibility(floors == null ? GONE : VISIBLE);
        if (floors == null) {
            return;
        }
        RoomView.Actions actions = new RoomView.Actions() {
            @Override
            public void command(String id, String command) {
                sendCommand(id, command);
            }

            @Override
            public void rename(String id) {
                String name = nameOf(id);
                if (name != null) RenameDialog.show(getContext(), sender, id, name);
            }

            @Override
            public void climate(String id, String room) {
                showClimate(id, room);
            }
        };
        for (int f = 0; f < floors.length(); f++) {
            JSONArray floor = floors.getJSONArray(f);
            LinearLayout row = new LinearLayout(getContext());
            for (int r = 0; r < floor.length(); r++) {
                JSONObject data = floor.getJSONObject(r);
                JSONArray devices = data.getJSONArray("devices");
                List<String> ids = new ArrayList<String>();
                for (int i = 0; i < devices.length(); i++) {
                    ids.add(devices.getString(i));
                }
                RoomView room = new RoomView(getContext(), data.getString("name"), data.optString("scene"),
                        data.isNull("climate") ? "" : data.optString("climate"),
                        rooms.size(), ids, actions);
                rooms.add(room);
                // Each window needs the same space.
                row.addView(room, new LinearLayout.LayoutParams(0, MATCH, Math.max(1, ids.size())));
            }
            house.addView(row, new LinearLayout.LayoutParams(MATCH, dp(ROOM_HEIGHT_DP)));
        }
    }

    // ---- The whole house ----

    private View buildScenes() {
        scenes = new LinearLayout(getContext());
        scenes.setVisibility(GONE);
        addScene("morning", "Good morning", Glyph.Kind.SUN);
        addScene("night", "Good night", Glyph.Kind.MOON);
        addScene("leave", "Leave home", Glyph.Kind.EXIT);
        return scenes;
    }

    /** These move many things at once, so they need a second tap. */
    private void addScene(final String id, final String name, Glyph.Kind kind) {
        final Glyph glyph = new Glyph(kind, Style.TEXT);
        ImageView symbol = new ImageView(getContext());
        symbol.setScaleType(ImageView.ScaleType.FIT_XY);
        symbol.setImageDrawable(glyph);
        final TextView label = text(17, Style.TEXT, Typeface.DEFAULT_BOLD);
        label.setText(name);

        final LinearLayout button = new LinearLayout(getContext());
        button.setGravity(Gravity.CENTER);
        button.setBackground(Style.pressable(Style.panel(getContext(), 24), Style.rounded(Style.SURFACE_PRESSED, dp(24))));
        button.addView(symbol, new LinearLayout.LayoutParams(dp(28), dp(28)));
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        labelParams.leftMargin = dp(12);
        button.addView(label, labelParams);
        Style.addPressEffect(button);
        final Runnable disarm = () -> {
            button.setTag(null);
            label.setText(name);
            label.setTextColor(Style.TEXT);
            glyph.setColor(Style.TEXT);
        };
        button.setOnClickListener(v -> {
            button.removeCallbacks(disarm);
            if (button.getTag() == null) {
                button.setTag(Boolean.TRUE);
                label.setText("Tap again");
                label.setTextColor(Style.WAITING);
                glyph.setColor(Style.WAITING);
                button.postDelayed(disarm, ARMED_MS);
                return;
            }
            disarm.run();
            try {
                sender.send(new JSONObject().put("type", "scene").put("id", id));
            } catch (JSONException e) {
                // Cannot happen with plain text.
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, MATCH, 1f);
        params.setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP));
        scenes.addView(button, params);
    }

    static String sceneResult(JSONObject msg) {
        JSONArray failed = msg.optJSONArray("failed");
        if (failed != null && failed.length() > 0) {
            StringBuilder names = new StringBuilder("Did not answer: ");
            for (int i = 0; i < failed.length(); i++) {
                names.append(i == 0 ? "" : ", ").append(failed.optString(i));
            }
            return names.toString();
        }
        String id = msg.optString("id");
        return "morning".equals(id) ? "Good morning: opening the blinds"
                : "night".equals(id) ? "Good night: closing the blinds"
                : "Closing the blinds, air conditioners off";
    }

    void updateWeather(JSONObject msg) {
        house.setWeather(msg);
    }

    void setWeatherListener(OnClickListener listener) {
        house.setOnClickListener(listener);
    }

    void updateClimate(JSONObject msg) throws JSONException {
        JSONArray list = msg.getJSONArray("units");
        units.clear();
        for (int i = 0; i < list.length(); i++) {
            units.put(list.getJSONObject(i).getString("id"), list.getJSONObject(i));
        }
        for (RoomView room : rooms) {
            room.showClimate(units);
        }
        if (climateDialog != null) climateDialog.update(units.get(climateDialog.id));
    }

    /** Shows the real values again when an air conditioner refused a command. */
    void commandFailed(String id) {
        if (climateDialog != null && climateDialog.id.equals(id)) {
            climateDialog.failed();
            climateDialog.update(units.get(id));
        }
    }

    private void showClimate(final String id, String room) {
        JSONObject unit = units.get(id);
        if (!AirView.isAvailable(unit) || climateDialog != null && climateDialog.isShowing()) {
            return;
        }
        climateDialog = new ClimateDialog(getContext(), room, unit, (command, value) -> {
            try {
                sender.send(new JSONObject().put("type", "climate").put("id", id).put("command", command)
                        .put("value", value));
            } catch (JSONException e) {
                // Cannot happen with plain text.
            }
        });
        climateDialog.show();
    }

    private void showCover(Card card, JSONObject cover) {
        boolean online = cover != null && cover.has("state");
        String state = online ? cover.optString("state") : "";
        if (cover != null) {
            card.name.setText(cover.optString("name"));
        }
        card.state.setText(online ? describe(state, cover.optInt("position", -1)) : "Not available");
        card.up.setColor("opening".equals(state) ? Style.WAITING : Style.TEXT);
        card.down.setColor("closing".equals(state) ? Style.WAITING : Style.TEXT);
        card.controls.setAlpha(online ? 1f : 0.35f);
    }

    static boolean isMoving(String state) {
        return "opening".equals(state) || "closing".equals(state) || "calibrating".equals(state);
    }

    static String describe(String state, int position) {
        if ("opening".equals(state)) return "Opening...";
        if ("closing".equals(state)) return "Closing...";
        if ("calibrating".equals(state)) return "Calibrating...";
        if (position > 0 && position < 100) return "Partly open";
        if (position == 100 || "open".equals(state)) return "Open";
        if (position == 0 || "closed".equals(state)) return "Closed";
        return "Stopped";
    }

    private void buildCards(List<String> ids) {
        grid.removeAllViews();
        cards.clear();
        LinearLayout row = null;
        int cells = (ids.size() + columns - 1) / columns * columns;
        for (int i = 0; i < cells; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(getContext());
                grid.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            // Empty views fill the last row so every card keeps the same size.
            View view = i < ids.size() ? buildCard(ids.get(i)) : new View(getContext());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(CARD_HEIGHT_DP), 1f);
            params.setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP));
            row.addView(view, params);
        }
    }

    private View buildCard(final String id) {
        final Card card = new Card();
        cards.put(id, card);

        LinearLayout view = new LinearLayout(getContext());
        view.setOrientation(LinearLayout.VERTICAL);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(16), dp(12), dp(16), dp(12));
        view.setBackground(Style.panel(getContext(), 28));
        view.setOnLongClickListener(v -> {
            RenameDialog.show(getContext(), sender, id, card.name.getText().toString());
            return true;
        });

        card.name = text(19, Style.TEXT, Typeface.DEFAULT_BOLD);
        card.name.setGravity(Gravity.CENTER);
        card.name.setSingleLine(true);
        card.name.setEllipsize(TextUtils.TruncateAt.END);
        view.addView(card.name, new LinearLayout.LayoutParams(MATCH, WRAP));

        card.state = text(15, Style.TEXT_DIM, Typeface.DEFAULT);
        LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        stateParams.topMargin = dp(6);
        view.addView(card.state, stateParams);

        card.up = new Glyph(Glyph.Kind.UP, Style.TEXT);
        card.down = new Glyph(Glyph.Kind.DOWN, Style.TEXT);
        LinearLayout controls = new LinearLayout(getContext());
        addControl(controls, card.up, "Open", id, "open");
        addControl(controls, new Glyph(Glyph.Kind.STOP, Style.TEXT), "Stop", id, "stop");
        addControl(controls, card.down, "Close", id, "close");
        card.controls = controls;
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        controlsParams.topMargin = dp(14);
        view.addView(controls, controlsParams);

        return view;
    }

    private void addControl(LinearLayout row, Glyph glyph, String description, String id, String command) {
        ImageView button = new ImageView(getContext());
        button.setScaleType(ImageView.ScaleType.FIT_XY);
        button.setPadding(dp(17), dp(15), dp(17), dp(15));
        button.setImageDrawable(glyph);
        button.setContentDescription(description);
        GradientDrawable pressed = Style.rounded(Style.SURFACE_PRESSED, dp(22));
        button.setBackground(Style.pressable(Style.panel(getContext(), 22), pressed));
        Style.addPressEffect(button);
        button.setOnClickListener(v -> sendCommand(id, command));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(64), dp(60));
        params.leftMargin = row.getChildCount() == 0 ? 0 : dp(10);
        row.addView(button, params);
    }

    private void sendCommand(String id, String command) {
        try {
            sender.send(new JSONObject().put("type", "blind").put("id", id).put("command", command));
        } catch (JSONException e) {
            // Cannot happen with plain text and numbers.
        }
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
