package com.deckpad.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Samsung air conditioners, through the official SmartThings command line tool, which keeps the login.
 * The agent never sees the account. Everything runs on one thread, because the tool renews its login with
 * a code that works only once.
 */
public class Climate {

    /** smartthings.json. The tool is its run.js file; node is optional. */
    private record Settings(String cli, String node) {}

    static final String AIR_CONDITIONER = "airConditionerMode";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int POLL_SECONDS = 30;
    private static final int TIMEOUT_SECONDS = 25;
    private static final int LOGIN_MINUTES = 11; // the tool itself gives up after 10
    private static final int LOGIN_PAUSE_MINUTES = 60;
    private static final String CLOUD = "api.smartthings.com";

    private final Settings settings;
    private final Consumer<String> broadcast;
    private final Consumer<String> notice;
    private final BooleanSupplier reachable;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "climate");
        t.setDaemon(true);
        return t;
    });
    private volatile List<JsonNode> units = List.of();
    private volatile boolean loggingIn;
    private volatile long pausedUntil;
    private int failures;
    private String lastMessage = "";

    public Climate(Path file, Consumer<String> broadcast, Consumer<String> notice) {
        this(file, broadcast, notice, Climate::cloudReachable);
    }

    Climate(Path file, Consumer<String> broadcast, Consumer<String> notice, BooleanSupplier reachable) {
        this.broadcast = broadcast;
        this.notice = notice;
        this.reachable = reachable;
        Settings loaded = null;
        try {
            if (Files.exists(file)) {
                loaded = MAPPER.readValue(file.toFile(), Settings.class);
                if (loaded.cli() == null || !Files.isRegularFile(Path.of(loaded.cli()))) {
                    System.out.println("smartthings.json: the tool was not found");
                    loaded = null;
                }
            }
        } catch (IOException | RuntimeException e) {
            System.out.println("smartthings.json not loaded: " + e.getMessage());
        }
        settings = loaded;
    }

    public void start(BooleanSupplier hasClients) {
        if (settings == null) {
            return;
        }
        worker.scheduleWithFixedDelay(() -> {
            if (hasClients.getAsBoolean() && System.currentTimeMillis() >= pausedUntil) {
                poll();
            }
        }, 2, POLL_SECONDS, TimeUnit.SECONDS);
    }

    /** A new tablet should not wait for the next turn. */
    public void clientConnected() {
        if (settings != null && !loggingIn && System.currentTimeMillis() >= pausedUntil) {
            worker.execute(this::poll);
        }
    }

    // ---- Commands from the tablet ----

    /** Refused while a login is pending, so that nothing is turned on by surprise later. */
    public CompletableFuture<Boolean> command(String id, String command, String value) {
        JsonNode unit = units.stream().filter(u -> u.path("id").asText().equals(id)).findFirst().orElse(null);
        JsonNode body = unit == null ? null : request(unit, command, value);
        if (settings == null || body == null || loggingIn) {
            return CompletableFuture.completedFuture(false);
        }
        return CompletableFuture.supplyAsync(() -> {
            Path input = null;
            try {
                input = Files.createTempFile("deckpad-", ".json");
                MAPPER.writeValue(input.toFile(), body);
                run("devices:commands", id, "--input", input.toString());
                // The cloud takes a moment to show the new state.
                worker.schedule(this::poll, 2, TimeUnit.SECONDS);
                worker.schedule(this::poll, 7, TimeUnit.SECONDS);
                return true;
            } catch (IOException e) {
                System.out.println("Air conditioner did not accept " + command + ": " + e.getMessage());
                return false;
            } finally {
                if (input != null) {
                    input.toFile().delete();
                }
            }
        }, worker);
    }

    /** Turns everything off, also what seems to be off already. Gives the names of those that did not accept it. */
    public CompletableFuture<List<String>> allOff() {
        if (settings == null) {
            return CompletableFuture.completedFuture(List.of());
        }
        List<JsonNode> all = units;
        if (all.isEmpty()) {
            return CompletableFuture.completedFuture(List.of("Air conditioners"));
        }
        List<CompletableFuture<String>> answers = all.stream().map(u -> command(u.path("id").asText(), "off", "")
                .thenApply(ok -> ok ? null : u.path("name").asText())).toList();
        return CompletableFuture.allOf(answers.toArray(CompletableFuture[]::new))
                .thenApply(v -> answers.stream().map(CompletableFuture::join).filter(Objects::nonNull).toList());
    }

    /** Null for anything that the unit does not support. */
    static JsonNode request(JsonNode unit, String command, String value) {
        ArrayNode list = MAPPER.createArrayNode();
        ObjectNode body = list.addObject().put("component", "main");
        ArrayNode arguments = MAPPER.createArrayNode();
        switch (String.valueOf(command)) {
            case "on", "off" -> body.put("capability", "switch").put("command", command);
            case "target" -> {
                if (value == null || !value.matches("\\d{1,2}")) {
                    return null;
                }
                int degrees = Integer.parseInt(value);
                if (degrees < unit.path("min").asInt() || degrees > unit.path("max").asInt()) {
                    return null;
                }
                body.put("capability", "thermostatCoolingSetpoint").put("command", "setCoolingSetpoint");
                arguments.add(degrees);
            }
            case "mode", "fan" -> {
                boolean known = false;
                for (JsonNode option : unit.path(command + "s")) {
                    known |= option.asText().equals(value);
                }
                if (!known) {
                    return null;
                }
                boolean mode = "mode".equals(command);
                body.put("capability", mode ? AIR_CONDITIONER : "airConditionerFanMode")
                        .put("command", mode ? "setAirConditionerMode" : "setFanMode");
                arguments.add(value);
            }
            default -> {
                return null;
            }
        }
        body.set("arguments", arguments);
        return list;
    }

    // ---- Reading ----

    private void poll() {
        try {
            JsonNode devices = MAPPER.readTree(run("devices", "--capability", AIR_CONDITIONER,
                    "--status", "--health", "--json"));
            if (devices == null || !devices.isArray()) {
                throw new IOException("not a valid answer");
            }
            List<JsonNode> found = new ArrayList<>();
            devices.forEach(d -> found.add(unit(d)));
            units = found;
            failures = 0;
        } catch (IOException | RuntimeException e) {
            // One missed answer does not make them unavailable.
            if (++failures == 3) {
                System.out.println("Air conditioners not read: " + e.getMessage());
            }
            if (failures >= 3) {
                units = units.stream().map(u -> (JsonNode) ((ObjectNode) u.deepCopy()).put("online", false)).toList();
            }
        }
        String message = message();
        if (!message.equals(lastMessage)) {
            lastMessage = message;
            broadcast.accept(message);
        }
    }

    static ObjectNode unit(JsonNode device) {
        ObjectNode unit = MAPPER.createObjectNode();
        unit.put("id", device.path("deviceId").asText());
        unit.put("name", device.path("label").asText());
        unit.put("online", !"OFFLINE".equals(device.path("healthState").path("state").asText()));
        JsonNode status = MAPPER.createObjectNode();
        for (JsonNode component : device.path("components")) {
            if ("main".equals(component.path("id").asText())) {
                for (JsonNode capability : component.path("capabilities")) {
                    ((ObjectNode) status).set(capability.path("id").asText(), capability.path("status"));
                }
            }
        }
        unit.put("on", "on".equals(value(status, "switch", "switch").asText()));
        unit.put("mode", value(status, AIR_CONDITIONER, AIR_CONDITIONER).asText());
        unit.put("fan", value(status, "airConditionerFanMode", "fanMode").asText());
        JsonNode room = value(status, "temperatureMeasurement", "temperature");
        if (room.isNumber()) {
            unit.put("temperature", Math.round(room.asDouble()));
        }
        JsonNode target = value(status, "thermostatCoolingSetpoint", "coolingSetpoint");
        if (target.isNumber()) {
            unit.put("target", Math.round(target.asDouble()));
        }
        unit.put("min", value(status, "custom.thermostatSetpointControl", "minimumSetpoint").asInt(16));
        unit.put("max", value(status, "custom.thermostatSetpointControl", "maximumSetpoint").asInt(30));
        unit.set("modes", options(value(status, AIR_CONDITIONER, "supportedAcModes")));
        unit.set("fans", options(value(status, "airConditionerFanMode", "supportedAcFanModes")));
        return unit;
    }

    private static JsonNode value(JsonNode status, String capability, String attribute) {
        return status.path(capability).path(attribute).path("value");
    }

    private static ArrayNode options(JsonNode values) {
        ArrayNode list = MAPPER.createArrayNode();
        for (JsonNode option : values) {
            if (option.isTextual() && option.asText().matches("[A-Za-z]{1,20}")) {
                list.add(option.asText());
            }
        }
        return list;
    }

    public String message() {
        ObjectNode msg = MAPPER.createObjectNode().put("type", "climate");
        msg.putArray("units").addAll(units);
        return msg.toString();
    }

    // ---- The command line tool ----

    private String run(String... arguments) throws IOException {
        // Without internet the tool cannot renew its login, and would open a login page for nothing.
        if (!reachable.getAsBoolean()) {
            throw new IOException("no connection to SmartThings");
        }
        List<String> command = new ArrayList<>(List.of(settings.node() == null ? "node" : settings.node(), settings.cli()));
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).start();
        process.getOutputStream().close();
        CompletableFuture<String> output = CompletableFuture.supplyAsync(() -> read(process));
        CompletableFuture<Void> errors = CompletableFuture.runAsync(() -> watch(process));
        try {
            boolean done = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!done && loggingIn) {
                done = process.waitFor(LOGIN_MINUTES, TimeUnit.MINUTES);
            }
            if (!done) {
                throw new IOException("no answer in time");
            }
            errors.join();
            if (process.exitValue() != 0) {
                if (loggingIn) {
                    // Nobody logged in: do not open the page again and again.
                    pausedUntil = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(LOGIN_PAUSE_MINUTES);
                }
                throw new IOException("the tool ended with code " + process.exitValue());
            }
            pausedUntil = 0;
            return output.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } finally {
            loggingIn = false;
            process.destroyForcibly();
        }
    }

    private static String read(Process process) {
        try {
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private void watch(Process process) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.contains("Logging In") && !loggingIn) {
                    loggingIn = true;
                    System.out.println("SmartThings asks for a login in the browser");
                    notice.accept("Log in to SmartThings in the browser of the PC");
                }
            }
        } catch (IOException e) {
            // The tool ended.
        }
    }

    private static boolean cloudReachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(CLOUD, 443), 3000);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
