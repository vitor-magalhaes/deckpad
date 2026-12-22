package com.deckpad.agent;

import java.io.IOException;
import java.util.regex.Pattern;

public class ActionExecutor {

    // Only these kinds of targets are allowed, to avoid running arbitrary commands.
    private static final Pattern ALLOWED =
            Pattern.compile("^(spotify:|steam://|discord://|https://)[\\w:/.?=&%#@+~,-]*$");

    public static boolean open(String target) {
        if (target == null || !ALLOWED.matcher(target).matches()) {
            System.out.println("Blocked target: " + target);
            return false;
        }
        try {
            new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", target).start();
            System.out.println("Opened: " + target);
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }
}