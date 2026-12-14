package tw.fatminmin.xposed.minminguard.next;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.UserManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.zip.ZipFile;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import tw.fatminmin.xposed.minminguard.next.blocker.ActivityBlocking;
import tw.fatminmin.xposed.minminguard.next.blocker.ApiBlocking;
import tw.fatminmin.xposed.minminguard.next.blocker.Blocker;
import tw.fatminmin.xposed.minminguard.next.blocker.NameBlocking;
import tw.fatminmin.xposed.minminguard.next.blocker.UrlFiltering;
import tw.fatminmin.xposed.minminguard.next.blocker.Util;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Ad2iction;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.AdMarvel;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Adbert;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Adcolony;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Adfurikun;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Adtech;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Amazon;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Amobee;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Aotter;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.AppBrain;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Applovin;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Appnext;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.AppodealMRAID;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Avocarrot;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Bonzai;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Chartboost;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Clickforce;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Domob;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Facebook;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Flurry;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Freewheel;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.GoogleAdmob;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.GoogleGms;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.GoogleGmsDoubleClick;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Hodo;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Inmobi;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Intowow;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Ironsource;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.KuAd;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Madvertise;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.MasAd;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.MdotM;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Millennial;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.MoPub;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.MobFox;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Mobclix;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Nend;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Og;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Pangle;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.TencentGDT;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Mintegral;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Tapjoy;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Onelouder;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.OpenX;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.SmartAdserver;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.SourcekitMRAID;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Startapp;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.TWMads;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Tapfortap;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.UnityAds;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Vpadn;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Vpon;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Vungle;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Waystorm;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.Yandex;
import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.mAdserve;
import tw.fatminmin.xposed.minminguard.next.blocker.custom_mod.NextMedia;
import tw.fatminmin.xposed.minminguard.next.blocker.custom_mod.OneWeather;
import tw.fatminmin.xposed.minminguard.next.blocker.custom_mod.Viafree;
import tw.fatminmin.xposed.minminguard.next.blocker.custom_mod._2chMate;
import tw.fatminmin.xposed.minminguard.next.blocker.UrlPatternMatcher;
import android.database.Cursor;
import android.net.Uri;

public class Main implements IXposedHookZygoteInit, IXposedHookLoadPackage
{
    private static final String MY_PACKAGE_NAME = Main.class.getPackage().getName();
    private static final String QUERY_ALL_PACKAGES = "android.permission.QUERY_ALL_PACKAGES";

    private static String MODULE_PATH;
    public static Set<String> patterns = new HashSet<>();
    public static volatile UrlPatternMatcher urlPatternMatcher;
    public static Integer xposedVersionCode;
    public static XSharedPreferences pref;

    private static volatile AppSettings appSettings;

    private static final class AppSettings
    {
        final String mode;
        final boolean enabled;
        final boolean urlEnabled;
        final String userBlockPrefixes;

        AppSettings(
                String mode,
                boolean enabled,
                boolean urlEnabled,
                String userBlockPrefixes)
        {
            this.mode = mode;
            this.enabled = enabled;
            this.urlEnabled = urlEnabled;
            this.userBlockPrefixes = userBlockPrefixes;
        }
    }

    public static String getUserBlockPrefixes()
    {
        AppSettings settings = appSettings;

        return settings == null ? "" : settings.userBlockPrefixes;
    }

