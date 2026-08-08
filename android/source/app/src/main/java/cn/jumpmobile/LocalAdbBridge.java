package cn.jumpmobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.flyfishxu.kadb.Kadb;
import com.flyfishxu.kadb.cert.KadbCert;
import com.flyfishxu.kadb.shell.AdbShellResponse;

import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import kotlin.ResultKt;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.IntrinsicsKt;

/** Direct Android 11+ wireless-ADB client embedded in this application. */
final class LocalAdbBridge {
    private static final String PREFS = "local_adb";
    private static final String KEY_HOST = "host";
    private static final String KEY_CONNECT_PORT = "connect_port";
    private static final Object LOCK = new Object();

    private static boolean initialized;
    private static Kadb connection;
    private static volatile boolean ready;
    private static volatile String activeHost = "";
    private static volatile int activePort;
    private static volatile String lastStatus = "尚未连接内置无线 ADB";

    private LocalAdbBridge() {}

    static Result pairAndConnect(Context context, String host, int pairingPort,
                                 String pairingCode, int connectPort) {
        host = normalizeHost(host);
        if (!validIpv4(host) || !validPort(pairingPort) || !validPort(connectPort)
                || pairingCode == null || !pairingCode.matches("\\d{6}")) {
            return Result.failure("请输入无线调试页面中的设备 IP、两个端口和六位配对码");
        }
        synchronized (LOCK) {
            try {
                initializeLocked(context);
                lastStatus = "正在与 " + host + " 配对";
                pairBlocking(host, pairingPort, pairingCode);
            } catch (Throwable error) {
                closeLocked();
                lastStatus = "无线 ADB 配对失败：" + readableError(error);
                return Result.failure(lastStatus);
            }
            try {
                return connectLocked(context, host, connectPort, true);
            } catch (Throwable error) {
                closeLocked();
                lastStatus = "配对已完成，但连接失败：" + readableError(error)
                        + "。请核对无线调试主页面的连接端口";
                return Result.failure(lastStatus);
            }
        }
    }

    static Result connect(Context context, String host, int connectPort) {
        host = normalizeHost(host);
        if (!validIpv4(host) || !validPort(connectPort)) {
            return Result.failure("设备 IP 或连接端口无效");
        }
        synchronized (LOCK) {
            try {
                initializeLocked(context);
                return connectLocked(context, host, connectPort, true);
            } catch (Throwable error) {
                closeLocked();
                lastStatus = "无线 ADB 连接失败：" + readableError(error);
                return Result.failure(lastStatus);
            }
        }
    }

    static Result reconnectSaved(Context context) {
        String host = configuredHost(context);
        int port = configuredPort(context);
        if (!validIpv4(host) || !validPort(port)) {
            return Result.failure("尚未保存无线 ADB 设备 IP 和连接端口");
        }
        return connect(context, host, port);
    }

    static int swipe(Context context, int x1, int y1, int x2, int y2, int durationMs) {
        synchronized (LOCK) {
            try {
                initializeLocked(context);
                if (connection == null || !ready) {
                    String host = configuredHost(context);
                    int port = configuredPort(context);
                    Result connected = connectLocked(context, host, port, false);
                    if (!connected.success) {
                        return 127;
                    }
                }
                String command = buildSwipeCommand(x1, y1, x2, y2, durationMs);
                AdbShellResponse response = connection.shell(command);
                if (response.getExitCode() != 0) {
                    lastStatus = "input swipe 执行失败：" + response.getAllOutput().trim();
                }
                return response.getExitCode();
            } catch (Throwable error) {
                closeLocked();
                lastStatus = "无线 ADB 执行中断：" + readableError(error);
                return 125;
            }
        }
    }

    static boolean isReady() {
        return ready && connection != null;
    }

    static boolean hasConfiguredEndpoint(Context context) {
        return validIpv4(configuredHost(context)) && validPort(configuredPort(context));
    }

