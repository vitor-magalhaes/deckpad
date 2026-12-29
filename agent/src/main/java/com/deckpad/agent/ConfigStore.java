package com.deckpad.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Holds the current buttons and reloads them when buttons.json or the icons change. */
public class ConfigStore {

    private static final long CHECK_MS = 1000;

    private final Path configPath;
    private final Path iconsDir;
    private volatile ButtonConfig current = new ButtonConfig(List.of());
    private volatile String error;

    public ConfigStore(Path configPath, Path iconsDir) {
        this.configPath = configPath;
        this.iconsDir = iconsDir;
        reload();
    }

    public ButtonConfig current() {
        return current;
    }

    /** What is wrong with buttons.json, or null. The last good buttons stay in use meanwhile. */
    public String error() {
        return error;
    }

    public void watch(Consumer<ConfigStore> onChange) {
        String initial = fingerprint();
        Thread thread = new Thread(() -> {
            String loaded = initial;
            String previous = initial;
            while (true) {
                try {
                    Thread.sleep(CHECK_MS);
                } catch (InterruptedException e) {
                    return;
                }
                String now = fingerprint();
                // Wait until two checks agree, so a file that is still being saved is not read.
                if (!now.equals(loaded) && now.equals(previous)) {
                    loaded = now;
                    reload();
                    onChange.accept(this);
                }
                previous = now;
            }
        }, "config-watcher");
        thread.setDaemon(true);
        thread.start();
    }

    private void reload() {
        try {
            current = ButtonConfig.load(configPath);
            error = null;
            System.out.println("Loaded " + current.buttons().size() + " buttons from "
                    + configPath.toAbsolutePath());
        } catch (IOException e) {
            error = ButtonConfig.describe(e);
            System.out.println("buttons.json not loaded: " + error);
        }
    }

    private String fingerprint() {
        StringBuilder sb = new StringBuilder(stamp(configPath));
        try (Stream<Path> icons = Files.list(iconsDir)) {
            icons.sorted().forEach(icon -> sb.append(icon.getFileName()).append(stamp(icon)));
        } catch (IOException e) {
            // No icons folder: only the buttons matter.
        }
        return sb.toString();
    }

    private static String stamp(Path file) {
        try {
            return ":" + Files.getLastModifiedTime(file).toMillis() + ":" + Files.size(file) + ";";
        } catch (IOException e) {
            return ":missing;";
        }
    }
}
