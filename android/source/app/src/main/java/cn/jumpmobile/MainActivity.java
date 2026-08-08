package cn.jumpmobile;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private EditText coefficientInput;
    private EditText interceptInput;
    private EditText delayInput;
    private EditText deviceHostInput;
    private EditText pairingPortInput;
    private EditText pairingCodeInput;
    private EditText connectPortInput;
    private CheckBox saveScreenshotsInput;
    private Spinner algorithmInput;
    private TextView algorithmDescription;
    private String lastAlgorithmSelection;
    private TextView serviceStatus;
    private TextView adbStatus;
    private EditText activationCodeInput;
    private TextView activationStatus;
    private Button activationButton;
    private Button pairButton;
    private Button reconnectButton;
    private int screenWidth;
    private int screenHeight;
    private boolean mainContentShown;
    private final ExecutorService adbExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService activationExecutor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        DisplayMetrics metrics = getResources().getDisplayMetrics();
        screenWidth = metrics.widthPixels;
        screenHeight = metrics.heightPixels;
        JumpPreferences.initializeForResolution(this, screenWidth);
        if (ActivationManager.isActivated(this)) {
            showMainContent();
        } else {
            showActivationContent();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!mainContentShown) {
            return;
        }
        updateServiceStatus();
        updateAdbStatus();
    }

    @Override
    protected void onDestroy() {
        adbExecutor.shutdownNow();
        activationExecutor.shutdownNow();
        super.onDestroy();
    }

    private void showMainContent() {
        mainContentShown = true;
        setContentView(buildContent());
        loadInputs();
        updateServiceStatus();
        updateAdbStatus();
    }

    private void showActivationContent() {
        mainContentShown = false;
        setContentView(buildActivationContent());
    }

    private View buildActivationContent() {
        int margin = dp(24);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(margin, dp(48), margin, dp(36));

        TextView kicker = text("首次使用", 14, Color.rgb(46, 116, 181));
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(kicker, matchWrap());

        TextView title = text("激活跳一跳助手", 27, Color.rgb(25, 32, 44));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, dp(8), 0, dp(10));
        content.addView(title, matchWrap());

        TextView description = text(
                "请输入获得的一次性激活码。激活码首次使用后会绑定当前手机；认证成功后，本机后续使用无需再次输入。",
                15, Color.DKGRAY);
        description.setPadding(0, 0, 0, dp(26));
        content.addView(description, matchWrap());

        TextView label = text("激活码", 15, Color.rgb(30, 38, 50));
        label.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(label, matchWrap());

        activationCodeInput = new EditText(this);
        activationCodeInput.setTextSize(18);
        activationCodeInput.setSingleLine(true);
        activationCodeInput.setAllCaps(true);
        activationCodeInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        activationCodeInput.setHint("JUMP-XXXXX-XXXXX-XXXXX-XXXXX");
        content.addView(activationCodeInput, matchWrap());

        activationButton = button("联网激活");
        activationButton.setTextColor(Color.WHITE);
        activationButton.setBackgroundColor(Color.rgb(22, 119, 255));
        activationButton.setOnClickListener(v -> activateApplication());
        content.addView(activationButton, matchWrapWithTop(18));

        activationStatus = text("首次激活需要联网", 14, Color.GRAY);
        activationStatus.setPadding(0, dp(16), 0, dp(10));
        content.addView(activationStatus, matchWrap());

        TextView note = text(
                "提示：同一个激活码不能绑定其他手机。正常升级应用不会影响已激活状态；换机或恢复出厂设置需要新的激活码。",
                13, Color.GRAY);
        note.setPadding(0, dp(18), 0, 0);
        content.addView(note, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private void activateApplication() {
        String normalized = ActivationManager.normalizeCode(
                activationCodeInput.getText().toString());
        if (normalized.isEmpty()) {
            activationStatus.setText("激活码格式不正确");
            activationStatus.setTextColor(Color.rgb(190, 62, 45));
            return;
        }
        activationCodeInput.setText(normalized);
        activationButton.setEnabled(false);
        activationCodeInput.setEnabled(false);
        activationStatus.setText("正在连接激活服务器…");
        activationStatus.setTextColor(Color.rgb(190, 116, 25));
        activationExecutor.execute(() -> {
            ActivationManager.Result result = ActivationManager.activate(this, normalized);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (result.success) {
                    Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
                    showMainContent();
                    return;
                }
                activationButton.setEnabled(true);
                activationCodeInput.setEnabled(true);
                activationStatus.setText(result.message);
                activationStatus.setTextColor(Color.rgb(190, 62, 45));
            });
        });
    }

    private View buildContent() {
        int margin = dp(20);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(margin, dp(24), margin, dp(32));

        TextView title = text(getString(R.string.app_name), 25, Color.rgb(25, 32, 44));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, matchWrap());

        TextView subtitle = text(
                "已整合多个经典核心算法，可在下方直接切换。运行后界面会收起，微信上只保留一个可拖动小浮窗。",
                14, Color.DKGRAY);
        subtitle.setPadding(0, dp(8), 0, dp(18));
        content.addView(subtitle, matchWrap());

        TextView resolution = text(String.format(Locale.CHINA,
                "当前分辨率：%d × %d\n默认参数会按当前屏幕宽度自动换算。",
                screenWidth, screenHeight), 14, Color.rgb(70, 82, 98));
        resolution.setBackgroundColor(Color.rgb(241, 246, 255));
        resolution.setPadding(dp(14), dp(12), dp(14), dp(12));
        content.addView(resolution, matchWrap());

        TextView algorithmLabel = text("核心算法", 15, Color.rgb(30, 38, 50));
        algorithmLabel.setTypeface(Typeface.DEFAULT_BOLD);
        algorithmLabel.setPadding(0, dp(18), 0, dp(5));
        content.addView(algorithmLabel, matchWrap());

        algorithmInput = new Spinner(this);
        ArrayAdapter<String> algorithmAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, JumpAlgorithm.LABELS);
        algorithmAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        algorithmInput.setAdapter(algorithmAdapter);
        content.addView(algorithmInput, matchWrap());

        algorithmDescription = text(JumpAlgorithm.description(
                JumpAlgorithm.defaultForBuild()), 13, Color.GRAY);
        content.addView(algorithmDescription, matchWrap());
        algorithmInput.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String selected = JumpAlgorithm.idAt(position);
                algorithmDescription.setText(JumpAlgorithm.description(selected));
                if (lastAlgorithmSelection != null
                        && !lastAlgorithmSelection.equals(selected)
                        && coefficientInput != null) {
                    coefficientInput.setText(String.format(Locale.US, "%.4f",
                            JumpPreferences.defaultCoefficient(selected, screenWidth)));
                    interceptInput.setText(R.string.default_intercept);
                }
                lastAlgorithmSelection = selected;
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        coefficientInput = addNumberField(content,
                "算法系数 k / press_coefficient", true,
                "稳定版默认1.392；线性版按屏宽换算；洪泛版和Slim不使用");
        interceptInput = addNumberField(content,
                "微调 b（毫秒）", true,
                "稳定版和Slim不使用；线性版整体偏短可增加");
        delayInput = addNumberField(content, "每跳停顿（毫秒）", false,
                "原程序默认 2000，并保留 -200～+300ms 随机停顿");

        saveScreenshotsInput = new CheckBox(this);
        saveScreenshotsInput.setText("保存识别标注截图（默认关闭）");
        saveScreenshotsInput.setTextSize(15);
        saveScreenshotsInput.setPadding(0, dp(12), 0, 0);
        content.addView(saveScreenshotsInput, matchWrap());
        TextView screenshotHint = text(
                "勾选后保存到 Pictures/WechatJumpDebug；关闭时截图仅在内存中识别。",
                13, Color.GRAY);
        content.addView(screenshotHint, matchWrap());

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(14), 0, 0);
        Button save = button("保存参数");
        save.setOnClickListener(v -> saveInputs(true));
        row.addView(save, weighted());
        Button reset = button("按分辨率恢复默认");
        LinearLayout.LayoutParams resetParams = weighted();
        resetParams.setMarginStart(dp(10));
        row.addView(reset, resetParams);
        reset.setOnClickListener(v -> resetDefaults());
        content.addView(row, matchWrap());

        adbStatus = text("", 14, Color.DKGRAY);
        adbStatus.setPadding(0, dp(22), 0, dp(8));
        content.addView(adbStatus, matchWrap());

        TextView adbHelp = text(
                "首次设置：用分屏同时打开本助手和系统“无线调试”。在系统中点“使用配对码配对设备”，"
                        + "设备 IP 和连接端口取无线调试主页面；配对端口和六位配对码取配对弹窗。",
                13, Color.GRAY);
        content.addView(adbHelp, matchWrap());

        Button wirelessSettings = button("① 打开开发者选项/无线调试");
        wirelessSettings.setOnClickListener(v -> openWirelessDebuggingSettings());
        content.addView(wirelessSettings, matchWrapWithTop(8));

        deviceHostInput = addTextField(content, "设备 IP（无线调试主页面冒号前）",
                "例如 192.168.1.8，不要填写端口");
        pairingPortInput = addNumberField(content, "配对端口（配对码弹窗中）", false,
                "例如 37123");
        pairingCodeInput = addNumberField(content, "六位无线调试配对码", false,
                "例如 123456");
        connectPortInput = addNumberField(content, "连接端口（无线调试主页面中）", false,
                "配对端口和连接端口通常不同");

        LinearLayout adbButtons = new LinearLayout(this);
        adbButtons.setOrientation(LinearLayout.HORIZONTAL);
        pairButton = button("配对并连接");
        pairButton.setOnClickListener(v -> pairAndConnect());
        adbButtons.addView(pairButton, weighted());
        reconnectButton = button("仅重新连接");
        reconnectButton.setOnClickListener(v -> reconnectAdb());
        LinearLayout.LayoutParams reconnectParams = weighted();
        reconnectParams.setMarginStart(dp(10));
        adbButtons.addView(reconnectButton, reconnectParams);
        content.addView(adbButtons, matchWrapWithTop(8));

        serviceStatus = text("", 14, Color.DKGRAY);
        serviceStatus.setPadding(0, dp(16), 0, dp(10));
        content.addView(serviceStatus, matchWrap());

        Button permission = button("② 开启无障碍截图与浮窗权限");
        permission.setOnClickListener(v -> startActivity(
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        content.addView(permission, matchWrapWithTop(6));

        Button weChat = button("③ 保存并打开微信");
        weChat.setTextColor(Color.WHITE);
        weChat.setBackgroundColor(Color.rgb(22, 119, 255));
        weChat.setOnClickListener(v -> openWeChat());
        content.addView(weChat, matchWrapWithTop(10));

        TextView help = text(
                "配对成功后不需要 Shizuku。进入微信跳一跳主画面后点浮窗“开始”。"
                        + "重启手机或网络变化时，更新设备 IP 和连接端口并点“仅重新连接”。"
                        + "同一时间只能启用一个跳一跳助手。",
                13, Color.GRAY);
        help.setPadding(0, dp(18), 0, 0);
        content.addView(help, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private EditText addNumberField(LinearLayout parent, String label, boolean decimal,
                                    String hint) {
        TextView labelView = text(label, 15, Color.rgb(30, 38, 50));
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setPadding(0, dp(18), 0, dp(5));
        parent.addView(labelView, matchWrap());

        EditText input = new EditText(this);
        input.setTextSize(17);
        input.setSingleLine(true);
        int flags = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED;
        if (decimal) {
            flags |= InputType.TYPE_NUMBER_FLAG_DECIMAL;
        }
        input.setInputType(flags);
        input.setHint(hint);
        parent.addView(input, matchWrap());
        return input;
    }

    private EditText addTextField(LinearLayout parent, String label, String hint) {
        TextView labelView = text(label, 15, Color.rgb(30, 38, 50));
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setPadding(0, dp(18), 0, dp(5));
        parent.addView(labelView, matchWrap());

        EditText input = new EditText(this);
        input.setTextSize(17);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint(hint);
        parent.addView(input, matchWrap());
        return input;
    }

    private void loadInputs() {
        SharedPreferences prefs = JumpPreferences.get(this);
        String algorithm = JumpAlgorithm.normalize(prefs.getString(
                JumpPreferences.KEY_ALGORITHM, JumpAlgorithm.defaultForBuild()));
        lastAlgorithmSelection = algorithm;
        algorithmInput.setSelection(JumpAlgorithm.indexOf(algorithm), false);
        algorithmDescription.setText(JumpAlgorithm.description(algorithm));
        coefficientInput.setText(prefs.getString(JumpPreferences.KEY_COEFFICIENT,
                String.format(Locale.US, "%.4f",
                        JumpPreferences.defaultCoefficient(algorithm, screenWidth))));
        interceptInput.setText(prefs.getString(JumpPreferences.KEY_INTERCEPT, "0"));
        delayInput.setText(prefs.getString(JumpPreferences.KEY_DELAY, "2000"));
        saveScreenshotsInput.setChecked(
                prefs.getBoolean(JumpPreferences.KEY_SAVE_SCREENSHOTS, false));
        String savedHost = LocalAdbBridge.configuredHost(this);
        if (!savedHost.isEmpty()) {
            deviceHostInput.setText(savedHost);
        }
        int savedPort = LocalAdbBridge.configuredPort(this);
        if (savedPort > 0) {
            connectPortInput.setText(String.format(Locale.US, "%d", savedPort));
        }
    }

    private boolean saveInputs(boolean showToast) {
        try {
            double coefficient = Double.parseDouble(coefficientInput.getText().toString().trim());
            int intercept = Integer.parseInt(interceptInput.getText().toString().trim());
            int delay = Integer.parseInt(delayInput.getText().toString().trim());
            if (coefficient <= 0 || coefficient > 20 || intercept < -5000
                    || intercept > 5000 || delay < 300 || delay > 30000) {
                throw new NumberFormatException();
            }
            JumpPreferences.get(this).edit()
                    .putString(JumpPreferences.KEY_ALGORITHM,
                            JumpAlgorithm.idAt(algorithmInput.getSelectedItemPosition()))
                    .putString(JumpPreferences.KEY_COEFFICIENT, Double.toString(coefficient))
                    .putString(JumpPreferences.KEY_INTERCEPT, Integer.toString(intercept))
                    .putString(JumpPreferences.KEY_DELAY, Integer.toString(delay))
                    .putBoolean(JumpPreferences.KEY_SAVE_SCREENSHOTS,
                            saveScreenshotsInput.isChecked())
                    .putBoolean(JumpPreferences.KEY_INITIALIZED, true)
                    .apply();
            if (showToast) {
                Toast.makeText(this, "参数已保存", Toast.LENGTH_SHORT).show();
            }
            return true;
        } catch (NumberFormatException error) {
            Toast.makeText(this, "请检查参数：k > 0，停顿范围 300～30000ms",
                    Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void resetDefaults() {
        String algorithm = JumpAlgorithm.idAt(algorithmInput.getSelectedItemPosition());
        coefficientInput.setText(String.format(Locale.US, "%.4f",
                JumpPreferences.defaultCoefficient(algorithm, screenWidth)));
        interceptInput.setText(R.string.default_intercept);
        delayInput.setText(R.string.default_delay_ms);
        saveScreenshotsInput.setChecked(false);
        saveInputs(true);
    }

    private void openWeChat() {
        if (!ActivationManager.isActivated(this)) {
            Toast.makeText(this, "请先完成激活", Toast.LENGTH_LONG).show();
            showActivationContent();
            return;
        }
        if (!saveInputs(false)) {
            return;
        }
        if (!isServiceEnabled()) {
            Toast.makeText(this, "请先在无障碍设置中开启“跳一跳手机助手”",
                    Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        if (!LocalAdbBridge.isReady()) {
            Toast.makeText(this, "请先完成内置无线 ADB 配对或重新连接",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Intent launch = getPackageManager().getLaunchIntentForPackage("com.tencent.mm");
        if (launch == null) {
            Toast.makeText(this, "未找到微信，请先安装微信", Toast.LENGTH_LONG).show();
            return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(launch);
    }

    private void updateServiceStatus() {
        boolean enabled = isServiceEnabled();
        int helperCount = enabledJumpServiceCount();
        if (helperCount > 1) {
            serviceStatus.setText(String.format(Locale.CHINA,
                    "警告：检测到 %d 个跳一跳助手无障碍服务同时开启，请只保留本版本",
                    helperCount));
            serviceStatus.setTextColor(Color.rgb(190, 62, 45));
        } else {
            serviceStatus.setText(enabled
                    ? "权限状态：已开启，小浮窗应已显示"
                    : "权限状态：未开启");
            serviceStatus.setTextColor(enabled
                    ? Color.rgb(18, 130, 72) : Color.rgb(190, 62, 45));
        }
    }

    private void updateAdbStatus() {
        if (adbStatus == null) {
            return;
        }
        boolean ready = LocalAdbBridge.isReady();
        adbStatus.setText(ready
                ? LocalAdbBridge.status()
                : "内置无线 ADB：" + LocalAdbBridge.status());
        adbStatus.setTextColor(ready
                ? Color.rgb(18, 130, 72) : Color.rgb(190, 62, 45));
    }

    private void openWirelessDebuggingSettings() {
        Intent wireless = new Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS");
        if (wireless.resolveActivity(getPackageManager()) != null) {
            startActivity(wireless);
        } else {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        }
    }

    private void pairAndConnect() {
        try {
            String host = deviceHostInput.getText().toString().trim();
            if (!LocalAdbBridge.validIpv4(host)) {
                throw new NumberFormatException();
            }
            int pairingPort = parsePort(pairingPortInput);
            int connectPort = parsePort(connectPortInput);
            String code = pairingCodeInput.getText().toString().trim();
            if (!code.matches("\\d{6}")) {
                throw new NumberFormatException();
            }
            runAdbOperation(() -> LocalAdbBridge.pairAndConnect(
                    this, host, pairingPort, code, connectPort));
        } catch (NumberFormatException error) {
            Toast.makeText(this, "请填写正确的设备 IP、两个端口和六位配对码",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void reconnectAdb() {
        try {
            String host = deviceHostInput.getText().toString().trim();
            if (!LocalAdbBridge.validIpv4(host)) {
                throw new NumberFormatException();
            }
            int connectPort = parsePort(connectPortInput);
            runAdbOperation(() -> LocalAdbBridge.connect(this, host, connectPort));
        } catch (NumberFormatException error) {
            Toast.makeText(this, "请填写无线调试主页面中的设备 IP 和连接端口",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void runAdbOperation(AdbOperation operation) {
        pairButton.setEnabled(false);
        reconnectButton.setEnabled(false);
        adbStatus.setText(R.string.adb_processing);
        adbStatus.setTextColor(Color.rgb(190, 116, 25));
        adbExecutor.execute(() -> {
            LocalAdbBridge.Result result = operation.run();
            runOnUiThread(() -> {
                pairButton.setEnabled(true);
                reconnectButton.setEnabled(true);
                updateAdbStatus();
                Toast.makeText(this, result.message,
                        result.success ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                if (result.success) {
                    pairingCodeInput.setText("");
                }
            });
        });
    }

    private static int parsePort(EditText input) {
        int port = Integer.parseInt(input.getText().toString().trim());
        if (port < 1 || port > 65_535) {
            throw new NumberFormatException();
        }
        return port;
    }

    private interface AdbOperation {
        LocalAdbBridge.Result run();
    }

    private boolean isServiceEnabled() {
        AccessibilityManager manager =
                (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        List<AccessibilityServiceInfo> enabled = manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
        String expected = getPackageName() + "/" + JumpAccessibilityService.class.getName();
        for (AccessibilityServiceInfo info : enabled) {
            if (info.getId() != null && (info.getId().equals(expected)
                    || info.getId().endsWith("/.JumpAccessibilityService"))) {
                return true;
            }
        }
        return false;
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

    private TextView text(String value, int sp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setLineSpacing(0, 1.18f);
        return view;
    }

    private Button button(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        return button;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams matchWrapWithTop(int topDp) {
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = dp(topDp);
        return params;
    }

    private LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
