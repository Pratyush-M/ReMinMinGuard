<p align="center">
  <img src="images/ic_launcher.png" alt="ReMinMinGuard" />
</p>

# ReMinMinGuard

> **ReMinMinGuard** is a community-maintained fork of
> [MinMinGuard Next](https://github.com/rushiranpise/MinMinGuard-Next), itself a continuation
> of the original [MinMinGuard](http://forum.xda-developers.com/xposed/modules/xposed-minminguard-v1-7-0-cancelled-t2597332)
> Xposed module. ReMinMinGuard preserves the upstream ad-blocking engine while maintaining
> compatibility work and user-interface improvements for current Android and Xposed runtimes.

- [Introduction](#introduction)
- [Compatibility](#compatibility)
- [Installation](#installation)
- [Applying app-selection changes](#applying-app-selection-changes)
- [Discussion and Supports](#discussion-and-supports)
- [Developing and Contributing](#developing-and-contributing)
- [Building](#building)
- [Release signing](#release-signing)
- [Legal and Licensing](#legal-and-licensing)

## Introduction

ReMinMinGuard is an ad-remover made with the Xposed Framework for Android. It can completely remove both the ads inside apps and the empty space caused by those ads. Conventional ads-removing apps are only able to block the ad content, but the space taken by the ad will still remain unused (black). ReMinMinGuard successfully removes that black space, which extends the app window and makes your user-experience better!

<p align="center">
  <img src="images/compare.png" alt="Comparison" width="600" />
</p>

How it works:

- **API-based blocking** – intercepts the ad SDK calls (`loadAd`, `displayAd`, `showInterstitial`, ...) of 50+ ad networks and returns empty results / removes the banner views.
- **Name-based blocking** – watches `ViewGroup.addView()` / `LayoutInflater.inflate()` for known ad view classes and collapses them.
- **URL filtering** – optional per-app WebView filtering using the bundled host/pattern lists.
- **Per-app control** – Auto / Blacklist / Whitelist modes with per-app toggles and blocking statistics.

## Compatibility

- **Android 5.0 – 17 (API 21 – 37)**.
- **Framework**: Xposed-compatible runtimes, with **LSPosed** or **Vector** recommended.
- **Root**: Root is optional. ReMinMinGuard works with the manual force-stop workflow without root. The main screen includes an explicit **Check root access** action to test whether `su` is available.

### Installation

1. Download and install the latest APK from the [Releases](https://github.com/Pratyush-M/ReMinMinGuard/releases) page.
2. Open LSPosed / Vector and enable ReMinMinGuard.
3. In the module scope, select **Android System Framework** and the applications where you want ad blocking. **Do not select ReMinMinGuard itself**.
4. Reboot the device.
5. Open ReMinMinGuard and choose Auto, Blacklist, or Whitelist mode.

<p align="center">
  <img src="images/lsposed-scope.jpg" alt="ReMinMinGuard enabled in LSPosed with System Framework and target apps selected" width="360" />
</p>
<p align="center"><em>Enable the module for Android System Framework and the target applications. ReMinMinGuard itself does not need to be in scope.</em></p>

### Applying app-selection changes

App enable/disable selections are staged until you press **Apply**. When a change affects an application, ReMinMinGuard opens that application's Android App Info page so you can manually tap **Force stop**. Return to ReMinMinGuard and confirm each step; settings are committed only after the confirmation flow completes. Cancelling leaves the previous saved configuration unchanged. Applications that are not running may have Force stop disabled by Android.
## Discussion and Supports

If you have any idea or need some support, you are welcome to open an issue on the
[GitHub repository](https://github.com/Pratyush-M/ReMinMinGuard). For the original (discontinued)
MinMinGuard project, see the
[Xda Developers forum](http://forum.xda-developers.com/xposed/modules/xposed-minminguard-v1-7-0-cancelled-t2597332).

## Developing and Contributing

### Adding a new ad network into support

You may find some apps' ads are not blocked by ReMinMinGuard. This usually happens because the app
uses an ad SDK that is not yet supported (e.g. a local ad provider, or a new SDK). Adding support
for a new network is a small, self-contained task:

1.  **Find the ad SDK inside a real app.** Install an app that still shows ads and pull its APK
    (`adb pull` or an APK extractor). Open the classes with a decompiler (jadx / APKTool) and look
    for the SDK's package root (e.g. `com.something.sdk.ads`). Identify the **banner view class**
    (e.g. `...AdView`) and the **loading/showing methods** (`loadAd`, `showInterstitial`, ...).
2.  **Create a blocker class** in
    `app/src/main/java/tw/fatminmin/xposed/minminguard.next/blocker/adnetwork/`, extending `Blocker`.
3.  **Register it** in the `blockers` array in `Main.java`.
4.  **Build, install, enable, and test** in LSPosed (see below).

#### The `Blocker` contract

```java
public abstract class Blocker {
    abstract public boolean handleLoadPackage(final String packageName, XC_LoadPackage.LoadPackageParam lpparam);
    abstract public String getBanner();
    abstract public String getBannerPrefix();
    public String getName() { return getClass().getSimpleName(); }
}
```

- `handleLoadPackage` – **API-based blocking**. Hook the SDK's ad-loading methods and neuter them.
- `getBanner` / `getBannerPrefix` – **name-based blocking**. Return the banner view class name and
  its package prefix so the `ViewGroup.addView()` / `LayoutInflater.inflate()` hooks can collapse
  the ad's empty space. Return `null`/`null` to skip name-based blocking.

#### The `ApiBlocking` helpers

All helpers return `true` when the target class/method was actually hooked:

| Helper | What it does |
|---|---|
| `removeBanner(pkg, cls, func, lp)` | Hooks a banner method and makes it a no-op so the view collapses |
| `removeBannerWithResult(pkg, cls, func, result, lp)` | Same, but the method returns `result` |
| `blockAdFunction(pkg, cls, func, lp)` | Blocks a method by short-circuiting it |
| `blockAdFunctionExact(pkg, cls, func, param..., lp)` | Blocks only the overload matching the given parameters |
| `blockAdFunctionWithResult(pkg, cls, func, result, lp)` | Blocks and returns `result` instead of executing |
| `blockAdFunctionWithResultExact(pkg, cls, func, params..., result, lp)` | Same, with exact-parameter matching |

`Util.log(pkg, msg)` writes to the Xposed log – use it to debug whether a hook fired.

#### Example: the current `Flurry` blocker

```java
public class Flurry extends Blocker {
  public static final String BANNER = "com.flurry.android.FlurryAds";
  public static final String BANNER_PREFIX = "com.flurry.android";
  public static final String NATIVE_AD = "com.flurry.android.ads.FlurryAdNative";

  @Override public String getBannerPrefix() { return BANNER_PREFIX; }
  @Override public String getBanner() { return BANNER; }

  public boolean handleLoadPackage(final String packageName, LoadPackageParam lpparam) {
    boolean result = false;
    result |= ApiBlocking.removeBanner(packageName, BANNER, "displayAd", lpparam);
    result |= ApiBlocking.blockAdFunction(packageName, BANNER, "fetchAd", lpparam);
    result |= ApiBlocking.blockAdFunction(packageName, NATIVE_AD, "fetchAd", lpparam);
    return result;
  }
}
```

#### Activating your blocker

Add it to the `blockers` array in `Main.java` – this is the ONLY registration point:

```java
public static Blocker[] blockers = {
        new Ad2iction(), new Adbert(), new Adcolony(), new Adfurikun(), new AdMarvel(), new AppodealMRAID(), new GoogleAdmob(), new GoogleGms(), new Adtech(), new Amazon(), new Amobee(),
        new Aotter(), new AppBrain(), new Applovin(), new Appnext(), new Avocarrot(), new Bonzai(), new Chartboost(), new Clickforce(), new Domob(), new Facebook(),
        new Freewheel(), new Flurry(), new GoogleGmsDoubleClick(), new Hodo(), new Inmobi(), new Intowow(), new Ironsource(), new KuAd(), new mAdserve(), new Madvertise(),
        new MasAd(), new MdotM(), new Millennial(), new Mobclix(), new MobFox(), new MoPub(), new Nend(), new Og(), new Onelouder(), new OpenX(), new SmartAdserver(), new SourcekitMRAID(),
        new Startapp(), new Tapfortap(), new TWMads(), new UnityAds(), new Vpadn(), new Vpon(), new Vungle(), new Waystorm(), new Yandex(),
        // new MyNewNetwork()  <-- add yours here
};
```

#### Testing

1. Build and install the debug APK.
2. In LSPosed, enable the module and add the test app to its scope (or use **Auto** mode).
3. Reboot, open the test app, and check `LSPosed log` for your `Util.log` messages.
4. If the ad is gone **and** the empty space collapses, your blocker works. If only the ad content
   is gone but the space remains, your `getBanner()`/`getBannerPrefix()` need fixing (name-based
   blocking is what removes the empty banner space).

## Building

Requirements: JDK 17, Android SDK with platform **android-37** (Android 17).

```bash
./gradlew assembleDebug          # debug APK
./gradlew assembleRelease        # unsigned unless release signing values are configured
```

### Release signing

Production release APKs are signed with a dedicated ReMinMinGuard release key. **Never commit the
keystore or its passwords to this repository.** The automated release workflow requires these
GitHub Actions secrets before it will publish a tagged build:

- `KEYSTORE_BASE64` – base64-encoded contents of the private `.jks` keystore.
- `KEYSTORE_PASS` – keystore password.
- `KEY_PASS` – private-key password.
- `KEY_ALIAS` – key alias inside the keystore.

Push a version tag such as `v3.0.0` after the source commit is ready. GitHub Actions builds the signed
release APK and publishes it with a SHA-256 checksum. Ordinary branch pushes and pull requests build
a debug APK only.


The Xposed API (`de.robv.android.xposed`, API 93) is compiled from the
[XposedBridge](https://github.com/rovo89/XposedBridge) sources and vendored at
`app/libs/api-93.jar` – the `api.lsposed.org` maven is frequently offline, so the jar is checked in
to keep the build hermetic. It is a compile-time stub; the real implementation comes from the
framework at runtime.

## Legal and Licensing

ReMinMinGuard is licensed under the [GPL-3.0 license](LICENSE). It is a continuation of the
original MinMinGuard project by fatminmin, which was also GPL-3.0.
