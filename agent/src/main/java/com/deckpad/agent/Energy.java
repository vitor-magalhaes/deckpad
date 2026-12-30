package com.deckpad.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.TreeMap;

/**
 * Keeps how much electricity was bought and estimates the bill.
 * It uses the counters of the meter, which keep counting while the PC is off.
 */
public class Energy {

    /** energy.json. Prices are per kWh or per day, without VAT. Hours are such as "22:00". */
    record Tariff(String meter, String plan, int billingDay, String offPeakStart, String offPeakEnd,
                  double peakPrice, double offPeakPrice, double powerPrice, double taxPerKwh,
                  double audiovisualPerMonth, double feePerMonth, double vat, double reducedVat,
                  double reducedVatKwh) {

        boolean valid() {
            for (double value : new double[]{peakPrice, offPeakPrice, powerPrice, taxPerKwh, audiovisualPerMonth,
                    feePerMonth, vat, reducedVat, reducedVatKwh}) {
                if (!(value >= 0 && value < 1000)) {
                    return false;
                }
            }
            LocalTime.parse(offPeakStart);
            LocalTime.parse(offPeakEnd);
            return meter != null && plan != null && peakPrice > 0 && offPeakPrice > 0 && vat < 1 && reducedVat < 1
                    && billingDay >= 1 && billingDay <= 31;
        }

        boolean isOffPeak(LocalTime time) {
            LocalTime start = LocalTime.parse(offPeakStart);
            LocalTime end = LocalTime.parse(offPeakEnd);
            boolean afterStart = !time.isBefore(start);
            boolean beforeEnd = time.isBefore(end);
            return start.isAfter(end) ? afterStart || beforeEnd : afterStart && beforeEnd;
        }

        /** Everything on the bill for some days, taxes included. */
        double cost(Usage usage, double days, double periodDays) {
            double kwh = usage.total();
            // The first kWh have a lower VAT, shared by both prices in proportion to their use.
            double reduced = kwh == 0 ? 0 : Math.min(1, reducedVatKwh * days / 30 / kwh);
            double energyVat = reduced * reducedVat + (1 - reduced) * vat;
            double months = days / periodDays;
            return (usage.peak * peakPrice + usage.offPeak * offPeakPrice) * (1 + energyVat)
                    + (powerPrice * days + feePerMonth * months + taxPerKwh * kwh) * (1 + vat)
                    + audiovisualPerMonth * months * (1 + reducedVat);
        }
    }

    record Usage(double peak, double offPeak) {
        double total() {
            return peak + offPeak;
        }
    }

    /** Counters of the meter at a moment, in Wh. */
    record Reading(long time, double bought, double returned) {}

    /** Wh of each half hour of a day. Empty where nothing is known. */
    record Day(Double[] bought, Double[] returned) {}

    record History(Reading last, TreeMap<String, Day> days) {}

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int SLOT_SECONDS = 1800;
    private static final int SLOTS = 48;
    private static final int RECORD_SECONDS = 55;
    private static final int MAX_GAP_DAYS = 400;
    private static final int AVERAGE_DAYS = 30;
    private static final int MIN_AVERAGE_DAYS = 3;
    private static final int CHART_DAYS = 30;

    private final Path file;
    private final ZoneId zone;
    private final Tariff tariff;
    private History history = new History(null, new TreeMap<>());

    public Energy(Path config, Path file, ZoneId zone) {
        this.file = file;
        this.zone = zone;
        this.tariff = loadTariff(config);
        if (tariff != null && Files.exists(file)) {
            try {
                History saved = MAPPER.readValue(file.toFile(), History.class);
                boolean ok = saved.days() != null && saved.days().values().stream().allMatch(d -> d != null
                        && d.bought() != null && d.bought().length == SLOTS
                        && d.returned() != null && d.returned().length == SLOTS);
                if (!ok) {
                    throw new IOException("unexpected content");
                }
                history = saved;
            } catch (IOException e) {
                System.out.println("Energy history not loaded: " + e.getMessage());
                keepBroken();
            }
        }
    }

