package com.deckpad.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

public record ButtonConfig(List<Button> buttons) {

    public record Button(String id, String label, String action, String target) {}

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String DEFAULT_JSON = """
            [
              {"id": "spotify", "label": "Spotify", "action": "open", "target": "spotify:"},
              {"id": "discord", "label": "Discord", "action": "open", "target": "discord://"},
              {"id": "steam", "label": "Steam", "action": "open", "target": "steam://open/main"},
              {"id": "youtube", "label": "YouTube", "action": "open", "target": "https://www.youtube.com"},

              {"id": "previous", "label": "Previous", "action": "media", "target": "previous"},
              {"id": "play-pause", "label": "Play / Pause", "action": "media", "target": "play_pause"},
              {"id": "next", "label": "Next", "action": "media", "target": "next"},
              {"id": "vol-down", "label": "Vol -", "action": "media", "target": "volume_down"},
              {"id": "mute", "label": "Mute", "action": "media", "target": "mute"},
              {"id": "vol-up", "label": "Vol +", "action": "media", "target": "volume_up"},

              {"id": "discord-mute", "label": "Discord mute", "action": "keys", "target": "f13"},
              {"id": "screenshot", "label": "Screenshot", "action": "keys", "target": "win+printscreen"},
              {"id": "sleep", "label": "Sleep", "action": "system", "target": "sleep"}
            ]
            """;

    public static ButtonConfig load(Path path) throws IOException {
        if (!Files.exists(path)) {
            Files.writeString(path, DEFAULT_JSON);
            System.out.println("Created default config at " + path.toAbsolutePath());
        }
        List<Button> buttons = MAPPER.readValue(path.toFile(), new TypeReference<List<Button>>() {});
        if (buttons == null) {
            throw new IOException("the file is empty");
        }
        for (int i = 0; i < buttons.size(); i++) {
            Button b = buttons.get(i);
            if (b == null || b.id() == null || b.label() == null || b.action() == null || b.target() == null) {
                throw new IOException("button " + (i + 1) + " needs id, label, action and target");
            }
        }
        return new ButtonConfig(buttons);
    }

    /** A short explanation that also makes sense on the tablet. */
    static String describe(IOException e) {
        if (e instanceof JsonProcessingException json && json.getLocation() != null) {
            return "buttons.json has an error near line " + json.getLocation().getLineNr();
        }
        return "buttons.json: " + e.getMessage();
    }

    public Optional<Button> find(String id) {
        return buttons.stream().filter(b -> b.id().equals(id)).findFirst();
    }
}