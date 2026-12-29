package com.deckpad.agent;

import com.sun.jna.Library;
import com.sun.jna.Native;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class SystemActions {

    private interface PowrProf extends Library {
        PowrProf INSTANCE = Native.load("powrprof", PowrProf.class);

        // The Windows type is BOOLEAN, which is one byte.
        byte SetSuspendState(byte hibernate, byte force, byte disableWakeEvents);
    }

    private interface User32 extends Library {
        User32 INSTANCE = Native.load("user32", User32.class);

        boolean LockWorkStation();
    }

    public static boolean run(String name) {
        switch (String.valueOf(name)) {
            case "sleep" -> {
                System.out.println("Going to sleep");
                // Leaves time for the answer to reach the tablet.
                CompletableFuture.delayedExecutor(1, TimeUnit.SECONDS).execute(() -> {
                    if (PowrProf.INSTANCE.SetSuspendState((byte) 0, (byte) 0, (byte) 0) == 0) {
                        System.out.println("Windows refused to sleep, error " + Native.getLastError());
                    }
                });
                return true;
            }
            case "lock" -> {
                return User32.INSTANCE.LockWorkStation();
            }
            default -> {
                System.out.println("Unknown system action: " + name);
                return false;
            }
        }
    }

    /** The tablet asks for a second tap before actions that interrupt what is happening on the PC. */
    public static boolean needsConfirmation(ButtonConfig.Button button) {
        return "system".equals(button.action()) && "sleep".equals(button.target());
    }
}
