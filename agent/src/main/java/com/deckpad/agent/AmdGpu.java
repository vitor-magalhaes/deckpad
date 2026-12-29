package com.deckpad.agent;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import java.util.ArrayList;
import java.util.List;

/** Load and temperature of an AMD graphics card, through the library installed with its driver. */
class AmdGpu {

    record Reading(Integer load, Integer temperature) {}

    interface Allocator extends Callback {
        Pointer invoke(int size);
    }

    private interface Adl extends Library {
        int ADL2_Main_Control_Create(Allocator allocator, int onlyConnected, PointerByReference context);

        int ADL2_Adapter_NumberOfAdapters_Get(Pointer context, IntByReference count);

        int ADL2_Adapter_ASICFamilyType_Get(Pointer context, int adapter, IntByReference types, IntByReference valid);

        int ADL2_New_QueryPMLogData_Get(Pointer context, int adapter, Pointer output);
    }

    private static final int DISCRETE = 1;
    // Output: an int with the size, then 256 pairs of ints (supported, value).
    private static final int OUTPUT_BYTES = 4 + 256 * 8;
    private static final int SENSOR_EDGE_TEMPERATURE = 8;
    private static final int SENSOR_LOAD = 19;

    // Kept as fields: the native library uses them for as long as it is loaded.
    private final List<Memory> allocated = new ArrayList<>();
    private final Allocator allocator = size -> {
        Memory memory = new Memory(Math.max(1, size));
        allocated.add(memory);
        return memory;
    };
    private final Adl adl;
    private final Pointer context;
    private final int adapter;

    private AmdGpu() {
        adl = Native.load("atiadlxx", Adl.class);
        PointerByReference reference = new PointerByReference();
        if (adl.ADL2_Main_Control_Create(allocator, 1, reference) != 0) {
            throw new IllegalStateException("driver library did not start");
        }
        context = reference.getValue();
        adapter = findAdapter();
    }

    /** Null when there is no supported AMD card. */
    static AmdGpu find() {
        try {
            return new AmdGpu();
        } catch (UnsatisfiedLinkError | IllegalStateException e) {
            System.out.println("No AMD graphics card data: " + e.getMessage());
            return null;
        }
    }

    // A graphics card is preferred over the graphics inside the processor.
    private int findAdapter() {
        IntByReference count = new IntByReference();
        adl.ADL2_Adapter_NumberOfAdapters_Get(context, count);
        int fallback = -1;
        for (int i = 0; i < count.getValue(); i++) {
            if (read(i) == null) {
                continue;
            }
            IntByReference types = new IntByReference();
            IntByReference valid = new IntByReference();
            int status = adl.ADL2_Adapter_ASICFamilyType_Get(context, i, types, valid);
            if (status == 0 && (types.getValue() & valid.getValue() & DISCRETE) != 0) {
                return i;
            }
            if (fallback < 0) {
                fallback = i;
            }
        }
        if (fallback < 0) {
            throw new IllegalStateException("no adapter with sensors");
        }
        return fallback;
    }

    /** Null if the driver does not answer, for example while it restarts. */
    Reading read() {
        return read(adapter);
    }

    private Reading read(int index) {
        try (Memory output = new Memory(OUTPUT_BYTES)) {
            output.clear();
            output.setInt(0, OUTPUT_BYTES);
            if (adl.ADL2_New_QueryPMLogData_Get(context, index, output) != 0) {
                return null;
            }
            Integer load = sensor(output, SENSOR_LOAD);
            Integer temperature = sensor(output, SENSOR_EDGE_TEMPERATURE);
            return load == null && temperature == null ? null : new Reading(load, temperature);
        }
    }

    private static Integer sensor(Memory output, int id) {
        long offset = 4 + id * 8L;
        return output.getInt(offset) != 0 ? output.getInt(offset + 4) : null;
    }
}
