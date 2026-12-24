package com.deckpad.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.javalin.Javalin;
import io.javalin.websocket.WsContext;

import java.nio.file.Path;
import java.util.List;

public class Main {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        Path dataDir = AppDir.dir();
        System.out.println("Data folder: " + dataDir);
        Path configPath = args.length > 0 ? Path.of(args[0]) : dataDir.resolve("buttons.json");
        ButtonConfig config = ButtonConfig.load(configPath);
        System.out.println("Loaded " + config.buttons().size() + " buttons from "
                + configPath.toAbsolutePath());

        Pairing pairing = new Pairing(dataDir.resolve("token.txt"));
        System.out.println("Pairing code: " + pairing.token());

        Javalin app = Javalin.create();

        app.ws("/ws", ws -> {
            ws.onConnect(ctx -> {
                if (!pairing.matches(ctx.queryParam("token"))) {
                    System.out.println("Rejected client: wrong pairing code");
                    ctx.closeSession(4001, "unauthorized");
                    return;
                }
                System.out.println("Client connected");
                ctx.send(buttonsMessage(config.buttons()));
            });
            ws.onClose(ctx -> System.out.println("Client disconnected"));
            ws.onMessage(ctx -> {
                if (!pairing.matches(ctx.queryParam("token"))) {
                    return;
                }
                try {
                    JsonNode msg = MAPPER.readTree(ctx.message());
                    if ("press".equals(msg.path("type").asText())) {
                        handlePress(config, msg.path("id").asText(), ctx);
                    }
                } catch (Exception e) {
                    ctx.send(result("error", null));
                }
            });
        });

        // Listens on the local network so the tablet can connect over Wi-Fi.
        app.start("0.0.0.0", 8080);
        System.out.println("DeckPad agent running on ws://0.0.0.0:8080/ws");
            Tray.init(pairing.token(), 8080, () -> {
            app.stop();
            System.exit(0);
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
                default -> false;
            };
        }
        ctx.send(result(ok ? "ok" : "error", id));
    }

    // The tablet only receives id and label, never the target.
    private static String buttonsMessage(List<ButtonConfig.Button> buttons) {
        ObjectNode msg = MAPPER.createObjectNode();
        msg.put("type", "buttons");
        ArrayNode list = msg.putArray("buttons");
        for (ButtonConfig.Button b : buttons) {
            list.addObject().put("id", b.id()).put("label", b.label()).put("action", b.action());
        }
        return msg.toString();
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