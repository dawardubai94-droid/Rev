package com.pulsewidget;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public final class MainActivity extends Activity {
    private static final int NAVY = Color.rgb(18, 32, 57);
    private static final int GREEN = Color.rgb(24, 145, 100);
    private static final int RED = Color.rgb(192, 62, 62);
    private static final int MUTED = Color.rgb(104, 116, 132);
    private static final Pattern EXPIRY_FORMAT = Pattern.compile("[0-9]{2}[A-Z]{3}[0-9]{4}");

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SmartApiClient api;
    private LinearLayout page;
    private TextView status;
    private TextView price;
    private TextView updated;
    private CandleChartView chart;
    private EditText expiryInput;
    private LinearLayout optionRows;
    private boolean dashboardOpen;
    private long lastChainUpdate;

    private final Runnable polling = new Runnable() {
        @Override
        public void run() {
            if (dashboardOpen && api != null) {
                refreshData(false);
                handler.postDelayed(this, 30000);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        showLogin();
    }

    @Override
    protected void onDestroy() {
        dashboardOpen = false;
        handler.removeCallbacks(polling);
        worker.shutdownNow();
        super.onDestroy();
    }

    private void showLogin() {
        dashboardOpen = false;
        page = newPage();
        title("NIFTY 50");
        text("Live quotes, one-minute candles and option chain via Angel One SmartAPI.",
                MUTED, 15);

        EditText apiKey = input("Angel One API key",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText clientCode = input("Client code", InputType.TYPE_CLASS_TEXT);
        EditText pin = input("Trading PIN", InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        EditText totp = input("Current 6-digit TOTP", InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        page.addView(apiKey);
        page.addView(clientCode);
        page.addView(pin);
        page.addView(totp);

        Button connect = button("Connect to Angel One");
        status = text("Credentials are used for this session only; they are not saved.",
                MUTED, 13);
        page.addView(status);
        text("Read-only market dashboard. Not investment advice.",
                MUTED, 12);
        connect.setOnClickListener(view -> {
            String key = apiKey.getText().toString().trim();
            String client = clientCode.getText().toString().trim();
            String pinValue = pin.getText().toString().trim();
            String totpValue = totp.getText().toString().trim();
            if (key.isEmpty() || client.isEmpty() || pinValue.isEmpty()
                    || !totpValue.matches("[0-9]{6}")) {
                status.setText("Enter the API key, client code, PIN and current 6-digit TOTP.");
                return;
            }
            connect.setEnabled(false);
            status.setText("Connecting…");
            worker.execute(() -> {
                SmartApiClient candidate = new SmartApiClient(key, client);
                try {
                    String message = candidate.login(pinValue, totpValue);
                    api = candidate;
                    runOnUiThread(() -> {
                        pin.setText("");
                        totp.setText("");
                        showDashboard(message);
                    });
                } catch (Exception exception) {
                    runOnUiThread(() -> {
                        connect.setEnabled(true);
                        status.setText("Sign-in failed: " + safeMessage(exception));
                    });
                }
            });
        });
        setContentView(wrap(page));
    }

    private void showDashboard(String connectionMessage) {
        dashboardOpen = true;
        page = newPage();
        title("NIFTY 50");
        status = text(connectionMessage, GREEN, 13);
        page.addView(status);
        price = text("Loading live price…", NAVY, 30);
        price.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        page.addView(price);
        updated = text("Quotes refresh automatically every 30 seconds.",
                MUTED, 12);
        page.addView(updated);
        text("1-minute candles", NAVY, 18);
        chart = new CandleChartView(this);
        LinearLayout.LayoutParams chartParams =
                new LinearLayout.LayoutParams(-1, dp(220));
        chartParams.topMargin = dp(8);
        chartParams.bottomMargin = dp(16);
        page.addView(chart, chartParams);

        text("NIFTY option chain", NAVY, 18);
        text("Expiry format: DDMMMYYYY (for example, 30DEC2026). "
                + "Check the valid expiry in Angel One before loading.",
                MUTED, 13);
        expiryInput = input("Expiry date, e.g. 30DEC2026",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        page.addView(expiryInput);
        Button loadChain = button("Load / refresh option chain");
        optionRows = new LinearLayout(this);
        optionRows.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rowsParams =
                new LinearLayout.LayoutParams(-1, -2);
        rowsParams.topMargin = dp(8);
        page.addView(optionRows, rowsParams);
        loadChain.setOnClickListener(view -> refreshChain(true));

        Button signOut = button("Sign out");
        signOut.setOnClickListener(view -> {
            api = null;
            handler.removeCallbacks(polling);
            showLogin();
        });

        setContentView(wrap(page));
        refreshData(true);
        handler.removeCallbacks(polling);
        handler.postDelayed(polling, 30000);
    }

    private void refreshData(boolean includeStatus) {
        SmartApiClient active = api;
        if (active == null) {
            return;
        }
        if (includeStatus && status != null) {
            status.setText("Refreshing market data…");
        }
        worker.execute(() -> {
            try {
                double ltp = active.fetchNiftyLtp();
                List<SmartApiClient.Candle> candles = active.fetchOneMinuteCandles();
                runOnUiThread(() -> {
                    if (!dashboardOpen || api != active) {
                        return;
                    }
                    price.setText("₹ " + NumberFormat.getNumberInstance(Locale.US)
                            .format(ltp));
                    chart.setCandles(candles);
                    updated.setText("Updated " + java.time.ZonedDateTime.now(
                            java.time.ZoneId.of("Asia/Kolkata"))
                            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
                            + " IST · One-minute candles");
                    if (includeStatus) {
                        status.setText("Connected · live quote and candles");
                        status.setTextColor(GREEN);
                    }
                });
            } catch (Exception exception) {
                runOnUiThread(() -> {
                    if (dashboardOpen && api == active) {
                        if (includeStatus) {
                            status.setText("Market data error: " + safeMessage(exception));
                            status.setTextColor(RED);
                        } else {
                            updated.setText("Refresh failed: " + safeMessage(exception));
                        }
                    }
                });
            }
        });
        String expiry = expiryInput == null ? "" : expiryInput.getText().toString().trim();
        long now = System.currentTimeMillis();
        if (EXPIRY_FORMAT.matcher(expiry.toUpperCase(Locale.ROOT)).matches()
                && now - lastChainUpdate >= 60000) {
            lastChainUpdate = now;
            refreshChain(false);
        }
    }

    private void refreshChain(boolean showErrors) {
        String expiry = expiryInput.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!EXPIRY_FORMAT.matcher(expiry).matches()) {
            if (showErrors) {
                status.setText("Enter expiry like 30DEC2026.");
                status.setTextColor(RED);
            }
            return;
        }
        SmartApiClient active = api;
        if (active == null) {
            return;
        }
        if (showErrors) {
            status.setText("Loading option chain…");
        }
        worker.execute(() -> {
            try {
                List<SmartApiClient.OptionQuote> quotes =
                        active.fetchOptionChain(expiry);
                runOnUiThread(() -> {
                    if (!dashboardOpen || api != active) {
                        return;
                    }
                    optionRows.removeAllViews();
                    addOptionRow("STRIKE", "TYPE", "LTP", "OI", "IV", true);
                    for (SmartApiClient.OptionQuote quote : quotes) {
                        addOptionRow(quote.strike, quote.type, quote.ltp,
                                quote.openInterest, quote.impliedVolatility, false);
                    }
                    status.setText("Option chain updated for " + expiry + ".");
                    status.setTextColor(GREEN);
                    lastChainUpdate = System.currentTimeMillis();
                });
            } catch (Exception exception) {
                runOnUiThread(() -> {
                    if (dashboardOpen && api == active && showErrors) {
                        status.setText("Option-chain error: " + safeMessage(exception));
                        status.setTextColor(RED);
                    }
                });
            }
        });
    }

    private void addOptionRow(String strike, String type, String ltp,
                              String oi, String iv, boolean header) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(8), dp(4), dp(8));
        if (header) {
            row.setBackgroundColor(Color.rgb(235, 240, 247));
        }
        String[] values = {strike, type, ltp, oi, iv};
        for (String value : values) {
            TextView cell = new TextView(this);
            cell.setText(value);
            cell.setTextColor(header ? NAVY : Color.DKGRAY);
            cell.setTextSize(11);
            if (header) {
                cell.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            }
            cell.setSingleLine(true);
            cell.setGravity(Gravity.CENTER);
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        optionRows.addView(row);
        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(225, 229, 235));
        optionRows.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private LinearLayout newPage() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(18), dp(18), dp(24));
        content.setBackgroundColor(Color.WHITE);
        return content;
    }

    private ScrollView wrap(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(content);
        return scroll;
    }

    private void title(String value) {
        TextView view = text(value, NAVY, 25);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(12);
        page.addView(view, params);
    }

    private TextView text(String value, int color, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        view.setPadding(0, dp(4), 0, dp(4));
        return view;
    }

    private EditText input(String hint, int inputType) {
        EditText view = new EditText(this);
        view.setSingleLine(true);
        view.setHint(hint);
        view.setInputType(inputType);
        view.setTextSize(15);
        view.setSaveEnabled(false);
        return view;
    }

    private Button button(String label) {
        Button view = new Button(this);
        view.setText(label);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        page.addView(view, params);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty()
                ? "Unknown network or API error." : message;
    }
}