    /**
     * Accept the persistable read grant for this target application's settings URI.
     *
     * The provider offers the grant through SettingsUriGrantManager. This must run
     * inside the target application's process, using that application's Context,
     * before querying the non-exported settings provider.
     */
    private static void persistSettingsGrant(
            Context context,
            Uri settingsUri,
            String packageName)
    {
        if (context == null || settingsUri == null)
        {
            return;
        }

        /*
         * Keep this check for diagnostics only. On the tested Android 17 ROM,
         * checkUriPermission() can report DENIED for a newly re-issued grant
         * even though dumpsys shows the target URI grant. Do not use that
         * result to skip takePersistableUriPermission().
         */
        int permissionResult = context.checkUriPermission(
                settingsUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        );

        XposedBridge.log(
                "ReMinMinGuard: URI READ CHECK: package=" + packageName
                        + ", result="
                        + (permissionResult == android.content.pm.PackageManager.PERMISSION_GRANTED
                        ? "GRANTED" : "DENIED")
                        + ", uri=" + settingsUri
        );

        ContentResolver resolver = context.getContentResolver();

        try
        {
            // It is already persistent; no need to take it again on every app launch.
            for (UriPermission permission : resolver.getPersistedUriPermissions())
            {
                if (settingsUri.equals(permission.getUri())
                        && permission.isReadPermission())
                {
                    return;
                }
            }

            resolver.takePersistableUriPermission(
                    settingsUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
            );

            boolean persistedReadGrantFound = false;
            for (UriPermission permission : resolver.getPersistedUriPermissions())
            {
                if (settingsUri.equals(permission.getUri())
                        && permission.isReadPermission())
                {
                    persistedReadGrantFound = true;
                    break;
                }
            }

            XposedBridge.log(
                    "ReMinMinGuard: PERSISTABLE URI TAKE: package=" + packageName
                            + ", result=SUCCESS"
                            + ", persistedRead=" + persistedReadGrantFound
                            + ", uri=" + settingsUri
            );
        }
        catch (SecurityException e)
        {
            XposedBridge.log(
                    "ReMinMinGuard: PERSISTABLE URI TAKE: package=" + packageName
                            + ", result=FAILED"
                            + ", exception=" + e
                            + ", uri=" + settingsUri
            );
        }
        catch (RuntimeException e)
        {
            XposedBridge.log(
                    "ReMinMinGuard: PERSISTABLE URI TAKE: package=" + packageName
                            + ", result=ERROR"
                            + ", exception=" + e
                            + ", uri=" + settingsUri
            );
        }
    }

    private static AppSettings readAppSettings(Context context, String packageName)
    {
        Uri settingsUri = Uri.parse(
                "content://tw.fatminmin.xposed.minminguard.next.settings/prefs/"
                        + Uri.encode(packageName)
        );
        //directly test provider visibility
        try
        {
            android.content.pm.ProviderInfo providerInfo =
                    context.getPackageManager().resolveContentProvider(
                            settingsUri.getAuthority(), 0);

            Util.log(MY_PACKAGE_NAME,
                    "SETTINGS PROVIDER VISIBILITY: package=" + packageName
                            + ", visible=" + (providerInfo != null)
                            + (providerInfo == null ? ""
                            : ", providerPackage=" + providerInfo.packageName
                            + ", exported=" + providerInfo.exported));
        }
        catch (Throwable e)
        {
            Util.log(MY_PACKAGE_NAME,
                    "SETTINGS PROVIDER VISIBILITY ERROR for "
                            + packageName + ": " + e);
        }
        //directly test provider visibility

        // Accept this target's persistable read grant before querying the provider.
        persistSettingsGrant(context, settingsUri, packageName);

        try (Cursor cursor = context.getContentResolver().query(
                settingsUri,
                null,
                null,
                null,
                null))
        {
            if (cursor == null)
            {
                XposedBridge.log(
                        "SETTINGS QUERY RESULT: cursor=NULL, uri=" + settingsUri
                );

                throw new IllegalStateException(
                        "Settings provider returned NULL cursor"
                );
            }

            int rowCount = cursor.getCount();
            boolean hasFirstRow = cursor.moveToFirst();

            XposedBridge.log(
                    "SETTINGS QUERY RESULT: cursor=NULL=false"
                            + ", rows=" + rowCount
                            + ", hasFirstRow=" + hasFirstRow
                            + ", uri=" + settingsUri
            );

            if (!hasFirstRow)
            {
                throw new IllegalStateException(
                        "Settings provider returned EMPTY cursor"
                );
            }

            String mode = cursor.getString(
                    cursor.getColumnIndexOrThrow("mode")
            );

            boolean enabled = cursor.getInt(
                    cursor.getColumnIndexOrThrow("enabled")
            ) == 1;

            boolean urlEnabled = cursor.getInt(
                    cursor.getColumnIndexOrThrow("url_enabled")
            ) == 1;

            String prefixes = cursor.getString(
                    cursor.getColumnIndexOrThrow("user_block_prefixes")
            );

            return new AppSettings(mode, enabled, urlEnabled, prefixes);
        }
    }

