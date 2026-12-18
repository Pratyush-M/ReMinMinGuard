# ReMinMinGuard v4 Zygisk backend — selective runtime bootstrap

This development milestone adds a package eligibility gate before app-process
hooks are initialized. Selected processes initialize LSPlant. This milestone
does not install app-targeted Java method hooks and does not run a Java method
self-test. No ad-blocking hooks are installed yet.

## Selection policy

The native module asks its Zygisk root companion to read the device-protected
`ModSettings.xml` file for the current Android user. It intentionally mirrors the
existing ReMinMinGuard policy:

- `auto`: every application is eligible (this is the current app's existing Auto
  behaviour).
- `blacklist`: only applications whose package-name boolean is `true` are eligible.
- `whitelist`: applications whose `<package>_whitelist` boolean is `true` are
  excluded; the remaining applications are eligible.

The app's own package is always excluded. Unknown packages, unavailable settings,
invalid policy, and companion errors fail closed: the backend requests
`DLCLOSE_MODULE_LIBRARY` rather than remaining in the process.

## Injection lifecycle

Zygisk still loads the module library into a forked process before specialization;
the public API does not provide a module-specific pre-load package filter. The
backend identifies the owning package in `preAppSpecialize`, queries the root
companion, and requests `DLCLOSE_MODULE_LIBRARY` for excluded processes. Zygisk
unloads this library after `postAppSpecialize`. No LSPlant or ad-blocking hook is
installed in excluded processes.

This reduces the runtime footprint but is not a promise of invisibility: the
library is mapped briefly before the eligibility decision. Apps or security tools
that detect the Zygisk environment itself may still detect it.

## Settings source

`MainActivity` stores `ModSettings` in device-protected storage. The companion
reads:

`/data/user_de/<userId>/tw.fatminmin.xposed.minminguard.next/shared_prefs/ModSettings.xml`

The user ID is derived from the target app UID. A fresh read is performed for each
new process so an Apply operation is reflected by subsequently started processes.

## Diagnostics

Debug builds log `policy_decision`, `unload_requested`, and
`postAppSpecialize` using the `ReMinMinGuard-Zygisk` tag. Release builds compile
these diagnostics out.

```powershell
adb logcat -c
# Launch one selected and one excluded app, then:
adb logcat -b all -d -v threadtime -s ReMinMinGuard-Zygisk:I '*:S' |
    Out-File "$env:USERPROFILE\Desktop\ReMinMinGuard_v4_SelectiveRuntime.txt" -Encoding utf8
```

## Build

The app's Gradle build compiles this native module for `arm64-v8a` and
`armeabi-v7a` using NDK `30.0.16248370` and CMake `4.1.2`. The resulting shared
libraries are embedded in the APK and installed through KernelSU's `ksud` CLI.

For the cold-boot acceptance test, select five apps in Blacklist mode (including
5G), leave Paytm unselected, install this build and its updated backend, then
reboot. Launch the five selected apps normally without manually force-stopping
them. Each newly created process should receive its policy decision and LSPlant
initialization automatically. This build only validates process selection and
LSPlant initialization. It deliberately does not hook a Java method during
`postAppSpecialize`; a later hook test will use a dedicated test app's own method
and run only after that app's Activity has started. System-server integration
remains a separate migration using modern libxposed API 102.
