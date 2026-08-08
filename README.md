# WeChat Jump Assistant

Windows and Android implementations of a configurable visual-assistance tool
for the WeChat **Jump** mini-game.  The repository contains both source trees
and the latest packaged builds.

## Contents

| Path | Description |
| --- | --- |
| `windows/source` | Windows Python source, recognition algorithms, tests, and build script |
| `android/source` | Android app source, Gradle wrapper, tests, and optional Cloudflare activation-worker source |
| `windows/no-activation-source` | Windows Python source with the activation step removed |
| `android/no-activation-source` | Android source with the activation step removed |
| `releases/windows/WechatJumpAssistant-Windows-v1.1.0-r4.exe` | Latest Windows build |
| `releases/android/WechatJumpAssistant-Android-v1.11.0.apk` | Latest Android build |
| `releases/windows/WechatJumpAssistant-Windows-v1.1.0-r5-no-activation.exe` | Windows no-activation build |
| `releases/android/WechatJumpAssistant-Android-v1.11.1-no-activation.apk` | Android no-activation build |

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

## No-activation editions

The no-activation editions are separate builds and do not replace the
activation-enabled applications. They start directly without accepting,
validating, storing, or transmitting an activation code. Their Windows and
Android package names differ from the activation-enabled editions, so the two
editions can be installed side by side.

## Notes

- Windows uses selectable recognition and press-time algorithms.
- Android uses an accessibility service for screenshots and an embedded
  wireless-ADB connection for shell input.
- Use responsibly and comply with the relevant platform and game rules.
