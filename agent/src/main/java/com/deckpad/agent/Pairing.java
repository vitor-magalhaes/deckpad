package com.deckpad.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;

public class Pairing {

    // No 0/O or 1/I, so the code is easy to type on the tablet.
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int LENGTH = 8;

    private final String token;

    public Pairing(Path path) throws IOException {
        if (Files.exists(path)) {
            token = Files.readString(path).trim().toUpperCase();
        } else {
            SecureRandom random = new SecureRandom();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < LENGTH; i++) {
                sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            token = sb.toString();
            Files.writeString(path, token);
        }
    }

    public String token() {
        return token;
    }

    public boolean matches(String candidate) {
        if (candidate == null) {
            return false;
        }
        return MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                candidate.trim().toUpperCase().getBytes(StandardCharsets.UTF_8));
    }
}