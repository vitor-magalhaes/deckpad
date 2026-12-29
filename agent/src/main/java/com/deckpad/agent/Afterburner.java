package com.deckpad.agent;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;

/**
 * Processor temperature as measured by MSI Afterburner, which shares its readings in memory while
 * it is open. Windows itself only gives this value to programs with their own driver.
 */
class Afterburner {

    static final String MEMORY_NAME = "MAHMSharedMemory";
    private static final int SIGNATURE = 0x4D41484D; // "MAHM"
    private static final int FILE_MAP_READ = 4;

    // Each entry starts with five texts of 260 bytes. The first is the name, and the value follows them.
    private static final int VALUE_OFFSET = 5 * 260;
    private static final String CPU_TEMPERATURE = "CPU temperature";

    private interface Kernel32 extends Library {
        Kernel32 INSTANCE = Native.load("kernel32", Kernel32.class);

        Pointer OpenFileMappingW(int access, boolean inherit, WString name);

        Pointer MapViewOfFile(Pointer mapping, int access, int offsetHigh, int offsetLow, Pointer bytes);

        boolean UnmapViewOfFile(Pointer view);

        boolean CloseHandle(Pointer handle);
    }

    /** Degrees Celsius, or null while Afterburner is closed or does not measure it. */
    static Integer cpuTemperature() {
        return cpuTemperature(MEMORY_NAME);
    }

    static Integer cpuTemperature(String memoryName) {
        Pointer mapping = Kernel32.INSTANCE.OpenFileMappingW(FILE_MAP_READ, false, new WString(memoryName));
        if (mapping == null) {
            return null;
        }
        try {
            Pointer view = Kernel32.INSTANCE.MapViewOfFile(mapping, FILE_MAP_READ, 0, 0, null);
            if (view == null) {
                return null;
            }
            try {
                return read(view);
            } finally {
                Kernel32.INSTANCE.UnmapViewOfFile(view);
            }
        } finally {
            Kernel32.INSTANCE.CloseHandle(mapping);
        }
    }

    // Header: signature, version, header size, number of entries, entry size.
    private static Integer read(Pointer view) {
        if (view.getInt(0) != SIGNATURE) {
            return null;
        }
        int headerSize = view.getInt(8);
        int entries = view.getInt(12);
        int entrySize = view.getInt(16);
        if (entrySize < VALUE_OFFSET + 4 || entries < 0 || entries > 1024) {
            return null;
        }
        for (int i = 0; i < entries; i++) {
            long entry = headerSize + (long) i * entrySize;
            if (CPU_TEMPERATURE.equals(view.getString(entry, "ISO-8859-1"))) {
                float value = view.getFloat(entry + VALUE_OFFSET);
                // A huge number means "not available".
                return value > 0 && value < 150 ? Math.round(value) : null;
            }
        }
        return null;
    }
}
