# ReMinMinGuard v4 native backend: LSPlant initialization milestone

This milestone builds LSPlant from a pinned upstream source revision and invokes
`lsplant::Init()` only in app processes selected by the existing ReMinMinGuard
package policy. This build does not install app-targeted Java hooks. The existing
ad-blocking engine is not migrated by this milestone.

## Dependencies and pinned sources

- LSPlant: `afa900775f9d3a39970b0d6b7c7d4202ded61042` from `LSPosed/LSPlant`.
- LSPlant's pinned `dex_builder` and test `xDL` git submodules are fetched by CMake.
- Dobby static Prefab package: `io.github.vvb2060.ndk:dobby:1.2`.
- libc++ Prefab headers/modules: `org.lsposed.libcxx:libcxx-full:30.0.16248370`.
- xDL is compiled from the LSPlant test submodule as a static library, so the
  KernelSU module still contains a single Zygisk `.so` per ABI.

The selected LSPlant source tree documents support through Android 17/API 37.
The published Maven LSPlant 6.4 artifact is intentionally not used because its
maintainer stated that 6.4 does not support Android 16.

## Runtime behaviour

1. The existing Zygisk companion reads the current ReMinMinGuard settings.
2. Unselected app processes keep using the existing `DLCLOSE_MODULE_LIBRARY`
   path and never call `lsplant::Init()`.
3. Selected app processes call `lsplant::Init()` from `postAppSpecialize`.
4. Debug builds log the result using tag `ReMinMinGuard-LSPlant` and
   `ReMinMinGuard-Zygisk`.
5. Release builds do not initialize LSPlant in this development milestone.
6. No app-targeted Java method is hooked by the diagnostic build. The prior
   `Integer.sum()` test was removed because it ran inside `postAppSpecialize`
   before app startup and could interfere with application initialization.

Do not request module unloading after LSPlant initialization has been attempted.
LSPlant can install ART callbacks before returning failure; unloading the backend
could leave ART with function pointers into unmapped code. A failed init therefore
keeps the native library resident and reports failure.

## Build notes

The first CMake configure needs Git and network access to fetch the pinned LSPlant
source and its two required submodules. The Android Gradle build also resolves the
Dobby and libc++ Prefab packages from Maven Central. Use the project's NDK
`30.0.16248370` and CMake `4.1.2`.

## Device test

Use Blacklist mode. Select five test applications and leave Paytm unselected.
Apply settings, install the debug APK and updated KernelSU backend, then reboot.
Do not force-stop the selected applications. Launch each normally and verify
that each process gets `selected=1` and `lsplant_init success=1`. The 5G app must
reach its normal UI; this build performs no Java method self-test in it.

For a cold-boot log capture, clear logcat **before** rebooting, never after boot:

```powershell
adb logcat -b all -c
adb reboot
adb wait-for-device
# Wait until Android reports boot complete, then launch the five test apps.
adb shell getprop sys.boot_completed
adb logcat -b all -d -v threadtime | Select-String 'ReMinMinGuard-(Zygisk|LSPlant)' |
    Out-File "$env:USERPROFILE\Desktop\ReMinMinGuard_v4_LSPlant_ColdBoot.txt" -Encoding utf8
```

The earlier cold-boot capture contained a selected decision for DRM Info, but
not for the other four selected applications. Because the previous test cleared
logcat after reboot, it may have erased events from apps that Android had already
started automatically. Repeat with the corrected capture order before concluding
that process injection failed.

A future Java-hook proof will use a dedicated test APK and a method defined by
that APK itself. The hook will be triggered by an explicit action after its test
Activity has started; it will not hook `Integer`, `Math`, or another core Java
class during process specialization.
