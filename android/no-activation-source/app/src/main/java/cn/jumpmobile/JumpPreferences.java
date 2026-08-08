package cn.jumpmobile;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

final class JumpPreferences {
    static final String FILE = "jump_settings";
    static final String KEY_COEFFICIENT = "coefficient";
    static final String KEY_INTERCEPT = "intercept";
    static final String KEY_DELAY = "delay";
    static final String KEY_SAVE_SCREENSHOTS = "save_screenshots";
    static final String KEY_ALGORITHM = "algorithm";
    static final String KEY_INITIALIZED = "initialized";

    private JumpPreferences() {}

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static double defaultCoefficient(int screenWidth) {
        return defaultCoefficient(JumpAlgorithm.defaultForBuild(), screenWidth);
    }

    static double defaultCoefficient(String algorithm, int screenWidth) {
        return JumpAlgorithm.defaultCoefficient(algorithm, screenWidth);
    }

    static void initializeForResolution(Context context, int screenWidth) {
        SharedPreferences prefs = get(context);
        if (prefs.getBoolean(KEY_INITIALIZED, false)) {
            return;
        }
        prefs.edit()
                .putString(KEY_COEFFICIENT,
                        String.format(Locale.US, "%.4f", defaultCoefficient(screenWidth)))
                .putString(KEY_ALGORITHM, JumpAlgorithm.defaultForBuild())
                .putString(KEY_INTERCEPT, "0")
                .putString(KEY_DELAY, "2000")
                .putBoolean(KEY_SAVE_SCREENSHOTS, false)
                .putBoolean(KEY_INITIALIZED, true)
                .apply();
    }

    static Settings read(Context context, int screenWidth) {
        initializeForResolution(context, screenWidth);
        SharedPreferences prefs = get(context);
        String algorithm = JumpAlgorithm.normalize(
                prefs.getString(KEY_ALGORITHM, JumpAlgorithm.defaultForBuild()));
        double coefficient = parseDouble(
                prefs.getString(KEY_COEFFICIENT, null),
                defaultCoefficient(algorithm, screenWidth));
        int intercept = parseInt(prefs.getString(KEY_INTERCEPT, null), 0);
        int delay = Math.max(300, parseInt(prefs.getString(KEY_DELAY, null), 2000));
        boolean saveScreenshots = prefs.getBoolean(KEY_SAVE_SCREENSHOTS, false);
        return new Settings(coefficient, intercept, delay, saveScreenshots, algorithm);
    }

    private static double parseDouble(String value, double fallback) {
        try {
            return Double.parseDouble(value == null ? "" : value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    static final class Settings {
        final double coefficient;
        final int intercept;
        final int delayMs;
        final boolean saveScreenshots;
        final String algorithm;

        Settings(double coefficient, int intercept, int delayMs, boolean saveScreenshots,
                 String algorithm) {
            this.coefficient = coefficient;
            this.intercept = intercept;
            this.delayMs = delayMs;
            this.saveScreenshots = saveScreenshots;
            this.algorithm = JumpAlgorithm.normalize(algorithm);
        }
    }
}
