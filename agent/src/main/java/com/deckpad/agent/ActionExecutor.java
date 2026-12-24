package com.deckpad.agent;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public class ActionExecutor {

    // Only these kinds of URLs are allowed, to avoid running arbitrary commands.
    private static final Pattern ALLOWED =
            Pattern.compile("^(spotify:|steam://|discord://|https://)[\\w:/.?=&%#@+~,-]*$");

    // Only these file types can be launched.
    private static final Set<String> LAUNCHABLE = Set.of(".lnk", ".exe", ".url");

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

    public static boolean launch(String path) {
        if (path == null) {
            return false;
        }
        File file = new File(path);
        String name = file.getName().toLowerCase(Locale.ROOT);
        boolean allowed = LAUNCHABLE.stream().anyMatch(name::endsWith);
        if (!allowed || !file.isFile()) {
            System.out.println("Blocked or missing file: " + path);
            return false;
        }
        try {
            // Same mechanism as open(): lets Windows run the shortcut like a double-click.
            new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", file.getAbsolutePath()).start();
            System.out.println("Launched: " + file.getAbsolutePath());
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }
}