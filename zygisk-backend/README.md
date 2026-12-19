# ReMinMinGuard v4 Zygisk companion

The Zygisk companion is embedded in the ReMinMinGuard APK and installed from the app's mandatory first-run setup. It provides the selective app-process runtime for ReMinMinGuard v4.

## Installation and prerequisites

- A supported root manager with working `su` access and a module installer: KernelSU (`ksud`), APatch (`apd`), or Magisk (`magisk --install-module`).
- One compatible Zygisk provider already installed and enabled in the root environment.
- ReMinMinGuard enabled in the compatible libxposed API 102 runtime with **System Framework only** selected in its scope.

The companion does not provide Zygisk itself. It is a standard root-manager module installed by the app from native libraries packaged in the APK. The module ID is `reminminguard_zygisk`. The Android application ID used for the settings storage path and self-exclusion is `io.github.reminminguard.app`. A reboot is required after installation or update.

## Selective process policy

The native module reads the ReMinMinGuard settings for the Android user associated with the target process:

- `auto`: every eligible application is selected.
- `blacklist`: only applications whose package-name boolean is `true` are selected.
- `whitelist`: applications whose `<package>_whitelist` boolean is `true` are excluded; other eligible applications are selected.
- ReMinMinGuard's own package is always excluded.

For excluded processes, the module requests `DLCLOSE_MODULE_LIBRARY` before initializing LSPlant or ReMinMinGuard app hooks. Selected processes continue through runtime initialization and hook setup.

Zygisk loads the module library into a forked process before specialization, so the package eligibility decision happens after the library is initially mapped. This reduces the runtime footprint in excluded apps but is not a promise of invisibility to apps or security tools that detect the Zygisk environment itself.

## Settings source

The app stores `ModSettings` in device-protected storage. The companion reads the settings for the Android user derived from the target app UID. A fresh policy read is performed for each new process so an Apply operation is reflected by subsequently started processes.

## Diagnostics

Debug builds emit native policy and lifecycle messages using the `ReMinMinGuard-Zygisk` tag. Release builds compile these diagnostics out.

PowerShell example:

```powershell
adb logcat -c
# Launch selected and excluded apps, then:
adb logcat -b all -d -v threadtime -s ReMinMinGuard-Zygisk:I '*:S' |
    Out-File "$env:USERPROFILE\Desktop\ReMinMinGuard_v4_Zygisk.txt" -Encoding utf8
```

## Build

The app's Gradle build compiles the native companion for `arm64-v8a` and `armeabi-v7a` using NDK `30.0.16248370` and CMake `4.1.2`. The shared libraries are embedded in the APK and packaged into the root-manager module by `ZygiskBackendInstaller`.
