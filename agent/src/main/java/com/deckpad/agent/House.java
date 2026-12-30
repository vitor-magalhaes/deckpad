package com.deckpad.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Shelly blinds and energy meters, reached directly on the local network.
 * Devices are found by themselves; their names and last address are kept in house.json.
 */
public class House {

    public record Device(String id, String kind, String name, String host) {}

    /** house.json. The networks are others to search besides the one of the PC, such as "192.168.1". */
    private record Saved(List<String> networks, List<Device> devices) {}

    /** rooms.json, written by hand: the floors from top to bottom, each with its rooms from left to right. */
    private record Plan(List<List<Room>> floors) {}

    /** The scene is the furniture that the tablet draws. The climate is the id of an air conditioner. */
    private record Room(String name, String scene, String climate, List<String> devices) {}

    /** Last values read from a device. A single missed answer does not make it offline. */
    private record State(JsonNode data, int failures) {
        boolean online() {
            return data != null && failures < MAX_FAILURES;
        }
    }

    static final String COVER = "cover";
    static final String ENERGY = "energy";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int POLL_SECONDS = 3;
    private static final int BILL_SECONDS = 60;
    private static final int SCAN_MINUTES = 10;
    private static final int SCAN_BATCH = 64;
    private static final int MAX_FAILURES = 3;
    private static final int MAX_NAME = 30;
    /** Meters show a few watts even when nothing goes through them. */
    private static final int NOISE_WATTS = 10;
    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    // Never through a proxy, and redirects are not followed: everything stays on the local network.
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(TIMEOUT)
            .build();
    private final Path file;
    private final Energy energy;
    private final Consumer<String> broadcast;
    private final List<Device> devices = new ArrayList<>();
    private final List<String> networks = new ArrayList<>();
    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final Map<String, Boolean> polling = new ConcurrentHashMap<>();
    private final List<List<Room>> floors;
    private String lastMessage = "";
    private volatile String lastEnergy = "";

    public House(Path file, Energy energy, Consumer<String> broadcast) {
        this.file = file;
        this.energy = energy;
        this.broadcast = broadcast;
        try {
            if (Files.exists(file)) {
                Saved saved = MAPPER.readValue(file.toFile(), Saved.class);
                for (String network : saved.networks() != null ? saved.networks() : List.<String>of()) {
                    if (isPrivateNetwork(network)) {
                        networks.add(network);
                    } else {
                        System.out.println("house.json: not a home network: " + network);
                    }
                }
                for (Device d : saved.devices() != null ? saved.devices() : List.<Device>of()) {
                    if (d != null && d.id() != null && d.kind() != null && d.name() != null && d.host() != null) {
                        devices.add(d);
                    }
                }
            }
        } catch (IOException e) {
            System.out.println("house.json not loaded: " + ButtonConfig.describe(e));
        }
        floors = loadFloors(file.resolveSibling("rooms.json"));
    }

    // Kept apart from house.json, which the agent rewrites. Without it the tablet shows a plain list.
    private static List<List<Room>> loadFloors(Path file) {
        List<List<Room>> result = new ArrayList<>();
        try {
            Plan plan = Files.exists(file) ? MAPPER.readValue(file.toFile(), Plan.class) : null;
            for (List<Room> floor : plan != null && plan.floors() != null ? plan.floors() : List.<List<Room>>of()) {
                List<Room> rooms = floor == null ? List.of() : floor.stream()
                        .filter(r -> r != null && r.name() != null && r.devices() != null).toList();
                if (!rooms.isEmpty()) {
                    result.add(rooms);
                }
            }
        } catch (IOException e) {
            System.out.println("rooms.json not loaded: " + ButtonConfig.describe(e));
        }
        return result;
    }

