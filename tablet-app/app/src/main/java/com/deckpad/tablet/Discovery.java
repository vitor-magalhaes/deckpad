package com.deckpad.tablet;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Finds the PC on the local network with a UDP broadcast. An answer only counts if it proves that
 * the sender knows the pairing code, so the code is never sent to some other device.
 */
final class Discovery {

    private static final int PORT = 47800;
    private static final int TIMEOUT_MS = 2000;
    private static final int KEY_ITERATIONS = 20000;
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    static final class Result {
        final String host; // "ip:port", or null if the PC was not found
        final String otherPc; // name of a PC that answered but uses another pairing code, or null

        Result(String host, String otherPc) {
            this.host = host;
            this.otherPc = otherPc;
        }
    }

    // Deriving the key takes a moment on an old tablet, so it is done once per pairing code.
    private String keyCode;
    private byte[] key;

    /** Blocks for up to a few seconds: call it on a background thread. */
    synchronized Result search(String pairingCode) {
        String otherPc = null;
        try {
            String code = pairingCode.trim().toUpperCase(Locale.ROOT);
            if (!code.equals(keyCode)) {
                key = deriveKey(code);
                keyCode = code;
            }
            String nonce = randomNonce();
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.setBroadcast(true);
                sendRequest(socket, nonce);

                byte[] buffer = new byte[512];
                long deadline = System.nanoTime() + TIMEOUT_MS * 1000000L;
                while (true) {
                    int left = (int) ((deadline - System.nanoTime()) / 1000000L);
                    if (left <= 0) break;
                    socket.setSoTimeout(left);
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    String address = packet.getAddress().getHostAddress();
                    try {
                        JSONObject msg = new JSONObject(new String(buffer, 0, packet.getLength(), UTF_8));
                        if (!"deckpad".equals(msg.optString("type"))) continue;
                        int port = msg.getInt("port");
                        String expected = proof(key, nonce, address, port);
                        if (MessageDigest.isEqual(expected.getBytes(UTF_8),
                                msg.optString("proof").getBytes(UTF_8))) {
                            return new Result(address + ":" + port, null);
                        }
                        otherPc = msg.optString("name", "PC");
                    } catch (JSONException e) {
                        // Not from a DeckPad agent.
                    }
                }
            }
        } catch (SocketTimeoutException e) {
            // Nobody (else) answered.
        } catch (IOException | GeneralSecurityException e) {
            // No network: the caller tries again later.
        }
        return new Result(null, otherPc);
    }

    private static void sendRequest(DatagramSocket socket, String nonce) throws IOException {
        byte[] request = ("DECKPAD1 " + nonce).getBytes(UTF_8);
        Set<InetAddress> targets = new LinkedHashSet<InetAddress>();
        targets.add(InetAddress.getByName("255.255.255.255"));
        for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            for (InterfaceAddress address : network.getInterfaceAddresses()) {
                if (address.getBroadcast() != null) {
                    targets.add(address.getBroadcast());
                }
            }
        }
        IOException failure = null;
        boolean sent = false;
        for (InetAddress target : targets) {
            try {
                socket.send(new DatagramPacket(request, request.length, target, PORT));
                sent = true;
            } catch (IOException e) {
                failure = e;
            }
        }
        if (!sent) throw failure;
    }

    private static String randomNonce() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return hex(bytes);
    }

    // The agent computes the same two values in its own Discovery class.
    static byte[] deriveKey(String pairingCode) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(pairingCode.toCharArray(),
                "deckpad-discovery".getBytes(UTF_8), KEY_ITERATIONS, 160);
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
    }

    static String proof(byte[] key, String nonce, String address, int port) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return hex(mac.doFinal((nonce + "|" + address + "|" + port).getBytes(UTF_8)));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        }
        return sb.toString();
    }
}
