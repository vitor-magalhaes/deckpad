package com.deckpad.agent;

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
              {"id": "youtube", "label": "YouTube", "action": "open", "target": "https://www.youtube.com"}
            ]
            """;

    public static ButtonConfig load(Path path) throws IOException {
        if (!Files.exists(path)) {
            Files.writeString(path, DEFAULT_JSON);
            System.out.println("Created default config at " + path.toAbsolutePath());
        }
        List<Button> buttons = MAPPER.readValue(path.toFile(), new TypeReference<List<Button>>() {});
        return new ButtonConfig(buttons);
    }

    public Optional<Button> find(String id) {
        return buttons.stream().filter(b -> b.id().equals(id)).findFirst();
    }
}