    // Kept aside, so the new history does not overwrite what may still be repaired.
    private void keepBroken() {
        try {
            Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.out.println("Energy history not kept: " + e.getMessage());
        }
    }

    private static Tariff loadTariff(Path config) {
        if (!Files.exists(config)) {
            return null; // the bill is optional
        }
        try {
            Tariff tariff = MAPPER.readValue(config.toFile(), Tariff.class);
            if (tariff.valid()) {
                return tariff;
            }
            System.out.println("energy.json has missing or wrong values");
        } catch (IOException | RuntimeException e) {
            System.out.println("energy.json not loaded: " + e.getMessage());
        }
        return null;
    }

    /** Id of the meter between the house and the grid, or null when there is no tariff. */
    public String meter() {
        return tariff == null ? null : tariff.meter();
    }

    /** Adds what was used since the previous reading. */
    public synchronized void record(Instant now, double bought, double returned) {
        Reading last = history.last();
        long time = now.getEpochSecond();
        if (last != null && time - last.time() < RECORD_SECONDS) {
            return;
        }
        // Counters that went back were reset. Counting starts again from the new values.
        if (last != null && bought >= last.bought() && returned >= last.returned()
                && time - last.time() < MAX_GAP_DAYS * 86400L) {
            spread(last.time(), time, bought - last.bought(), returned - last.returned());
        }
        history = new History(new Reading(time, bought, returned), history.days());
        save();
    }

    // After a gap the total is exact, but how it was divided by the hours is not known, so it is spread evenly.
    private void spread(long from, long to, double bought, double returned) {
        for (long start = from; start < to; ) {
            long end = Math.min(to, (start / SLOT_SECONDS + 1) * SLOT_SECONDS);
            double part = (end - start) / (double) (to - from);
            add(Instant.ofEpochSecond(start), bought * part, returned * part);
            start = end;
        }
    }

    private void add(Instant time, double bought, double returned) {
        LocalDateTime local = LocalDateTime.ofInstant(time, zone);
        Day day = history.days().computeIfAbsent(local.toLocalDate().toString(),
                d -> new Day(new Double[SLOTS], new Double[SLOTS]));
        int slot = local.toLocalTime().toSecondOfDay() / SLOT_SECONDS;
        day.bought()[slot] = (day.bought()[slot] == null ? 0 : day.bought()[slot]) + bought;
        day.returned()[slot] = (day.returned()[slot] == null ? 0 : day.returned()[slot]) + returned;
    }

    private void save() {
        try {
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            MAPPER.writeValue(temporary.toFile(), history);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.out.println("Energy history not saved: " + e.getMessage());
        }
    }

    /** kWh bought in some days, the last one not included. */
    private Usage usage(LocalDate from, LocalDate until) {
        double peak = 0;
        double offPeak = 0;
        for (Day day : history.days().subMap(from.toString(), until.toString()).values()) {
            for (int slot = 0; slot < SLOTS; slot++) {
                Double wh = day.bought()[slot];
                if (wh == null) {
                    continue;
                }
                if (tariff.isOffPeak(LocalTime.ofSecondOfDay((long) slot * SLOT_SECONDS))) {
                    offPeak += wh / 1000;
                } else {
                    peak += wh / 1000;
                }
            }
        }
        return new Usage(peak, offPeak);
    }

    /** Use of a normal day, from the last complete days, or null while there are too few. */
    private Usage average(LocalDate today) {
        double peak = 0;
        double offPeak = 0;
        int days = 0;
        for (var entry : history.days().subMap(today.minusDays(AVERAGE_DAYS).toString(), today.toString()).entrySet()) {
            boolean complete = true;
            for (Double wh : entry.getValue().bought()) {
                complete &= wh != null;
            }
            if (complete) {
                LocalDate date = LocalDate.parse(entry.getKey());
                Usage usage = usage(date, date.plusDays(1));
                peak += usage.peak;
                offPeak += usage.offPeak;
                days++;
            }
        }
        return days < MIN_AVERAGE_DAYS ? null : new Usage(peak / days, offPeak / days);
    }

