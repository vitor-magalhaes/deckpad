package com.deckpad.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.management.OperatingSystemMXBean;

import java.lang.management.ManagementFactory;

/** Load of the processor, memory and graphics card. Values that cannot be read are left out. */
public class PcStats {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final OperatingSystemMXBean system =
            (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private final AmdGpu gpu = AmdGpu.find();

    public String message() {
        ObjectNode msg = MAPPER.createObjectNode();
        msg.put("type", "stats");
        double cpu = system.getCpuLoad();
        if (cpu >= 0) {
            msg.put("cpu", Math.round(cpu * 100));
        }
        Integer cpuTemperature = Afterburner.cpuTemperature();
        if (cpuTemperature != null) {
            msg.put("cpuTemp", cpuTemperature);
        }
        long total = system.getTotalMemorySize();
        if (total > 0) {
            msg.put("ram", Math.round(100.0 * (total - system.getFreeMemorySize()) / total));
        }
        AmdGpu.Reading reading = gpu != null ? gpu.read() : null;
        if (reading != null && reading.load() != null) {
            msg.put("gpu", reading.load());
        }
        if (reading != null && reading.temperature() != null) {
            msg.put("gpuTemp", reading.temperature());
        }
        return msg.toString();
    }
}
