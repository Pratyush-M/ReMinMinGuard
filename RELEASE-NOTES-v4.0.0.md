# ReMinMinGuard v4.0.0

ReMinMinGuard v4.0.0 is a major runtime and installation migration. It replaces the legacy target-app Xposed scope workflow with a modern libxposed API 102 System Framework integration and a selective Zygisk companion powered by LSPlant.

## Highlights

- **System Framework-only LSPosed scope.** Enable ReMinMinGuard for System Framework only. Individual target apps must no longer be added to LSPosed scope.
- **Selective app-process hooking.** The embedded Zygisk companion applies the app's Auto, Blacklist, or Whitelist policy and initializes the runtime only in eligible application processes.
- **Guided companion installation.** ReMinMinGuard installs its embedded companion through the detected KernelSU, APatch, or Magisk module installer. No separate ReMinMinGuard module ZIP is required.
- **Mandatory prerequisites.** Root access and one compatible, enabled Zygisk provider are required. The first-run flow checks root, installs the companion, requests a reboot, and verifies the installation after reboot.
- **Retained blocking features.** Supported API hooks, ad-view handling, URL filtering, custom class-prefix rules, and per-app statistics remain available.

## Installation

1. Install this APK from the release.
2. In KernelSU, APatch, or Magisk, explicitly grant Superuser/root access to ReMinMinGuard. Recent KernelSU and Magisk releases may require enabling access manually in the root manager rather than approving a popup.
3. Install and enable exactly one Zygisk provider compatible with your root environment. Examples include Magisk's built-in Zygisk, BreZygisk, ZygiskNext, or ReZygisk where supported.
4. In LSPosed, enable ReMinMinGuard and select **System Framework only**. Remove individual target apps from this module's scope.
5. Open ReMinMinGuard, tap **Check root access**, confirm that the Zygisk provider is enabled, and tap **Install ReMinMinGuard Zygisk companion**.
6. Reboot the device when prompted.
7. Open ReMinMinGuard again. Complete post-reboot verification and tap **Continue to ReMinMinGuard**.

See the updated [README installation guide](https://github.com/Pratyush-M/ReMinMinGuard#installation) for full setup, upgrade, and troubleshooting instructions.

## Compatibility

- Android 8.0 (API 26) or newer.
- KernelSU, APatch, or Magisk with working root access and a supported module installer.
- One compatible and enabled Zygisk provider.
- A compatible libxposed API 102 runtime, configured with ReMinMinGuard scoped to System Framework only.
- Native Zygisk companion libraries included for arm64-v8a and armeabi-v7a.

Ad blocking coverage varies by app and by the ad SDKs or formats it uses. Zygisk providers and custom ROM/root combinations may differ in compatibility; use a provider supported by your root environment and do not enable multiple providers together.
