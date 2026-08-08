# 跳一跳手机助手 1.9.1（内置无线 ADB 版）

本版不需要安装 Shizuku。应用内部直接实现 Android 11+ 无线 ADB 配对与连接，然后以 ADB shell（UID 2000）执行真实按压：

```text
/system/bin/input touchscreen swipe x1 y1 x2 y2 duration
```

无障碍服务仍只负责截图、图像识别和可拖动小浮窗，不再用 `dispatchGesture` 模拟按压。识别图片默认只在内存处理；勾选“保存识别标注截图”后才写入 `Pictures/WechatJumpDebug`。

## 两个版本

| 版本 | 包名 | 核心算法 |
|---|---|---|
| 经典稳定内置 ADB 版 | `cn.jumpmobile.stablemaster` | `wangshub/wechat_jump_game` 经典识别与非线性时长公式 |
| Windows 核心内置 ADB 版 | `cn.jumpmobile.windowsexe` | 从用户提供的 `wechat_jump_auto_ai.exe` 恢复的识别与线性时长公式 |

## 首次配对

要求手机为 Android 11 或更高版本，并已打开开发者选项。

1. 以分屏方式同时显示本助手和“设置 → 开发者选项 → 无线调试”。配对码窗口关闭后配对信息会失效，所以首次操作需要分屏。
2. 打开无线调试，在系统中点击“使用配对码配对设备”。
3. 将无线调试主页面“IP 地址和端口”冒号前的 IPv4 地址填入“设备 IP”，冒号后的端口填入“连接端口”。
4. 将配对弹窗中的端口填入“配对端口”，并填入六位配对码。注意配对端口通常与连接端口不同。
5. 点击“配对并连接”。显示“UID 2000”即成功。
6. 开启本助手的无障碍截图与浮窗权限，只保留一个跳一跳助手服务，然后打开微信。

应用会保存自身生成的 ADB 私钥、设备 IP 和连接端口。手机重启、网络变化、无线调试关闭或端口变化后，不必重新配对时可更新设备 IP/连接端口并点击“仅重新连接”；如果系统删除了已配对设备，再执行完整配对。

## 构建

双击 `build_apk.bat`。离线构建环境使用 JDK 21、Android SDK 35 和 Gradle 8.9，脚本执行两个变体的单元测试、lint 和 APK 构建。

输出：

- `app/build/outputs/apk/stableMaster/debug/app-stableMaster-debug.apk`
- `app/build/outputs/apk/windowsExe/debug/app-windowsExe-debug.apk`

内置 ADB 客户端使用 Apache-2.0 许可的 [Kadb](https://github.com/flyfishxu/Kadb)。
