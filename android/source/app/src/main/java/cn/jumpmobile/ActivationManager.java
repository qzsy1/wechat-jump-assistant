package cn.jumpmobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

/** First-run online activation with a device-bound permanent local receipt. */
final class ActivationManager {
    private static final String PREFS = "activation_state";
    private static final String KEY_ACTIVE = "active";
    private static final String KEY_DEVICE_HASH = "device_hash";
    private static final String KEY_RECEIPT = "receipt";
    private static final String KEY_SERIAL = "serial";
    private static final String KEY_ACTIVATED_AT = "activated_at";
    private static final String PRODUCT_ID = "wechat-jump-mobile";

    private ActivationManager() {}

    static boolean isActivated(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_ACTIVE, false)) {
            return false;
        }
        String savedDevice = prefs.getString(KEY_DEVICE_HASH, "");
        String receipt = prefs.getString(KEY_RECEIPT, "");
        return deviceHash(context).equals(savedDevice)
                && receipt != null && receipt.length() >= 32;
    }

    static Result activate(Context context, String rawCode) {
        String code = normalizeCode(rawCode);
        if (code.isEmpty()) {
            return Result.failure("激活码格式不正确");
        }
        String baseUrl = BuildConfig.ACTIVATION_SERVER_URL == null
                ? "" : BuildConfig.ACTIVATION_SERVER_URL.trim();
        if (!baseUrl.startsWith("https://") || baseUrl.contains("activation.invalid")) {
            return Result.failure("激活服务器尚未配置");
        }
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        HttpsURLConnection connection = null;
        try {
            URL url = new URL(baseUrl + "/v1/activate");
            connection = (HttpsURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(12_000);
            connection.setDoOutput(true);
            connection.setUseCaches(false);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "WechatJump/" + BuildConfig.VERSION_NAME);

            JSONObject request = new JSONObject();
            request.put("code", code);
            request.put("device_id", deviceHash(context));
            request.put("product_id", PRODUCT_ID);
            request.put("app_version", BuildConfig.VERSION_NAME);
            request.put("version_code", BuildConfig.VERSION_CODE);
            byte[] body = request.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String responseText = readAll(stream);
            JSONObject response = responseText.isEmpty()
                    ? new JSONObject() : new JSONObject(responseText);
            if (status < 200 || status >= 300 || !response.optBoolean("ok", false)) {
                return Result.failure(response.optString("message", "激活失败（" + status + "）"));
            }

            String receipt = response.optString("receipt", "");
            int serial = response.optInt("serial", 0);
            String activatedAt = response.optString("activated_at", "");
            if (receipt.length() < 32 || serial <= 0) {
                return Result.failure("激活服务器返回的数据不完整");
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(KEY_ACTIVE, true)
                    .putString(KEY_DEVICE_HASH, deviceHash(context))
                    .putString(KEY_RECEIPT, receipt)
                    .putInt(KEY_SERIAL, serial)
                    .putString(KEY_ACTIVATED_AT, activatedAt)
                    .apply();
            return Result.success(response.optString("message", "激活成功"));
        } catch (Exception error) {
            return Result.failure("无法连接激活服务器，请检查网络后重试");
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    static String normalizeCode(String value) {
        if (value == null) {
            return "";
        }
        String compact = value.toUpperCase(Locale.US).replaceAll("[^A-Z2-9]", "");
        if (!compact.matches("JUMP[A-HJ-NP-Z2-9]{20}")) {
            return "";
        }
        return "JUMP-" + compact.substring(4, 9)
                + "-" + compact.substring(9, 14)
                + "-" + compact.substring(14, 19)
                + "-" + compact.substring(19, 24);
    }

    static String deviceHash(Context context) {
        String androidId = Settings.Secure.getString(
                context.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null || androidId.trim().isEmpty()) {
            androidId = "unknown-device";
        }
        return sha256Hex(PRODUCT_ID + ":" + androidId);
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder output = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) {
                output.append(String.format(Locale.US, "%02x", item & 0xff));
            }
            return output.toString();
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static String readAll(InputStream stream) throws Exception {
        if (stream == null) {
            return "";
        }
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line);
            }
        }
        return output.toString();
    }

    static final class Result {
        final boolean success;
        final String message;

        private Result(boolean success, String message) {
            this.success = success;
            this.message = message;
        }

        static Result success(String message) {
            return new Result(true, message);
        }

        static Result failure(String message) {
            return new Result(false, message);
        }
    }
}
