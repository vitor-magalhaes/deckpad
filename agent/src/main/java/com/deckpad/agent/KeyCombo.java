package com.deckpad.agent;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Presses keyboard shortcuts such as "ctrl+shift+m", "win+printscreen" or "f13". */
public class KeyCombo {

    private interface User32 extends Library {
        User32 INSTANCE = Native.load("user32", User32.class);

        void keybd_event(byte bVk, byte bScan, int dwFlags, Pointer dwExtraInfo);

        int MapVirtualKeyW(int uCode, int uMapType);
    }

    private static final int KEYEVENTF_EXTENDEDKEY = 0x1;
    private static final int KEYEVENTF_KEYUP = 0x2;
    private static final long HOLD_MS = 60; // some programs miss a shorter press

    private static final Map<String, Integer> NAMED = Map.ofEntries(
            Map.entry("ctrl", 0x11), Map.entry("shift", 0x10), Map.entry("alt", 0x12), Map.entry("win", 0x5B),
            Map.entry("enter", 0x0D), Map.entry("esc", 0x1B), Map.entry("space", 0x20), Map.entry("tab", 0x09),
            Map.entry("backspace", 0x08), Map.entry("delete", 0x2E), Map.entry("insert", 0x2D),
            Map.entry("home", 0x24), Map.entry("end", 0x23), Map.entry("pageup", 0x21), Map.entry("pagedown", 0x22),
            Map.entry("left", 0x25), Map.entry("up", 0x26), Map.entry("right", 0x27), Map.entry("down", 0x28),
            Map.entry("printscreen", 0x2C), Map.entry("pause", 0x13));

    private static final Set<Integer> EXTENDED =
            Set.of(0x5B, 0x2E, 0x2D, 0x24, 0x23, 0x21, 0x22, 0x25, 0x26, 0x27, 0x28, 0x2C);

    /** Virtual-key codes in the order they are pressed. Empty if any name is unknown. */
    static List<Integer> parse(String combo) {
        List<Integer> keys = new ArrayList<>();
        if (combo == null) {
            return keys;
        }
        for (String part : combo.toLowerCase(Locale.ROOT).split("\\+", -1)) {
            String name = part.trim();
            Integer code = NAMED.get(name);
            if (code == null && name.matches("[a-z0-9]")) {
                code = (int) Character.toUpperCase(name.charAt(0));
            } else if (code == null && name.matches("f([1-9]|1[0-9]|2[0-4])")) {
                code = 0x70 + Integer.parseInt(name.substring(1)) - 1;
            }
            if (code == null) {
                return List.of();
            }
            keys.add(code);
        }
        return keys;
    }

    public static synchronized boolean press(String combo) {
        List<Integer> keys = parse(combo);
        if (keys.isEmpty()) {
            System.out.println("Unknown keyboard shortcut: " + combo);
            return false;
        }
        for (int key : keys) {
            send(key, 0);
        }
        try {
            Thread.sleep(HOLD_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            for (int i = keys.size() - 1; i >= 0; i--) {
                send(keys.get(i), KEYEVENTF_KEYUP);
            }
        }
        System.out.println("Keyboard shortcut: " + combo);
        return true;
    }

    private static void send(int key, int flags) {
        int scan = User32.INSTANCE.MapVirtualKeyW(key, 0);
        int extended = EXTENDED.contains(key) ? KEYEVENTF_EXTENDEDKEY : 0;
        User32.INSTANCE.keybd_event((byte) key, (byte) scan, flags | extended, null);
    }
}