    /** Without a tablet connected, only the meter used for the bill is read, once a minute. */
    public void start(BooleanSupplier hasClients) {
        var timer = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "house");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(() -> {
            if (hasClients.getAsBoolean()) {
                quietly(() -> snapshot().forEach(this::poll));
            }
        }, 1, POLL_SECONDS, TimeUnit.SECONDS);
        timer.scheduleWithFixedDelay(() -> quietly(() -> {
            Device meter = energy.meter() == null ? null : find(energy.meter());
            if (meter != null) {
                poll(meter);
            }
        }), 2, BILL_SECONDS, TimeUnit.SECONDS);
        // The first search always runs. Some devices answer late, so it is repeated soon after.
        timer.schedule(() -> quietly(this::scan), 1, TimeUnit.SECONDS);
        timer.schedule(() -> quietly(this::scan), 45, TimeUnit.SECONDS);
        timer.scheduleWithFixedDelay(() -> {
            if (hasClients.getAsBoolean()) {
                quietly(this::scan);
            }
        }, SCAN_MINUTES, SCAN_MINUTES, TimeUnit.MINUTES);
    }

    // An exception would silently end a scheduled task.
    private static void quietly(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            System.out.println("House: " + e);
        }
    }

    private synchronized List<Device> snapshot() {
        return List.copyOf(devices);
    }

    private synchronized Device find(String id) {
        return devices.stream().filter(d -> d.id().equals(id)).findFirst().orElse(null);
    }

    // ---- Commands from the tablet ----

    /** Sends one command to a blind. It is never repeated by itself, so nothing moves by surprise later. */
    public CompletableFuture<Boolean> command(String id, String command, int position) {
        Device device = find(id);
        String path = commandPath(command, position);
        if (device == null || !COVER.equals(device.kind()) || path == null) {
            return CompletableFuture.completedFuture(false);
        }
        return get(device.host(), path).handle((body, error) -> {
            if (error != null) {
                System.out.println("Blind " + device.name() + " did not accept " + command + ": " + error.getMessage());
            } else {
                poll(device);
            }
            return error == null;
        });
    }

    /** The same command for every blind, now. Gives the names of those that did not accept it. */
    public CompletableFuture<List<String>> commandAll(String command) {
        List<CompletableFuture<String>> answers = snapshot().stream().filter(d -> COVER.equals(d.kind()))
                .map(d -> command(d.id(), command, -1).thenApply(ok -> ok ? null : d.name())).toList();
        return CompletableFuture.allOf(answers.toArray(CompletableFuture[]::new))
                .thenApply(v -> answers.stream().map(CompletableFuture::join).filter(Objects::nonNull).toList());
    }

    static String commandPath(String command, int position) {
        return switch (String.valueOf(command)) {
            case "open" -> "/rpc/Cover.Open?id=0";
            case "close" -> "/rpc/Cover.Close?id=0";
            case "stop" -> "/rpc/Cover.Stop?id=0";
            case "position" -> position >= 0 && position <= 100
                    ? "/rpc/Cover.GoToPosition?id=0&pos=" + position : null;
            default -> null;
        };
    }

    public boolean rename(String id, String name) {
        String clean = name == null ? "" : name.replaceAll("\\p{Cntrl}", " ").strip();
        if (clean.isEmpty() || clean.length() > MAX_NAME) {
            return false;
        }
        synchronized (this) {
            for (int i = 0; i < devices.size(); i++) {
                Device d = devices.get(i);
                if (d.id().equals(id)) {
                    devices.set(i, new Device(d.id(), d.kind(), clean, d.host()));
                    boolean saved = save();
                    publish();
                    return saved;
                }
            }
        }
        return false;
    }

    private synchronized boolean save() {
        try {
            // Written next to the real file first, so a crash never leaves half a file.
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), new Saved(networks, devices));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            System.out.println("house.json not saved: " + e.getMessage());
            return false;
        }
    }

    // ---- Reading ----

    private void poll(Device device) {
        if (polling.putIfAbsent(device.id(), true) != null) {
            return; // the previous question is still waiting for an answer
        }
        String path = ENERGY.equals(device.kind()) ? "/emeter/0" : "/rpc/Cover.GetStatus?id=0";
        get(device.host(), path).whenComplete((body, error) -> {
            polling.remove(device.id());
            states.compute(device.id(), (id, old) -> error == null
                    ? new State(body, 0)
                    : new State(old == null ? null : old.data(), old == null ? MAX_FAILURES : old.failures() + 1));
            if (error == null && device.id().equals(energy.meter())) {
                record(body);
            }
            publish();
        });
    }

    private void record(JsonNode data) {
        JsonNode bought = data.path("total");
        JsonNode returned = data.path("total_returned");
        if (data.path("is_valid").asBoolean() && bought.isNumber() && returned.isNumber()) {
            energy.record(Instant.now(), bought.asDouble(), returned.asDouble());
            String message = energyMessage();
            if (message != null && !message.equals(lastEnergy)) {
                lastEnergy = message;
                broadcast.accept(message);
            }
        }
    }

    /** The days of the chart, or null without a tariff. */
    public String energyMessage() {
        ArrayNode days = energy.days(Instant.now());
        return days == null ? null : MAPPER.createObjectNode().put("type", "energy").set("days", days).toString();
    }

    private synchronized void publish() {
        String message = message();
        if (!message.equals(lastMessage)) {
            lastMessage = message;
            broadcast.accept(message);
        }
    }

    public synchronized String message() {
        ObjectNode msg = MAPPER.createObjectNode();
        msg.put("type", "house");
        ArrayNode meters = msg.putArray("energy");
        ArrayNode covers = msg.putArray("covers");
        for (Device d : devices) {
            State state = states.get(d.id());
            boolean online = state != null && state.online();
            if (ENERGY.equals(d.kind())) {
                if (online && isUnused(state.data())) {
                    continue;
                }
                ObjectNode meter = meters.addObject();
                meter.put("id", d.id());
                meter.put("name", d.name());
                // Positive: taken from the grid. Negative: more is produced than used.
                if (online && state.data().path("is_valid").asBoolean() && state.data().path("power").isNumber()) {
                    long power = Math.round(state.data().path("power").asDouble());
                    meter.put("power", Math.abs(power) < NOISE_WATTS ? 0 : power);
                }
            } else {
                ObjectNode cover = covers.addObject();
                cover.put("id", d.id());
                cover.put("name", d.name());
                if (online) {
                    cover.put("state", state.data().path("state").asText());
                    // Only calibrated blinds know their position.
                    if (state.data().path("pos_control").asBoolean()) {
                        cover.put("calibrated", true);
                        if (state.data().path("current_pos").isNumber()) {
                            cover.put("position", state.data().path("current_pos").asInt());
                        }
                    }
                }
            }
        }
        if (!floors.isEmpty()) {
            msg.set("floors", MAPPER.valueToTree(floors));
        }
        ObjectNode bill = energy.bill(Instant.now());
        if (bill != null) {
            msg.set("bill", bill);
        }
        return msg.toString();
    }

    /** A meter with nothing connected: it never counted any energy. */
    static boolean isUnused(JsonNode data) {
        return data.path("total").isNumber() && data.path("total").asDouble() == 0
                && data.path("total_returned").asDouble() == 0
                && Math.abs(data.path("power").asDouble()) < NOISE_WATTS;
    }

    private CompletableFuture<JsonNode> get(String host, String path) {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create("http://" + host + path)).timeout(TIMEOUT).build();
        } catch (IllegalArgumentException e) {
            return CompletableFuture.failedFuture(e);
        }
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            if (response.statusCode() != 200) {
                throw new IllegalStateException("HTTP " + response.statusCode());
            }
            try {
                return MAPPER.readTree(response.body());
            } catch (IOException e) {
                throw new IllegalStateException("not a valid answer");
            }
        });
    }

    // ---- Search ----

    private void scan() {
        // For tests with fake devices: the real ones must never receive a command.
        if (Boolean.getBoolean("deckpad.noscan")) {
            return;
        }
        String own = localAddress();
        if (own != null) {
            scan(own.substring(0, own.lastIndexOf('.')), own);
        }
        // A house with two routers often has a second network that the PC can also reach.
        for (String network : networks) {
            scan(network, own);
        }
    }

    static boolean isPrivateNetwork(String network) {
        String number = "(25[0-5]|2[0-4]\\d|1?\\d?\\d)";
        return network != null && network.matches("(192\\.168|172\\.(1[6-9]|2\\d|3[01])|10\\." + number + ")\\." + number);
    }

    /** Asks every address of a network whether it is a Shelly. This only reads. */
    private void scan(String network, String own) {
        String prefix = network + ".";
        for (int start = 1; start < 255; start += SCAN_BATCH) {
            List<CompletableFuture<?>> batch = new ArrayList<>();
            for (int i = start; i < Math.min(255, start + SCAN_BATCH); i++) {
                String host = prefix + i;
                if (!host.equals(own)) {
                    batch.add(get(host, "/shelly").handle((info, error) -> {
                        if (error == null) {
                            found(host, info);
                        }
                        return null;
                    }));
                }
            }
            CompletableFuture.allOf(batch.toArray(CompletableFuture[]::new)).join();
        }
    }

    /** Adds a new device, or updates the address of a known one. */
    synchronized void found(String host, JsonNode info) {
        String kind = kindOf(info);
        String id = info.path("id").asText(info.path("mac").asText());
        if (kind == null || !id.matches("[\\w-]{1,64}")) {
            return;
        }
        for (int i = 0; i < devices.size(); i++) {
            Device d = devices.get(i);
            if (d.id().equals(id)) {
                if (!d.host().equals(host)) {
                    devices.set(i, new Device(d.id(), d.kind(), d.name(), host));
                    save();
                }
                return;
            }
        }
        String name = info.path("name").asText("").strip();
        if (name.isEmpty() || name.equals("null") || name.length() > MAX_NAME) {
            long number = devices.stream().filter(d -> d.kind().equals(kind)).count() + 1;
            name = (COVER.equals(kind) ? "Blind " : "Energy ") + number;
        }
        devices.add(new Device(id, kind, name, host));
        System.out.println("Found Shelly " + id + " at " + host);
        save();
        publish();
    }

    // Devices protected with a password are not supported yet.
    static String kindOf(JsonNode info) {
        if (info.path("auth_en").asBoolean() || info.path("auth").asBoolean()) {
            return null;
        }
        if ("SHEM".equals(info.path("type").asText())) {
            return ENERGY;
        }
        return info.path("gen").asInt() >= 2 && COVER.equals(info.path("profile").asText()) ? COVER : null;
    }

    // The address used to reach the outside. Connecting a UDP socket sends nothing.
    private static String localAddress() {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByAddress(new byte[]{8, 8, 8, 8}), 53);
            InetAddress address = socket.getLocalAddress();
            return address.isSiteLocalAddress() && address.getAddress().length == 4 ? address.getHostAddress() : null;
        } catch (IOException | RuntimeException e) {
            return null; // no network yet
        }
    }
}
