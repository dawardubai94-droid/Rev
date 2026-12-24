package com.pulsewidget;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

final class SmartApiClient {
    private static final String API_BASE =
            "https://apiconnect.angelone.in/rest/";
    private static final String NIFTY_TOKEN = "99926000";
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final String apiKey;
    private final String clientCode;
    private String jwtToken;

    SmartApiClient(String apiKey, String clientCode) {
        this.apiKey = apiKey.trim();
        this.clientCode = clientCode.trim();
    }

    String login(String pin, String totp) throws Exception {
        JSONObject body = new JSONObject()
                .put("clientcode", clientCode)
                .put("password", pin)
                .put("totp", totp);
        JSONObject response = post("auth/angelbroking/user/v1/loginByPassword", body, false);
        JSONObject data = response.optJSONObject("data");
        if (data == null || data.optString("jwtToken").isEmpty()) {
            throw new Exception("Login response did not contain an access token.");
        }
        jwtToken = data.getString("jwtToken");
        return "Connected as " + clientCode;
    }

    double fetchNiftyLtp() throws Exception {
        JSONObject tokens = new JSONObject()
                .put("NSE", new JSONArray().put(NIFTY_TOKEN));
        JSONObject body = new JSONObject()
                .put("mode", "LTP")
                .put("exchangeTokens", tokens);
        JSONObject response = post("secure/angelbroking/market/v1/quote", body, true);
        JSONObject data = response.optJSONObject("data");
        JSONArray fetched = data == null ? null : data.optJSONArray("fetched");
        if (fetched == null || fetched.length() == 0) {
            throw new Exception("Angel One returned no NIFTY quote.");
        }
        return fetched.getJSONObject(0).getDouble("ltp");
    }

    List<Candle> fetchOneMinuteCandles() throws Exception {
        LocalDate today = LocalDate.now(INDIA);
        String from = today.minusDays(1).atTime(9, 0)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        String to = java.time.ZonedDateTime.now(INDIA)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        JSONObject body = new JSONObject()
                .put("exchange", "NSE")
                .put("symboltoken", NIFTY_TOKEN)
                .put("interval", "ONE_MINUTE")
                .put("fromdate", from)
                .put("todate", to);
        JSONObject response = post(
                "secure/angelbroking/historical/v1/getCandleData", body, true);
        JSONArray rows = response.optJSONArray("data");
        List<Candle> candles = new ArrayList<>();
        if (rows == null) {
            throw new Exception("Angel One returned no candle data.");
        }
        for (int i = 0; i < rows.length(); i++) {
            JSONArray row = rows.optJSONArray(i);
            if (row != null && row.length() >= 5) {
                candles.add(new Candle(
                        row.optString(0),
                        row.optDouble(1),
                        row.optDouble(2),
                        row.optDouble(3),
                        row.optDouble(4)));
            }
        }
        if (candles.isEmpty()) {
            throw new Exception("No one-minute NIFTY candles are available.");
        }
        return candles;
    }

    List<OptionQuote> fetchOptionChain(String expiry) throws Exception {
        JSONObject body = new JSONObject()
                .put("name", "NIFTY")
                .put("expirydate", expiry.trim().toUpperCase());
        JSONObject response = post(
                "secure/angelbroking/marketData/v1/optionGreek", body, true);
        JSONArray rows = response.optJSONArray("data");
        List<OptionQuote> quotes = new ArrayList<>();
        if (rows == null) {
            throw new Exception("Angel One returned no option-chain data for " + expiry + ".");
        }
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null) {
                quotes.add(new OptionQuote(
                        value(row, "strikePrice", "strikeprice"),
                        value(row, "optionType", "optiontype"),
                        value(row, "ltp", "close"),
                        value(row, "openInterest", "openinterest"),
                        value(row, "impliedVolatility", "impliedvolatility")));
            }
        }
        if (quotes.isEmpty()) {
            throw new Exception("No option contracts were returned for " + expiry + ".");
        }
        return quotes;
    }

    private JSONObject post(String path, JSONObject body, boolean authenticated) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(API_BASE + path).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("X-PrivateKey", apiKey);
            connection.setRequestProperty("X-UserType", "USER");
            connection.setRequestProperty("X-SourceID", "WEB");
            connection.setRequestProperty("X-ClientLocalIP", localIp());
            connection.setRequestProperty("X-ClientPublicIP", publicIp());
            connection.setRequestProperty("X-MACAddress", "02:00:00:00:00:00");
            if (authenticated) {
                if (jwtToken == null) {
                    throw new Exception("Please sign in to Angel One first.");
                }
                connection.setRequestProperty("Authorization", "Bearer " + jwtToken);
            }
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String responseText = readAll(stream);
            JSONObject response = new JSONObject(responseText);
            if (status < 200 || status >= 300 || !response.optBoolean("status", false)) {
                String message = response.optString("message", "HTTP " + status);
                throw new Exception(message);
            }
            return response;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readAll(InputStream input) throws Exception {
        if (input == null) {
            throw new Exception("Angel One returned an empty response.");
        }
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                result.append(line);
            }
        }
        return result.toString();
    }

    private static String publicIp() throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL("https://api.ipify.org").openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            String value = readAll(connection.getInputStream()).trim();
            if (value.isEmpty()) {
                throw new Exception("Could not determine this device's public IP address.");
            }
            return value;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String localIp() throws Exception {
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        if (interfaces != null) {
            for (NetworkInterface network : Collections.list(interfaces)) {
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address
                            && !address.isLoopbackAddress()
                            && !address.isLinkLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        }
        throw new Exception("Could not determine this device's local IP address.");
    }

    private static String value(JSONObject row, String first, String second) {
        Object value = row.has(first) ? row.opt(first) : row.opt(second);
        return value == null || value == JSONObject.NULL ? "—" : String.valueOf(value);
    }

    static final class Candle {
        final String time;
        final double open;
        final double high;
        final double low;
        final double close;

        Candle(String time, double open, double high, double low, double close) {
            this.time = time;
            this.open = open;
            this.high = high;
            this.low = low;
            this.close = close;
        }
    }

    static final class OptionQuote {
        final String strike;
        final String type;
        final String ltp;
        final String openInterest;
        final String impliedVolatility;

        OptionQuote(String strike, String type, String ltp, String openInterest,
                    String impliedVolatility) {
            this.strike = strike;
            this.type = type;
            this.ltp = ltp;
            this.openInterest = openInterest;
            this.impliedVolatility = impliedVolatility;
        }
    }
}