    public static Blocker[] blockers = {
            /* Popular adnetwork */
            new Ad2iction(), new Adbert(), new Adcolony(), new Adfurikun(), new AdMarvel(), new AppodealMRAID(), new GoogleAdmob(), new GoogleGms(), new Adtech(), new Amazon(), new Amobee(),
            new Aotter(), new AppBrain(), new Applovin(), new Appnext(), new Avocarrot(), new Bonzai(), new Chartboost(), new Clickforce(), new Domob(), new Facebook(),
            new Freewheel(), new Flurry(), new GoogleGmsDoubleClick(), new Hodo(), new Inmobi(), new Intowow(), new Ironsource(), new KuAd(), new mAdserve(), new Madvertise(),
            new MasAd(), new MdotM(), new Millennial(), new Mobclix(), new MobFox(), new MoPub(), new Nend(), new Og(), new Onelouder(), new OpenX(), new SmartAdserver(), new SourcekitMRAID(),
            new Startapp(), new Tapfortap(), new TWMads(), new UnityAds(), new Vpadn(), new Vpon(), new Vungle(), new Waystorm(), new Yandex(),
            /* Modern SDKs */
            new Pangle(), new Mintegral(), new Tapjoy(), new TencentGDT(),
            /* Custom Mod*/
    };

    private static boolean isEnabled(SharedPreferences pref, String pkgName)
    {
        if (pref == null || pkgName == null)
        {
            return false;
        }

        String mode = pref.getString(
                Common.KEY_MODE,
                Common.VALUE_MODE_BLACKLIST
        );

        if (Common.VALUE_MODE_AUTO.equals(mode))
        {
            return true;
        }
        else if (Common.VALUE_MODE_BLACKLIST.equals(mode))
        {
            return pref.getBoolean(pkgName, false);
        }
        else if (Common.VALUE_MODE_WHITELIST.equals(mode))
        {
            return !pref.getBoolean(Common.getWhiteListKey(pkgName), false);
        }

        // Unknown preference mode: fail safely.
        return false;
    }

    private static void appSpecific(String packageName, LoadPackageParam lpparam)
    {
        _2chMate.handleLoadPackage(packageName, lpparam);
        OneWeather.handleLoadPackage(packageName, lpparam);
        NextMedia.handleLoadPackage(packageName, lpparam);
        Viafree.handleLoadPackage(packageName, lpparam);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void initZygote(StartupParam startupParam) throws Throwable
    {
        try
        {
            xposedVersionCode = XposedBridge.getXposedVersion();
        }
        catch (Exception e)
        {
            xposedVersionCode = XposedBridge.XPOSED_BRIDGE_VERSION;
        }

        MODULE_PATH = startupParam.modulePath;

        /* Load the host / url-filtering pattern lists from our own APK.
           The original code used XModuleResources which only works on legacy
           Xposed (< API 90); on LSPosed / Vector the pattern lists were never
           loaded, silently disabling URL filtering. Reading the assets straight
           from the module APK works on every framework. */
        UnpackResources();

        try
        {
            urlPatternMatcher = new UrlPatternMatcher(patterns);

            Util.log(MY_PACKAGE_NAME,
                    "URL pattern matcher ready: patterns=" + patterns.size());
        }
        catch (Exception e)
        {
            urlPatternMatcher = null;

            Util.log(MY_PACKAGE_NAME,
                    "Failed to build URL pattern matcher: " + e);
        }

        Util.notifyWorker = Executors.newSingleThreadExecutor();
        pref = new XSharedPreferences(MY_PACKAGE_NAME, Common.MOD_PREFS);
    }

    private void UnpackResources()
    {
        try
        {
            addPatternsFromAsset("host/output_file");
            addPatternsFromAsset("host/mmg_pattern");
        }
        catch (Exception e)
        {
            Util.log(MY_PACKAGE_NAME, "Failed to load pattern lists: " + e);
        }
    }

    private void addPatternsFromAsset(String assetPath)
    {
        try (ZipFile zip = new ZipFile(new File(MODULE_PATH)))
        {
            InputStream in = zip.getInputStream(zip.getEntry("assets/" + assetPath));
            if (in != null)
            {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1)
                {
                    bos.write(buf, 0, n);
                }
                in.close();

                String decoded = new String(bos.toByteArray(), "UTF-8");
                String[] sUrls = decoded.split("\\r?\\n");
                Collections.addAll(patterns, sUrls);
                Util.log(MY_PACKAGE_NAME, "Loaded " + sUrls.length + " patterns from " + assetPath);
            }
        }
        catch (Exception e)
        {
            Util.log(MY_PACKAGE_NAME, "Failed to read " + assetPath + ": " + e);
        }
    }

