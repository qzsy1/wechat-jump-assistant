package cn.jumpmobile;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class JumpAccessibilityService extends AccessibilityService {
    private static final String TAG = "WechatJump";
    private static final int AI_SAMPLE_CAPACITY = 30;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService detectorExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService screenshotExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService shellInputExecutor = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final Runnable captureRunnable = this::captureAndDetect;

    private WindowManager windowManager;
    private WindowManager.LayoutParams overlayParams;
    private LinearLayout overlay;
    private OverlayTextView runButton;
    private boolean running;
    private boolean captureInProgress;
    private int jumpCount;
    private int nextRest = 15;
    private int recognitionFailures;
    private JumpDetector.Detection pendingDetection;
    private Bitmap pendingScreenshot;
    private int diagnosticSaveCount;
    private final double[] aiDistances = new double[AI_SAMPLE_CAPACITY];
    private final int[] aiPressTimes = new int[AI_SAMPLE_CAPACITY];
    private int aiSampleCount;
    private double lastAiPieceDisplayX = Double.NaN;
    private int lastAiPressMs;
    private String activePackage = "";
    private volatile boolean adbConnecting;
    private volatile boolean startAfterAdbConnect;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        nextRest = 15 + random.nextInt(16);
        showOverlay();
        if (ActivationManager.isActivated(this)) {
            connectLocalAdb(false);
        } else {
            runButton.setText("未激活");
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getPackageName() != null) {
            activePackage = event.getPackageName().toString();
        }
        if (running && !activePackage.isEmpty() && !"com.tencent.mm".equals(activePackage)
                && !getPackageName().equals(activePackage)) {
            stopRunning("已离开微信，自动停止");
        }
    }

    @Override
    public void onInterrupt() {
        stopRunning(null);
    }

    @Override
    public void onDestroy() {
        stopRunning(null);
        detectorExecutor.shutdownNow();
        screenshotExecutor.shutdownNow();
        shellInputExecutor.shutdownNow();
        if (overlay != null && windowManager != null) {
            windowManager.removeView(overlay);
            overlay = null;
        }
        super.onDestroy();
    }

    private void showOverlay() {
        if (overlay != null) {
            return;
        }
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.HORIZONTAL);
        overlay.setGravity(Gravity.CENTER_VERTICAL);
        overlay.setPadding(dp(4), dp(3), dp(4), dp(3));
        overlay.setBackground(pill(Color.argb(225, 30, 35, 46), dp(22)));

        runButton = overlayText("开始", 14, dp(58));
        TextView settings = overlayText("⚙", 18, dp(38));
        overlay.addView(runButton);
        overlay.addView(settings);

        DragClickListener dragClick = new DragClickListener();
        runButton.setOnTouchListener(dragClick);
        runButton.setOnClickListener(v -> toggleRunning());
        settings.setOnClickListener(v -> openSettings());

        overlayParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.TOP | Gravity.END;
        overlayParams.x = dp(10);
        overlayParams.y = dp(90);
        windowManager.addView(overlay, overlayParams);
    }

    private void toggleRunning() {
        if (!ActivationManager.isActivated(this)) {
            stopRunning(null);
            runButton.setText("未激活");
            toast("请先打开助手并输入激活码");
            openSettings();
            return;
        }
        if ("未激活".contentEquals(runButton.getText())) {
            runButton.setText("开始");
        }
        if (running) {
            stopRunning("已停止");
            return;
        }
        if (!activePackage.isEmpty() && !"com.tencent.mm".equals(activePackage)) {
            toast("请先打开微信跳一跳主画面");
            return;
        }
        int helperCount = enabledJumpServiceCount();
        if (helperCount > 1) {
            toast("检测到" + helperCount + "个跳一跳助手服务，请在无障碍设置中只保留本版本");
            return;
        }
        if (!isShellInputReady()) {
            connectLocalAdb(true);
            return;
        }
        running = true;
        jumpCount = 0;
        recognitionFailures = 0;
        aiSampleCount = 0;
        lastAiPieceDisplayX = Double.NaN;
        lastAiPressMs = 0;
        pendingDetection = null;
        recyclePendingScreenshot();
        nextRest = 15 + random.nextInt(16);
        runButton.setText("停止");
        runButton.setTextColor(Color.rgb(255, 205, 76));
        scheduleCapture(250);
        toast("已开始识别");
    }

    private void stopRunning(String message) {
        running = false;
        captureInProgress = false;
        pendingDetection = null;
        recyclePendingScreenshot();
        main.removeCallbacks(captureRunnable);
        if (runButton != null) {
            runButton.setText("开始");
            runButton.setTextColor(Color.WHITE);
        }
        if (overlay != null) {
            overlay.setAlpha(1f);
        }
        if (message != null) {
            toast(message);
        }
    }

    private void scheduleCapture(long delayMs) {
        if (!running) {
            return;
        }
        main.removeCallbacks(captureRunnable);
        main.postDelayed(captureRunnable, Math.max(0, delayMs));
    }

    private void captureAndDetect() {
        if (!running || captureInProgress) {
            return;
        }
        if (!ActivationManager.isActivated(this)) {
            stopRunning("激活状态无效，请返回助手重新认证");
            return;
        }
        if (!activePackage.isEmpty() && !"com.tencent.mm".equals(activePackage)) {
            stopRunning("已离开微信，自动停止");
            return;
        }
        captureInProgress = true;
        String algorithm = JumpPreferences.read(this,
                getResources().getDisplayMetrics().widthPixels).algorithm;
        overlay.setAlpha(0f);
        main.postDelayed(() -> takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(),
                new TakeScreenshotCallback() {
                    @Override
                    public void onSuccess(ScreenshotResult screenshot) {
                        Bitmap softwareBitmap = copyScreenshot(screenshot);
                        overlay.setAlpha(1f);
                        if (softwareBitmap == null) {
                            captureInProgress = false;
                            scheduleCapture(1000);
                            return;
                        }
                        detectorExecutor.execute(() -> {
                            JumpDetector.Detection detection =
                                    JumpDetector.detect(softwareBitmap, algorithm);
                            main.post(() -> onDetection(detection, softwareBitmap, algorithm));
                        });
                    }

                    @Override
                    public void onFailure(int errorCode) {
                        overlay.setAlpha(1f);
                        captureInProgress = false;
                        toast("截图失败（" + errorCode + "），请保持屏幕解锁");
                        scheduleCapture(1200);
                    }
                }), 90);
    }

    private Bitmap copyScreenshot(ScreenshotResult screenshot) {
        HardwareBuffer buffer = screenshot.getHardwareBuffer();
        try {
            Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.getColorSpace());
            return hardware == null ? null : hardware.copy(Bitmap.Config.ARGB_8888, false);
        } finally {
            buffer.close();
        }
    }

    private void onDetection(JumpDetector.Detection detection, Bitmap screenshot,
                             String algorithm) {
        captureInProgress = false;
        if (!running) {
            screenshot.recycle();
            return;
        }
        if (!detection.isValid()) {
            pendingDetection = null;
            recyclePendingScreenshot();
            screenshot.recycle();
            recognitionFailures++;
            if (recognitionFailures == 3) {
                toast("仍未识别到棋子或落点，正在使用自适应识别");
            }
            scheduleCapture(1500);
            return;
        }

        recognitionFailures = 0;

        int width = getResources().getDisplayMetrics().widthPixels;
        int height = getResources().getDisplayMetrics().heightPixels;
        JumpDetector.Detection confirmed;
        if (usesSingleFrameSourceMode(algorithm)) {
            confirmed = detection;
        } else {
            if (pendingDetection == null) {
                pendingDetection = detection;
                recyclePendingScreenshot();
                pendingScreenshot = screenshot;
                scheduleCapture(140);
                return;
            }
            if (!pendingDetection.isConsistentWith(detection, width)) {
                if (shouldSaveScreenshots()) {
                    queueDiagnosticCopy(screenshot, detection, 0.0, 0.0,
                            0, 0.0, 0, "unstable");
                }
                pendingDetection = detection;
                recyclePendingScreenshot();
                pendingScreenshot = screenshot;
                scheduleCapture(180);
                return;
            }

            confirmed = new JumpDetector.Detection(
                    (pendingDetection.pieceX + detection.pieceX) / 2,
                    (pendingDetection.pieceY + detection.pieceY) / 2,
                    (pendingDetection.boardX + detection.boardX) / 2,
                    (pendingDetection.boardY + detection.boardY) / 2);
            pendingDetection = null;
            recyclePendingScreenshot();
        }
        JumpPreferences.Settings settings = JumpPreferences.read(this, width);
        String activeAlgorithm = JumpAlgorithm.normalize(algorithm);
        int pressMs;
        double rawDistance;
        if (JumpAlgorithm.isStable(activeAlgorithm)
                || JumpAlgorithm.isFlood(activeAlgorithm)
                || JumpAlgorithm.isWindows(activeAlgorithm)
                || JumpAlgorithm.isClassic(activeAlgorithm)) {
            rawDistance = confirmed.euclideanDistance();
        } else if (JumpAlgorithm.isSlim(activeAlgorithm)) {
            rawDistance = Math.abs(confirmed.boardX - confirmed.pieceX);
        } else {
            rawDistance = confirmed.distance();
        }
        double normalizedDistance = rawDistance;
        if (JumpAlgorithm.isStable(activeAlgorithm)) {
            pressMs = JumpDetector.upstreamPressDurationMs(
                    confirmed, getResources().getDisplayMetrics().densityDpi,
                    settings.coefficient);
        } else if (JumpAlgorithm.isFlood(activeAlgorithm)) {
            pressMs = JumpDetector.burningclPressDurationMs(
                    rawDistance, screenshot.getWidth());
        } else {
            // Accessibility screenshots and gesture coordinates are allowed to use different
            // backing resolutions. Normalize recognition pixels to the display coordinate space.
            normalizedDistance = JumpDetector.normalizeDistanceForDisplay(
                    normalizedDistance, screenshot.getWidth(), width);
            if (JumpAlgorithm.isWindows(activeAlgorithm)) {
                int jitter = random.nextInt(3) - 1;
                pressMs = JumpDetector.windowsPressDurationMs(
                        normalizedDistance, settings.coefficient, settings.intercept, jitter);
            } else if (JumpAlgorithm.isSlim(activeAlgorithm)) {
                pressMs = JumpDetector.slimPressDurationMs(
                        Math.abs(confirmed.boardX - confirmed.pieceX), screenshot.getWidth());
            } else if (JumpAlgorithm.isClassic(activeAlgorithm)) {
                pressMs = JumpDetector.classicPressDurationMs(
                        normalizedDistance, settings.coefficient, settings.intercept);
            } else {
                int jitter = random.nextInt(3) - 1;
                pressMs = JumpDetector.pressDurationMs(
                        normalizedDistance, settings.coefficient, settings.intercept, jitter);
            }
        }
        if (settings.saveScreenshots) {
            queueDiagnosticOwned(screenshot, confirmed, rawDistance, normalizedDistance,
                    pressMs, settings.coefficient, settings.intercept,
                    diagnosticStatus(activeAlgorithm));
        } else {
            screenshot.recycle();
        }
        long reactionMs = 300 + random.nextInt(401);
        main.postDelayed(() -> performJump(width, height, pressMs, settings.delayMs,
                        activeAlgorithm),
                reactionMs);
    }

    private void performJump(int width, int height, int pressMs, int baseDelayMs,
                             String algorithm) {
        if (!running) {
            return;
        }
        if (!ActivationManager.isActivated(this)) {
            stopRunning("激活状态无效，请返回助手重新认证");
            return;
        }
        int x1;
        int y1;
        int x2;
        int y2;
        if (JumpAlgorithm.isStable(algorithm)) {
            // Exact set_button_position shape from wechat_jump_auto.py.
            int nominalX = width / 2;
            int nominalY = (int) Math.round(1584.0 * height / 1920.0);
            x1 = clamp(nominalX + random.nextInt(401) - 200, 1, width - 2);
            y1 = clamp(nominalY + random.nextInt(401) - 200, 1, height - 2);
            x2 = clamp(x1 + random.nextInt(401) - 200, 1, width - 2);
            y2 = clamp(y1 + random.nextInt(401) - 200, 1, height - 2);
        } else {
            // The supplied Windows executable holds one fixed mouse position.
            x1 = (int) (width * (0.30 + random.nextDouble() * 0.40));
            y1 = (int) (height * (0.75 + random.nextDouble() * 0.07));
            x2 = x1;
            y2 = y1;
        }
        if (!LocalAdbBridge.isReady()) {
            stopRunning("内置无线 ADB 已断开，请回到设置页重新连接");
            return;
        }
        runButton.setText("按压");
        shellInputExecutor.execute(() -> {
            long started = SystemClock.elapsedRealtime();
            int exitCode = LocalAdbBridge.swipe(
                    this, x1, y1, x2, y2, pressMs);
            long elapsed = SystemClock.elapsedRealtime() - started;
            int result = exitCode;
            main.post(() -> onShellJumpFinished(result, elapsed, pressMs, baseDelayMs));
        });
    }

    private void onShellJumpFinished(int exitCode, long elapsedMs,
                                     int requestedMs, int baseDelayMs) {
        if (!running) {
            return;
        }
        runButton.setText("停止");
        if (exitCode != 0) {
            Log.e(TAG, "shell input swipe failed: exit=" + exitCode
                    + " requested=" + requestedMs + " elapsed=" + elapsedMs);
            stopRunning("真实 input swipe 执行失败（代码 " + exitCode + "）");
            return;
        }
        Log.i(TAG, "shell input swipe: requested=" + requestedMs
                + "ms elapsed=" + elapsedMs + "ms adb="
                + LocalAdbBridge.activeHost() + ":" + LocalAdbBridge.activePort());
        jumpCount++;
        if (jumpCount >= nextRest) {
            jumpCount = 0;
            nextRest = 15 + random.nextInt(16);
            scheduleCapture(3000 + random.nextInt(1001));
        } else {
            int variedDelay = baseDelayMs + random.nextInt(501) - 200;
            scheduleCapture(Math.max(300, variedDelay));
        }
    }

    private void openSettings() {
        stopRunning(null);
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
    }

    private void connectLocalAdb(boolean startWhenReady) {
        if (startWhenReady) {
            startAfterAdbConnect = true;
        }
        if (LocalAdbBridge.isReady()) {
            if (startAfterAdbConnect && !running) {
                startAfterAdbConnect = false;
                toggleRunning();
            }
            return;
        }
        if (!LocalAdbBridge.hasConfiguredEndpoint(this)) {
            if (startWhenReady) {
                toast("请先在助手设置页完成无线 ADB 配对");
            }
            return;
        }
        if (adbConnecting) {
            if (startWhenReady) {
                toast("正在重新连接内置无线 ADB");
            }
            return;
        }
        adbConnecting = true;
        if (startWhenReady) {
            toast("正在重新连接内置无线 ADB");
        }
        shellInputExecutor.execute(() -> {
            LocalAdbBridge.Result result = LocalAdbBridge.reconnectSaved(this);
            main.post(() -> {
                adbConnecting = false;
                if (!result.success) {
                    if (startAfterAdbConnect) {
                        startAfterAdbConnect = false;
                        toast(result.message);
                    }
                    return;
                }
                if (startAfterAdbConnect && !running) {
                    startAfterAdbConnect = false;
                    toggleRunning();
                }
            });
        });
    }

    private boolean isShellInputReady() {
        return LocalAdbBridge.isReady();
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private boolean usesSingleFrameSourceMode(String algorithm) {
        return JumpAlgorithm.isStable(algorithm)
                || JumpAlgorithm.isFlood(algorithm)
                || JumpAlgorithm.isWindows(algorithm)
                || JumpAlgorithm.isClassic(algorithm);
    }

    private boolean shouldSaveScreenshots() {
        return JumpPreferences.get(this).getBoolean(
                JumpPreferences.KEY_SAVE_SCREENSHOTS, false);
    }

    private String diagnosticStatus(String algorithm) {
        if (JumpAlgorithm.isStable(algorithm)) {
            return "stable_master_jump";
        }
        if (JumpAlgorithm.isWindows(algorithm)) {
            return "windows_exe_jump";
        }
        if (JumpAlgorithm.isFlood(algorithm)) {
            return "burningcl_flood_jump";
        }
        if (JumpAlgorithm.isClassic(algorithm)) {
            return "classic_jump";
        }
        if (JumpAlgorithm.isSlim(algorithm)) {
            return "slim_jump";
        }
        return "enhanced_center_jump";
    }

    private void recordAiOutcome(int currentPieceX, int screenshotWidth, int displayWidth) {
        double currentDisplayX = currentPieceX * displayWidth
                / (double) Math.max(1, screenshotWidth);
        if (Double.isFinite(lastAiPieceDisplayX) && lastAiPressMs > 0) {
            double actualDistance = Math.abs(currentDisplayX - lastAiPieceDisplayX)
                    * 2.0 / Math.sqrt(3.0);
            if (actualDistance > displayWidth * 0.08
                    && actualDistance < displayWidth * 0.90) {
                if (aiSampleCount == AI_SAMPLE_CAPACITY) {
                    System.arraycopy(aiDistances, 1, aiDistances, 0,
                            AI_SAMPLE_CAPACITY - 1);
                    System.arraycopy(aiPressTimes, 1, aiPressTimes, 0,
                            AI_SAMPLE_CAPACITY - 1);
                    aiSampleCount--;
                }
                aiDistances[aiSampleCount] = actualDistance;
                aiPressTimes[aiSampleCount] = lastAiPressMs;
                aiSampleCount++;
                if (aiSampleCount == 10) {
                    toast("已收集10次实际跳距，AI回归校准开始生效");
                }
            }
        }
    }

    private void recyclePendingScreenshot() {
        if (pendingScreenshot != null) {
            pendingScreenshot.recycle();
            pendingScreenshot = null;
        }
    }

    private void queueDiagnosticCopy(Bitmap screenshot, JumpDetector.Detection detection,
                                     double rawDistance, double normalizedDistance,
                                     int pressMs, double coefficient, int intercept,
                                     String status) {
        Bitmap copy = screenshot.copy(Bitmap.Config.ARGB_8888, false);
        if (copy != null) {
            queueDiagnosticOwned(copy, detection, rawDistance, normalizedDistance,
                    pressMs, coefficient, intercept, status);
        }
    }

    /** Takes ownership of screenshot and recycles it after the MediaStore write. */
    private void queueDiagnosticOwned(Bitmap screenshot, JumpDetector.Detection detection,
                                      double rawDistance, double normalizedDistance,
                                      int pressMs, double coefficient, int intercept,
                                      String status) {
        int displayWidth = getResources().getDisplayMetrics().widthPixels;
        int displayHeight = getResources().getDisplayMetrics().heightPixels;
        screenshotExecutor.execute(() -> {
            try {
                saveDiagnosticScreenshot(screenshot, detection, rawDistance,
                        normalizedDistance, pressMs, coefficient, intercept, status,
                        displayWidth, displayHeight);
            } finally {
                screenshot.recycle();
            }
        });
    }

    private int enabledJumpServiceCount() {
        AccessibilityManager manager =
                (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        int count = 0;
        for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            String id = info.getId();
            if (id != null && id.endsWith("/cn.jumpmobile.JumpAccessibilityService")) {
                count++;
            }
        }
        return count;
    }

    private void saveDiagnosticScreenshot(Bitmap source, JumpDetector.Detection detection,
                                          double rawDistance, double normalizedDistance,
                                          int pressMs, double coefficient, int intercept,
                                          String status, int displayWidth, int displayHeight) {
        Bitmap annotated = source.copy(Bitmap.Config.ARGB_8888, true);
        if (annotated == null) {
            return;
        }
        Uri uri = null;
        try {
            Canvas canvas = new Canvas(annotated);
            float unit = Math.max(1f, annotated.getWidth() / 1080f);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5f * unit);
            paint.setColor(Color.MAGENTA);
            canvas.drawCircle(detection.pieceX, detection.pieceY, 24f * unit, paint);
            canvas.drawLine(detection.pieceX - 34f * unit, detection.pieceY,
                    detection.pieceX + 34f * unit, detection.pieceY, paint);
            canvas.drawLine(detection.pieceX, detection.pieceY - 34f * unit,
                    detection.pieceX, detection.pieceY + 34f * unit, paint);
            paint.setColor(Color.GREEN);
            canvas.drawCircle(detection.boardX, detection.boardY, 28f * unit, paint);
            canvas.drawLine(detection.boardX - 40f * unit, detection.boardY,
                    detection.boardX + 40f * unit, detection.boardY, paint);
            canvas.drawLine(detection.boardX, detection.boardY - 40f * unit,
                    detection.boardX, detection.boardY + 40f * unit, paint);
            paint.setColor(Color.YELLOW);
            canvas.drawLine(detection.pieceX, detection.pieceY,
                    detection.boardX, detection.boardY, paint);

            float textSize = Math.max(22f, annotated.getWidth() / 34f);
            float lineHeight = textSize * 1.28f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(210, 0, 0, 0));
            canvas.drawRect(0, 0, annotated.getWidth(), lineHeight * 5.25f, paint);
            paint.setTextSize(textSize);
            paint.setColor(Color.WHITE);
            paint.setTypeface(android.graphics.Typeface.MONOSPACE);
            String[] lines = new String[]{
                    String.format(Locale.US, "%s  piece=(%d,%d) board=(%d,%d)",
                            status, detection.pieceX, detection.pieceY,
                            detection.boardX, detection.boardY),
                    String.format(Locale.US, "shot=%dx%d display=%dx%d scale=%.4f",
                            source.getWidth(), source.getHeight(), displayWidth, displayHeight,
                            displayWidth / (double) Math.max(1, source.getWidth())),
                    String.format(Locale.US, "dx=%d raw=%.2f normalized=%.2f",
                            Math.abs(detection.boardX - detection.pieceX),
                            rawDistance, normalizedDistance),
                    String.format(Locale.US, "press=%dms k=%.5f b=%d",
                            pressMs, coefficient, intercept),
                    new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
            };
            for (int i = 0; i < lines.length; i++) {
                canvas.drawText(lines[i], 12f * unit, lineHeight * (i + 0.9f), paint);
            }

            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
                    .format(new Date());
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME,
                    "jump_" + timestamp + "_" + status + "_" + pressMs + "ms.png");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            values.put(MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/WechatJumpDebug");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
            uri = getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IllegalStateException("MediaStore insert returned null");
            }
            try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                if (output == null || !annotated.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    throw new IllegalStateException("PNG write failed");
                }
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
            diagnosticSaveCount++;
            if (diagnosticSaveCount == 1) {
                toast("识别截图已保存到 Pictures/WechatJumpDebug");
            }
        } catch (Exception error) {
            Log.e(TAG, "Failed to save diagnostic screenshot", error);
            if (uri != null) {
                getContentResolver().delete(uri, null, null);
            }
            toast("识别截图保存失败");
        } finally {
            annotated.recycle();
        }
    }

    private OverlayTextView overlayText(String text, int sp, int width) {
        OverlayTextView view = new OverlayTextView(this);
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(sp);
        view.setGravity(Gravity.CENTER);
        view.setMinWidth(width);
        view.setMinHeight(dp(38));
        view.setPadding(dp(5), 0, dp(5), 0);
        return view;
    }

    private static final class OverlayTextView extends TextView {
        OverlayTextView(Context context) {
            super(context);
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }

    private GradientDrawable pill(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        drawable.setStroke(dp(1), Color.argb(90, 255, 255, 255));
        return drawable;
    }

    private void toast(String message) {
        main.post(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class DragClickListener implements View.OnTouchListener {
        private float downRawX;
        private float downRawY;
        private int downWindowX;
        private int downWindowY;
        private boolean dragged;

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    downWindowX = overlayParams.x;
                    downWindowY = overlayParams.y;
                    dragged = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    if (Math.abs(dx) > dp(5) || Math.abs(dy) > dp(5)) {
                        dragged = true;
                    }
                    overlayParams.x = Math.max(0, downWindowX - Math.round(dx));
                    overlayParams.y = Math.max(0, downWindowY + Math.round(dy));
                    windowManager.updateViewLayout(overlay, overlayParams);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragged) {
                        view.performClick();
                    }
                    return true;
                default:
                    return false;
            }
        }
    }
}
