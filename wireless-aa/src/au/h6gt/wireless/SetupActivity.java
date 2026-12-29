package au.h6gt.wireless;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * First-run setup wizard. Live checklist of the prerequisites a new user must
 * satisfy before the first wireless-AA session, with direct action buttons per
 * row. Exitable at any time ("Later"); if abandoned before completion it
 * reopens on the next app launch, and the main screen keeps a "Setup" button
 * to re-run it. Starting a session from here, or any session that connects
 * successfully, marks {@code setup_done} so it never shows again.
 */
public final class SetupActivity extends Activity {

    private static final int BG_OBSIDIAN   = 0xFF0E1014;
    private static final int CARD_STROKE   = 0xFF282F3C;
    private static final int RED_PRIMARY   = 0xFFE53935;
    private static final int RED_STROKE    = 0xFFE53935;
    private static final int RED_TINT      = 0xFF34161A;
    private static final int BTN_DARK      = 0xFF222834;
    private static final int BTN_STROKE    = 0xFF282F3C;
    private static final int TEXT_PRIMARY  = 0xFFF0F3F7;
    private static final int TEXT_MUTED    = 0xFF8B95A5;
    private static final int GREEN_TINT    = 0xFF143322;
    private static final int GREEN_TEXT    = 0xFF4ADE80;
    private static final int AMBER_TINT    = 0xFF332712;
    private static final int AMBER_TEXT    = 0xFFFBBF24;

    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean tickerRunning;

    private TextView wifiStatus;
    private TextView btStatus;
    private TextView credsStatus;
    private TextView credsTick;
    private final Button[] rowBtns = new Button[6];
    private final TextView[] rowTicks = new TextView[6];
    private TextView a11yStatus;
    private TextView micStatus;
    private TextView logsStatus;
    private TextView overlayStatus;
    private EditText ssidInput;
    private EditText passInput;
    private boolean credProbeInFlight;
    private Button startBtn;

    private Runnable ticker = new Runnable() {
        @Override public void run() {
            try {
                refreshStatuses();
            } catch (Throwable t) {
                android.util.Log.w("H6GTWirelessAA", "wizard ticker: " + t);
            }
            main.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG_OBSIDIAN);
        getWindow().setNavigationBarColor(BG_OBSIDIAN);

        SharedPreferences sp = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG_OBSIDIAN);
        root.setPadding(dp(96), dp(22), dp(28), dp(20));

