package au.h6gt.wireless;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity implements SurfaceHolder.Callback {
    public static final String PREFS = "wireless_aa_prefs";
    private static final String ALIAS_REDLINE = "au.h6gt.wireless.MainActivityRedline";
    private static final String ALIAS_STOCK   = "au.h6gt.wireless.MainActivityStock";

    private static final int BG_OBSIDIAN   = 0xFF0E1014;
    private static final int CARD_BG       = 0xFF171B22;
    private static final int CARD_STROKE   = 0xFF282F3C;
    private static final int INPUT_BG      = 0xFF11141A;
    private static final int LOG_BG        = 0xFF11141A;
    private static final int RED_PRIMARY   = 0xFFC62828;
    private static final int RED_STROKE    = 0xFFE53935;
    private static final int RED_TINT      = 0xFF34161A;
    private static final int BTN_DARK      = 0xFF222834;
    private static final int BTN_STROKE    = 0xFF364052;
    private static final int TEXT_PRIMARY  = 0xFFF0F3F7;
    private static final int TEXT_MUTED    = 0xFF8B95A5;
    private static final int GREEN_TINT    = 0xFF143322;
    private static final int GREEN_TEXT    = 0xFF4ADE80;
    private static final int AMBER_TINT    = 0xFF332712;
    private static final int AMBER_TEXT    = 0xFFFBBF24;

    private WirelessAaService service;
    private boolean bound;
    private int selectedDpi = 200;
    private boolean autoBt = false;
    private boolean autoBoot = false;
    private boolean stockIcon = false;
    private boolean serviceRunning = false;
    private boolean servicePaused = false;
    private boolean inSettings = false;
    private boolean resumed = false;

    private EditText ssidInput;
    private EditText passInput;
    private Button startBtn;
    private Button stopBtn;
    private Button dpiBtn;
    private Button autoBtBtn;
    private Button carPlayBtn;
    private TextView carPlayLine;
    private TextView carPlayStatus;
    private boolean carPlayUnlocked;
    private Button autoBootBtn;
    private LinearLayout iconTileRed, iconTileStock;
    private TextView statusPill;
    private TextView permBadge;
    private TextView hintView;
    private TextView summaryView;
    private TextView logView;
    private ScrollView logScroll;
    private FrameLayout videoContainer;
    private SurfaceView surfaceView;
    private android.widget.ImageView artOverlay;
    private FrameLayout root;
    private FrameLayout panelHost;
    private LinearLayout mainView;
    private LinearLayout settingsView;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((WirelessAaService.LocalBinder) binder).getService();
            runOnUiThread(() -> logView.setText(""));
            service.setUiListener(new WirelessAaService.UiListener() {
                @Override public void onLog(String msg) {
                    runOnUiThread(() -> appendLog(msg));
                }
                @Override public void onProjectionState(boolean active) {
                    runOnUiThread(() -> {
                        showProjection(active);
                        if (!active && artOverlay != null) artOverlay.setVisibility(View.GONE);
                    });
                }
                @Override public void onServiceState(boolean running, boolean paused) {
                    runOnUiThread(() -> {
                        serviceRunning = running;
                        servicePaused = paused;
                        refreshStatusUi();
                    });
                }
                @Override public void onAlbumArt(byte[] art) {
                    runOnUiThread(() -> setAlbumArt(art));
                }
                @Override public void onReturnToCar() {
                    // A queued focus-loss event can arrive after disconnect.
                    if (hasWindowFocus() && service != null && service.isProjectionActive()
                            && !service.isManualPaused()) moveTaskToBack(true);
                }
            });
            if (resumed) {
                service.setUiForeground(true);
            }
            if (surfaceView != null && surfaceView.getHolder().getSurface() != null
                    && surfaceView.getHolder().getSurface().isValid()) {
                service.setSurface(surfaceView.getHolder().getSurface());
            }
            if (service.isProjectionActive() && hasWindowFocus()) {
                service.requestProjectedVideoFocus();
            }
            serviceRunning = service.isRunning();
            servicePaused = service.isManualPaused();
            showProjection(service.isProjectionActive());
            refreshStatusUi();
            refreshCarPlayUi();
            if (getIntent() != null && getIntent().getBooleanExtra("auto_start", false)) {
                getIntent().removeExtra("auto_start");
                startAll();
            }
            if ((autoBt || autoBoot) && !serviceRunning && !servicePaused
                    && ssidInput != null && !ssidInput.getText().toString().trim().isEmpty()) {
                startAll();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
            serviceRunning = false;
            refreshStatusUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG_OBSIDIAN);
        getWindow().setNavigationBarColor(BG_OBSIDIAN);

        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        selectedDpi = sp.getInt("dpi_hd4", sp.getInt("dpi", 200));
        autoBt = sp.getBoolean("auto_bt", false);
        autoBoot = sp.getBoolean("auto_boot", false);
        stockIcon = isStockIconEnabled(sp);
        servicePaused = sp.getBoolean("manual_paused", false);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        panelHost = new FrameLayout(this);
        panelHost.setBackgroundColor(BG_OBSIDIAN);
        panelHost.setPadding(120, 0, 0, 0);

        buildMainView(sp);
        buildSettingsView(sp);
        settingsView.setVisibility(View.GONE);

        panelHost.addView(mainView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        panelHost.addView(settingsView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        videoContainer = new FrameLayout(this);
        videoContainer.setClipChildren(true);
        videoContainer.setClipToPadding(true);

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        surfaceView.setScaleY(1.5f);
        videoContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            surfaceView.setPivotX((r - l) * 0.5f);
            surfaceView.setPivotY((b - t) * 0.5f);
        });
        videoContainer.setOnTouchListener((v, ev) -> {
            if (service != null) {
                int w = v.getWidth();
                int h = v.getHeight();
                if (w > 0 && h > 0) {
                    MotionEvent scaled = scaleTouchEvent(ev, 1920f / w, 720f / h);
                    service.sendTouch(scaled);
                    scaled.recycle();
                } else {
                    service.sendTouch(ev);
                }
            }
            return true;
        });
        videoContainer.addView(surfaceView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        artOverlay = new android.widget.ImageView(this);
        artOverlay.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        artOverlay.setVisibility(View.GONE);
        videoContainer.addView(artOverlay, new FrameLayout.LayoutParams(600, 450));
        FrameLayout.LayoutParams artLp = (FrameLayout.LayoutParams) artOverlay.getLayoutParams();
        artLp.leftMargin = 30;
        artLp.topMargin = 30;
        artOverlay.setLayoutParams(artLp);

        root.addView(videoContainer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root.addView(panelHost, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (getIntent() != null && getIntent().getBooleanExtra("projection_active", false)) {
            showProjection(true);
        }
        setContentView(root);

        refreshToggleButtons();
        refreshStatusUi();
        refreshPermissionBadge();

        Intent svcIntent = new Intent(this, WirelessAaService.class);
        startForegroundService(svcIntent);
        bound = bindService(svcIntent, conn, BIND_AUTO_CREATE);

        if (!getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("setup_done", false)) {
            startActivity(new Intent(this, SetupActivity.class));
        }
    }

    private void buildMainView(SharedPreferences sp) {
        mainView = new LinearLayout(this);
        mainView.setOrientation(LinearLayout.VERTICAL);
        mainView.setPadding(dp(36), dp(28), dp(36), dp(28));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Android Auto");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        statusPill = new TextView(this);
        statusPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statusPill.setTypeface(Typeface.DEFAULT_BOLD);
        statusPill.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pillLp.setMargins(dp(16), 0, 0, 0);
        header.addView(statusPill, pillLp);

        header.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        Button openSettingsBtn = makeStyledButton("Settings", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 14, 42);
        openSettingsBtn.setOnClickListener(v -> showSettingsPage(true));
        header.addView(openSettingsBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)));

        Button setupBtn = makeStyledButton("Setup", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 14, 42);
        setupBtn.setOnClickListener(v -> startActivity(new Intent(this, SetupActivity.class)));
        LinearLayout.LayoutParams setupLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(42));
        setupLp.setMargins(dp(10), 0, 0, 0);
        header.addView(setupBtn, setupLp);

        mainView.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout centerWrap = new LinearLayout(this);
        centerWrap.setOrientation(LinearLayout.VERTICAL);
        centerWrap.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout sessionCard = makeCard();
        sessionCard.setPadding(dp(24), dp(24), dp(24), dp(22));

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);

        startBtn = makeStyledButton("Connect", RED_PRIMARY, RED_STROKE, Color.WHITE, 17, 64);
        startBtn.setTypeface(Typeface.DEFAULT_BOLD);
        startBtn.setOnClickListener(v -> startAll());
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(0, dp(64), 1.2f);
        startLp.setMargins(0, 0, dp(14), 0);
        actionRow.addView(startBtn, startLp);

        stopBtn = makeStyledButton("Disconnect", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 17, 64);
        stopBtn.setTypeface(Typeface.DEFAULT_BOLD);
        stopBtn.setOnClickListener(v -> {
            if (service != null) service.manualStopForDongle();
        });
        actionRow.addView(stopBtn, new LinearLayout.LayoutParams(0, dp(64), 1f));
        sessionCard.addView(actionRow);

        hintView = new TextView(this);
        hintView.setTextColor(TEXT_MUTED);
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintLp.setMargins(0, dp(14), 0, 0);
        sessionCard.addView(hintView, hintLp);

        summaryView = new TextView(this);
        summaryView.setTextColor(TEXT_MUTED);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sumLp.setMargins(0, dp(16), 0, 0);
        sessionCard.addView(summaryView, sumLp);

        carPlayLine = new TextView(this);
        carPlayLine.setTextColor(TEXT_MUTED);
        carPlayLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cpLp.setMargins(0, dp(8), 0, 0);
        sessionCard.addView(carPlayLine, cpLp);

        centerWrap.addView(sessionCard, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        mainView.addView(centerWrap, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void buildSettingsView(SharedPreferences sp) {
        settingsView = new LinearLayout(this);
        settingsView.setOrientation(LinearLayout.VERTICAL);
        settingsView.setPadding(dp(28), dp(22), dp(28), dp(20));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        Button backBtn = makeStyledButton("Back", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 14, 40);
        backBtn.setOnClickListener(v -> showSettingsPage(false));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        backLp.setMargins(0, 0, dp(16), 0);
        header.addView(backBtn, backLp);

        TextView title = new TextView(this);
        title.setText("Settings");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        header.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        permBadge = new TextView(this);
        permBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        permBadge.setTypeface(Typeface.DEFAULT_BOLD);
        permBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeLp.setMargins(0, 0, dp(10), 0);
        header.addView(permBadge, badgeLp);

        Button wifiBtn = makeStyledButton("Wi-Fi", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 13, 38);
        wifiBtn.setOnClickListener(v -> openSettings(Settings.ACTION_WIFI_SETTINGS));
        LinearLayout.LayoutParams wifiLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
        wifiLp.setMargins(0, 0, dp(8), 0);
        header.addView(wifiBtn, wifiLp);

        Button androidBtn = makeStyledButton("Android Settings", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 13, 38);
        androidBtn.setOnClickListener(v -> openSettings(Settings.ACTION_SETTINGS));
        header.addView(androidBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)));

        Button engBtn = makeStyledButton("Engineer Menu", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 13, 38);
        engBtn.setOnClickListener(v -> openEngineerMenu());
        LinearLayout.LayoutParams engLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
        engLp.setMargins(dp(8), 0, 0, 0);
        header.addView(engBtn, engLp);

        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        headerLp.setMargins(0, 0, 0, dp(16));
        settingsView.addView(header, headerLp);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout prefCard = makeCard();
        prefCard.addView(makeSectionLabel("PREFERENCES"));

        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);

        autoBtBtn = makeStyledButton("", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 13, 44);
        autoBtBtn.setOnClickListener(v -> toggleAutoBt());
        LinearLayout.LayoutParams t1Lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        t1Lp.setMargins(0, 0, dp(8), 0);
        toggleRow.addView(autoBtBtn, t1Lp);

        autoBootBtn = makeStyledButton("", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 13, 44);
        autoBootBtn.setOnClickListener(v -> toggleAutoBoot());
        LinearLayout.LayoutParams t2Lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        t2Lp.setMargins(0, 0, dp(8), 0);
        toggleRow.addView(autoBootBtn, t2Lp);

        dpiBtn = makeStyledButton("Screen size: " + dpiLabel(selectedDpi), BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 13, 44);
        dpiBtn.setOnClickListener(v -> cycleDpi());
        toggleRow.addView(dpiBtn, new LinearLayout.LayoutParams(0, dp(44), 0.85f));
        prefCard.addView(toggleRow);

        TextView iconLabel = makeSectionLabel("App icon");
        LinearLayout.LayoutParams iconLabelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        iconLabelLp.setMargins(0, dp(8), 0, 0);
        prefCard.addView(iconLabel, iconLabelLp);
        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconTileRed = iconTile(R.drawable.ic_launcher, "Redline");
        iconTileRed.setOnClickListener(v -> setIconStyle(false));
        iconTileStock = iconTile(R.drawable.ic_launcher_stock, "Stock AA");
        iconTileStock.setOnClickListener(v -> setIconStyle(true));
        iconRow.addView(iconTileRed, new LinearLayout.LayoutParams(0, dp(64), 1f));
        LinearLayout.LayoutParams tile2Lp = new LinearLayout.LayoutParams(0, dp(64), 1f);
        tile2Lp.setMargins(dp(8), 0, 0, 0);
        iconRow.addView(iconTileStock, tile2Lp);
        LinearLayout.LayoutParams iconRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        iconRowLp.setMargins(0, dp(6), 0, 0);
        prefCard.addView(iconRow, iconRowLp);

        LinearLayout.LayoutParams prefLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prefLp.setMargins(0, 0, 0, dp(14));
        leftCol.addView(prefCard, prefLp);

        LinearLayout credCard = makeCard();
        LinearLayout credHeader = new LinearLayout(this);
        credHeader.setOrientation(LinearLayout.HORIZONTAL);
        credHeader.setGravity(Gravity.CENTER_VERTICAL);
        credHeader.addView(makeSectionLabel("HOTSPOT"), new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button readApBtn = makeStyledButton("Autofill Wi-Fi", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 12, 34);
        readApBtn.setOnClickListener(v -> readHotspotFromHu());
        credHeader.addView(readApBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)));

        LinearLayout.LayoutParams credHeaderLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        credHeaderLp.setMargins(0, 0, 0, dp(10));
        credCard.addView(credHeader, credHeaderLp);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);

        ssidInput = makeStyledInput("Hotspot SSID", sp.getString("ssid", "Haval-H6GT"));
        LinearLayout.LayoutParams ssidLp = new LinearLayout.LayoutParams(0, dp(44), 1.1f);
        ssidLp.setMargins(0, 0, dp(10), 0);
        inputRow.addView(ssidInput, ssidLp);

        passInput = makeStyledInput("Password", sp.getString("pass", "abcd1234"));
        inputRow.addView(passInput, new LinearLayout.LayoutParams(0, dp(44), 0.9f));
        credCard.addView(inputRow);

        leftCol.addView(credCard, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout cpCard = makeCard();
        cpCard.addView(makeSectionLabel("WIRELESS CARPLAY"));
        LinearLayout cpRow = new LinearLayout(this);
        cpRow.setOrientation(LinearLayout.HORIZONTAL);
        carPlayBtn = makeStyledButton("", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 13, 44);
        carPlayBtn.setOnClickListener(v -> toggleCarPlay());
        cpRow.addView(carPlayBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));
        Button cpReconnectBtn = makeStyledButton("Reconnect", BTN_DARK, BTN_STROKE, TEXT_PRIMARY, 13, 44);
        cpReconnectBtn.setOnClickListener(v -> reconnectCarPlay());
        LinearLayout.LayoutParams cpBtnLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        cpBtnLp.setMargins(dp(8), 0, 0, 0);
        cpRow.addView(cpReconnectBtn, cpBtnLp);
        cpCard.addView(cpRow);
        carPlayStatus = new TextView(this);
        carPlayStatus.setTextColor(TEXT_MUTED);
        carPlayStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams cpStatusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cpStatusLp.setMargins(0, dp(8), 0, 0);
        cpCard.addView(carPlayStatus, cpStatusLp);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cpLp.setMargins(0, dp(14), 0, 0);
        leftCol.addView(cpCard, cpLp);

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1.05f);
        leftLp.setMargins(0, 0, dp(16), 0);
        body.addView(leftCol, leftLp);

        LinearLayout logCard = makeCard();
        LinearLayout logHeader = new LinearLayout(this);
        logHeader.setOrientation(LinearLayout.HORIZONTAL);
        logHeader.setGravity(Gravity.CENTER_VERTICAL);
        logHeader.addView(makeSectionLabel("DIAGNOSTICS"), new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button clearBtn = makeStyledButton("Clear", BTN_DARK, BTN_STROKE, TEXT_MUTED, 11, 30);
        clearBtn.setOnClickListener(v -> logView.setText(""));
        logHeader.addView(clearBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(30)));

        LinearLayout.LayoutParams logHeaderLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        logHeaderLp.setMargins(0, 0, 0, dp(8));
        logCard.addView(logHeader, logHeaderLp);

        logScroll = new ScrollView(this);
        logScroll.setBackground(makeRoundedBg(LOG_BG, CARD_STROKE, 10));
        logScroll.setPadding(dp(12), dp(10), dp(12), dp(10));

        logView = new TextView(this);
        logView.setTextColor(0xFFA5D8FF);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        logView.setLineSpacing(dp(2), 1f);
        logScroll.addView(logView);
        logCard.addView(logScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        body.addView(logCard, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f));
        settingsView.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void showSettingsPage(boolean show) {
        inSettings = show;
        mainView.setVisibility(show ? View.GONE : View.VISIBLE);
        settingsView.setVisibility(show ? View.VISIBLE : View.GONE);
        refreshSummaryText();
        if (show) refreshCarPlayUi();
    }

    private void openEngineerMenu() {
        new Thread(() -> {
            String res;
            try {
                res = LocalAdbShell.exec(
                        "setprop persist.sys.aptiv.dio false; am start -n com.gwmv3.engineermode/.screen.main.EngineerModeActivity",
                        5000);
            } catch (Throwable t) {
                res = t.getClass().getSimpleName();
            }
            final String out = res;
            runOnUiThread(() -> appendLog("Engineer Menu: "
                    + (out == null || out.trim().isEmpty() ? "launched" : out.trim())));
        }, "AA-EngMenu").start();
    }

    private void toggleCarPlay() {
        final boolean target = !carPlayUnlocked;
        new Thread(() -> {
            try {
                CarPlayUnlock.set(target);
            } catch (Throwable ignored) {
            }
            runOnUiThread(() -> refreshCarPlayUi());
        }, "AA-CarPlay").start();
    }

    private void reconnectCarPlay() {
        carPlayStatus.setText("Reconnecting…");
        new Thread(() -> {
            final String res = CarPlayUnlock.reconnect();
            runOnUiThread(() -> carPlayStatus.setText(res));
        }, "AA-CpReconnect").start();
    }

    private void refreshCarPlayUi() {
        new Thread(() -> {
            final boolean on = CarPlayUnlock.isOn();
            runOnUiThread(() -> applyCarPlayUi(on));
        }, "AA-CpProbe").start();
    }

    private void applyCarPlayUi(boolean on) {
        carPlayUnlocked = on;
        carPlayBtn.setText("Wireless CarPlay: " + (carPlayUnlocked ? "Available" : "Locked"));
        carPlayBtn.setBackground(makeRoundedBg(
                carPlayUnlocked ? RED_TINT : BTN_DARK,
                carPlayUnlocked ? RED_STROKE : BTN_STROKE, 10));
        carPlayBtn.setTextColor(carPlayUnlocked ? Color.WHITE : TEXT_MUTED);
        carPlayStatus.setText(carPlayUnlocked
                ? "Available: your iPhone joins over Wi-Fi when you use it. Android Auto keeps working either way; re-applied at boot; Reconnect for wedged sessions."
                : "Locked: the head unit runs wired CarPlay only. Android Auto is unaffected.");
        if (carPlayLine != null) {
            carPlayLine.setText(carPlayUnlocked
                    ? "CarPlay: available. Android Auto unaffected."
                    : "CarPlay: locked (wired only).");
        }
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeRoundedBg(CARD_BG, CARD_STROKE, 14));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        return card;
    }

    private TextView makeSectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0.08f);
        return tv;
    }

    private Button makeStyledButton(String text, int fill, int stroke, int textColor, float spSize, int heightDp) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize);
        b.setIncludeFontPadding(false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(makeRoundedBg(fill, stroke, 10));
        b.setPadding(dp(16), dp(4), dp(16), dp(4));
        b.setMinHeight(dp(heightDp));
        b.setMinimumHeight(dp(heightDp));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        return b;
    }

    private EditText makeStyledInput(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(TEXT_MUTED);
        et.setText(value);
        et.setTextColor(TEXT_PRIMARY);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        et.setBackground(makeRoundedBg(INPUT_BG, CARD_STROKE, 10));
        et.setPadding(dp(12), dp(8), dp(12), dp(8));
        return et;
    }

    private GradientDrawable makeRoundedBg(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void appendLog(String msg) {
        logView.append(msg + "\n");
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void refreshToggleButtons() {
        autoBtBtn.setText("Auto-start when Bluetooth connects: " + (autoBt ? "ON" : "OFF"));
        autoBtBtn.setBackground(makeRoundedBg(autoBt ? RED_TINT : BTN_DARK, autoBt ? RED_STROKE : BTN_STROKE, 10));
        autoBtBtn.setTextColor(autoBt ? Color.WHITE : TEXT_MUTED);

        autoBootBtn.setText("Auto-start at boot: " + (autoBoot ? "ON" : "OFF"));
        autoBootBtn.setBackground(makeRoundedBg(autoBoot ? RED_TINT : BTN_DARK, autoBoot ? RED_STROKE : BTN_STROKE, 10));
        autoBootBtn.setTextColor(autoBoot ? Color.WHITE : TEXT_MUTED);

        dpiBtn.setText("Screen size: " + dpiLabel(selectedDpi));

        if (iconTileRed != null) {
            iconTileRed.setBackground(makeRoundedBg(
                    stockIcon ? BTN_DARK : RED_TINT,
                    stockIcon ? BTN_STROKE : RED_STROKE, 10));
            iconTileStock.setBackground(makeRoundedBg(
                    stockIcon ? 0xFF14283D : BTN_DARK,
                    stockIcon ? 0xFF2196F3 : BTN_STROKE, 10));
        }
        refreshSummaryText();
    }

    private void refreshSummaryText() {
        if (summaryView == null || ssidInput == null) return;
        String ssid = ssidInput.getText().toString().trim();
        summaryView.setText("Hotspot: " + (ssid.isEmpty() ? "Unset" : ssid)
                + "   |   Screen size: " + dpiLabel(selectedDpi)
                + "   |   BT connect: " + (autoBt ? "ON" : "OFF")
                + "   |   At boot: " + (autoBoot ? "ON" : "OFF"));
    }

    private void refreshStatusUi() {
        if (service != null && service.isProjectionActive()) {
            statusPill.setText("CONNECTED");
            statusPill.setTextColor(GREEN_TEXT);
            statusPill.setBackground(makeRoundedBg(GREEN_TINT, GREEN_TEXT, 20));
        } else if (serviceRunning) {
            statusPill.setText("Waiting for phone");
            statusPill.setTextColor(AMBER_TEXT);
            statusPill.setBackground(makeRoundedBg(AMBER_TINT, AMBER_TEXT, 20));
        } else if (servicePaused) {
            statusPill.setText("PAUSED");
            statusPill.setTextColor(TEXT_MUTED);
            statusPill.setBackground(makeRoundedBg(BTN_DARK, CARD_STROKE, 20));
        } else {
            statusPill.setText("Off");
            statusPill.setTextColor(TEXT_MUTED);
            statusPill.setBackground(makeRoundedBg(BTN_DARK, CARD_STROKE, 20));
        }
        stopBtn.setBackground(makeRoundedBg(
                serviceRunning ? RED_TINT : BTN_DARK,
                serviceRunning ? RED_STROKE : BTN_STROKE, 10));
        if (hintView != null) {
            boolean firstRun = !getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("started_once", false);
            if (service != null && service.isProjectionActive()) {
                hintView.setText("Connected. Your phone's Android Auto is on screen.");
            } else if (serviceRunning) {
                hintView.setText("Waiting for your phone. Open Android Auto on your phone.");
            } else if (firstRun) {
                hintView.setText("First time? The setup wizard covers everything. Otherwise: tap Connect, then open Android Auto on your phone.");
            } else {
                hintView.setText("Tap Connect to project Android Auto from your phone.");
            }
        }
    }

    private void refreshPermissionBadge() {
        boolean logs = checkSelfPermission("android.permission.READ_LOGS")
                == PackageManager.PERMISSION_GRANTED;
        boolean mic = checkSelfPermission("android.permission.RECORD_AUDIO")
                == PackageManager.PERMISSION_GRANTED;
        if (logs && mic) {
            permBadge.setText("Mic+Voice: READY");
            permBadge.setTextColor(GREEN_TEXT);
            permBadge.setBackground(makeRoundedBg(GREEN_TINT, GREEN_TEXT, 20));
        } else {
            permBadge.setText(mic ? "Voice: ADB Grant" : "Mic: tap Connect");
            permBadge.setTextColor(AMBER_TEXT);
            permBadge.setBackground(makeRoundedBg(AMBER_TINT, AMBER_TEXT, 20));
        }
    }

    private static String dpiLabel(int dpi) {
        if (dpi == 205) return "Large";
        if (dpi == 210) return "X-Large";
        if (dpi == 220) return "XX-Large";
        return "Normal";
    }

    private void cycleDpi() {
        if (selectedDpi == 200) selectedDpi = 205;
        else if (selectedDpi == 205) selectedDpi = 210;
        else if (selectedDpi == 210) selectedDpi = 220;
        else selectedDpi = 200;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("dpi_hd4", selectedDpi).apply();
        refreshToggleButtons();
    }

    private void toggleAutoBt() {
        autoBt = !autoBt;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("auto_bt", autoBt).apply();
        if (!autoBt && service != null) service.cancelPendingReconnect();
        refreshToggleButtons();
    }

    private void toggleAutoBoot() {
        autoBoot = !autoBoot;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("auto_boot", autoBoot).apply();
        if (!autoBoot && service != null) service.cancelPendingReconnect();
        refreshToggleButtons();
    }

    private boolean isStockIconEnabled(SharedPreferences sp) {
        try {
            int state = getPackageManager().getComponentEnabledSetting(
                    new ComponentName(this, ALIAS_STOCK));
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return true;
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) return false;
        } catch (Throwable ignored) {}
        return sp.getBoolean("stock_icon", false);
    }

    private void setIconStyle(boolean stock) {
        stockIcon = stock;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("stock_icon", stockIcon).apply();
        PackageManager pm = getPackageManager();
        ComponentName enableCn = new ComponentName(this, stockIcon ? ALIAS_STOCK : ALIAS_REDLINE);
        ComponentName disableCn = new ComponentName(this, stockIcon ? ALIAS_REDLINE : ALIAS_STOCK);
        pm.setComponentEnabledSetting(enableCn,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        pm.setComponentEnabledSetting(disableCn,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        refreshToggleButtons();
        appendLog("App icon set to " + (stockIcon ? "Stock AA" : "Redline")
                + " (launcher may take a few seconds to refresh)");
    }

    private LinearLayout iconTile(int drawableRes, String name) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(makeRoundedBg(BTN_DARK, BTN_STROKE, 10));
        t.setPadding(dp(8), dp(8), dp(8), dp(6));
        ImageView iv = new ImageView(this);
        iv.setImageResource(drawableRes);
        t.addView(iv, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView cap = new TextView(this);
        cap.setText(name);
        cap.setTextColor(TEXT_MUTED);
        cap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cl.setMargins(0, dp(4), 0, 0);
        t.addView(cap, cl);
        return t;
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Throwable t) {
            appendLog("Cannot open " + action + ": " + t.getMessage());
        }
    }

    private void readHotspotFromHu() {
        new Thread(() -> {
            String[] creds = LocalAdbShell.readSoftApCredentials();
            runOnUiThread(() -> {
                if (creds != null) {
                    ssidInput.setText(creds[0]);
                    passInput.setText(creds[1]);
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString("ssid", creds[0])
                            .putString("pass", creds[1])
                            .apply();
                    refreshSummaryText();
                    appendLog("Read HU Hotspot: SSID=" + creds[0]);
                } else {
                    appendLog("Could not autofill Wi-Fi credentials (check Settings -> Hotspot)");
                }
            });
        }, "AA-ReadAp").start();
    }

    private void startAll() {
        String ssid = ssidInput.getText().toString().trim();
        String pass = passInput.getText().toString();
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("ssid", ssid)
                .putString("pass", pass)
                .putInt("dpi_hd4", selectedDpi)
                .putBoolean("manual_paused", false)
                .putBoolean("started_once", true)
                .apply();
        if (checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 1);
        }
        servicePaused = false;
        if (service != null) {
            service.startWirelessAa(ssid, pass, selectedDpi);
        }
        refreshStatusUi();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (service != null && hasWindowFocus() && service.sendKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (service != null) service.setSurface(holder.getSurface());
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (service != null) service.setSurface(null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("projection_active", false)) {
            showProjection(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        refreshPermissionBadge();
        refreshCarPlayUi();
        if (service != null) {
            service.setUiForeground(true);
            serviceRunning = service.isRunning();
            servicePaused = service.isManualPaused();
            showProjection(service.isProjectionActive());
            refreshStatusUi();
            if ((autoBt || autoBoot) && !serviceRunning && !servicePaused
                    && ssidInput != null && !ssidInput.getText().toString().trim().isEmpty()) {
                startAll();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        if (service != null) {
            service.setUiForeground(false);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && service != null) showProjection(service.isProjectionActive());
    }

    private void setAlbumArt(byte[] art) {
        if (artOverlay == null) return;
        // Disabled: fixed-position overlay floats over the map in split view where
        // no media card is in frame. Re-enable with card-presence detection later.
        artOverlay.setVisibility(View.GONE);
    }

    private void showProjection(boolean active) {
        // A restored projection task may precede the next phone connection.
        // Leave launcher/notification opens and deliberate manual pauses alone.
        Intent launch = getIntent();
        boolean returnToCar = !active && service != null && !service.isManualPaused()
                && !inSettings && launch != null && launch.getBooleanExtra("projection_active", false);
        if (returnToCar && resumed && hasWindowFocus() && !isFinishing()) {
            launch.removeExtra("projection_active");
            returnToCar = moveTaskToBack(true);
        }
        panelHost.setVisibility(active || returnToCar ? View.GONE : View.VISIBLE);
        videoContainer.setVisibility(View.VISIBLE);
        surfaceView.setVisibility(View.VISIBLE);
        applyImmersive(active);
        refreshStatusUi();
    }

    private void applyImmersive(boolean immersive) {
        if (panelHost != null) {
            panelHost.setPadding(immersive ? 0 : 120, 0, 0, 0);
        }
        View decor = getWindow().getDecorView();
        if (immersive) {
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    private static MotionEvent scaleTouchEvent(MotionEvent ev, float sx, float sy) {
        int count = ev.getPointerCount();
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            ev.getPointerProperties(i, props[i]);
            coords[i] = new MotionEvent.PointerCoords();
            ev.getPointerCoords(i, coords[i]);
            coords[i].x *= sx;
            coords[i].y *= sy;
        }
        return MotionEvent.obtain(
                ev.getDownTime(), ev.getEventTime(), ev.getAction(),
                count, props, coords,
                ev.getMetaState(), ev.getButtonState(),
                ev.getXPrecision(), ev.getYPrecision(),
                ev.getDeviceId(), ev.getEdgeFlags(),
                ev.getSource(), ev.getFlags());
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (service != null) {
            boolean night = (newConfig.uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            service.updateNightMode(night);
        }
    }

    @Override
    protected void onDestroy() {
        if (bound) {
            if (service != null) service.setUiListener(null);
            unbindService(conn);
            bound = false;
        }
        super.onDestroy();
    }
}
