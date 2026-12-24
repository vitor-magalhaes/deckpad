package com.deckpad.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Reads the current Windows media session through a PowerShell helper.
 * The helper only runs while at least one tablet is connected (plus a short grace period).
 */
public class NowPlaying {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long IDLE_STOP_SECONDS = 30;

    private final Path script;
    private final Consumer<String> broadcast;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "now-playing-scheduler");
        t.setDaemon(true);
        return t;
    });

    private Process process;
    private int clients = 0;
    private ScheduledFuture<?> pendingStop;

    private volatile ObjectNode state = inactive();
    private volatile byte[] cover;
    private volatile int coverVersion = 0;

    public NowPlaying(Path dataDir, Consumer<String> broadcast) {
        this.script = dataDir.resolve("now-playing.ps1");
        this.broadcast = broadcast;
        // The helper lives inside the jar; copy it next to the config so PowerShell can run it.
        try (InputStream in = NowPlaying.class.getResourceAsStream("/now-playing.ps1")) {
            if (in == null) {
                System.out.println("now-playing.ps1 is missing from the jar");
            } else {
                Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.out.println("Could not write " + script + ": " + e.getMessage());
        }
    }

    public synchronized void clientConnected() {
        clients++;
        if (pendingStop != null) {
            pendingStop.cancel(false);
            pendingStop = null;
        }
        start();
    }

    public synchronized void clientDisconnected() {
        clients = Math.max(0, clients - 1);
        if (clients == 0) {
            pendingStop = scheduler.schedule(this::stopIfIdle, IDLE_STOP_SECONDS, TimeUnit.SECONDS);
        }
    }

    public synchronized void shutdown() {
        stop();
    }

    // Message for the tablets: the current state plus the version of the cover (0 = no cover).
    public String message() {
        ObjectNode msg = state.deepCopy();
        msg.put("cover", cover != null ? coverVersion : 0);
        return msg.toString();
    }

    public byte[] cover() {
        return cover;
    }

    private synchronized void stopIfIdle() {
        if (clients == 0) {
            stop();
        }
    }

    private void start() {
        if (process != null && process.isAlive()) {
            return;
        }
        try {
            process = new ProcessBuilder(
                    "powershell.exe", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden",
                    "-File", script.toString(),
                    "-ParentPid", String.valueOf(ProcessHandle.current().pid()))
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException e) {
            System.out.println("Could not start the now playing helper: " + e.getMessage());
            process = null;
            return;
        }
        final Process p = process;
        Thread reader = new Thread(() -> read(p), "now-playing-reader");
        reader.setDaemon(true);
        reader.start();
        System.out.println("Now playing helper started");
    }

    private void stop() {
        if (process != null) {
            process.destroy();
            process = null;
            System.out.println("Now playing helper stopped");
        }
        cover = null;
        state = inactive();
    }

    private void read(Process p) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                handleLine(line);
            }
        } catch (IOException e) {
            // The helper was stopped.
        }
    }

    private void handleLine(String line) {
        try {
            JsonNode node = MAPPER.readTree(line);
            String type = node.path("type").asText("");

            if ("state".equals(type)) {
                ObjectNode msg = MAPPER.createObjectNode();
                msg.put("type", "nowplaying");
                boolean active = node.path("active").asBoolean(false);
                msg.put("active", active);
                if (active) {
                    msg.put("title", node.path("title").asText(""));
                    msg.put("artist", node.path("artist").asText(""));
                    msg.put("album", node.path("album").asText(""));
                    msg.put("status", node.path("status").asText(""));
                    msg.put("position", node.path("position").asInt(0));
                    msg.put("duration", node.path("duration").asInt(0));
                } else {
                    cover = null;
                    coverVersion++;
                }
                state = msg;
                broadcast.accept(message());
            } else if ("cover".equals(type)) {
                String data = node.path("data").asText("");
                cover = data.isEmpty() ? null : Base64.getDecoder().decode(data);
                coverVersion++;
                broadcast.accept(message());
            }
        } catch (Exception e) {
            System.out.println("Ignored helper output: " + e.getMessage());
        }
    }

    private static ObjectNode inactive() {
        ObjectNode msg = MAPPER.createObjectNode();
        msg.put("type", "nowplaying");
        msg.put("active", false);
        return msg;
    }
}