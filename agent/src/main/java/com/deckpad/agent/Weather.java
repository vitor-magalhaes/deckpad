package com.deckpad.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Weather and forecast from Open-Meteo, which is free and needs no account. */
public class Weather {

    /** weather.json. The place is only a title. */
    private record Settings(String place, Double latitude, Double longitude) {}

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long FRESH_MILLIS = TimeUnit.MINUTES.toMillis(15);
    private static final long OLD_MILLIS = TimeUnit.HOURS.toMillis(2);
    private static final int HOUR_STEP = 3;
    private static final int HOURS = 8;

    private final Settings settings;
    private final Consumer<String> broadcast;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "weather");
        t.setDaemon(true);
        return t;
    });
    private volatile String message;
    private volatile long readAt;

    public Weather(Path file, Consumer<String> broadcast) {
        this.broadcast = broadcast;
        Settings loaded = null;
        try {
            if (Files.exists(file)) {
                loaded = MAPPER.readValue(file.toFile(), Settings.class);
                if (loaded.latitude() == null || loaded.longitude() == null
                        || Math.abs(loaded.latitude()) > 90 || Math.abs(loaded.longitude()) > 180) {
                    System.out.println("weather.json needs latitude and longitude");
                    loaded = null;
                }
            }
        } catch (IOException e) {
            System.out.println("weather.json not loaded: " + e.getMessage());
        }
        settings = loaded;
    }

    public void start(BooleanSupplier hasClients) {
        if (settings != null) {
            worker.scheduleWithFixedDelay(() -> {
                if (hasClients.getAsBoolean()) {
                    refresh();
                }
            }, 1, 1, TimeUnit.MINUTES);
        }
    }

    /** A new tablet should not wait for the next turn. */
    public void clientConnected() {
        if (settings != null) {
            worker.execute(this::refresh);
        }
    }

    /** Null while there is nothing recent to show. */
    public String message() {
        return System.currentTimeMillis() - readAt < OLD_MILLIS ? message : null;
    }

    private void refresh() {
        if (System.currentTimeMillis() - readAt < FRESH_MILLIS) {
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(uri(settings.latitude(), settings.longitude()))
                    .timeout(Duration.ofSeconds(15)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            message = parse(MAPPER.readTree(response.body()), settings.place()).toString();
            readAt = System.currentTimeMillis();
            broadcast.accept(message);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            System.out.println("Weather not read: " + e.getMessage());
        }
    }

    /** One decimal is about 10 km: enough for the weather, and it does not tell where the house is. */
    static URI uri(double latitude, double longitude) {
        return URI.create(String.format(Locale.ROOT, "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f"
                + "&current=temperature_2m,weather_code,is_day"
                + "&hourly=temperature_2m,weather_code,precipitation_probability,is_day"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&timezone=auto&forecast_days=6", latitude, longitude));
    }

    static ObjectNode parse(JsonNode data, String place) throws IOException {
        JsonNode current = data.path("current");
        JsonNode hourly = data.path("hourly");
        JsonNode daily = data.path("daily");
        if (!current.path("temperature_2m").isNumber() || !hourly.path("time").isArray()
                || !daily.path("time").isArray()) {
            throw new IOException("not a valid answer");
        }
        ObjectNode msg = MAPPER.createObjectNode().put("type", "weather");
        msg.put("place", place == null ? "" : place);
        msg.put("temperature", Math.round(current.path("temperature_2m").asDouble()));
        msg.put("code", current.path("weather_code").asInt());
        msg.put("day", current.path("is_day").asInt(1) == 1);

        ArrayNode hours = msg.putArray("hours");
        // Times are such as "2026-12-30T19:15", so they can be compared as text.
        String now = current.path("time").asText();
        JsonNode times = hourly.path("time");
        int first = 0;
        while (first < times.size() && times.get(first).asText().compareTo(now) <= 0) {
            first++;
        }
        for (int i = first; i < times.size() && hours.size() < HOURS; i += HOUR_STEP) {
            ObjectNode hour = hours.addObject();
            hour.put("time", times.get(i).asText().replaceFirst(".*T", ""));
            hour.put("temperature", Math.round(hourly.path("temperature_2m").path(i).asDouble()));
            hour.put("code", hourly.path("weather_code").path(i).asInt());
            hour.put("rain", hourly.path("precipitation_probability").path(i).asInt());
            hour.put("day", hourly.path("is_day").path(i).asInt(1) == 1);
        }
        ArrayNode days = msg.putArray("days");
        for (int i = 0; i < daily.path("time").size(); i++) {
            ObjectNode day = days.addObject();
            day.put("date", daily.path("time").get(i).asText());
            day.put("code", daily.path("weather_code").path(i).asInt());
            day.put("min", Math.round(daily.path("temperature_2m_min").path(i).asDouble()));
            day.put("max", Math.round(daily.path("temperature_2m_max").path(i).asDouble()));
            day.put("rain", daily.path("precipitation_probability_max").path(i).asInt());
        }
        return msg;
    }
}