        TextView title = new TextView(this);
        title.setText("First-time setup");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView subtitle = new TextView(this);
        subtitle.setText("Clear each row, then start. You can leave any time with Later; it reopens next launch.");
        subtitle.setTextColor(TEXT_MUTED);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.setMargins(0, dp(6), 0, dp(16));
        root.addView(subtitle, subLp);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, dp(16));

        wifiStatus = addRow(list, "Wi-Fi", "Open", v -> openSettings(Settings.ACTION_WIFI_SETTINGS), 0);
        btStatus = addRow(list, "Bluetooth", "Open", v -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS), 1);

        // Hotspot credentials card.
        LinearLayout credCard = makeCard();
        credCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView credLabel = new TextView(this);
        credLabel.setText("Head-unit hotspot name & password");
        credLabel.setTextColor(TEXT_PRIMARY);
        credLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        credCard.addView(credLabel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        credsStatus = statusView();
        LinearLayout credStatusRow = new LinearLayout(this);
        credStatusRow.setOrientation(LinearLayout.HORIZONTAL);
        credStatusRow.setGravity(Gravity.CENTER_VERTICAL);
        credsTick = new TextView(this);
        credsTick.setText("✓");
        credsTick.setTextColor(GREEN_TEXT);
        credsTick.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        credsTick.setTypeface(Typeface.DEFAULT_BOLD);
        credsTick.setPadding(dp(10), 0, 0, 0);
        credsTick.setVisibility(View.GONE);
        credStatusRow.addView(credsStatus, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        credStatusRow.addView(credsTick, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        credCard.addView(credStatusRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout credRow = new LinearLayout(this);
        credRow.setOrientation(LinearLayout.HORIZONTAL);
        ssidInput = field("Hotspot name (SSID)");
        ssidInput.setText(sp.getString("ssid", ""));
        passInput = field("Password");
        passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passInput.setText(sp.getString("pass", ""));
        credRow.addView(ssidInput, weighted(1f));
        LinearLayout.LayoutParams passLp = weighted(1f);
        passLp.setMargins(dp(10), 0, 0, 0);
        credRow.addView(passInput, passLp);
        credCard.addView(credRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout credBtns = new LinearLayout(this);
        credBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button saveBtn = smallButton("Save", v -> {
            hideKeyboard();
            getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                    .putString("ssid", ssidInput.getText().toString().trim())
                    .putString("pass", passInput.getText().toString())
                    .apply();
            refreshStatuses();
        });
        credBtns.addView(saveBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)));
        credCard.addView(credBtns, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams credLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        credLp.setMargins(0, dp(12), 0, 0);
        list.addView(credCard, credLp);

        a11yStatus = addRow(list, "Voice-dialog service (Accessibility)", "Open",
                v -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS), 2);
        micStatus = addRow(list, "Microphone", "Grant", v ->
                requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 1), 3);
        logsStatus = addRow(list, "Steering-wheel Voice & car events", "Grant via ADB", v -> grantLogs(), 4);
        overlayStatus = addRow(list, "Return button (overlay)", "Open",
                v -> openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), 5);

        scroll.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, scrollLp);

        // Footer: start + later.
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        footerLp.setMargins(0, dp(16), 0, 0);

        startBtn = new Button(this);
        startBtn.setText("Start Wireless AA");
        startBtn.setTypeface(Typeface.DEFAULT_BOLD);
        startBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        startBtn.setTextColor(Color.WHITE);
        startBtn.setBackground(rounded(RED_PRIMARY, RED_STROKE, 12));
        startBtn.setOnClickListener(v -> startSession());
        footer.addView(startBtn, weighted(1.4f));

        Button laterBtn = new Button(this);
        laterBtn.setText("Later");
        laterBtn.setTextColor(TEXT_MUTED);
        laterBtn.setBackground(rounded(BTN_DARK, BTN_STROKE, 12));
        laterBtn.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams laterLp = weighted(1f);
        laterLp.setMargins(dp(12), 0, 0, 0);
        footer.addView(laterBtn, laterLp);

        root.addView(footer, footerLp);
        setContentView(root);
        root.setOnTouchListener((v, e) -> { hideKeyboard(); return false; });

        refreshStatuses();
    }

    @Override
    protected void onResume() {
        super.onResume();
        tickerRunning = true;
        main.post(ticker);
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f == null) return;
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
    }

    @Override
    public void onBackPressed() {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null && imm.isActive()) { hideKeyboard(); return; }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        tickerRunning = false;
        main.removeCallbacks(ticker);
    }

    private void startSession() {
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                .putString("ssid", ssidInput.getText().toString().trim())
                .putString("pass", passInput.getText().toString())
                .putBoolean("setup_done", true)
                .putBoolean("started_once", true)
                .putBoolean("manual_paused", false)
                .apply();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        i.putExtra("auto_start", true);
        startActivity(i);
        finish();
    }

    private void grantLogs() {
        try {
            LocalAdbShell.exec("pm grant au.h6gt.wireless android.permission.READ_LOGS", 5000);
        } catch (Throwable ignored) {
            // TCP ADB not available; status row shows the manual command instead.
        }
        refreshStatuses();
    }

    private void refreshStatuses() {
        boolean wifi = false;
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wm != null) wifi = wm.isWifiEnabled();
        setStatus(wifiStatus, wifi ? "ON" : "OFF", wifi);

        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        boolean btOn = bt != null && bt.isEnabled();
        setStatus(btStatus, btOn ? "ON" : "OFF", btOn);

        String ssid = ssidInput.getText().toString().trim();
        String pass = passInput.getText().toString();
        boolean creds = !ssid.isEmpty() && !"Haval-H6GT".equals(ssid) && !pass.isEmpty();
        setStatus(credsStatus, creds ? "Saved: " + ssid : "Not set", creds);

        boolean a11y = VrDialogAccessibilityService.isConnected();
        setStatus(a11yStatus, a11y ? "Enabled" : "Not enabled: Settings → Accessibility → Android Auto", a11y);

        boolean mic = checkSelfPermission("android.permission.RECORD_AUDIO")
                == PackageManager.PERMISSION_GRANTED;
        setStatus(micStatus, mic ? "Granted" : "Not granted", mic);

        boolean logs = checkSelfPermission("android.permission.READ_LOGS")
                == PackageManager.PERMISSION_GRANTED;
        setStatus(logsStatus, logs ? "Granted" : "Not granted. Run: adb shell pm grant au.h6gt.wireless android.permission.READ_LOGS", logs);

        setRowDone(0, wifi);
        setRowDone(1, btOn);
        setRowDone(2, a11y);
        setRowDone(3, mic);
        setRowDone(4, logs);
        boolean overlay = android.provider.Settings.canDrawOverlays(this);
        setStatus(overlayStatus, overlay ? "Granted" : "Not granted: allow display over other apps", overlay);
        setRowDone(5, overlay);
        credsTick.setVisibility(creds ? View.VISIBLE : View.GONE);

        // Auto-fill: when the fields are empty and the head unit's saved hotspot
        // credentials can be read, fill them without any button press.
        if (ssidInput.getText().toString().trim().isEmpty() && !credProbeInFlight) {
            credProbeInFlight = true;
            new Thread(() -> {
                String[] read = null;
                try { read = LocalAdbShell.readSoftApCredentials(); } catch (Throwable ignored) {}
                final String[] c = read;
                runOnUiThread(() -> {
                    credProbeInFlight = false;
                    if (c != null && ssidInput.getText().toString().trim().isEmpty()) {
                        ssidInput.setText(c[0]);
                        passInput.setText(c[1]);
                        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                                .putString("ssid", c[0])
                                .putString("pass", c[1])
                                .apply();
                        refreshStatuses();
                    }
                });
            }, "AA-CredAutofill").start();
        }

        boolean ready = wifi && btOn && creds && a11y;
        startBtn.setEnabled(ready);
        startBtn.setAlpha(ready ? 1f : 0.4f);
        startBtn.setBackground(rounded(ready ? RED_PRIMARY : BTN_DARK,
                ready ? RED_STROKE : BTN_STROKE, 12));
    }

    private TextView addRow(LinearLayout parent, String label, String actionLabel,
                            View.OnClickListener action, int idx) {
        LinearLayout row = makeCard();
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setOnClickListener(action);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(label);
        name.setTextColor(TEXT_PRIMARY);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        texts.addView(name, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView status = statusView();
        texts.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button actionBtn = smallButton(actionLabel, action);
        row.addView(actionBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)));
        TextView tick = new TextView(this);
        tick.setText("✓");
        tick.setTextColor(GREEN_TEXT);
        tick.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tick.setTypeface(Typeface.DEFAULT_BOLD);
        tick.setPadding(dp(10), 0, dp(10), 0);
        tick.setVisibility(View.GONE);
        row.addView(tick, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(0, dp(10), 0, 0);
        parent.addView(row, rowLp);
        rowBtns[idx] = actionBtn;
        rowTicks[idx] = tick;
        return status;
    }

    private void setRowDone(int idx, boolean done) {
        rowBtns[idx].setVisibility(done ? View.GONE : View.VISIBLE);
        rowTicks[idx].setVisibility(done ? View.VISIBLE : View.GONE);
    }

    private TextView statusView() {
        TextView tv = new TextView(this);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(3), 0, 0);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void setStatus(TextView tv, String text, boolean ok) {
        tv.setText(text);
        tv.setTextColor(ok ? GREEN_TEXT : AMBER_TEXT);
    }

    private void openSettings(String action) {
        try { startActivity(new Intent(action)); } catch (Throwable ignored) {}
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(0xFF161A22, CARD_STROKE, 14));
        return card;
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(dp(1), stroke);
        return d;
    }

    private Button smallButton(String label, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(TEXT_PRIMARY);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setBackground(rounded(BTN_DARK, BTN_STROKE, 10));
        b.setOnClickListener(onClick);
        return b;
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(TEXT_PRIMARY);
        e.setHintTextColor(TEXT_MUTED);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        e.setSingleLine(true);
        e.setBackgroundColor(0xFF10141B);
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        return e;
    }

    private LinearLayout.LayoutParams weighted(float weight) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
