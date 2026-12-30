package com.deckpad.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.javalin.Javalin;
import io.javalin.websocket.WsContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class Main {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int PORT = Integer.getInteger("deckpad.port", 8080);
    private static final long STATS_SECONDS = 2;
    private static final Set<WsContext> CLIENTS = ConcurrentHashMap.newKeySet();

    // One thread sends everything, so two messages never write to a connection at the same time.
    private static final ExecutorService SENDER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ws-sender");
        t.setDaemon(true);
        return t;
    });

    public static void main(String[] args) throws Exception {
        Path dataDir = AppDir.dir();
        System.out.println("Data folder: " + dataDir);
        Path configPath = args.length > 0 ? Path.of(args[0]) : dataDir.resolve("buttons.json");
        Path iconsDir = dataDir.resolve("icons").toAbsolutePath().normalize();
        Files.createDirectories(iconsDir);
        ConfigStore config = new ConfigStore(configPath, iconsDir);

        Pairing pairing = new Pairing(dataDir.resolve("token.txt"));
        System.out.println("Pairing code: " + pairing.token());

        NowPlaying nowPlaying = new NowPlaying(dataDir, Main::broadcast);
        Runtime.getRuntime().addShutdownHook(new Thread(nowPlaying::shutdown));

        Energy energy = new Energy(dataDir.resolve("energy.json"), dataDir.resolve("energy-history.json"),
                ZoneId.systemDefault());
        House house = new House(dataDir.resolve("house.json"), energy, Main::broadcast);
        Climate climate = new Climate(dataDir.resolve("smartthings.json"), Main::broadcast,
                text -> broadcast(noticeMessage(text)));
        Weather weather = new Weather(dataDir.resolve("weather.json"), Main::broadcast);

        Javalin app = Javalin.create();

        // Icons and the current cover are served only to clients that know the pairing code.
        app.get("/icons/{name}", ctx -> {
            if (!pairing.matches(ctx.queryParam("token"))) {
                ctx.status(401);
                return;
            }
            String name = ctx.pathParam("name");
            Path file = iconsDir.resolve(name).normalize();
            if (!name.matches("[\\w.-]+\\.png") || !file.startsWith(iconsDir) || !Files.isRegularFile(file)) {
                ctx.status(404);
                return;
            }
            ctx.contentType("image/png");
            ctx.header("Cache-Control", "max-age=3600");
            ctx.result(Files.readAllBytes(file));
        });

        app.get("/cover", ctx -> {
            if (!pairing.matches(ctx.queryParam("token"))) {
                ctx.status(401);
                return;
            }
            byte[] cover = nowPlaying.cover();
            if (cover == null) {
                ctx.status(404);
                return;
            }
            ctx.contentType("image/jpeg");
            ctx.header("Cache-Control", "no-store");
            ctx.result(cover);
        });

        app.ws("/ws", ws -> {
            ws.onConnect(ctx -> {
                if (!pairing.matches(ctx.queryParam("token"))) {
                    System.out.println("Rejected client: wrong pairing code");
                    ctx.closeSession(4001, "unauthorized");
                    return;
                }
                System.out.println("Client connected");
                send(ctx, buttonsMessage(config.current().buttons(), iconsDir));
                if (config.error() != null) {
                    send(ctx, noticeMessage(config.error()));
                }
                CLIENTS.add(ctx);
                nowPlaying.clientConnected();
                send(ctx, nowPlaying.message());
                send(ctx, house.message());
                send(ctx, climate.message());
                climate.clientConnected();
                for (String text : new String[]{house.energyMessage(), weather.message()}) {
                    if (text != null) {
                        send(ctx, text);
                    }
                }
                weather.clientConnected();
            });
            ws.onClose(ctx -> {
                System.out.println("Client disconnected");
                if (CLIENTS.remove(ctx)) {
                    nowPlaying.clientDisconnected();
                }
            });
            ws.onMessage(ctx -> {
                if (!pairing.matches(ctx.queryParam("token"))) {
                    return;
                }
                try {
                    JsonNode msg = MAPPER.readTree(ctx.message());
                    String id = msg.path("id").asText();
                    switch (msg.path("type").asText()) {
                        case "press" -> handlePress(config.current(), id, ctx);
                        case "blind" -> house.command(id, msg.path("command").asText(), msg.path("position").asInt(-1))
                                .thenAccept(ok -> send(ctx, result(ok ? "ok" : "error", id)));
                        case "climate" -> climate.command(id, msg.path("command").asText(), msg.path("value").asText())
                                .thenAccept(ok -> send(ctx, result(ok ? "ok" : "error", id)));
                        case "scene" -> runScene(id, house, climate, ctx);
                        case "rename" -> send(ctx, result(house.rename(id, msg.path("name").asText()) ? "ok" : "error", id));
                        default -> { }
                    }
                } catch (Exception e) {
                    send(ctx, result("error", null));
                }
            });
        });

        // Listens on the local network so the tablet can connect over Wi-Fi.
        app.start("0.0.0.0", PORT);
        System.out.println("DeckPad agent running on ws://0.0.0.0:" + PORT + "/ws");

        new Discovery(pairing.token(), PORT).start();
        config.watch(store -> {
            if (store.error() != null) {
                broadcast(noticeMessage(store.error()));
            } else {
                broadcast(buttonsMessage(store.current().buttons(), iconsDir));
            }
        });
        startStats();
        house.start(() -> !CLIENTS.isEmpty());
        climate.start(() -> !CLIENTS.isEmpty());
        weather.start(() -> !CLIENTS.isEmpty());

        Tray.init(pairing.token(), PORT, () -> {
            nowPlaying.shutdown();
            app.stop();
            System.exit(0);
        });
    }

    // Nothing is measured while no tablet is connected.
    private static void startStats() {
        PcStats stats = new PcStats();
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "pc-stats");
            t.setDaemon(true);
            return t;
        }).scheduleWithFixedDelay(() -> {
            if (CLIENTS.isEmpty()) {
                return;
            }
            try {
                broadcast(stats.message());
            } catch (RuntimeException e) {
                System.out.println("PC stats not read: " + e.getMessage());
            }
        }, STATS_SECONDS, STATS_SECONDS, TimeUnit.SECONDS);
    }

    private static void send(WsContext ctx, String text) {
        SENDER.execute(() -> {
            try {
                ctx.send(text);
            } catch (Exception e) {
                // The client is gone.
            }
        });
    }

    private static void broadcast(String text) {
        for (WsContext client : CLIENTS) {
            send(client, text);
        }
    }

    /** Good morning opens the blinds, good night closes them, and leaving also turns the air conditioners off. */
    private static void runScene(String id, House house, Climate climate, WsContext ctx) {
        String command = switch (id) {
            case "morning" -> "open";
            case "night", "leave" -> "close";
            default -> null;
        };
        if (command == null) {
            send(ctx, result("error", id));
            return;
        }
        var climates = "leave".equals(id) ? climate.allOff() : CompletableFuture.completedFuture(List.<String>of());
        house.commandAll(command).thenCombine(climates, (blinds, units) -> {
            List<String> failed = new ArrayList<>(blinds);
            failed.addAll(units);
            return failed;
        }).thenAccept(failed -> {
            ObjectNode msg = MAPPER.createObjectNode().put("type", "scene").put("id", id);
            ArrayNode list = msg.putArray("failed");
            failed.forEach(list::add);
            send(ctx, msg.toString());
        });
    }

    private static void handlePress(ButtonConfig config, String id, WsContext ctx) {
        var button = config.find(id);
        boolean ok = false;
        if (button.isPresent()) {
            ButtonConfig.Button b = button.get();
            ok = switch (String.valueOf(b.action())) {
                case "open" -> ActionExecutor.open(b.target());
                case "launch" -> ActionExecutor.launch(b.target());
                case "media" -> MediaKeys.press(b.target());
                case "keys" -> KeyCombo.press(b.target());
                case "system" -> SystemActions.run(b.target());
                default -> false;
            };
        }
        send(ctx, result(ok ? "ok" : "error", id));
    }

    // The tablet never receives the target of a button, only what it needs to draw it.
    private static String buttonsMessage(List<ButtonConfig.Button> buttons, Path iconsDir) {
        ObjectNode msg = MAPPER.createObjectNode();
        msg.put("type", "buttons");
        ArrayNode list = msg.putArray("buttons");
        for (ButtonConfig.Button b : buttons) {
            ObjectNode node = list.addObject();
            node.put("id", b.id());
            node.put("label", b.label());
            node.put("action", b.action());
            String iconName = b.id() + ".png";
            Path icon = iconsDir.resolve(iconName);
            if (Files.isRegularFile(icon)) {
                node.put("icon", iconName);
                // Lets the tablet notice that an icon was replaced.
                node.put("iconVersion", icon.toFile().lastModified());
            }
            if (SystemActions.needsConfirmation(b)) {
                node.put("confirm", true);
            }
        }
        return msg.toString();
    }

    private static String noticeMessage(String text) {
        return MAPPER.createObjectNode().put("type", "notice").put("text", text).toString();
    }

    private static String result(String status, String id) {
        ObjectNode msg = MAPPER.createObjectNode();
        msg.put("type", "result");
        msg.put("status", status);
        if (id != null) {
            msg.put("id", id);
        }
        return msg.toString();
    }
}