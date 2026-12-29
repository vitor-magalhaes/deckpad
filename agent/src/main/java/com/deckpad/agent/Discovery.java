package com.deckpad.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Answers tablets that look for the PC with a UDP broadcast, so nobody has to type an IP address.
 * The pairing code is never sent. The answer proves that this agent knows it, and the proof covers
 * the address, so another device cannot reuse it to pose as the PC.
 */
public class Discovery {

    static final int PORT = 47800;
    private static final Pattern REQUEST = Pattern.compile("DECKPAD1 ([0-9a-f]{32})");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    // A slow key derivation, because the pairing code is short enough to guess offline otherwise.
    private static final int KEY_ITERATIONS = 20000;

    private final byte[] key;
    private final int agentPort;
    private final String name;

    public Discovery(String pairingCode, int agentPort) throws GeneralSecurityException {
        this.key = deriveKey(pairingCode);
        this.agentPort = agentPort;
        String computer = System.getenv("COMPUTERNAME");
        this.name = computer != null ? computer : "PC";
    }

    public void start() {
        Thread thread = new Thread(this::run, "discovery");
        thread.setDaemon(true);
        thread.start();
    }

    private void run() {
        try (DatagramSocket socket = new DatagramSocket(PORT)) {
            System.out.println("Discovery listening on UDP port " + PORT);
            byte[] buffer = new byte[256];
            while (true) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(packet);
                    String text = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                    Matcher request = REQUEST.matcher(text);
                    if (request.matches()) {
                        byte[] answer = answer(request.group(1), localAddressTowards(packet.getSocketAddress()));
                        socket.send(new DatagramPacket(answer, answer.length, packet.getSocketAddress()));
                    }
                } catch (IOException | GeneralSecurityException e) {
                    System.out.println("Discovery request ignored: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.out.println("Discovery is off, the tablet needs the IP address: " + e.getMessage());
        }
    }

    // The PC can have several addresses (Docker, VPN, ...). This is the one the tablet will see.
    private static String localAddressTowards(SocketAddress remote) throws IOException {
        try (DatagramSocket probe = new DatagramSocket()) {
            probe.connect(remote);
            InetAddress local = probe.getLocalAddress();
            return local.getHostAddress();
        }
    }

    private byte[] answer(String nonce, String address) throws IOException, GeneralSecurityException {
        ObjectNode msg = MAPPER.createObjectNode();
        msg.put("type", "deckpad");
        msg.put("name", name);
        msg.put("port", agentPort);
        msg.put("proof", proof(key, nonce, address, agentPort));
        return MAPPER.writeValueAsBytes(msg);
    }

    // The tablet app computes the same two values in its own Discovery class.
    static byte[] deriveKey(String pairingCode) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(pairingCode.toCharArray(),
                "deckpad-discovery".getBytes(StandardCharsets.UTF_8), KEY_ITERATIONS, 160);
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
    }

    static String proof(byte[] key, String nonce, String address, int port) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        String text = nonce + "|" + address + "|" + port;
        return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    }
}
