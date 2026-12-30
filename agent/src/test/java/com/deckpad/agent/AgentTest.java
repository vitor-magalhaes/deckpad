package com.deckpad.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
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

    private static JsonNode json(String text) throws IOException {
        return new ObjectMapper().readTree(text);
    }

    @Test
    void recognisesOnlySupportedShellys() throws IOException {
        assertEquals("cover", House.kindOf(json("{\"id\":\"a\",\"gen\":3,\"profile\":\"cover\",\"auth_en\":false}")));
        assertEquals("energy", House.kindOf(json("{\"type\":\"SHEM\",\"mac\":\"AB\",\"auth\":false}")));
        assertNull(House.kindOf(json("{\"id\":\"a\",\"gen\":2,\"profile\":\"switch\"}")));
        assertNull(House.kindOf(json("{\"id\":\"a\",\"gen\":3,\"profile\":\"cover\",\"auth_en\":true}")));
        assertNull(House.kindOf(json("[]")));
    }

    @Test
    void searchesOnlyHomeNetworks() {
        for (String network : new String[]{"192.168.1", "10.0.5", "172.16.0"}) {
            assertTrue(House.isPrivateNetwork(network), network);
        }
        for (String network : new String[]{null, "", "8.8.8", "192.168.1.5", "192.168.300", "172.32.0", "evil.com"}) {
            assertFalse(House.isPrivateNetwork(network), network);
        }
    }

    @Test
    void controlsBlindsAndKeepsTheirNames() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        HttpServer shelly = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        shelly.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().toString());
            byte[] body = "{\"state\":\"stopped\",\"pos_control\":true,\"current_pos\":40}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        shelly.start();
        try {
            Path file = dir.resolve("house.json");
            CountDownLatch read = new CountDownLatch(1);
            Energy energy = new Energy(dir.resolve("none.json"), dir.resolve("none"), ZoneId.of("Europe/Lisbon"));
            House house = new House(file, energy, m -> {
                if (m.contains("\"position\":40")) read.countDown();
            });
            JsonNode info = json("{\"id\":\"blind-x\",\"name\":null,\"gen\":3,\"profile\":\"cover\"}");
            house.found("192.0.2.1", info);
            house.found("127.0.0.1:" + shelly.getAddress().getPort(), info); // same device, new address

            assertTrue(house.command("blind-x", "position", 50).get(10, TimeUnit.SECONDS));
            assertEquals("/rpc/Cover.GoToPosition?id=0&pos=50", requests.get(0));
            assertTrue(read.await(10, TimeUnit.SECONDS));

            int before = requests.size();
            assertFalse(house.command("blind-x", "position", 101).get());
            assertFalse(house.command("blind-x", "Reboot", 0).get());
            assertFalse(house.command("other", "open", 0).get());
            assertEquals(before, requests.size());

            assertEquals(List.of(), house.commandAll("close").get(10, TimeUnit.SECONDS));
            assertTrue(requests.contains("/rpc/Cover.Close?id=0"));

            assertFalse(house.rename("blind-x", "  "));
            assertTrue(house.rename("blind-x", "Kitchen"));
            Files.writeString(file.resolveSibling("rooms.json"),
                    "{\"floors\":[[{\"name\":\"Studio\",\"scene\":\"studio\",\"devices\":[\"a\"]},{\"name\":\"Broken\"}],[]]}");
            JsonNode floors = json(new House(file, energy, m -> { }).message()).path("floors");
            assertEquals(1, floors.size());
            assertEquals(1, floors.get(0).size());
            assertEquals("studio", floors.get(0).get(0).path("scene").asText());
            assertEquals("Studio", floors.get(0).get(0).path("name").asText());
            JsonNode covers = json(new House(file, energy, m -> { }).message()).path("covers");
            assertEquals(1, covers.size());
            assertEquals("Kitchen", covers.get(0).path("name").asText());
        } finally {
            shelly.stop(0);
        }
    }

    @Test
    void climateUsesTheTool() throws Exception {
        // Stands in for the SmartThings tool: keeps its state in a file and records what it was asked.
        Path tool = dir.resolve("run.js");
        Files.writeString(tool, """
                const fs = require('fs'), path = require('path'), log = path.join(__dirname, 'log.txt');
                if (process.argv[2] === 'devices:commands') {
                    fs.appendFileSync(log, process.argv[3] + ' ' + fs.readFileSync(process.argv[5], 'utf8') + '\\n');
                } else {
                    const s = v => ({ value: v });
                    console.log(JSON.stringify([{ deviceId: 'ac-1', label: 'Studio', healthState: { state: 'ONLINE' },
                        components: [{ id: 'main', capabilities: [
                            { id: 'switch', status: { switch: s('on') } },
                            { id: 'airConditionerMode', status: { airConditionerMode: s('heat'), supportedAcModes: s(['cool', 'heat']) } },
                            { id: 'temperatureMeasurement', status: { temperature: s(17) } },
                            { id: 'thermostatCoolingSetpoint', status: { coolingSetpoint: s(24) } }] }] }]));
                }
                """);
        Path config = dir.resolve("smartthings.json");
        Files.writeString(config, new ObjectMapper().writeValueAsString(java.util.Map.of("cli", tool.toString())));
        CountDownLatch read = new CountDownLatch(1);
        Climate climate = new Climate(config, m -> read.countDown(), m -> { }, () -> true);
        climate.clientConnected();
        assertTrue(read.await(20, TimeUnit.SECONDS));
        JsonNode unit = json(climate.message()).path("units").get(0);
        assertTrue(unit.path("on").asBoolean());
        assertEquals(24, unit.path("target").asInt());
        assertEquals(17, unit.path("temperature").asInt());

        assertTrue(climate.command("ac-1", "target", "22").get(20, TimeUnit.SECONDS));
        assertTrue(climate.command("ac-1", "mode", "cool").get(20, TimeUnit.SECONDS));
        assertFalse(climate.command("ac-1", "target", "35").get());
        assertFalse(climate.command("ac-1", "mode", "wash").get());
        assertFalse(climate.command("other", "on", "").get());
        assertEquals(List.of(), climate.allOff().get(20, TimeUnit.SECONDS));
        List<String> asked = Files.readAllLines(dir.resolve("log.txt"));
        assertEquals(3, asked.size());
        assertTrue(asked.get(2).contains("\"off\""), asked.get(2));
        assertTrue(asked.get(0).contains("\"setCoolingSetpoint\",\"arguments\":[22]"), asked.get(0));
        assertTrue(asked.get(1).contains("\"setAirConditionerMode\",\"arguments\":[\"cool\"]"), asked.get(1));
    }

    @Test
    void hidesMetersWithNothingConnected() throws IOException {
        assertTrue(House.isUnused(json("{\"power\":-1.98,\"total\":0.0,\"total_returned\":0.0}")));
        assertFalse(House.isUnused(json("{\"power\":0,\"total\":12.5,\"total_returned\":0.0}")));
        assertFalse(House.isUnused(json("{\"power\":350,\"total\":0.0,\"total_returned\":0.0}")));
    }

    @Test
    void readsTheWeather() throws IOException {
        assertTrue(Weather.uri(41.1579, -8.6291).toString().contains("latitude=41.2&longitude=-8.6&"));
        JsonNode weather = Weather.parse(json("""
                {"current":{"time":"2026-12-30T19:15","temperature_2m":11.6,"weather_code":61,"is_day":0},
                 "hourly":{"time":["2026-12-30T19:00","2026-12-30T20:00","2026-12-30T21:00","2026-12-30T22:00","2026-12-30T23:00"],
                  "temperature_2m":[12,11,10,9,8.5],"weather_code":[61,3,3,3,0],"precipitation_probability":[80,60,40,20,5],"is_day":[0,0,0,0,0]},
                 "daily":{"time":["2026-12-30"],"weather_code":[61],"temperature_2m_max":[14.4],"temperature_2m_min":[7.8],
                  "precipitation_probability_max":[90]}}"""), "Here");
        assertEquals(12, weather.path("temperature").asInt());
        assertFalse(weather.path("day").asBoolean());
        assertEquals("20:00", weather.path("hours").get(0).path("time").asText());
        assertEquals("23:00", weather.path("hours").get(1).path("time").asText());
        assertEquals(8, weather.path("days").get(0).path("min").asInt());
        assertThrows(IOException.class, () -> Weather.parse(json("{}"), null));
    }

    private Energy energy(int billingDay) throws IOException {
        Path config = dir.resolve("energy.json");
        Files.writeString(config, """
                {"meter":"M","plan":"Test","billingDay":%d,"offPeakStart":"22:00","offPeakEnd":"08:00",
                 "peakPrice":0.2,"offPeakPrice":0.1,"powerPrice":0.5,"taxPerKwh":0.001,
                 "audiovisualPerMonth":2.85,"feePerMonth":0.07,"vat":0.23,"reducedVat":0.06,"reducedVatKwh":200}
                """.formatted(billingDay));
        return new Energy(config, dir.resolve("history.json"), ZoneId.of("Europe/Lisbon"));
    }

    @Test
    void addsEveryPartOfTheBill() throws IOException {
        energy(1);
        var tariff = new ObjectMapper().readValue(dir.resolve("energy.json").toFile(), Energy.Tariff.class);
        // 300 kWh in 30 days: two thirds with 6% VAT. Power, fee and tax with 23%.
        double expected = (200 * 0.2 + 100 * 0.1) * (1 + (2 * 0.06 + 0.23) / 3)
                + (15 + 0.07 + 0.3) * 1.23 + 2.85 * 1.06;
        assertEquals(expected, tariff.cost(new Energy.Usage(200, 100), 30, 30), 1e-9);
        assertEquals((0.5 + 0.07 / 30) * 1.23 + 0.095 * 1.06, tariff.cost(new Energy.Usage(0, 0), 1, 30), 1e-9);
    }

    @Test
    void countsEnergyWhileThePcWasOff() throws IOException {
        Instant evening = Instant.parse("2026-12-30T20:00:00Z");
        energy(29).record(evening, 1000, 0);
        // Read again after a restart: 12 hours, 4 on the 30th (2 off-peak) and 8 off-peak on the 31st.
        Energy energy = energy(29);
        energy.record(evening.plusSeconds(12 * 3600), 13000, 0);
        JsonNode bill = energy.bill(evening.plusSeconds(12 * 3600));
        assertEquals(8, bill.path("todayKwh").asDouble());
        assertEquals(12, bill.path("periodKwh").asDouble());
        JsonNode days = energy.days(evening.plusSeconds(12 * 3600));
        assertEquals(30, days.size());
        assertFalse(days.get(0).has("peak")); // unknown, not zero
        assertEquals(2, days.get(28).path("peak").asDouble());
        assertEquals(2, days.get(28).path("offPeak").asDouble());
        assertEquals(8, days.get(29).path("offPeak").asDouble());
        assertEquals(bill.path("todayCost"), days.get(29).path("cost"));
        assertEquals("2026-12-29", bill.path("from").asText());
        assertEquals("2027-01-28", bill.path("to").asText());
        assertFalse(bill.has("forecastCost"));

        // A counter that went back adds nothing.
        energy.record(evening.plusSeconds(13 * 3600), 5, 0);
        assertEquals(12, energy.bill(evening.plusSeconds(13 * 3600)).path("periodKwh").asDouble());
    }

    @Test
    void forecastsTheBill() throws IOException {
        Energy energy = energy(1);
        Instant start = Instant.parse("2026-11-26T00:00:00Z");
        // 24 kWh each day, evenly: 14 at the high price and 10 at the low one.
        for (int hour = 0; hour <= 10 * 24; hour++) {
            energy.record(start.plusSeconds(hour * 3600L), hour * 1000, 0);
        }
        JsonNode bill = energy.bill(start.plusSeconds(10 * 86400L)); // 6 December, 00:00
        assertEquals(24 * 31, bill.path("forecastKwh").asDouble(), 0.01);
        assertEquals(24, bill.path("averageKwh").asDouble(), 0.01);
        var tariff = new ObjectMapper().readValue(dir.resolve("energy.json").toFile(), Energy.Tariff.class);
        assertEquals(tariff.cost(new Energy.Usage(14 * 31, 10 * 31), 31, 31), bill.path("forecastCost").asDouble(), 0.01);
    }

    @Test
    void keepsABrokenHistoryAndRejectsWrongPrices() throws IOException {
        Files.writeString(dir.resolve("history.json"), "{\"days\":");
        assertNull(energy(1).bill(Instant.now()));
        assertTrue(Files.exists(dir.resolve("history.json.broken")));
        assertNull(energy(0).meter());
    }

    @Test
    void findsTheStartOfTheBillingPeriod() {
        assertEquals(LocalDate.of(2026, 12, 29), Energy.periodStart(LocalDate.of(2027, 1, 28), 29));
        assertEquals(LocalDate.of(2027, 1, 29), Energy.periodStart(LocalDate.of(2027, 1, 29), 29));
        assertEquals(LocalDate.of(2027, 2, 28), Energy.periodStart(LocalDate.of(2027, 3, 1), 31));
    }
}
