package com.deckpad.tablet;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DiscoveryTest {

    // The agent has a test with the same values, so both sides stay compatible.
    @Test
    public void proofMatchesTheAgent() throws Exception {
        byte[] key = Discovery.deriveKey("ABCD2345");
        assertEquals("8addd7d17ece4bd8a6f6ae67c3256f95a7711dd015409e4f6cf7020111ce804d",
                Discovery.proof(key, "00112233445566778899aabbccddeeff", "192.168.1.50", 8080));
    }
}
