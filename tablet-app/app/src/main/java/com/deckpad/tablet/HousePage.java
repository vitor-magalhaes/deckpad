package com.deckpad.tablet;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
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
import java.util.Locale;
import java.util.Map;

/** The house drawn by rooms, its energy meters, and a card for each blind that is in no room. */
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
    private static final int MAX_NAME = 30; // same limit as the agent

    private final Sender sender;
    private final int columns;
    private final LinearLayout meterRow;
    private final Map<String, Meter> meters = new LinkedHashMap<String, Meter>();
    private final LinearLayout bill;
    private final TextView billTitle;
    private final Meter[] billValues = new Meter[4];
    private final LinearLayout grid;
    private final Map<String, Card> cards = new LinkedHashMap<String, Card>();
    private final HouseView house;
    private final List<RoomView> rooms = new ArrayList<RoomView>();
    private String floorPlan = "";
    private Map<String, JSONObject> units = new LinkedHashMap<String, JSONObject>();
    private ClimateDialog climateDialog;
    private Map<String, JSONObject> lastCovers = new LinkedHashMap<String, JSONObject>();

    private static final class Meter {
        TextView name;
        TextView value;
        TextView text;
    }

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

        meterRow = new LinearLayout(context);
        content.addView(meterRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        bill = new LinearLayout(context);
        bill.setOrientation(LinearLayout.VERTICAL);
        bill.setPadding(dp(24), dp(20), dp(24), dp(20));
        bill.setBackground(Style.panel(context, 28));
        bill.setVisibility(GONE);
        billTitle = text(16, Style.TEXT_DIM, Typeface.DEFAULT_BOLD);
        bill.addView(billTitle, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout values = new LinearLayout(context);
        for (int i = 0; i < billValues.length; i++) {
            values.addView(buildBillValue(i), new LinearLayout.LayoutParams(0, WRAP, 1f));
        }
        LinearLayout.LayoutParams valuesParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        valuesParams.topMargin = dp(16);
        bill.addView(values, valuesParams);
        LinearLayout.LayoutParams billParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        billParams.setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP));
        content.addView(bill, billParams);

        grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        content.addView(grid, new LinearLayout.LayoutParams(MATCH, WRAP));
        addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
    }

    /** Returns false when there is nothing to show. */
    boolean update(JSONObject msg) throws JSONException {
        JSONArray energy = msg.getJSONArray("energy");
        List<String> meterIds = idsOf(energy);
        if (!meterIds.equals(new ArrayList<String>(meters.keySet()))) {
            buildMeters(meterIds);
        }
        for (int i = 0; i < energy.length(); i++) {
            showMeter(meters.get(meterIds.get(i)), energy.getJSONObject(i));
        }

        showBill(msg.optJSONObject("bill"));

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
        return !meterIds.isEmpty() || !ids.isEmpty();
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
        for (Meter meter : meters.values()) {
            showMeter(meter, null);
        }
        bill.setAlpha(0.35f);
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
        Meter meter = meters.get(id);
        return cover != null ? cover.optString("name") : meter != null ? meter.name.getText().toString() : null;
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
                if (name != null) showRename(id, name);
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

    private void buildMeters(List<String> ids) {
        meterRow.removeAllViews();
        meters.clear();
        for (final String id : ids) {
            final Meter meter = new Meter();
            meters.put(id, meter);
            meter.name = text(16, Style.TEXT_DIM, Typeface.DEFAULT_BOLD);
            meter.name.setSingleLine(true);
            meter.name.setEllipsize(TextUtils.TruncateAt.END);
            meter.value = text(44, Style.TEXT, Style.LIGHT);
            meter.value.setSingleLine(true);
            meter.text = text(15, Style.TEXT_DIM, Typeface.DEFAULT);

            LinearLayout view = new LinearLayout(getContext());
            view.setOrientation(LinearLayout.VERTICAL);
            view.setPadding(dp(24), dp(20), dp(24), dp(20));
            view.setBackground(Style.panel(getContext(), 28));
            view.setOnLongClickListener(v -> {
                showRename(id, meter.name.getText().toString());
                return true;
            });
            view.addView(meter.name, new LinearLayout.LayoutParams(MATCH, WRAP));
            LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(WRAP, WRAP);
            valueParams.setMargins(0, dp(10), 0, dp(8));
            view.addView(meter.value, valueParams);
            view.addView(meter.text, new LinearLayout.LayoutParams(MATCH, WRAP));

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP, 1f);
            params.setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP));
            meterRow.addView(view, params);
        }
    }

    private void showMeter(Meter meter, JSONObject energy) {
        if (energy != null) {
            meter.name.setText(energy.optString("name"));
        }
        if (energy == null || !energy.has("power")) {
            meter.value.setText("--");
            meter.value.setTextColor(Style.TEXT_DIM);
            meter.text.setText("Not available");
            return;
        }
        int watts = energy.optInt("power");
        meter.value.setText(formatPower(watts));
        meter.value.setTextColor(watts < 0 ? Style.OK : Style.TEXT);
        meter.text.setText(watts < 0 ? "Producing" : watts > 0 ? "Consuming" : "In balance");
    }

    private View buildBillValue(int index) {
        Meter value = new Meter();
        billValues[index] = value;
        value.name = text(15, Style.TEXT_DIM, Typeface.DEFAULT);
        value.name.setText(new String[]{"Today", "So far", "Forecast", "Average per day"}[index]);
        value.value = text(32, index == 2 ? Style.ACCENT : Style.TEXT, Style.LIGHT);
        value.value.setSingleLine(true);
        value.text = text(14, Style.TEXT_DIM, Typeface.DEFAULT);
        LinearLayout view = new LinearLayout(getContext());
        view.setOrientation(LinearLayout.VERTICAL);
        view.addView(value.name);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, WRAP);
        params.setMargins(0, dp(6), 0, dp(6));
        view.addView(value.value, params);
        view.addView(value.text);
        return view;
    }

    private void showBill(JSONObject data) {
        bill.setVisibility(data == null ? GONE : VISIBLE);
        if (data == null) {
            return;
        }
        bill.setAlpha(1f);
        billTitle.setText("Estimated bill  \u00b7  " + formatDate(data.optString("from")) + " to "
                + formatDate(data.optString("to")) + "  \u00b7  " + data.optString("plan"));
        String[] keys = {"today", "period", "forecast", "average"};
        for (int i = 0; i < keys.length; i++) {
            boolean known = data.has(keys[i] + "Cost");
            billValues[i].value.setText(known ? formatEuros(data.optDouble(keys[i] + "Cost")) : "--");
            String kwh = String.format(Locale.ROOT, "%.1f kWh", data.optDouble(keys[i] + "Kwh"));
            if (i == 3 && data.has("kwhCost")) {
                kwh += String.format(Locale.ROOT, "  \u00b7  \u20ac%.3f/kWh", data.optDouble("kwhCost"));
            }
            billValues[i].text.setText(known ? kwh : "After 3 days");
        }
    }

    static String formatEuros(double value) {
        return String.format(Locale.ROOT, "\u20ac%.2f", value);
    }

    /** "2026-12-29" as "29 Dec". */
    static String formatDate(String date) {
        String[] months = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        if (!date.matches("\\d{4}-(0[1-9]|1[0-2])-\\d{2}")) {
            return date;
        }
        return Integer.parseInt(date.substring(8)) + " " + months[Integer.parseInt(date.substring(5, 7)) - 1];
    }

    static String formatPower(int watts) {
        return Math.abs(watts) < 1000 ? watts + " W" : String.format(Locale.ROOT, "%.2f kW", watts / 1000f);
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
            showRename(id, card.name.getText().toString());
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

    // Shellys often have no name of their own, so a long press on a card gives it one.
    private void showRename(final String id, String current) {
        final Dialog dialog = new Dialog(getContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout form = new LinearLayout(getContext());
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(28), dp(28), dp(28), dp(24));
        form.setBackground(Style.rounded(Style.DIALOG, dp(28)));
        TextView title = text(24, Style.TEXT, Typeface.DEFAULT_BOLD);
        title.setText("Name");
        form.addView(title);

        final EditText field = new EditText(getContext());
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_NAME)});
        field.setTextSize(18);
        field.setTextColor(Style.TEXT);
        field.setBackground(Style.panel(getContext(), 16));
        field.setPadding(dp(16), dp(14), dp(16), dp(14));
        field.setText(current);
        field.selectAll();
        LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        fieldParams.topMargin = dp(20);
        form.addView(field, fieldParams);

        LinearLayout actions = new LinearLayout(getContext());
        actions.setGravity(Gravity.RIGHT);
        TextView cancel = dialogButton("Cancel", Style.TEXT_DIM, Color.TRANSPARENT);
        cancel.setOnClickListener(v -> dialog.dismiss());
        TextView save = dialogButton("Save", Style.ON_ACCENT, Style.ACCENT);
        save.setOnClickListener(v -> {
            String name = field.getText().toString().trim();
            if (name.isEmpty()) return;
            try {
                sender.send(new JSONObject().put("type", "rename").put("id", id).put("name", name));
            } catch (JSONException e) {
                // Cannot happen with plain text.
            }
            dialog.dismiss();
        });
        actions.addView(cancel, new LinearLayout.LayoutParams(WRAP, dp(48)));
        actions.addView(save, new LinearLayout.LayoutParams(WRAP, dp(48)));
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        actionsParams.topMargin = dp(24);
        form.addView(actions, actionsParams);

        dialog.setContentView(form);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(dp(440), WRAP);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
    }

    private TextView dialogButton(String label, int color, int background) {
        TextView button = text(16, color, Typeface.DEFAULT_BOLD);
        button.setText(label);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(24), 0, dp(24), 0);
        button.setBackground(Style.rounded(background, dp(24)));
        Style.addPressEffect(button);
        return button;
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
