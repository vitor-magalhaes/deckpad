package com.deckpad.tablet;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class MainActivity extends Activity {

    private static final long RECONNECT_DELAY_MS = 3000;
    private static final int CLOSE_UNAUTHORIZED = 4001;
    private static final int COLUMNS = 3;
    private static final int ROW_HEIGHT_DP = 140;
    private static final int MARGIN_DP = 6;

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
    private LinearLayout grid;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        status = new TextView(this);
        status.setText("Connecting...");
        status.setTextSize(18);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(12), dp(12), dp(12), dp(12));
        status.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connect();
            }
        });
        status.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showSettings();
                return true;
            }
        });

        ScrollView scroll = new ScrollView(this);
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        root.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        if (agentUrl() == null) {
            status.setText("Not configured (long-press here)");
            showSettings();
        } else {
            connect();
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("deckpad", MODE_PRIVATE);
    }

    private String agentUrl() {
        String host = prefs().getString("host", "").trim();
        String token = prefs().getString("token", "").trim();
        if (host.isEmpty() || token.isEmpty()) {
            return null;
        }
        return "ws://" + host + ":8080/ws?token=" + token;
    }

    private void showSettings() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));

        final EditText host = new EditText(this);
        host.setHint("PC IP (e.g. 192.168.1.50)");
        host.setSingleLine(true);
        host.setText(prefs().getString("host", ""));

        final EditText token = new EditText(this);
        token.setHint("Pairing code");
        token.setSingleLine(true);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        token.setText(prefs().getString("token", ""));

        form.addView(host);
        form.addView(token);

        new AlertDialog.Builder(this)
                .setTitle("Connect to PC")
                .setView(form)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        prefs().edit()
                                .putString("host", host.getText().toString().trim())
                                .putString("token", token.getText().toString().trim())
                                .apply();
                        connect();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void connect() {
        handler.removeCallbacks(reconnectTask);
        if (socket != null) {
            socket.cancel();
        }
        connected = false;

        String url = agentUrl();
        if (url == null) {
            status.setText("Not configured (long-press here)");
            return;
        }
        status.setText("Connecting...");

        Request request;
        try {
            request = new Request.Builder().url(url).build();
        } catch (IllegalArgumentException e) {
            status.setText("Invalid IP (long-press here to change)");
            return;
        }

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
            public void onMessage(final WebSocket ws, final String text) {
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ws != socket) return;
                        handleMessage(text);
                    }
                });
            }

            @Override
            public void onClosing(WebSocket ws, int code, String reason) {
                ws.close(1000, null);
            }

            @Override
            public void onFailure(final WebSocket ws, Throwable t, Response response) {
                onLost(ws, false);
            }

            @Override
            public void onClosed(final WebSocket ws, int code, String reason) {
                onLost(ws, code == CLOSE_UNAUTHORIZED);
            }
        });
    }

    private void handleMessage(String text) {
        try {
            JSONObject msg = new JSONObject(text);
            String type = msg.optString("type");
            if ("buttons".equals(type)) {
                showButtons(msg.getJSONArray("buttons"));
            } else if ("result".equals(type)) {
                if ("ok".equals(msg.optString("status"))) {
                    status.setText("Connected");
                } else {
                    status.setText("Action failed: " + msg.optString("id"));
                }
            }
        } catch (JSONException e) {
            status.setText("Invalid message from agent");
        }
    }

    private void showButtons(JSONArray buttons) throws JSONException {
        grid.removeAllViews();
        LinearLayout row = null;

        for (int i = 0; i < buttons.length(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));
            }

            JSONObject b = buttons.getJSONObject(i);
            final String id = b.getString("id");

            Button button = new Button(this);
            button.setText(b.getString("label"));
            button.setTextSize(18);
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    send(pressMessage(id));
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            lp.setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP));
            row.addView(button, lp);
        }

        // Fill the last row so every button keeps the same size.
        int remainder = buttons.length() % COLUMNS;
        if (remainder != 0 && row != null) {
            for (int i = remainder; i < COLUMNS; i++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            }
        }
    }

    private String pressMessage(String id) {
        try {
            return new JSONObject().put("type", "press").put("id", id).toString();
        } catch (JSONException e) {
            return null;
        }
    }

    private void onLost(final WebSocket ws, final boolean unauthorized) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (ws != socket || destroyed) return; // ignore old sockets
                connected = false;
                if (unauthorized) {
                    status.setText("Wrong pairing code (long-press here to change)");
                    return; // do not retry with a wrong code
                }
                status.setText("Disconnected, retrying...");
                handler.postDelayed(reconnectTask, RECONNECT_DELAY_MS);
            }
        });
    }

    private void send(String json) {
        if (json == null) return;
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