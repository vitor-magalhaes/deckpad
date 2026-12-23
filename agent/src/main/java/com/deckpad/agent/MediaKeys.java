package com.deckpad.agent;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.util.Map;

public class MediaKeys {

    public interface User32 extends Library {
        User32 INSTANCE = Native.load("user32", User32.class);

        void keybd_event(byte bVk, byte bScan, int dwFlags, Pointer dwExtraInfo);
    }

    private static final int KEYEVENTF_EXTENDEDKEY = 0x1;
    private static final int KEYEVENTF_KEYUP = 0x2;

    // Windows virtual-key codes for the media keys.
    private static final Map<String, Integer> KEYS = Map.of(
            "play_pause", 0xB3,
            "next", 0xB0,
            "previous", 0xB1,
            "stop", 0xB2,
            "volume_up", 0xAF,
            "volume_down", 0xAE,
            "mute", 0xAD
    );

    public static boolean press(String name) {
        Integer vk = KEYS.get(name);
        if (vk == null) {
            System.out.println("Unknown media key: " + name);
            return false;
        }
        byte code = (byte) vk.intValue();
        User32.INSTANCE.keybd_event(code, (byte) 0, KEYEVENTF_EXTENDEDKEY, null);
        User32.INSTANCE.keybd_event(code, (byte) 0, KEYEVENTF_EXTENDEDKEY | KEYEVENTF_KEYUP, null);
        System.out.println("Media key: " + name);
        return true;
    }
}