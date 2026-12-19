# ReMinMinGuard

<p align="center">
  <img src="images/reminminguard-logo.png" alt="ReMinMinGuard logo" width="180" />
</p>

<p align="center">
  Per-app ad blocking for Android, powered by libxposed API 102 and a selective Zygisk runtime.
</p>

<p align="center">
  <a href="https://github.com/Pratyush-M/ReMinMinGuard/releases">Latest releases</a>
  · <a href="https://github.com/Pratyush-M/ReMinMinGuard/issues">Report an issue</a>
  · <a href="LICENSE">GPL-3.0 license</a>
</p>

ReMinMinGuard is a community-maintained Android in-app ad blocker. Version 4 uses the modern libxposed API 102 for its Android System Framework integration and an embedded Zygisk companion with LSPlant for selective app-process hooking.

**Important:** v4 requires root access and a compatible, enabled Zygisk provider. The Zygisk companion is installed from the ReMinMinGuard app during first-run setup; it is not a replacement for the Zygisk provider.

## Features

- **Selective per-app blocking:** choose Auto, Blacklist, or Whitelist mode and configure individual applications.
- **System Framework-only LSPosed scope:** target applications do not need to be added individually to LSPosed scope.
- **Selective runtime:** the embedded Zygisk companion checks the app policy and initializes the hooking runtime only for eligible application processes.
- **API-based ad blocking:** hooks supported advertising SDK methods to prevent ad loading or display.
- **Ad-view handling:** detects supported ad view classes and removes or collapses them, including the space they occupy.
- **Optional URL filtering:** enable WebView URL filtering for individual applications.
- **Per-app statistics:** view detected ad networks and the number of ads blocked for an application.

Ad blocking depends on the SDKs and ad implementations used by each app. Not every ad format or application is guaranteed to be supported. The Zygisk library is briefly loaded into a forked app process before its package-selection check; excluded processes are unloaded without initializing ReMinMinGuard's app hooks. This is not a guarantee of invisibility to apps or security tools that detect the Zygisk environment itself.

## Requirements and compatibility

- **Android:** Android 8.0 (API 26) or newer.
- **Root manager:** KernelSU, APatch, or Magisk with working root access and a supported module-installation command.
- **Zygisk provider:** one compatible provider must already be installed and enabled. Examples include Magisk's built-in Zygisk or a compatible provider such as BreZygisk, ZygiskNext, or ReZygisk. Provider compatibility depends on the root environment and Android build.
- **Xposed runtime:** a compatible libxposed API 102 runtime, such as a compatible LSPosed build.
- **LSPosed scope:** enable ReMinMinGuard for **System Framework only**. Do not add target apps to its LSPosed scope.

Do not enable multiple Zygisk providers at the same time. ReMinMinGuard cannot reliably identify every third-party provider, so the first-run setup asks you to confirm that one compatible provider is enabled.

## Installation

Complete these steps in order. The first-run setup screen keeps the main app locked until the required root and companion checks pass.