    @Override
    public void handleLoadPackage(final LoadPackageParam lpparam)
    {

        /**
         * https://developer.android.com/about/versions/11/privacy/package-visibility
         * API30 adds new restrictions limiting apps from seeing our custom content provider at
         * content://tw.fatminmin.xposed.minminguard.next/ used to report back ad networks and removed ads.
         *
         * To get around this the hooked app needs QUERY_ALL_PACKAGES. This hack dynamically adds that
         * permission to every app MinMinGuard is enabled for, right before the permission state is
         * (re-)restored by PackageManager, so it gets granted like a manifest-declared permission.
         *
         * Note that this requires hooking the system framework ("android" scope) and a reboot / app
         * reinstall after enabling an app in MinMinGuard.
         *
         * The hook must survive framework changes:
         *   - Android 11-14: com.android.server.pm.permission.PermissionManagerService
         *                    restorePermissionState(SettingBase setting, boolean replace, ...)
         *   - Android 15/16/17: implementation split into PermissionManagerServiceImpl, first
         *                    argument is now the AndroidPackage interface (getPackageName() /
         *                    getRequestedPermissions()) instead of a PackageSetting object.
         * We hook every overload of "restorePermissionState" on both class names and read the
         * package data defensively (interface method first, then plain field).
         */
        if (lpparam.packageName.equals("android")) {
            hookFrameworkStatus(lpparam);

            if (Build.VERSION.SDK_INT > 29) {
                hookRestorePermissionState(lpparam, "com.android.server.pm.permission.PermissionManagerServiceImpl");
                hookRestorePermissionState(lpparam, "com.android.server.pm.permission.PermissionManagerService");
            }
        }

        /**
         * https://developer.android.com/reference/android/app/Application.html#onCreate()
         * wait for the app started to get remote preferences
         */
        XposedHelpers.findAndHookMethod("android.app.Application", lpparam.classLoader, "onCreate", new XC_MethodHook()
        {
            @Override
            protected void afterHookedMethod(MethodHookParam param)
            {
                final String packageName = lpparam.packageName;
                Context context = Util.getCurrentApplication();

                if (null == context)
                {
                    Util.log(packageName, "failed to get context");
                    return;
                }

                // Load this application's settings through MinMinSettingsProvider.
                AppSettings settings;

                try
                {
                    settings = readAppSettings(context, packageName);
                    appSettings = settings;

                    Util.log(MY_PACKAGE_NAME,
                            "SETTINGS BRIDGE LOADED: package=" + packageName
                                    + ", mode=" + settings.mode
                                    + ", enabled=" + settings.enabled
                                    + ", urlEnabled=" + settings.urlEnabled
                                    + ", prefixes=" + settings.userBlockPrefixes);


                }


                catch (Throwable e)
                {
                    appSettings = null;

                    Util.log(MY_PACKAGE_NAME,
                            "SETTINGS BRIDGE ERROR for " + packageName + ": " + e);

                    return;
                }

                if (settings.enabled)
                {
                    Util.log(packageName, "is enabled for MinMinGuard");

                    // Api based blocking
                    ApiBlocking.handle(packageName, lpparam, param);
                    appSpecific(packageName, lpparam);

                    // Name based blocking
                    NameBlocking.nameBasedBlocking(packageName, lpparam);

                    // Full-screen interstitial / rewarded activity killer
                    ActivityBlocking.blockInterstitialActivities(packageName, lpparam);

                    // url filtering
                    if (settings.urlEnabled)
                    {
                        UrlFiltering.removeWebViewAds(packageName, lpparam);
                    }
                }
            }
        });
    }

