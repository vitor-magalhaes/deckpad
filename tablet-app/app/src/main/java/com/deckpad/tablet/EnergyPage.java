package com.deckpad.tablet;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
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

/** What the house uses now, the estimated bill and the last days. */
final class EnergyPage extends ScrollView {

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int PADDING_DP = 24;
    private static final int MARGIN_DP = 8;
    private static final int CHART_HEIGHT_DP = 264;

    private final HousePage.Sender sender;
    private final LinearLayout meterRow;
    private final Map<String, Meter> meters = new LinkedHashMap<String, Meter>();
    private final LinearLayout bill;
    private final TextView billTitle;
    private final Meter[] billValues = new Meter[4];
    private final LinearLayout chartCard;
    private final EnergyChart chart;
    private final TextView chartDay;
    private final TextView[] chartValues = new TextView[3];

    private static final class Meter {
        TextView name;
        TextView value;
        TextView text;
    }

    EnergyPage(Context context, HousePage.Sender sender) {
        super(context);
        this.sender = sender;
        setVerticalScrollBarEnabled(false);
        setFillViewport(true);

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP));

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

        chartCard = new LinearLayout(context);
        chartCard.setOrientation(LinearLayout.VERTICAL);
        chartCard.setPadding(dp(24), dp(20), dp(24), dp(14));
        chartCard.setBackground(Style.panel(context, 28));
        chartCard.setVisibility(GONE);
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        chartDay = text(16, Style.TEXT, Typeface.DEFAULT_BOLD);
        chartDay.setSingleLine(true);
        header.addView(chartDay, new LinearLayout.LayoutParams(0, WRAP, 1f));
        // These also work as the legend of the chart.
        addChartValue(header, 0, EnergyChart.PEAK);
        addChartValue(header, 1, EnergyChart.OFF_PEAK);
        addChartValue(header, 2, 0);
        chartCard.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));
        chart = new EnergyChart(context);
        chart.setListener(this::showDay);
        LinearLayout.LayoutParams chartParams = new LinearLayout.LayoutParams(MATCH, dp(CHART_HEIGHT_DP));
        chartParams.topMargin = dp(12);
        chartCard.addView(chart, chartParams);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        cardParams.setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP));
        content.addView(chartCard, cardParams);
        addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
    }

    private void addChartValue(LinearLayout row, int index, int color) {
        if (color != 0) {
            View key = new View(getContext());
            key.setBackground(Style.rounded(color, dp(3)));
            LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(dp(12), dp(12));
            keyParams.leftMargin = dp(26);
            row.addView(key, keyParams);
        }
        chartValues[index] = text(15, Style.TEXT_DIM, Typeface.DEFAULT);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, WRAP);
        params.leftMargin = dp(color != 0 ? 8 : 26);
        row.addView(chartValues[index], params);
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
        return !meterIds.isEmpty();
    }

    void updateDays(JSONObject msg) throws JSONException {
        chartCard.setVisibility(VISIBLE);
        chartCard.setAlpha(1f);
        chart.show(msg.getJSONArray("days"));
    }

    private void showDay(JSONObject day, boolean today) {
        String title = today ? "Today" : WeatherDialog.weekday(day.optString("date")) + ", " + formatDate(day.optString("date"));
        boolean known = day.has("peak");
        double peak = day.optDouble("peak", 0);
        double offPeak = day.optDouble("offPeak", 0);
        chartDay.setText(title + (known
                ? "  \u00b7  " + formatEuros(day.optDouble("cost")) + "  \u00b7  " + kwh(peak + offPeak) : "  \u00b7  No data"));
        chartValues[0].setText("Peak" + (known ? "  " + kwh(peak) : ""));
        chartValues[1].setText("Off-peak" + (known ? "  " + kwh(offPeak) : ""));
        chartValues[2].setText(known ? "Sent to the grid  " + kwh(day.optDouble("returned", 0)) : "");
    }

    private static String kwh(double value) {
        return String.format(Locale.ROOT, "%.1f kWh", value);
    }

    /** The values on screen are old once the PC is gone. */
    void setOffline() {
        for (Meter meter : meters.values()) {
            showMeter(meter, null);
        }
        bill.setAlpha(0.35f);
        chartCard.setAlpha(0.35f);
    }

    String nameOf(String id) {
        Meter meter = meters.get(id);
        return meter != null ? meter.name.getText().toString() : null;
    }

    private static List<String> idsOf(JSONArray devices) throws JSONException {
        List<String> ids = new ArrayList<String>();
        for (int i = 0; i < devices.length(); i++) {
            ids.add(devices.getJSONObject(i).getString("id"));
        }
        return ids;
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
                RenameDialog.show(getContext(), sender, id, meter.name.getText().toString());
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
