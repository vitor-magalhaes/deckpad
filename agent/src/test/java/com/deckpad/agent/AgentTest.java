package com.deckpad.agent;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AgentTest {

    private static final String ONE = "[{\"id\":\"a\",\"label\":\"A\",\"action\":\"keys\",\"target\":\"f13\"}]";

    @TempDir
    Path dir;

    @Test
    void parsesKeyboardShortcuts() {
        assertEquals(List.of(0x11, 0x10, 0x4D), KeyCombo.parse("Ctrl+Shift+M"));
        assertEquals(List.of(0x5B, 0x2C), KeyCombo.parse("win + printscreen"));
        assertEquals(List.of(0x7C), KeyCombo.parse("f13"));
        assertEquals(List.of(0x87), KeyCombo.parse("f24"));
    }

    @Test
    void rejectsUnknownKeys() {
        for (String combo : new String[]{null, "", "f25", "ctrl+", "ctrl+banana"}) {
            assertTrue(KeyCombo.parse(combo).isEmpty(), "accepted: " + combo);
        }
    }

    // The same value is checked in the tablet app, so both sides stay compatible.
    @Test
    void discoveryProofIsStable() throws Exception {
        byte[] key = Discovery.deriveKey("ABCD2345");
        String proof = Discovery.proof(key, "00112233445566778899aabbccddeeff", "192.168.1.50", 8080);
        assertEquals("8addd7d17ece4bd8a6f6ae67c3256f95a7711dd015409e4f6cf7020111ce804d", proof);
        assertNotEquals(proof, Discovery.proof(key, "00112233445566778899aabbccddeeff", "192.168.1.51", 8080));
    }

    @Test
    void defaultConfigLoads() throws IOException {
        assertFalse(ButtonConfig.load(dir.resolve("buttons.json")).buttons().isEmpty());
    }

    @Test
    void reloadsAndKeepsTheLastGoodButtons() throws Exception {
        Path config = dir.resolve("buttons.json");
        Files.writeString(config, ONE);
        ConfigStore store = new ConfigStore(config, dir.resolve("icons"));
        assertEquals("A", store.current().find("a").orElseThrow().label());

        CountDownLatch broken = new CountDownLatch(1);
        CountDownLatch fixed = new CountDownLatch(1);
        store.watch(s -> (s.error() != null ? broken : fixed).countDown());

        Files.writeString(config, "[\n{\"id\": oops}]");
        assertTrue(broken.await(10, TimeUnit.SECONDS));
        assertEquals("buttons.json has an error near line 2", store.error());
        assertEquals(1, store.current().buttons().size());

        Files.writeString(config, ONE.replace("\"A\"", "\"New\""));
        assertTrue(fixed.await(10, TimeUnit.SECONDS));
        assertNull(store.error());
        assertEquals("New", store.current().find("a").orElseThrow().label());
    }

    @Test
    void reportsIncompleteButtons() throws IOException {
        Path config = dir.resolve("buttons.json");
        Files.writeString(config, "[{\"id\":\"a\",\"label\":\"A\",\"action\":\"keys\"}]");
        assertEquals("buttons.json: button 1 needs id, label, action and target",
                new ConfigStore(config, dir).error());
    }

    interface TestKernel32 extends Library {
        Pointer CreateFileMappingW(Pointer file, Pointer security, int protect, int high, int low, WString name);

        Pointer MapViewOfFile(Pointer mapping, int access, int high, int low, Pointer bytes);

        boolean CloseHandle(Pointer handle);

        boolean UnmapViewOfFile(Pointer view);
    }

    // Builds the same memory layout as MSI Afterburner.
    @Test
    void readsTheProcessorTemperatureFromAfterburner() {
        String name = "DeckPadTest" + System.nanoTime();
        assertNull(Afterburner.cpuTemperature(name));

        TestKernel32 kernel = Native.load("kernel32", TestKernel32.class);
        Pointer mapping = kernel.CreateFileMappingW(new Pointer(-1), null, 4, 0, 8192, new WString(name));
        Pointer view = kernel.MapViewOfFile(mapping, 2, 0, 0, null);
        try {
            int[] header = {0x4D41484D, 0x20000, 32, 2, 1324};
            view.write(0, header, 0, header.length);
            view.setString(32, "GPU temperature", "ISO-8859-1");
            view.setFloat(32 + 1300, 40f);
            view.setString(32 + 1324, "CPU temperature", "ISO-8859-1");
            view.setFloat(32 + 1324 + 1300, 61.6f);
            assertEquals(62, Afterburner.cpuTemperature(name));

            view.setFloat(32 + 1324 + 1300, Float.MAX_VALUE);
            assertNull(Afterburner.cpuTemperature(name));
        } finally {
            kernel.UnmapViewOfFile(view);
            kernel.CloseHandle(mapping);
        }
    }

    @Test
    void readsPcStats() throws Exception {
        PcStats stats = new PcStats();
        stats.message();
        Thread.sleep(1000);
        String message = stats.message();
        System.out.println(message);
        assertTrue(message.contains("\"ram\":"));
    }
}