    /**
     * Report successful injection into system_server after its other services start.
     * The separate provider accepts reports only from system UID and requires DUMP permission.
     */
    private static void hookFrameworkStatus(final LoadPackageParam lpparam)
    {
        try
        {
            Class<?> systemServerClass = XposedHelpers.findClass(
                    "com.android.server.SystemServer",
                    lpparam.classLoader
            );

            Set<XC_MethodHook.Unhook> hooks = XposedBridge.hookAllMethods(
                    systemServerClass,
                    "startOtherServices",
                    new XC_MethodHook()
                    {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param)
                        {
                            try
                            {
                                final Context systemContext = (Context) XposedHelpers.getObjectField(
                                        param.thisObject,
                                        "mSystemContext"
                                );
                                if (systemContext == null)
                                {
                                    XposedBridge.log("ReMinMinGuard: startOtherServices ran, but mSystemContext is null");
                                    return;
                                }

                                reportFrameworkStatusWhenUserUnlocked(systemContext);
                            }
                            catch (Throwable e)
                            {
                                XposedBridge.log("ReMinMinGuard: error after startOtherServices: " + e);
                            }
                        }
                    }
            );

            if (hooks == null || hooks.isEmpty())
            {
                XposedBridge.log("ReMinMinGuard: ERROR - no startOtherServices methods were hooked");
            }
        }
        catch (Throwable e)
        {
            XposedBridge.log("ReMinMinGuard: unable to install SystemServer status hook: " + e);
        }
    }

    /**
     * A normal app ContentProvider is not available during Direct Boot unless it is
     * explicitly marked directBootAware. We deliberately keep this provider non-direct-boot-aware
     * because the app's Application class reads credential-protected preferences. Instead,
     * wait for ACTION_USER_UNLOCKED and then ask system_server to report the successful hook.
     */
    private static void reportFrameworkStatusWhenUserUnlocked(final Context systemContext)
    {
        try
        {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N)
            {
                reportFrameworkStatus(systemContext);
                return;
            }

            final UserManager userManager = (UserManager) systemContext.getSystemService(Context.USER_SERVICE);
            if (userManager == null)
            {
                XposedBridge.log("ReMinMinGuard: UserManager unavailable; cannot defer framework report");
                return;
            }

            if (userManager.isUserUnlocked())
            {
                reportFrameworkStatus(systemContext);
                return;
            }

            final java.util.concurrent.atomic.AtomicBoolean reportStarted =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            final BroadcastReceiver unlockReceiver = new BroadcastReceiver()
            {
                @Override
                public void onReceive(Context context, Intent intent)
                {
                    if (reportStarted.compareAndSet(false, true))
                    {
                        try
                        {
                            context.unregisterReceiver(this);
                        }
                        catch (Throwable ignored)
                        {
                        }
                        reportFrameworkStatus(systemContext);
                    }
                }
            };

            IntentFilter filter = new IntentFilter(Intent.ACTION_USER_UNLOCKED);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            {
                systemContext.registerReceiver(unlockReceiver, filter, Context.RECEIVER_EXPORTED);
            }
            else
            {
                systemContext.registerReceiver(unlockReceiver, filter);
            }


            // Close the small race where the user unlocks between the first check and registration.
            if (userManager.isUserUnlocked() && reportStarted.compareAndSet(false, true))
            {
                try
                {
                    systemContext.unregisterReceiver(unlockReceiver);
                }
                catch (Throwable ignored)
                {
                }
                reportFrameworkStatus(systemContext);
            }
        }
        catch (Throwable e)
        {
            XposedBridge.log("ReMinMinGuard: unable to wait for user unlock: " + e);
        }
    }

    private static void reportFrameworkStatus(final Context systemContext)
    {
        Thread reporter = new Thread(() ->
        {
            try
            {
                Bundle result = systemContext.getContentResolver().call(
                        Uri.parse("content://tw.fatminmin.xposed.minminguard.next.frameworkstatus"),
                        FrameworkStatusProvider.METHOD_REPORT_ACTIVE,
                        null,
                        null
                );
                if (result == null || !result.getBoolean("saved", false))
                {
                    XposedBridge.log("ReMinMinGuard: framework status provider did not confirm marker persistence");
                }
            }
            catch (Throwable e)
            {
                XposedBridge.log("ReMinMinGuard: framework status provider call failed: " + e);
            }
        }, "ReMinMinGuard-FrameworkStatus");
        reporter.setDaemon(true);
        reporter.start();
    }

    /**
     * Hooks every overload of {@code restorePermissionState} on the given PermissionManager
     * implementation class and injects QUERY_ALL_PACKAGES into the package's requested permissions.
     */
    private static void hookRestorePermissionState(final LoadPackageParam lpparam, final String className)
    {
        try
        {
            Class<?> clazz = XposedHelpers.findClass(className, lpparam.classLoader);
            XposedBridge.hookAllMethods(clazz, "restorePermissionState", new XC_MethodHook()
            {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable
                {
                    Object pkg = param.args[0];
                    if (pkg == null) return;

                    String pkgName = null;
                    try
                    {
                        pkgName = (String) XposedHelpers.callMethod(pkg, "getPackageName");
                    }
                    catch (Throwable ignored)
                    {
                    }
                    if (pkgName == null)
                    {
                        try
                        {
                            pkgName = (String) XposedHelpers.getObjectField(pkg, "packageName");
                        }
                        catch (Throwable ignored)
                        {
                        }
                    }

                    if (pkgName == null || !isEnabled(pref, pkgName)) return;

                    Object permissionsObj = null;
                    /* Concrete implementation classes usually keep a mutable ArrayList/HashSet field
                       (PackageSetting on A11-14, AndroidPackageImpl on A15+). Fall back to the
                       interface accessor. Note: on A16+ getRequestedPermissions() returns a Set, on
                       A11-15 a List - always handle it as a generic Collection. */
                    try
                    {
                        permissionsObj = XposedHelpers.getObjectField(pkg, "requestedPermissions");
                    }
                    catch (Throwable ignored)
                    {
                    }
                    if (permissionsObj == null)
                    {
                        try
                        {
                            permissionsObj = XposedHelpers.callMethod(pkg, "getRequestedPermissions");
                        }
                        catch (Throwable ignored)
                        {
                        }
                    }

                    if (permissionsObj instanceof Collection)
                    {
                        Collection<?> permissions = (Collection<?>) permissionsObj;
                        if (!permissions.contains(QUERY_ALL_PACKAGES))
                        {
                            try
                            {
                                ((Collection<String>) permissions).add(QUERY_ALL_PACKAGES);
                                Util.log(MY_PACKAGE_NAME, "Added " + QUERY_ALL_PACKAGES + " to " + pkgName);
                            }
                            catch (UnsupportedOperationException | ClassCastException e)
                            {
                                Util.log(MY_PACKAGE_NAME, "Could not add QUERY_ALL_PACKAGES to " + pkgName + ": " + e);
                            }
                        }
                    }
                }
            });
        }
        catch (Throwable e)
        {
            Util.log(MY_PACKAGE_NAME, className + " -> " + e);
        }
    }
}
