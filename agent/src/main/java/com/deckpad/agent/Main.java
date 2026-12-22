package com.deckpad.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;

public class Main {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) {
        Javalin app = Javalin.create();

        app.ws("/ws", ws -> {
            ws.onConnect(ctx -> System.out.println("Client connected"));
            ws.onClose(ctx -> System.out.println("Client disconnected"));
            ws.onMessage(ctx -> {
                try {
                    JsonNode msg = MAPPER.readTree(ctx.message());
                    String action = msg.path("action").asText();
                    String target = msg.path("target").asText();

                    if ("open".equals(action) && ActionExecutor.open(target)) {
                        ctx.send("{\"status\":\"ok\"}");
                    } else {
                        ctx.send("{\"status\":\"error\",\"message\":\"unknown or blocked action\"}");
                    }
                } catch (Exception e) {
                    ctx.send("{\"status\":\"error\",\"message\":\"invalid message\"}");
                }
            });
        });

        // Only accept connections from this PC for now (USB via adb reverse).
        app.start("127.0.0.1", 8080);
        System.out.println("DeckPad agent running on ws://127.0.0.1:8080/ws");
    }
}