    static String configuredHost(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HOST, "");
    }

    static int configuredPort(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_CONNECT_PORT, 0);
    }

    static int activePort() {
        return activePort;
    }

    static String activeHost() {
        return activeHost;
    }

    static String status() {
        return lastStatus;
    }

    static String buildSwipeCommand(int x1, int y1, int x2, int y2, int durationMs) {
        int safeDuration = Math.max(1, Math.min(60_000, durationMs));
        return String.format(Locale.US,
                "/system/bin/input touchscreen swipe %d %d %d %d %d",
                x1, y1, x2, y2, safeDuration);
    }

    private static Result connectLocked(Context context, String host, int port, boolean persist)
            throws Throwable {
        host = normalizeHost(host);
        if (!validIpv4(host) || !validPort(port)) {
            return Result.failure("无线 ADB 设备 IP 或连接端口无效");
        }
        closeLocked();
        lastStatus = "正在连接 " + host + ":" + port;
        Kadb candidate = Kadb.Companion.create(
                host, port, 5_000, 0);
        try {
            AdbShellResponse identity = candidate.shell("id -u");
            String uid = identity.getOutput().trim();
            if (identity.getExitCode() != 0 || !"2000".equals(uid)) {
                throw new IllegalStateException("连接不是 ADB shell 身份（UID " + uid + "）");
            }
            connection = candidate;
            ready = true;
            activeHost = host;
            activePort = port;
            lastStatus = "内置无线 ADB 已连接（UID 2000，" + host + ":" + port + "）";
            if (persist) {
                SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                prefs.edit().putString(KEY_HOST, host).putInt(KEY_CONNECT_PORT, port).apply();
            }
            return Result.success(lastStatus);
        } catch (Throwable error) {
            candidate.close();
            throw error;
        }
    }

    private static void initializeLocked(Context context) throws IOException {
        if (initialized) {
            return;
        }
        File certFile = new File(context.getNoBackupFilesDir(), "wireless_adb_cert.pem");
        File keyFile = new File(context.getNoBackupFilesDir(), "wireless_adb_key.pem");
        if (certFile.isFile() && keyFile.isFile()) {
            KadbCert.INSTANCE.set(Files.readAllBytes(certFile.toPath()),
                    Files.readAllBytes(keyFile.toPath()));
        } else {
            long tenYears = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(3650);
            kotlin.Pair<byte[], byte[]> identity = KadbCert.INSTANCE.get(
                    2048, "WechatJump", "LocalAdb", "WechatJump", "Local",
                    "Local", "CN", tenYears, new BigInteger(64, new SecureRandom()));
            writeIdentityFile(certFile, identity.getFirst());
            writeIdentityFile(keyFile, identity.getSecond());
        }
        initialized = true;
    }

    private static void writeIdentityFile(File target, byte[] value) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("无法创建 ADB 密钥目录");
        }
        File temporary = new File(parent, target.getName() + ".tmp");
        Files.write(temporary.toPath(), value);
        if (!temporary.renameTo(target)) {
            Files.deleteIfExists(temporary.toPath());
            throw new IOException("无法保存 ADB 密钥");
        }
    }

    private static void pairBlocking(String host, int port, String code) throws Throwable {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Object> outcome = new AtomicReference<>();
        Continuation<Unit> continuation = new Continuation<Unit>() {
            @Override
            public CoroutineContext getContext() {
                return EmptyCoroutineContext.INSTANCE;
            }

            @Override
            public void resumeWith(Object result) {
                outcome.set(result);
                latch.countDown();
            }
        };
        String name = "wechat-jump-" + Build.MODEL;
        Object immediate = Kadb.Companion.pair(host, port, code, name, continuation);
        if (immediate != IntrinsicsKt.getCOROUTINE_SUSPENDED()) {
            ResultKt.throwOnFailure(immediate);
            return;
        }
        if (!latch.await(35, TimeUnit.SECONDS)) {
            throw new IllegalStateException("配对超时，请保持配对码窗口开启");
        }
        Object completed = outcome.get();
        ResultKt.throwOnFailure(completed);
    }

    private static void closeLocked() {
        ready = false;
        activeHost = "";
        activePort = 0;
        if (connection != null) {
            try {
                connection.close();
            } catch (Throwable ignored) {
                // The socket may already be closed.
            }
            connection = null;
        }
    }

    private static boolean validPort(int port) {
        return port > 0 && port <= 65_535;
    }

    private static String normalizeHost(String host) {
        return host == null ? "" : host.trim();
    }

    static boolean validIpv4(String host) {
        String[] parts = normalizeHost(host).split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) {
                return false;
            }
            try {
                int value = Integer.parseInt(part);
                if (value < 0 || value > 255) {
                    return false;
                }
            } catch (NumberFormatException error) {
                return false;
            }
        }
        return true;
    }

    private static String readableError(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = current.getClass().getSimpleName();
        }
        return message;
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
