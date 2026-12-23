package com.deckpad.agent;

import java.awt.AWTException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.Toolkit;
import java.awt.TrayIcon;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;

public class Tray {

    public static void init(String pairingCode, int port, Runnable onQuit) {
        if (!SystemTray.isSupported()) {
            System.out.println("System tray not supported, running without an icon");
            return;
        }

        PopupMenu menu = new PopupMenu();

        MenuItem status = new MenuItem("DeckPad agent running on port " + port);
        status.setEnabled(false);

        MenuItem code = new MenuItem("Pairing code: " + pairingCode);
        code.setEnabled(false);

        MenuItem copy = new MenuItem("Copy pairing code");
        copy.addActionListener(e -> Toolkit.getDefaultToolkit()
                .getSystemClipboard()
                .setContents(new StringSelection(pairingCode), null));

        MenuItem quit = new MenuItem("Quit");
        quit.addActionListener(e -> onQuit.run());

        menu.add(status);
        menu.add(code);
        menu.add(copy);
        menu.addSeparator();
        menu.add(quit);

        TrayIcon icon = new TrayIcon(createIcon(), "DeckPad agent", menu);
        icon.setImageAutoSize(true);

        try {
            SystemTray.getSystemTray().add(icon);
        } catch (AWTException e) {
            System.out.println("Could not add tray icon: " + e.getMessage());
            return;
        }

        icon.displayMessage("DeckPad", "Agent is running", TrayIcon.MessageType.INFO);
    }

    private static Image createIcon() {
        int size = 64;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g.setColor(new Color(0x1E88E5));
        g.fillRoundRect(2, 2, 60, 60, 16, 16);

        g.setColor(Color.WHITE);
        int square = 18;
        int gap = 6;
        int start = (size - (2 * square + gap)) / 2;
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 2; col++) {
                g.fillRoundRect(start + col * (square + gap), start + row * (square + gap),
                        square, square, 5, 5);
            }
        }

        g.dispose();
        return img;
    }
}