1. **Install ReMinMinGuard.** Download the latest APK from the [GitHub Releases](https://github.com/Pratyush-M/ReMinMinGuard/releases) page and install it.
2. **Grant root access.** Open KernelSU, APatch, or Magisk and allow Superuser/root access for ReMinMinGuard. Recent KernelSU and Magisk versions may not show a permission popup automatically; explicitly enable ReMinMinGuard in the root manager's Superuser or app-access list, then return to the setup screen.
3. **Enable one Zygisk provider.** Install and enable a provider compatible with your root environment. Examples are Magisk's built-in Zygisk, BreZygisk, ZygiskNext, or ReZygisk where supported. Do not enable more than one provider.
4. **Configure LSPosed.** Enable the ReMinMinGuard module and select **System Framework as its only scope**. Remove individual target apps from this module's scope. Do not add the ReMinMinGuard app itself.
5. **Run the guided setup.** Open ReMinMinGuard, tap **Check root access**, confirm that your Zygisk provider is installed and enabled, then tap **Install ReMinMinGuard Zygisk companion**. The app packages the companion from the native libraries embedded in the APK and invokes the detected root manager's module installer. You do not need to download or flash a separate ReMinMinGuard module ZIP.
6. **Reboot.** The setup screen will ask you to reboot after installation.
7. **Verify setup.** Open ReMinMinGuard again after reboot. It checks root access and confirms that the companion is installed and enabled. When verification succeeds, tap **Continue to ReMinMinGuard**.

### Root permission notes

The root check runs an explicit `su -c id` command. On recent KernelSU and Magisk versions, you may need to grant access manually in the root manager before tapping **Check root access** again. Older Magisk versions may show a prompt during the check; grant access when prompted. Root access is mandatory for v4 setup and the automatic app-process management used when applying changes.

### Moving from the original v4.0.0 package

The GitHub-catalog build uses the new Android application ID `io.github.reminminguard.app`. It is a separate Android app identity from the original v4.0.0 package, so Android cannot install it as an in-place update. Both app packages can temporarily remain installed during migration.

1. In the original v4.0.0 app, use **Settings → Export configuration** and save the exported file somewhere outside the app's private storage.
2. Install this build alongside the original app. Do not uninstall the original yet.
3. In LSPosed, disable the old ReMinMinGuard module entry and enable the new entry whose package ID is `io.github.reminminguard.app`. Configure the new entry with **System Framework only** as its scope.
4. Open the new app, grant root access to the new package in your root manager, confirm one compatible Zygisk provider is enabled, and complete the companion installation, reboot, and verification steps.
5. In the new app, use **Settings → Import configuration** to restore the file exported in step 1.
6. Verify that the framework is active and test ad blocking in your selected applications.
7. Once the new installation is working correctly, uninstall the old v4.0.0 app. Remove its old LSPosed entry if it remains visible.

The Zygisk companion retains its module ID and is updated in place by the new app during setup. Root permission must be granted again for the new application ID. App-local data that is not part of the exported configuration, including the old installation's statistics, is not migrated automatically.

## Choosing a blocking mode

- **Auto:** apply blocking to all eligible application processes.
- **Blacklist:** block ads only in applications switched **ON** in ReMinMinGuard.
- **Whitelist:** allow ads in applications switched **ON**; block ads in other eligible applications.

The in-app selection controls which application processes are eligible for ReMinMinGuard's hooks. LSPosed is used for the System Framework integration; individual target apps do not need LSPosed scope entries.

## Applying app-selection changes

Change the app switches or blocking mode, then tap **Apply**. ReMinMinGuard uses its required root access to stop affected applications so newly started processes can use the updated policy. An affected application may close immediately, so save any unsaved work before applying changes.

## Runtime status

The main screen reports System Framework status for the current boot. The first-run setup separately verifies root access and the installed Zygisk companion.

- **Framework active:** the System Framework integration has initialized and reported its status for the current boot.
- **Framework not active:** check that ReMinMinGuard is enabled in LSPosed, that **System Framework** is its only scope, and that you rebooted after changing the scope.
- **Root access:** root is checked during first-run setup. If access is later revoked, re-enable it in your root manager.

## Troubleshooting

### Root access is denied or unavailable

Open your root manager and explicitly allow ReMinMinGuard under its Superuser or app-access section. Return to the app and tap **Check root access** again. Confirm that the root manager itself is working.

### Companion installation fails

Confirm that root access is granted and that the installed root manager is KernelSU, APatch, or Magisk with its module installer available. Check that one compatible Zygisk provider is installed and enabled. Review the error shown by the setup screen.

### Companion is not active after reboot

Open the root manager's module list and check that **ReMinMinGuard Zygisk Backend** is present and enabled. Confirm that the Zygisk provider is still enabled, reboot if the root manager reports a pending module update, then reopen ReMinMinGuard and retry verification.

### Framework shows “not active”

Confirm ReMinMinGuard is enabled in LSPosed, select **System Framework only**, and reboot after changing scope. Target apps must not be added to ReMinMinGuard's LSPosed scope.

### Ads are still visible in an application

Confirm that the app is eligible under the selected mode and that its process has been restarted since the last policy change. Some apps use ad SDKs or formats that are not currently covered. When reporting an issue, include the app version, Android version, ROM, root manager, Zygisk provider, Xposed runtime, and relevant framework logs. Do not include private account information in logs.

## Building from source

Requirements:

- JDK 17
- Android SDK platform 37
- Android NDK 30.0.16248370
- CMake 4.1.2

Build a debug APK:

```bash
./gradlew assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. The build includes the Zygisk companion libraries for `arm64-v8a` and `armeabi-v7a`.

Production release builds are signed by the GitHub Actions release workflow. The release keystore and signing credentials must be configured as repository secrets; never commit a keystore or signing passwords to the repository.

## Credits and license

ReMinMinGuard is based on the ad-blocking work of [MinMinGuard Next](https://github.com/rushiranpise/MinMinGuard-Next), which continues the original [MinMinGuard](https://forum.xda-developers.com/t/xposed-minminguard-v1-7-0-cancelled.2597332/) project by fatminmin. We are grateful to the original authors and contributors whose work made this fork possible.

ReMinMinGuard is licensed under the [GNU General Public License v3.0](LICENSE). See the repository's `LICENSE` file for the full license text.


## Maintainer release automation

The main repository is the source of truth for releases and listing documentation. Publishing a tested `vX.Y.Z` tag builds the signed APK and synchronizes the README, summary, APK, checksum, and release notes to the LSPosed catalog. Maintainers should configure the one-time `LSPOSED_REPO_TOKEN` secret first. See [docs/RELEASING.md](docs/RELEASING.md) for setup and release instructions.
