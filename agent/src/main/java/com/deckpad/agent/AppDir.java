package com.deckpad.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class AppDir {

    // Config lives in %APPDATA%\DeckPad, independent of where the agent is launched from.
    public static Path dir() throws IOException {
        String appData = System.getenv("APPDATA");
        Path base = appData != null ? Path.of(appData) : Path.of(System.getProperty("user.home"));
        Path dir = base.resolve("DeckPad");
        Files.createDirectories(dir);
        return dir;
    }
}