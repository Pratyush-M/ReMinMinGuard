<p align="center">
  <img src="images/reminminguard-logo.png" alt="ReMinMinGuard logo" width="180" />
</p>

<h1 align="center">ReMinMinGuard</h1>

<p align="center">
  Per-app ad blocking for Android, powered by an Xposed-compatible framework.
</p>

<p align="center">
  <a href="https://github.com/Pratyush-M/ReMinMinGuard/releases">Latest releases</a>
  · <a href="https://github.com/Pratyush-M/ReMinMinGuard/issues">Report an issue</a>
  · <a href="LICENSE">GPL-3.0 license</a>
</p>

ReMinMinGuard is a community-maintained Android Xposed module that blocks supported in-app ads. It combines API-level hooks with ad-view detection to suppress supported ad components and collapse the space they occupy. Blocking can be controlled per application, with optional URL filtering and per-app blocking statistics.

## Features

- **Per-app control:** choose Auto, Blacklist, or Whitelist mode and configure individual applications.
- **API-based ad blocking:** hooks supported advertising SDK methods to prevent ad loading or display.
- **Ad-view handling:** detects supported ad view classes and removes or collapses them, including the space they occupy.
- **Optional URL filtering:** enable WebView URL filtering for individual applications.
- **Per-app statistics:** view detected ad networks and the number of ads blocked for an application.
- **Runtime status:** see whether the System Framework hook has reported successfully for the current boot, and optionally check whether the app can execute a root command.

Ad blocking depends on the SDKs and ad implementations used by each app. Not every ad format or application is guaranteed to be supported.

## Screenshots

### ReMinMinGuard — Blacklist mode

<p align="center">
  <img src="images/screenshot-blacklist.jpg" alt="ReMinMinGuard main screen in Blacklist mode, showing framework and root status, per-app switches, blocked-ad counts, and Apply" width="360" />
</p>

In Blacklist mode, only applications switched **ON** are selected for blocking. The main screen also shows runtime status, per-app blocked-ad counts, and the **Apply** action.

### Per-app details

<p align="center">
  <img src="images/screenshot-app-details.jpg" alt="Per-app details dialog showing ad networks, ads blocked, and the URL filtering switch" width="360" />
</p>

Open an application's details to view its reported ad networks and blocked-ad count, and to enable or disable URL filtering for that app.

### LSPosed scope

<p align="center">
  <img src="images/screenshot-lsposed-scope.jpg" alt="LSPosed module scope with ReMinMinGuard enabled for System Framework and selected target applications" width="360" />
</p>

Enable ReMinMinGuard and select **System Framework** plus the applications you want it to handle. **ReMinMinGuard itself does not need to be selected.**

## Requirements and compatibility

- **Android:** minimum installation level is Android 5.0 (API 21). The project is currently built with Android SDK 37 and targets SDK 36.
- **Xposed runtime:** LSPosed or Vector is recommended. Other Xposed-compatible runtimes may work, but behaviour can vary by Android version, ROM, and framework implementation.
- **Module scope:** Android System Framework and the target applications must be selected in the framework manager.

ReMinMinGuard is a module, not a standalone ad-blocking service. Install and configure a compatible Xposed runtime for your device before enabling the module.

## Installation

1. Install a compatible Xposed runtime and its manager for your Android device. Complete the runtime's own setup first.
2. Download the latest ReMinMinGuard APK from the [GitHub Releases](https://github.com/Pratyush-M/ReMinMinGuard/releases) page and install it.
3. Open LSPosed / Vector and enable the ReMinMinGuard module.
4. In the module's scope, select **Android System Framework** and each target application where you want ad blocking.
5. Do **not** add the ReMinMinGuard app itself to the scope.
6. Reboot the device.
7. Open ReMinMinGuard, confirm that the framework status is active, and choose Auto, Blacklist, or Whitelist mode.

### Choosing a mode

- **Auto:** apply blocking to all applications covered by the module's scope.
- **Blacklist:** block ads only in applications switched **ON** in ReMinMinGuard.
- **Whitelist:** block ads generally, except in applications switched **ON** in ReMinMinGuard.

The framework scope and the in-app mode work together: the framework determines which app processes receive the module, while the selected mode determines whether ReMinMinGuard applies its blocking behaviour in those apps.

## Applying app-selection changes

App-selection changes are staged until you tap **Apply**. ReMinMinGuard identifies the applications whose active blocking state will change and asks you to stop those apps before saving the new settings.

Choose the force-stop method in **Settings**:

- **Manual (recommended):** ReMinMinGuard opens each affected application's Android App Info page. Tap **Force stop**, return to ReMinMinGuard, and continue through the flow.
- **Automatic (Root):** ReMinMinGuard requests root access and force-stops each affected app for you. A successful **Check root access** test automatically selects this method. You can switch back to Manual at any time.

The new settings are committed only after every required force-stop succeeds or the manual confirmation flow completes. If an automatic force-stop fails, you can retry, switch to the manual method, or cancel Apply. Cancelling leaves the previously saved configuration unchanged.

**Warning:** force-stopping an application closes it immediately. Unsaved work in that application may be lost. Android may show the Force stop action as unavailable for an app that is not currently running.

## Framework and root status

The status bar reports two independent checks:

- **Framework:** ReMinMinGuard reports **active** after its System Framework hook has initialized and its status report has been saved for the current boot. If it remains inactive, check that the module is enabled, System Framework is in scope, and the device has been rebooted after changing the scope.
- **Root:** the status starts as **not checked**. Tap **Check root access** to run an explicit `su -c id` test. The result can be available, permission denied, unavailable, or check failed. Approve the request in your root manager if it asks. When root access is available, ReMinMinGuard automatically enables **Automatic (Root)** force-stop. Change the method in Settings whenever needed.

Root access is optional. The Manual method remains available and is the recommended choice if you do not want ReMinMinGuard to close affected applications automatically.

## Troubleshooting

### Framework shows “not active”

1. Confirm that ReMinMinGuard is enabled in LSPosed / Vector.
2. Confirm **Android System Framework** is selected in the module scope.
3. Confirm the target application is selected as well.
4. Reboot after changing the scope, then unlock the device and open ReMinMinGuard again.
5. ReMinMinGuard itself does not need to be in the module scope.

### Root shows “not checked” or unavailable

Tap **Check root access** to perform the test. If your root manager displays a permission prompt, grant or deny it as intended. When root is unavailable, use **Manual (recommended)** in Settings. A root result does not determine whether the Xposed framework is active.

### Ads are still visible in an application

Check that the application is included in the Xposed module scope and enabled according to the selected mode. Some apps use ad SDKs or implementations that are not currently covered. When reporting an issue, include the app version, Android version, ROM, Xposed runtime, and relevant framework logs. Do not include private account information in logs.

## Building from source

Requirements:

- JDK 17
- Android SDK platform 37

Build a debug APK:

```bash
./gradlew assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

Production release builds are signed by the GitHub Actions release workflow. The release keystore and signing credentials must be configured as repository secrets; never commit a keystore or signing passwords to the repository.

## Credits and license

ReMinMinGuard is based on the ad-blocking work of [MinMinGuard Next](https://github.com/rushiranpise/MinMinGuard-Next), which continues the original [MinMinGuard](https://forum.xda-developers.com/t/xposed-minminguard-v1-7-0-cancelled.2597332/) project by fatminmin. We are grateful to the original authors and contributors whose work made this fork possible.

ReMinMinGuard is licensed under the [GNU General Public License v3.0](LICENSE). See the repository's `LICENSE` file for the full license text.
