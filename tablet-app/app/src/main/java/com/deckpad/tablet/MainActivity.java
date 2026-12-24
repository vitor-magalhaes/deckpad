package com.deckpad.tablet;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class MainActivity extends Activity {

    private static final long RECONNECT_DELAY_MS = 3000;
    private static final int CLOSE_UNAUTHORIZED = 4001;
    private static final int COLUMNS = 4;
    private static final int ROW_HEIGHT_DP = 160;
    private static final int ICON_SIZE_DP = 72;
    private static final int MARGIN_DP = 6;
    private static final int HOME_WIDTH_DP = 720;
    private static final int COVER_SIZE_DP = 150;
    private static final int COLOR_ACTIVE = 0xFF33B5E5;
    private static final int COLOR_INACTIVE = 0xFFAAAAAA;

    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .build();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> iconCache = new HashMap<String, Bitmap>();

    private final Runnable reconnectTask = new Runnable() {
        @Override
        public void run() {
            connect();
        }
    };

    // Moves the progress bar between the updates sent by the agent.
    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            handler.postDelayed(this, 500);
        }
    };

    private WebSocket socket;
    private boolean connected = false;
    private boolean destroyed = false;
    private String pendingMessage;

    private TextView status;
    private TextView tabHome;
    private TextView tabApps;
    private View homePage;
    private View appsPage;
    private LinearLayout mediaRow;
    private LinearLayout appsGrid;

    // Now playing card
    private ImageView coverView;
    private TextView npTitle;
    private TextView npArtist;
    private TextView npTime;
    private ProgressBar npProgress;
    private int coverVersion = 0;
    private int npPosition = 0;
    private int npDuration = 0;
    private boolean npPlaying = false;
    private long npReceivedAt = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // Top bar: tabs on the left, connection status on the right.
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF1A1A1A);

        tabHome = makeTab("Home");
        tabHome.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(true);
            }
        });
        tabApps = makeTab("Apps");
        tabApps.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(false);
            }
        });

        status = new TextView(this);
        status.setText("Connecting...");
        status.setTextSize(14);
        status.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        status.setPadding(dp(16), dp(16), dp(16), dp(16));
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

        bar.addView(tabHome, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        bar.addView(tabApps, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        bar.addView(status, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Home page: clock, date, now playing card and media controls.
        LinearLayout home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setGravity(Gravity.CENTER);
        home.setPadding(0, dp(16), 0, dp(16));

        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextSize(90);
        clock.setGravity(Gravity.CENTER);

        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d MMMM yyyy");
        date.setFormat12Hour("EEEE, d MMMM yyyy");
        date.setTextSize(24);
        date.setTextColor(COLOR_INACTIVE);
        date.setGravity(Gravity.CENTER);

        mediaRow = new LinearLayout(this);
        mediaRow.setOrientation(LinearLayout.HORIZONTAL);

        home.addView(clock, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        home.addView(date, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                dp(HOME_WIDTH_DP), LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = dp(28);
        home.addView(buildNowPlayingCard(), cardParams);

        LinearLayout.LayoutParams mediaParams = new LinearLayout.LayoutParams(
                dp(HOME_WIDTH_DP), dp(100));
        mediaParams.topMargin = dp(20);
        home.addView(mediaRow, mediaParams);

        ScrollView homeScroll = new ScrollView(this);
        homeScroll.setFillViewport(true);
        homeScroll.addView(home, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        homePage = homeScroll;

        // Apps page: scrollable grid.
        ScrollView scroll = new ScrollView(this);
        appsGrid = new LinearLayout(this);
        appsGrid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(appsGrid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        appsPage = scroll;

        FrameLayout pages = new FrameLayout(this);
        pages.addView(homePage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        pages.addView(appsPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(pages, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        showPage(true);
        clearNowPlaying();
        handler.post(progressTick);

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

    private TextView makeTab(String text) {
        TextView tab = new TextView(this);
        tab.setText(text);
        tab.setTextSize(20);
        tab.setPadding(dp(24), dp(16), dp(24), dp(16));
        return tab;
    }

    private void styleTab(TextView tab, boolean active) {
        tab.setTextColor(active ? COLOR_ACTIVE : COLOR_INACTIVE);
        tab.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
    }

    private void showPage(boolean home) {
        homePage.setVisibility(home ? View.VISIBLE : View.GONE);
        appsPage.setVisibility(home ? View.GONE : View.VISIBLE);
        styleTab(tabHome, home);
        styleTab(tabApps, !home);
    }

    // Cover on the left, title, artist and progress on the right.
    private View buildNowPlayingCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(rounded(0xFF262626));

        coverView = new ImageView(this);
        coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverView.setVisibility(View.GONE);
        LinearLayout.LayoutParams coverParams = new LinearLayout.LayoutParams(
                dp(COVER_SIZE_DP), dp(COVER_SIZE_DP));
        coverParams.rightMargin = dp(20);
        card.addView(coverView, coverParams);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);

        npTitle = new TextView(this);
        npTitle.setTextSize(24);
        npTitle.setTypeface(null, Typeface.BOLD);
        npTitle.setMaxLines(2);
        npTitle.setEllipsize(TextUtils.TruncateAt.END);

        npArtist = new TextView(this);
        npArtist.setTextSize(18);
        npArtist.setTextColor(COLOR_INACTIVE);
        npArtist.setMaxLines(1);
        npArtist.setEllipsize(TextUtils.TruncateAt.END);

        npProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        npProgress.setMax(1);

        npTime = new TextView(this);
        npTime.setTextSize(14);
        npTime.setTextColor(COLOR_INACTIVE);

        info.addView(npTitle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        info.addView(npArtist, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        progressParams.topMargin = dp(16);
        info.addView(npProgress, progressParams);
        info.addView(npTime, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        card.addView(info, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return card;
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
                        iconCache.clear();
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
            } else if ("nowplaying".equals(type)) {
                updateNowPlaying(msg);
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

    // ---- Now playing ----

    private void updateNowPlaying(JSONObject msg) {
        if (!msg.optBoolean("active", false)) {
            clearNowPlaying();
            return;
        }
        String title = msg.optString("title", "");
        String artist = msg.optString("artist", "");
        if (artist.isEmpty()) {
            artist = msg.optString("album", "");
        }
        npTitle.setText(title.isEmpty() ? "Unknown title" : title);
        npArtist.setText(artist);
        npPosition = msg.optInt("position", 0);
        npDuration = msg.optInt("duration", 0);
        npPlaying = "Playing".equals(msg.optString("status"));
        npReceivedAt = SystemClock.elapsedRealtime();
        updateProgress();

        int cover = msg.optInt("cover", 0);
        if (cover != coverVersion) {
            coverVersion = cover;
            if (cover == 0) {
                hideCover();
            } else {
                loadCover(cover);
            }
        }
    }

    private void clearNowPlaying() {
        npTitle.setText("Nothing playing");
        npArtist.setText("");
        npPosition = 0;
        npDuration = 0;
        npPlaying = false;
        coverVersion = 0;
        hideCover();
        updateProgress();
    }

    private void hideCover() {
        coverView.setImageBitmap(null);
        coverView.setVisibility(View.GONE);
    }

    private void updateProgress() {
        int pos = npPosition;
        if (npPlaying) {
            pos += (int) ((SystemClock.elapsedRealtime() - npReceivedAt) / 1000);
        }
        if (npDuration > 0 && pos > npDuration) {
            pos = npDuration;
        }
        npProgress.setMax(Math.max(npDuration, 1));
        npProgress.setProgress(npDuration > 0 ? pos : 0);
        npTime.setText(npDuration > 0 ? formatTime(pos) + " / " + formatTime(npDuration) : "");
    }

    private String formatTime(int seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private void loadCover(final int version) {
        String host = prefs().getString("host", "").trim();
        String token = prefs().getString("token", "").trim();
        Request request;
        try {
            request = new Request.Builder()
                    .url("http://" + host + ":8080/cover?token=" + token + "&v=" + version)
                    .build();
        } catch (IllegalArgumentException e) {
            return;
        }
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                // No cover: the card just shows the text.
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try {
                    if (!response.isSuccessful() || response.body() == null) return;
                    final Bitmap bitmap = BitmapFactory.decodeStream(response.body().byteStream());
                    if (bitmap == null) return;
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (version != coverVersion) return; // a newer cover is on its way
                            coverView.setImageBitmap(bitmap);
                            coverView.setVisibility(View.VISIBLE);
                        }
                    });
                } finally {
                    if (response.body() != null) {
                        response.body().close();
                    }
                }
            }
        });
    }

    // ---- Buttons ----

    // Media buttons go to the Home page, everything else to the Apps page.
    private void showButtons(JSONArray buttons) throws JSONException {
        mediaRow.removeAllViews();
        appsGrid.removeAllViews();

        List<JSONObject> apps = new ArrayList<JSONObject>();
        for (int i = 0; i < buttons.length(); i++) {
            JSONObject b = buttons.getJSONObject(i);
            if ("media".equals(b.optString("action"))) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                lp.setMargins(dp(MARGIN_DP), 0, dp(MARGIN_DP), 0);
                mediaRow.addView(makeButton(b, 18), lp);
            } else {
                apps.add(b);
            }
        }

        LinearLayout row = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                appsGrid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            lp.setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP));
            row.addView(makeTile(apps.get(i)), lp);
        }

        // Fill the last row so every tile keeps the same size.
        int remainder = apps.size() % COLUMNS;
        if (remainder != 0 && row != null) {
            for (int i = remainder; i < COLUMNS; i++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            }
        }
    }

    private Button makeButton(JSONObject b, int textSize) throws JSONException {
        final String id = b.getString("id");
        Button button = new Button(this);
        button.setText(b.getString("label"));
        button.setTextSize(textSize);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send(pressMessage(id));
            }
        });
        return button;
    }

    // A tile with an optional icon above the label.
    private View makeTile(JSONObject b) throws JSONException {
        final String id = b.getString("id");

        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(8), dp(8), dp(8), dp(8));
        tile.setBackground(tileBackground());
        tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send(pressMessage(id));
            }
        });

        String icon = b.optString("icon", "");
        if (!icon.isEmpty()) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            tile.addView(image, new LinearLayout.LayoutParams(dp(ICON_SIZE_DP), dp(ICON_SIZE_DP)));
            loadIcon(icon, image);
        }

        TextView label = new TextView(this);
        label.setText(b.getString("label"));
        label.setTextSize(16);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(6);
        tile.addView(label, labelParams);

        return tile;
    }

    private StateListDrawable tileBackground() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(0xFF3A3A3A));
        states.addState(new int[]{}, rounded(0xFF262626));
        return states;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(14));
        return drawable;
    }

    // Downloads an icon from the agent (once) and keeps it in memory.
    private void loadIcon(final String name, final ImageView view) {
        Bitmap cached = iconCache.get(name);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        String host = prefs().getString("host", "").trim();
        String token = prefs().getString("token", "").trim();
        Request request;
        try {
            request = new Request.Builder()
                    .url("http://" + host + ":8080/icons/" + name + "?token=" + token)
                    .build();
        } catch (IllegalArgumentException e) {
            return;
        }
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                // No icon: the tile just shows its label.
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try {
                    if (!response.isSuccessful() || response.body() == null) return;
                    final Bitmap bitmap = BitmapFactory.decodeStream(response.body().byteStream());
                    if (bitmap == null) return;
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            iconCache.put(name, bitmap);
                            view.setImageBitmap(bitmap);
                        }
                    });
                } finally {
                    if (response.body() != null) {
                        response.body().close();
                    }
                }
            }
        });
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
                clearNowPlaying();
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