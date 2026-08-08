# 跳一跳 Android 多算法版（免激活）

这是一个独立 Android 免激活版本。应用首次打开即进入主设置界面；不显示激活码
页面、不请求激活服务器，也不在启动微信前校验激活状态。

为便于与激活版同时安装，稳定多算法变体的包名为
`cn.jumpmobile.stablemaster.free`。

## 构建

在 Android Studio 打开本目录，或配置 Android SDK 后运行 `build_apk.bat`。
生成文件为：

`app/build/outputs/apk/stableMaster/debug/app-stableMaster-debug.apk`

应用仍需要 Android 11+ 无线调试、无障碍截图和浮窗权限；这些权限与激活无关。