    static LocalDate periodStart(LocalDate today, int billingDay) {
        LocalDate start = billingDate(YearMonth.from(today), billingDay);
        return start.isAfter(today) ? billingDate(YearMonth.from(today).minusMonths(1), billingDay) : start;
    }

    // Day 31 is the last day of shorter months.
    private static LocalDate billingDate(YearMonth month, int billingDay) {
        return month.atDay(Math.min(billingDay, month.lengthOfMonth()));
    }

    /** What the tablet shows, or null when there is nothing to show. */
    public synchronized ObjectNode bill(Instant now) {
        if (tariff == null || history.last() == null) {
            return null;
        }
        LocalDate today = LocalDate.ofInstant(now, zone);
        LocalDate start = periodStart(today, tariff.billingDay());
        LocalDate end = billingDate(YearMonth.from(start).plusMonths(1), tariff.billingDay());
        double periodDays = ChronoUnit.DAYS.between(start, end);
        double days = ChronoUnit.DAYS.between(start, today) + 1;

        ObjectNode msg = MAPPER.createObjectNode();
        msg.put("plan", tariff.plan());
        msg.put("from", start.toString());
        msg.put("to", end.minusDays(1).toString());

        Usage day = usage(today, today.plusDays(1));
        msg.put("todayKwh", round(day.total()));
        msg.put("todayCost", round(tariff.cost(day, 1, periodDays)));
        Usage period = usage(start, today.plusDays(1));
        msg.put("periodKwh", round(period.total()));
        msg.put("periodCost", round(tariff.cost(period, days, periodDays)));

        Usage average = average(today);
        if (average != null) {
            // The rest of today is estimated too.
            double seconds = LocalDateTime.ofInstant(now, zone).toLocalTime().toSecondOfDay();
            double left = periodDays - days + 1 - seconds / 86400;
            Usage total = new Usage(period.peak + average.peak * left, period.offPeak + average.offPeak * left);
            double cost = tariff.cost(total, periodDays, periodDays);
            msg.put("forecastKwh", round(total.total()));
            msg.put("forecastCost", round(cost));
            msg.put("averageKwh", round(total.total() / periodDays));
            msg.put("averageCost", round(cost / periodDays));
            if (total.total() > 0) {
                msg.put("kwhCost", Math.round(cost / total.total() * 1000) / 1000.0);
            }
        }
        return msg;
    }

    /** What was used on each of the last days, for the chart, or null when there is nothing to show. */
    public synchronized ArrayNode days(Instant now) {
        if (tariff == null || history.last() == null) {
            return null;
        }
        LocalDate today = LocalDate.ofInstant(now, zone);
        ArrayNode list = MAPPER.createArrayNode();
        for (LocalDate date = today.minusDays(CHART_DAYS - 1); !date.isAfter(today); date = date.plusDays(1)) {
            ObjectNode day = list.addObject().put("date", date.toString());
            Day saved = history.days().get(date.toString());
            if (saved == null) {
                continue; // nothing is known, which is not the same as zero
            }
            double returned = 0;
            for (Double wh : saved.returned()) {
                returned += wh == null ? 0 : wh / 1000;
            }
            Usage usage = usage(date, date.plusDays(1));
            LocalDate start = periodStart(date, tariff.billingDay());
            LocalDate end = billingDate(YearMonth.from(start).plusMonths(1), tariff.billingDay());
            day.put("peak", round(usage.peak));
            day.put("offPeak", round(usage.offPeak));
            day.put("returned", round(returned));
            day.put("cost", round(tariff.cost(usage, 1, ChronoUnit.DAYS.between(start, end))));
        }
        return list;
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
