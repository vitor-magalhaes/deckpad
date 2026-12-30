package com.deckpad.tablet;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
import java.util.Locale;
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
    private static final long NOTICE_MS = 3000;
    private static final int DEFAULT_PORT = 8080;
    private static final int QUICK_PER_ROW = 4;
    private static final int CLOSE_UNAUTHORIZED = 4001;
    private static final int RAIL_DP = 88;
    private static final int PAGE_PADDING_DP = 32;
    private static final int TILE_MARGIN_DP = 8;
    private static final int TILE_MIN_WIDTH_DP = 190;
    private static final int TILE_MIN_HEIGHT_DP = 150;
    private static final int TILE_MAX_HEIGHT_DP = 200;
    private static final int ICON_SIZE_DP = 80;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .connectTimeout(4, TimeUnit.SECONDS)
            .build();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Icon> iconCache = new HashMap<String, Icon>();
    private final Map<String, String> labels = new HashMap<String, String>();
    private final Map<String, Glyph> quickGlyphs = new HashMap<String, Glyph>();
    private final Discovery discovery = new Discovery();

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

    private final Runnable hideNoticeTask = this::hideNotice;

    private WebSocket socket;
    private boolean connected = false;
    private boolean retrying = false;
    private boolean searching = false;
    private boolean destroyed = false;
    private String pendingMessage;

    private int screenWidthDp;
    private int screenHeightDp;
    private int accent = Style.ACCENT;
    private ValueAnimator accentAnimator;

    private BackdropView backdrop;
    private RailButton railHome;
    private RailButton railApps;
    private RailButton railHouse;
    private RailButton railEnergy;
    private TextClock railClock;
    private View statusDot;
    private TextView notice;
    private View homePage;
    private View appsPage;
    private HousePage housePage;
    private EnergyPage energyPage;
    private WeatherView homeWeather;
    private JSONObject weather;
    private View currentPage;
    private LinearLayout transportRow;
    private LinearLayout volumeRow;
    private LinearLayout appsGrid;
    private LinearLayout quickRows;

    // PC stats
    private LinearLayout statsRow;
    private GaugeView cpuGauge;
    private GaugeView cpuTempGauge;
    private GaugeView ramGauge;
    private GaugeView gpuGauge;
    private GaugeView gpuTempGauge;

    // Now playing card
    private ImageView coverView;
    private TextView npTitle;
    private TextView npArtist;
    private TextView npElapsed;
    private TextView npTotal;
    private View npProgressGroup;
    private TrackProgressView npProgress;
    private Glyph playGlyph;
    private GradientDrawable playBackground;
    private int coverVersion = 0;
    private int npPosition = 0;
    private int npDuration = 0;
    private boolean npPlaying = false;
    private long npReceivedAt = 0;

    private static final class Icon {
        final Bitmap bitmap;
        final int color;

        Icon(Bitmap bitmap, int color) {
            this.bitmap = bitmap;
            this.color = color;
        }
    }

    private static final class RailButton {
        final ImageView view;
        final Glyph glyph;

        RailButton(ImageView view, Glyph glyph) {
            this.view = view;
            this.glyph = glyph;
        }
    }

    private interface BitmapHandler {
        /** Called on a background thread. */
        void onBitmap(Bitmap bitmap);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        DisplayMetrics metrics = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
        screenWidthDp = (int) (metrics.widthPixels / metrics.density);
        screenHeightDp = (int) (metrics.heightPixels / metrics.density);

        backdrop = new BackdropView(this);
        homePage = buildHomePage();
        appsPage = buildAppsPage();
        housePage = new HousePage(this, screenWidthDp - RAIL_DP, this::sendNow);
        housePage.setWeatherListener(v -> showWeather());
        energyPage = new EnergyPage(this, this::sendNow);
        currentPage = homePage;

        FrameLayout pages = new FrameLayout(this);
        pages.addView(homePage, new FrameLayout.LayoutParams(MATCH, MATCH));
        pages.addView(appsPage, new FrameLayout.LayoutParams(MATCH, MATCH));
        pages.addView(housePage, new FrameLayout.LayoutParams(MATCH, MATCH));
        pages.addView(energyPage, new FrameLayout.LayoutParams(MATCH, MATCH));
        FrameLayout.LayoutParams noticeParams = new FrameLayout.LayoutParams(
                WRAP, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        noticeParams.topMargin = dp(20);
        pages.addView(buildNotice(), noticeParams);

        LinearLayout columns = new LinearLayout(this);
        columns.addView(buildRail(), new LinearLayout.LayoutParams(dp(RAIL_DP), MATCH));
        columns.addView(pages, new LinearLayout.LayoutParams(0, MATCH, 1f));

        FrameLayout root = new FrameLayout(this);
        root.addView(backdrop, new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(columns, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);

        appsPage.setVisibility(View.GONE);
        housePage.setVisibility(View.GONE);
        energyPage.setVisibility(View.GONE);
        styleRail();
        clearNowPlaying();
        handler.post(progressTick);

        connect();
        if (token().isEmpty()) {
            showSettings();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            // Full screen. A swipe from the edge shows the system bars for a moment.
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    private int dp(float value) {
        return Style.dp(this, value);
    }

    // ---- Navigation rail and notices ----

    private View buildRail() {
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setPadding(0, dp(20), 0, dp(12));
        rail.setBackgroundColor(0x33000000);

        // Hidden on the Home page: Home already has the big clock.
        railClock = makeClock("HH:mm", 20, Typeface.DEFAULT_BOLD, Style.TEXT);
        railClock.setAlpha(0f);
        rail.addView(railClock, new LinearLayout.LayoutParams(WRAP, dp(32)));

        rail.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        railHome = makeRailButton(Glyph.Kind.HOME, "Home");
        railHome.view.setOnClickListener(v -> showPage(homePage));
        railApps = makeRailButton(Glyph.Kind.APPS, "Apps");
        railApps.view.setOnClickListener(v -> showPage(appsPage));
        railHouse = makeRailButton(Glyph.Kind.BLINDS, "House");
        railHouse.view.setOnClickListener(v -> showPage(housePage));
        railHouse.view.setVisibility(View.GONE); // until the agent finds something to control
        railEnergy = makeRailButton(Glyph.Kind.BOLT, "Energy");
        railEnergy.view.setOnClickListener(v -> showPage(energyPage));
        railEnergy.view.setVisibility(View.GONE);
        addRailButton(rail, railHome.view);
        addRailButton(rail, railApps.view);
        addRailButton(rail, railHouse.view);
        addRailButton(rail, railEnergy.view);
        rail.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        // Settings, with a dot that shows the state of the connection.
        RailButton settings = makeRailButton(Glyph.Kind.SETTINGS, "Connection settings");
        settings.view.setBackground(Style.ghost(this, 20));
        settings.view.setOnClickListener(v -> showSettings());
        statusDot = new View(this);
        FrameLayout settingsFrame = new FrameLayout(this);
        settingsFrame.addView(settings.view, new FrameLayout.LayoutParams(MATCH, MATCH));
        FrameLayout.LayoutParams dotParams = new FrameLayout.LayoutParams(
                dp(9), dp(9), Gravity.TOP | Gravity.RIGHT);
        dotParams.setMargins(0, dp(11), dp(11), 0);
        settingsFrame.addView(statusDot, dotParams);
        addRailButton(rail, settingsFrame);
        return rail;
    }

    private void addRailButton(LinearLayout rail, View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(60), dp(60));
        params.setMargins(0, dp(6), 0, dp(6));
        rail.addView(view, params);
    }

    private RailButton makeRailButton(Glyph.Kind kind, String description) {
        Glyph glyph = new Glyph(kind, Style.GLYPH_DIM);
        ImageView view = makeGlyphView(glyph, 14, description);
        return new RailButton(view, glyph);
    }

    private ImageView makeGlyphView(Glyph glyph, int paddingDp, String description) {
        ImageView view = new ImageView(this);
        view.setScaleType(ImageView.ScaleType.FIT_XY);
        view.setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp));
        view.setImageDrawable(glyph);
        view.setContentDescription(description);
        Style.addPressEffect(view);
        return view;
    }

    private void styleRail() {
        styleRailButton(railHome, currentPage == homePage);
        styleRailButton(railApps, currentPage == appsPage);
        styleRailButton(railHouse, currentPage == housePage);
        styleRailButton(railEnergy, currentPage == energyPage);
    }

    private void styleRailButton(RailButton button, boolean active) {
        button.glyph.setColor(active ? accent : Style.GLYPH_DIM);
        button.view.setBackground(active
                ? Style.rounded(Style.withAlpha(accent, 0x30), dp(20))
                : Style.ghost(this, 20));
    }

    // Pages are stacked in the order of the rail, so they slide in from that side.
    private int pageIndex(View page) {
        return page == homePage ? 0 : page == appsPage ? 1 : page == housePage ? 2 : 3;
    }

    private void showPage(View page) {
        if (page == currentPage) return;
        boolean down = pageIndex(page) > pageIndex(currentPage);
        currentPage.setVisibility(View.GONE);
        currentPage = page;
        page.setVisibility(View.VISIBLE);
        page.setAlpha(0f);
        page.setTranslationY(dp(down ? 20 : -20));
        page.animate().alpha(1f).translationY(0f).setDuration(220);
        railClock.animate().alpha(page == homePage ? 0f : 1f).setDuration(220);
        styleRail();
    }

    // Floating message, shown only when there is something to say.
    private View buildNotice() {
        notice = new TextView(this);
        notice.setTextColor(Style.TEXT);
        notice.setTextSize(15);
        notice.setPadding(dp(22), dp(12), dp(22), dp(12));
        GradientDrawable background = Style.rounded(0xF01F222D, dp(24));
        background.setStroke(Math.max(1, dp(1)), Style.STROKE);
        notice.setBackground(background);
        notice.setVisibility(View.GONE);
        notice.setOnClickListener(v -> {
            if (!connected) connect();
            else hideNotice();
        });
        notice.setOnLongClickListener(v -> {
            showSettings();
            return true;
        });
        return notice;
    }

    private void setConnectionState(int color, String message) {
        statusDot.setBackground(Style.rounded(color, dp(5)));
        if (message == null) {
            hideNotice();
        } else {
            showNotice(message, false);
        }
    }

    private void showNotice(String message, boolean temporary) {
        handler.removeCallbacks(hideNoticeTask);
        notice.setText(message);
        notice.animate().cancel();
        if (notice.getVisibility() != View.VISIBLE) {
            notice.setVisibility(View.VISIBLE);
            notice.setAlpha(0f);
        }
        notice.animate().alpha(1f).setDuration(200);
        if (temporary) {
            handler.postDelayed(hideNoticeTask, NOTICE_MS);
        }
    }

    private void hideNotice() {
        handler.removeCallbacks(hideNoticeTask);
        notice.animate().cancel();
        notice.setVisibility(View.GONE);
    }

    // ---- Pages ----

    private TextView makeText(float size, int color, Typeface typeface) {
        TextView view = new TextView(this);
        styleText(view, size, color, typeface);
        return view;
    }

    private TextClock makeClock(String format, float size, Typeface typeface, int color) {
        TextClock clock = new TextClock(this);
        clock.setFormat24Hour(format);
        clock.setFormat12Hour(format);
        styleText(clock, size, color, typeface);
        return clock;
    }

    private void styleText(TextView view, float size, int color, Typeface typeface) {
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(typeface);
        view.setIncludeFontPadding(false);
    }

    // Clock and date at the top, now playing card with the media controls below.
    private View buildHomePage() {
        boolean small = screenHeightDp < 600;

        LinearLayout home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setGravity(Gravity.CENTER_VERTICAL);
        int padding = dp(small ? 20 : 48);
        home.setPadding(padding, dp(24), padding, dp(24));

        TextClock clock = makeClock("HH:mm", small ? 72 : 150, Style.THIN, Style.TEXT);
        TextClock date = makeClock("EEEE, d MMMM", small ? 18 : 28, Style.LIGHT, Style.TEXT_DIM);
        LinearLayout time = new LinearLayout(this);
        time.setOrientation(LinearLayout.VERTICAL);
        time.addView(clock, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        dateParams.leftMargin = dp(6);
        time.addView(date, dateParams);
        homeWeather = new WeatherView(this, small ? 16 : 22);
        homeWeather.setVisibility(View.GONE);
        homeWeather.setOnClickListener(v -> showWeather());
        LinearLayout.LayoutParams weatherParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        weatherParams.leftMargin = dp(6);
        weatherParams.topMargin = dp(small ? 8 : 14);
        time.addView(homeWeather, weatherParams);

        // PC stats next to the clock, or below it in portrait.
        boolean portrait = screenHeightDp > screenWidthDp;
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        header.setGravity(portrait ? Gravity.LEFT : Gravity.CENTER_VERTICAL);
        header.addView(time, portrait
                ? new LinearLayout.LayoutParams(MATCH, WRAP)
                : new LinearLayout.LayoutParams(0, WRAP, 1f));
        LinearLayout.LayoutParams statsParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        statsParams.topMargin = portrait ? dp(28) : 0;
        header.addView(buildStats(small), statsParams);
        home.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        cardParams.topMargin = dp(small ? 20 : 36);
        home.addView(buildNowPlayingCard(small), cardParams);

        quickRows = new LinearLayout(this);
        quickRows.setOrientation(LinearLayout.VERTICAL);
        home.addView(quickRows, new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(home, new FrameLayout.LayoutParams(MATCH, WRAP));
        return scroll;
    }

    private void updateWeather(JSONObject msg) {
        weather = msg;
        homeWeather.setVisibility(msg == null ? View.GONE : View.VISIBLE);
        if (msg != null) {
            homeWeather.show(msg);
            housePage.updateWeather(msg);
        }
    }

    private void showWeather() {
        if (weather != null) new WeatherDialog(this, weather).show();
    }

    private View buildStats(boolean small) {
        statsRow = new LinearLayout(this);
        statsRow.setVisibility(View.GONE);
        cpuGauge = addGauge("CPU", "%", small);
        cpuTempGauge = addGauge("CPU temp", "\u00B0", small);
        ramGauge = addGauge("RAM", "%", small);
        gpuGauge = addGauge("GPU", "%", small);
        gpuTempGauge = addGauge("GPU temp", "\u00B0", small);
        return statsRow;
    }

    private GaugeView addGauge(String label, String unit, boolean small) {
        GaugeView gauge = new GaugeView(this, label, unit);
        boolean portrait = screenHeightDp > screenWidthDp;
        int size = dp(small ? 64 : portrait ? 100 : 112);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, Math.round(size * 1.24f));
        params.leftMargin = statsRow.getChildCount() == 0 ? 0 : dp(small ? 12 : portrait ? 16 : 24);
        statsRow.addView(gauge, params);
        return gauge;
    }

    private void updateStats(JSONObject msg) {
        updateGauge(cpuGauge, msg, "cpu");
        updateGauge(cpuTempGauge, msg, "cpuTemp");
        updateGauge(ramGauge, msg, "ram");
        updateGauge(gpuGauge, msg, "gpu");
        updateGauge(gpuTempGauge, msg, "gpuTemp");
        statsRow.setVisibility(View.VISIBLE);
    }

    // The agent leaves out what it cannot read, for example on other graphics cards.
    private void updateGauge(GaugeView gauge, JSONObject msg, String name) {
        gauge.setVisibility(msg.has(name) ? View.VISIBLE : View.GONE);
        gauge.setValue(msg.optInt(name, 0));
    }

    private View buildAppsPage() {
        appsGrid = new LinearLayout(this);
        appsGrid.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(PAGE_PADDING_DP - TILE_MARGIN_DP);
        appsGrid.setPadding(padding, padding, padding, padding);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(appsGrid, new FrameLayout.LayoutParams(MATCH, WRAP));
        return scroll;
    }

    // Cover next to the text and controls, or above them in portrait.
    private View buildNowPlayingCard(boolean small) {
        boolean portrait = screenHeightDp > screenWidthDp;
        int gap = dp(small ? 20 : 32);
        int coverSize = dp(small ? 160 : 300);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(24), dp(24), dp(24), dp(24));
        card.setBackground(Style.panel(this, 32));

        FrameLayout coverFrame = new FrameLayout(this);
        coverFrame.setBackground(Style.rounded(Style.SURFACE, coverSize * 0.07f));
        ImageView placeholder = new ImageView(this);
        placeholder.setImageDrawable(new Glyph(Glyph.Kind.NOTE, Style.GLYPH_FAINT));
        placeholder.setScaleType(ImageView.ScaleType.FIT_XY);
        coverFrame.addView(placeholder, new FrameLayout.LayoutParams(
                coverSize / 3, coverSize / 3, Gravity.CENTER));
        coverView = new ImageView(this);
        coverView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        coverFrame.addView(coverView, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout.LayoutParams coverParams = new LinearLayout.LayoutParams(coverSize, coverSize);
        if (portrait) {
            coverParams.bottomMargin = gap;
        } else {
            coverParams.rightMargin = gap;
        }
        card.addView(coverFrame, coverParams);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);

        npTitle = makeText(small ? 22 : 34, Style.TEXT, Typeface.DEFAULT_BOLD);
        npTitle.setMaxLines(small ? 1 : 2);
        npTitle.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(npTitle, new LinearLayout.LayoutParams(MATCH, WRAP));

        npArtist = makeText(small ? 16 : 21, Style.TEXT_DIM, Typeface.DEFAULT);
        npArtist.setSingleLine(true);
        npArtist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artistParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        artistParams.topMargin = dp(8);
        info.addView(npArtist, artistParams);

        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        progressParams.topMargin = dp(small ? 12 : 26);
        info.addView(buildProgress(), progressParams);

        transportRow = new LinearLayout(this);
        transportRow.setGravity(Gravity.CENTER_VERTICAL);
        volumeRow = new LinearLayout(this);
        volumeRow.setGravity(Gravity.CENTER_VERTICAL);
        volumeRow.setPadding(dp(6), dp(6), dp(6), dp(6));
        volumeRow.setVisibility(View.GONE);
        volumeRow.setBackground(Style.panel(this, 34));

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(transportRow, new LinearLayout.LayoutParams(WRAP, WRAP));
        controls.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        controls.addView(volumeRow, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        controlsParams.topMargin = dp(small ? 8 : 20);
        info.addView(controls, controlsParams);

        card.addView(info, portrait
                ? new LinearLayout.LayoutParams(MATCH, WRAP)
                : new LinearLayout.LayoutParams(0, WRAP, 1f));
        return card;
    }

    private View buildProgress() {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        npProgress = new TrackProgressView(this);
        group.addView(npProgress, new LinearLayout.LayoutParams(MATCH, dp(14)));

        npElapsed = makeText(14, Style.TEXT_DIM, Typeface.DEFAULT);
        npTotal = makeText(14, Style.TEXT_DIM, Typeface.DEFAULT);
        LinearLayout times = new LinearLayout(this);
        times.addView(npElapsed, new LinearLayout.LayoutParams(0, WRAP, 1f));
        times.addView(npTotal, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams timesParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        timesParams.topMargin = dp(8);
        group.addView(times, timesParams);
        npProgressGroup = group;
        return group;
    }

    // The accent colour follows the cover of what is playing.
    private void setAccent(int color) {
        if (accentAnimator != null) accentAnimator.cancel();
        if (color == accent) return;
        accentAnimator = ValueAnimator.ofObject(new ArgbEvaluator(), accent, color);
        accentAnimator.setDuration(600);
        accentAnimator.addUpdateListener(a -> {
            accent = (Integer) a.getAnimatedValue();
            npProgress.setColor(accent);
            for (int i = 0; i < statsRow.getChildCount(); i++) {
                ((GaugeView) statsRow.getChildAt(i)).setAccent(accent);
            }
            if (playBackground != null) playBackground.setColor(accent);
            styleRail();
        });
        accentAnimator.start();
    }

    // ---- Settings ----

    private SharedPreferences prefs() {
        return getSharedPreferences("deckpad", MODE_PRIVATE);
    }

    private String token() {
        return prefs().getString("token", "").trim();
    }

    // "ip:port", or empty while the PC was never found.
    private String hostAndPort() {
        String host = prefs().getString("host", "").trim();
        return host.isEmpty() || host.contains(":") ? host : host + ":" + DEFAULT_PORT;
    }

    private void showSettings() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(28), dp(28), dp(28), dp(24));
        form.setBackground(Style.rounded(Style.DIALOG, dp(28)));

        TextView title = makeText(24, Style.TEXT, Typeface.DEFAULT_BOLD);
        title.setText("Connect to PC");
        form.addView(title);
        TextView help = makeText(15, Style.TEXT_DIM, Typeface.DEFAULT);
        help.setText("The pairing code is in the DeckPad tray icon menu on your PC. "
                + "The PC is found automatically on your network.");
        help.setPadding(0, dp(8), 0, dp(12));
        form.addView(help);

        final EditText token = addField(form, "Pairing code", "", prefs().getString("token", ""));
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        final EditText host = addField(form, "PC IP address (optional)", "Found automatically",
                prefs().getString("host", ""));
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.RIGHT);
        TextView cancel = makeTextButton("Cancel", Style.TEXT_DIM, Style.ghost(this, 24));
        cancel.setOnClickListener(v -> dialog.dismiss());
        TextView save = makeTextButton("Save", Style.ON_ACCENT, Style.rounded(accent, dp(24)));
        save.setOnClickListener(v -> {
            prefs().edit()
                    .putString("host", host.getText().toString().trim())
                    .putString("token", token.getText().toString().trim())
                    .apply();
            iconCache.clear();
            retrying = false;
            dialog.dismiss();
            connect();
        });
        actions.addView(cancel, new LinearLayout.LayoutParams(WRAP, dp(48)));
        actions.addView(save, new LinearLayout.LayoutParams(WRAP, dp(48)));
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        actionsParams.topMargin = dp(24);
        form.addView(actions, actionsParams);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        dialog.setContentView(scroll);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.getWindow().setLayout(dp(Math.min(480, screenWidthDp - 32)), WRAP);
        dialog.show();
    }

    private EditText addField(LinearLayout form, String label, String hint, String value) {
        TextView caption = makeText(13, Style.TEXT_DIM, Typeface.DEFAULT_BOLD);
        caption.setText(label);
        caption.setPadding(dp(4), dp(12), 0, dp(8));
        form.addView(caption);

        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setTextSize(18);
        field.setTextColor(Style.TEXT);
        field.setHint(hint);
        field.setHintTextColor(0x55FFFFFF);
        field.setBackground(Style.panel(this, 16));
        field.setPadding(dp(16), dp(14), dp(16), dp(14));
        field.setText(value);
        form.addView(field, new LinearLayout.LayoutParams(MATCH, WRAP));
        return field;
    }

    private TextView makeTextButton(String text, int color, Drawable background) {
        TextView button = makeText(16, color, Typeface.DEFAULT_BOLD);
        button.setText(text);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(24), 0, dp(24), 0);
        button.setBackground(background);
        Style.addPressEffect(button);
        return button;
    }

    private void connect() {
        handler.removeCallbacks(reconnectTask);
        if (socket != null) {
            socket.cancel();
        }
        connected = false;

        if (token().isEmpty()) {
            setConnectionState(Style.ERROR, "Not connected to a PC yet: open the settings");
            return;
        }
        if (!retrying) {
            setConnectionState(Style.WAITING, "Connecting...");
        }
        if (hostAndPort().isEmpty()) {
            socket = null;
            searchPc();
            return;
        }

        Request request;
        try {
            request = new Request.Builder().url("ws://" + hostAndPort() + "/ws?token=" + token()).build();
        } catch (IllegalArgumentException e) {
            setConnectionState(Style.ERROR, "Invalid IP address: change it in the settings");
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
                        retrying = false;
                        setConnectionState(Style.OK, null);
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

    // The address of the PC can change, so it is looked up again whenever the connection fails.
    private void searchPc() {
        if (searching) return;
        searching = true;
        final String token = token();
        new Thread(() -> {
            final Discovery.Result result = discovery.search(token);
            handler.post(() -> {
                searching = false;
                if (destroyed || connected) return;
                if (!token.equals(token())) {
                    connect(); // the settings changed meanwhile
                    return;
                }
                if (result.host != null && !result.host.equals(hostAndPort())) {
                    prefs().edit().putString("host", result.host).apply();
                    connect();
                    return;
                }
                retrying = true;
                setConnectionState(Style.WAITING, result.otherPc != null
                        ? "Found " + result.otherPc + ", but it uses another pairing code"
                        : "PC not found, retrying...");
                handler.removeCallbacks(reconnectTask);
                handler.postDelayed(reconnectTask, RECONNECT_DELAY_MS);
            });
        }, "discovery").start();
    }

    private void handleMessage(String text) {
        try {
            JSONObject msg = new JSONObject(text);
            String type = msg.optString("type");
            if ("buttons".equals(type)) {
                hideNotice();
                showButtons(msg.getJSONArray("buttons"));
            } else if ("nowplaying".equals(type)) {
                updateNowPlaying(msg);
            } else if ("stats".equals(type)) {
                updateStats(msg);
            } else if ("house".equals(type)) {
                boolean any = housePage.update(msg);
                railHouse.view.setVisibility(any ? View.VISIBLE : View.GONE);
                if (!any && currentPage == housePage) showPage(homePage);
                boolean energy = energyPage.update(msg);
                railEnergy.view.setVisibility(energy ? View.VISIBLE : View.GONE);
                if (!energy && currentPage == energyPage) showPage(homePage);
            } else if ("energy".equals(type)) {
                energyPage.updateDays(msg);
            } else if ("weather".equals(type)) {
                updateWeather(msg);
            } else if ("scene".equals(type)) {
                // A failure stays until it is touched: somebody may be leaving the house.
                JSONArray failed = msg.optJSONArray("failed");
                showNotice(HousePage.sceneResult(msg), failed == null || failed.length() == 0);
            } else if ("climate".equals(type)) {
                housePage.updateClimate(msg);
            } else if ("notice".equals(type)) {
                showNotice(msg.optString("text"), false);
            } else if ("result".equals(type)) {
                String id = msg.optString("id");
                if ("ok".equals(msg.optString("status"))) {
                    flashQuickButton(id);
                } else {
                    housePage.commandFailed(id);
                    String label = labels.get(id);
                    if (label == null) label = housePage.nameOf(id);
                    if (label == null) label = energyPage.nameOf(id);
                    showNotice("Action failed: " + (label != null ? label : id), true);
                }
            }
        } catch (JSONException e) {
            showNotice("Invalid message from agent", true);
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
        updatePlayState();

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
        npArtist.setText("Play something on your PC");
        npPosition = 0;
        npDuration = 0;
        npPlaying = false;
        coverVersion = 0;
        hideCover();
        updatePlayState();
    }

    private void updatePlayState() {
        if (playGlyph != null) {
            playGlyph.setKind(npPlaying ? Glyph.Kind.PAUSE : Glyph.Kind.PLAY);
        }
        npProgressGroup.setVisibility(npDuration > 0 ? View.VISIBLE : View.GONE);
        updateProgress();
    }

    private void hideCover() {
        coverView.setImageBitmap(null);
        backdrop.show(null);
        setAccent(Style.ACCENT);
    }

    private void updateProgress() {
        if (npDuration <= 0) return;
        float pos = npPosition;
        if (npPlaying) {
            pos += (SystemClock.elapsedRealtime() - npReceivedAt) / 1000f;
        }
        pos = Math.min(pos, npDuration);
        npProgress.setFraction(pos / npDuration);
        npElapsed.setText(formatTime((int) pos));
        npTotal.setText(formatTime(npDuration));
    }

    private String formatTime(int seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private void loadCover(final int version) {
        fetchBitmap("/cover?v=" + version + "&", bitmap -> {
            final Bitmap cover = Images.roundedSquare(bitmap, 0.07f);
            final Bitmap blurred = Images.blurred(bitmap);
            final int color = Images.readableAccent(Images.mainColor(bitmap, Style.ACCENT));
            handler.post(() -> {
                if (version != coverVersion) return; // a newer cover is on its way
                coverView.setImageBitmap(cover);
                coverView.setAlpha(0f);
                coverView.animate().alpha(1f).setDuration(300);
                backdrop.show(blurred);
                setAccent(color);
            });
        });
    }

    // ---- Buttons ----

    // Media buttons, shortcuts and system actions go to the Home page, everything else to the Apps page.
    private void showButtons(JSONArray buttons) throws JSONException {
        transportRow.removeAllViews();
        volumeRow.removeAllViews();
        appsGrid.removeAllViews();
        quickRows.removeAllViews();
        quickGlyphs.clear();
        labels.clear();
        playGlyph = null;
        playBackground = null;

        List<JSONObject> apps = new ArrayList<JSONObject>();
        for (int i = 0; i < buttons.length(); i++) {
            JSONObject b = buttons.getJSONObject(i);
            labels.put(b.getString("id"), b.getString("label"));
            String action = b.optString("action");
            if ("media".equals(action)) {
                addMediaButton(b);
            } else if ("keys".equals(action) || "system".equals(action)) {
                addQuickButton(b);
            } else {
                apps.add(b);
            }
        }
        volumeRow.setVisibility(volumeRow.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        showApps(apps);
    }

    private void showApps(List<JSONObject> apps) throws JSONException {
        int gridWidth = screenWidthDp - RAIL_DP - 2 * (PAGE_PADDING_DP - TILE_MARGIN_DP);
        int columns = Math.max(2, gridWidth / (TILE_MIN_WIDTH_DP + 2 * TILE_MARGIN_DP));
        int rows = Math.max(1, (apps.size() + columns - 1) / columns);
        // Tiles stretch to fill the screen, within limits. If they do not fit, the page scrolls.
        int gridHeight = screenHeightDp - 2 * (PAGE_PADDING_DP - TILE_MARGIN_DP);
        int tileHeight = Math.max(TILE_MIN_HEIGHT_DP, Math.min(TILE_MAX_HEIGHT_DP,
                gridHeight / rows - 2 * TILE_MARGIN_DP));

        LinearLayout row = null;
        for (int i = 0; i < rows * columns; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                appsGrid.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            // Empty views fill the last row so every tile keeps the same size.
            View tile = i < apps.size() ? makeTile(apps.get(i)) : new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(tileHeight), 1f);
            lp.setMargins(dp(TILE_MARGIN_DP), dp(TILE_MARGIN_DP), dp(TILE_MARGIN_DP), dp(TILE_MARGIN_DP));
            row.addView(tile, lp);
        }
    }

    // The agent does not send the target of a button, so its symbol is chosen from the id.
    private static Glyph.Kind mediaKind(String id) {
        String name = id.toLowerCase(Locale.ROOT);
        if (name.contains("play")) return Glyph.Kind.PLAY;
        if (name.contains("prev")) return Glyph.Kind.PREVIOUS;
        if (name.contains("next")) return Glyph.Kind.NEXT;
        if (name.contains("stop")) return Glyph.Kind.STOP;
        if (name.contains("mute")) return Glyph.Kind.MUTE;
        if (name.contains("vol") && name.contains("down")) return Glyph.Kind.VOLUME_DOWN;
        if (name.contains("vol") && name.contains("up")) return Glyph.Kind.VOLUME_UP;
        return null;
    }

    private static Glyph.Kind quickKind(String id) {
        String name = id.toLowerCase(Locale.ROOT);
        if (name.contains("mute") || name.contains("mic")) return Glyph.Kind.MICROPHONE_OFF;
        if (name.contains("screen") || name.contains("capture")) return Glyph.Kind.CAMERA;
        if (name.contains("sleep") || name.contains("suspend")) return Glyph.Kind.MOON;
        if (name.contains("lock")) return Glyph.Kind.LOCK;
        return Glyph.Kind.KEYBOARD;
    }

    // Wide button with a symbol and a label, below the now playing card.
    private void addQuickButton(JSONObject b) throws JSONException {
        final String id = b.getString("id");
        final String text = b.getString("label");
        final boolean confirm = b.optBoolean("confirm", false);

        LinearLayout row = (LinearLayout) quickRows.getChildAt(quickRows.getChildCount() - 1);
        if (row == null || row.getChildCount() == QUICK_PER_ROW) {
            row = new LinearLayout(this);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(MATCH, dp(64));
            rowParams.topMargin = dp(16);
            quickRows.addView(row, rowParams);
        }

        final Glyph glyph = new Glyph(quickKind(id), Style.TEXT);
        quickGlyphs.put(id, glyph);
        ImageView symbol = new ImageView(this);
        symbol.setScaleType(ImageView.ScaleType.FIT_XY);
        symbol.setImageDrawable(glyph);

        final TextView label = makeText(16, Style.TEXT, Typeface.DEFAULT);
        label.setText(text);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);

        LinearLayout button = new LinearLayout(this);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(16), 0, dp(16), 0);
        GradientDrawable pressed = Style.rounded(Style.SURFACE_PRESSED, dp(24));
        button.setBackground(Style.pressable(Style.panel(this, 24), pressed));
        button.addView(symbol, new LinearLayout.LayoutParams(dp(26), dp(26)));
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        labelParams.leftMargin = dp(12);
        button.addView(label, labelParams);
        Style.addPressEffect(button);

        final Runnable disarm = () -> {
            label.setText(text);
            label.setTextColor(Style.TEXT);
            glyph.setColor(Style.TEXT);
            label.setTag(null);
        };
        button.setOnClickListener(v -> {
            if (confirm && label.getTag() == null) {
                label.setTag(Boolean.TRUE); // armed: the next tap runs the action
                label.setText("Tap again");
                label.setTextColor(Style.WAITING);
                glyph.setColor(Style.WAITING);
                handler.postDelayed(disarm, NOTICE_MS);
                return;
            }
            if (confirm) {
                handler.removeCallbacks(disarm);
                disarm.run();
                if (!connected) return; // never run it later by surprise, after reconnecting
            }
            send(pressMessage(id));
        });

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, MATCH, 1f);
        params.leftMargin = row.getChildCount() == 0 ? 0 : dp(16);
        row.addView(button, params);
    }

    // Shortcuts have no visible effect on the tablet, so their symbol lights up when they worked.
    private void flashQuickButton(String id) {
        final Glyph glyph = quickGlyphs.get(id);
        if (glyph == null) return;
        glyph.setColor(accent);
        handler.postDelayed(() -> glyph.setColor(Style.TEXT), 700);
    }

    private void addMediaButton(JSONObject b) throws JSONException {
        final String id = b.getString("id");
        String label = b.getString("label");
        Glyph.Kind kind = mediaKind(id);

        View button;
        LinearLayout row = transportRow;
        int width = dp(68);
        int height = dp(68);
        if (kind == null) {
            button = makeTextButton(label, Style.TEXT, Style.ghost(this, 34));
            width = WRAP;
        } else if (kind == Glyph.Kind.PLAY) {
            playGlyph = new Glyph(npPlaying ? Glyph.Kind.PAUSE : Glyph.Kind.PLAY, Style.ON_ACCENT);
            playBackground = Style.rounded(accent, dp(44));
            button = makeGlyphView(playGlyph, 22, label);
            button.setBackground(playBackground);
            width = dp(88);
            height = dp(88);
        } else {
            boolean volume = kind == Glyph.Kind.VOLUME_DOWN || kind == Glyph.Kind.VOLUME_UP
                    || kind == Glyph.Kind.MUTE;
            if (volume) {
                row = volumeRow;
                width = dp(64);
                height = dp(56);
            }
            ImageView view = makeGlyphView(new Glyph(kind, Style.TEXT), 17, label);
            if (volume) {
                view.setPadding(dp(16), dp(12), dp(16), dp(12));
            }
            view.setBackground(Style.ghost(this, 34));
            button = view;
        }
        button.setOnClickListener(v -> send(pressMessage(id)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        if (row == transportRow && row.getChildCount() > 0) {
            lp.leftMargin = dp(12);
        }
        row.addView(button, lp);
    }

    // A tile with an optional icon above the label.
    private View makeTile(JSONObject b) throws JSONException {
        final String id = b.getString("id");

        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(12), dp(8), dp(12), dp(8));
        tile.setBackground(Style.tile(this, Style.NEUTRAL));
        tile.setOnClickListener(v -> send(pressMessage(id)));
        Style.addPressEffect(tile);

        String icon = b.optString("icon", "");
        if (!icon.isEmpty()) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams imageParams =
                    new LinearLayout.LayoutParams(dp(ICON_SIZE_DP), dp(ICON_SIZE_DP));
            imageParams.bottomMargin = dp(14);
            tile.addView(image, imageParams);
            loadIcon(icon, b.optLong("iconVersion"), image, tile);
        }

        TextView label = makeText(16, Style.TEXT, Typeface.DEFAULT);
        label.setText(b.getString("label"));
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(label, new LinearLayout.LayoutParams(MATCH, WRAP));
        return tile;
    }

    // Downloads an icon from the agent (once) and keeps it in memory.
    private void loadIcon(String name, long version, final ImageView image, final View tile) {
        final String cacheKey = name + ":" + version;
        Icon cached = iconCache.get(cacheKey);
        if (cached != null) {
            showIcon(cached, image, tile);
            return;
        }
        fetchBitmap("/icons/" + name + "?", bitmap -> {
            final Icon icon = new Icon(Images.roundedSquare(bitmap, 0.2f),
                    Images.mainColor(bitmap, Style.NEUTRAL));
            handler.post(() -> {
                iconCache.put(cacheKey, icon);
                showIcon(icon, image, tile);
            });
        });
    }

    private void showIcon(Icon icon, ImageView image, View tile) {
        image.setImageBitmap(icon.bitmap);
        tile.setBackground(Style.tile(this, icon.color));
    }

    // If the download fails nothing happens: the card and the tiles also work without images.
    private void fetchBitmap(String path, final BitmapHandler result) {
        Request request;
        try {
            request = new Request.Builder()
                    .url("http://" + hostAndPort() + path + "token=" + token())
                    .build();
        } catch (IllegalArgumentException e) {
            return;
        }
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try {
                    if (!response.isSuccessful() || response.body() == null) return;
                    Bitmap bitmap = BitmapFactory.decodeStream(response.body().byteStream());
                    if (bitmap != null) {
                        result.onBitmap(bitmap);
                    }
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
                    setConnectionState(Style.ERROR, "Wrong pairing code: change it in the settings");
                    return; // do not retry with a wrong code
                }
                statsRow.setVisibility(View.GONE);
                housePage.setOffline();
                energyPage.setOffline();
                updateWeather(null);
                if (!retrying) {
                    setConnectionState(Style.WAITING, "Looking for the PC...");
                }
                searchPc();
            }
        });
    }

    // For blinds: a command that cannot be sent now is dropped, never run later by surprise.
    private void sendNow(JSONObject message) {
        if (!connected || socket == null || !socket.send(message.toString())) {
            showNotice("Not connected to the PC", true);
        }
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