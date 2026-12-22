package com.deckpad.tablet;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class MainActivity extends Activity {

    // Replace with your PC's local IP (see `ipconfig` on the PC).
    private static final String AGENT_URL = "ws://192.168.0.177:8080/ws";
    private static final long RECONNECT_DELAY_MS = 3000;

    // The ping keeps the connection alive while the tablet is idle.
    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .build();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable reconnectTask = new Runnable() {
        @Override
        public void run() {
            connect();
        }
    };

    private WebSocket socket;
    private boolean connected = false;
    private boolean destroyed = false;
    private String pendingMessage;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);

        status = new TextView(this);
        status.setText("Connecting...");
        status.setTextSize(24);
        status.setGravity(Gravity.CENTER);
        status.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connect();
            }
        });

        Button spotify = new Button(this);
        spotify.setText("Spotify");
        spotify.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send("{\"action\":\"open\",\"target\":\"spotify:\"}");
            }
        });

        root.addView(status);
        root.addView(spotify);
        setContentView(root);

        connect();
    }

    private void connect() {
        handler.removeCallbacks(reconnectTask);
        if (socket != null) {
            socket.cancel();
        }
        connected = false;
        status.setText("Connecting...");

        Request request = new Request.Builder().url(AGENT_URL).build();
        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(final WebSocket ws, Response response) {
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ws != socket) return; // ignore old sockets
                        connected = true;
                        status.setText("Connected");
                        if (pendingMessage != null) {
                            ws.send(pendingMessage);
                            pendingMessage = null;
                        }
                    }
                });
            }

            @Override
            public void onFailure(final WebSocket ws, Throwable t, Response response) {
                onLost(ws);
            }

            @Override
            public void onClosed(final WebSocket ws, int code, String reason) {
                onLost(ws);
            }
        });
    }

    private void onLost(final WebSocket ws) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (ws != socket || destroyed) return; // ignore old sockets
                connected = false;
                status.setText("Disconnected, retrying...");
                handler.postDelayed(reconnectTask, RECONNECT_DELAY_MS);
            }
        });
    }

    private void send(String json) {
        if (connected && socket != null && socket.send(json)) {
            return;
        }
        // Not connected: remember the command, reconnect, and send it on open.
        pendingMessage = json;
        connect();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (socket != null) {
            socket.cancel();
        }
    }
}