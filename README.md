# WeChat Jump Assistant

Windows and Android implementations of a configurable visual-assistance tool
for the WeChat **Jump** mini-game.  The repository contains both source trees
and the latest packaged builds.

## Contents

| Path | Description |
| --- | --- |
| `windows/source` | Windows Python source, recognition algorithms, tests, and build script |
| `android/source` | Android app source, Gradle wrapper, tests, and optional Cloudflare activation-worker source |
| `releases/windows/WechatJumpAssistant-Windows-v1.1.0-r4.exe` | Latest Windows build |
| `releases/android/WechatJumpAssistant-Android-v1.11.0.apk` | Latest Android build |

## Build

### Windows

Open `windows/source` and run `build_exe.bat`.  The script uses Python 3.11,
runs the unit tests, and packages the application with PyInstaller.

### Android

Open `android/source` in Android Studio or run `build_apk.bat` on Windows.
The project includes the Gradle wrapper and targets Android SDK 35.

## Activation and security

The public source includes activation validation logic but deliberately omits
issued activation codes, local activation records, Cloudflare secrets, and the
Cloudflare D1 import data.  To deploy the optional activation worker, create
new private assets under `android/source/cloudflare_activation/private/` from
your own codes and secret; never commit that directory.

## Notes

- Windows uses selectable recognition and press-time algorithms.
- Android uses an accessibility service for screenshots and an embedded
  wireless-ADB connection for shell input.
- Use responsibly and comply with the relevant platform and game rules.
