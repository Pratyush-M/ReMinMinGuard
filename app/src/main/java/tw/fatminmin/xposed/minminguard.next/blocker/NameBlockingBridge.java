package tw.fatminmin.xposed.minminguard.next.blocker;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;


/**
 * LSPlant replacement for the legacy Xposed NameBlocking implementation.
 *
 * It preserves the v3 view-class and prefix matching rules while installing
 * process-local hooks on ViewGroup.addView, Activity.setContentView and
 * LayoutInflater.inflate through the native LSPlant adapter.
 */
public final class NameBlockingBridge {
    private static final String TAG = "ReMinMinGuard-NameBlocker";
    private static final Uri REPORT_URI = Uri.parse(
            "content://tw.fatminmin.xposed.minminguard.next/");
    private static final Uri SETTINGS_BASE_URI = Uri.parse(
            "content://tw.fatminmin.xposed.minminguard.next.settings/prefs/");

    private static final String KEY_PACKAGE = "PKG_NAME";
    private static final String KEY_NETWORK = "AD_NETWORKS";
    private static final String KEY_BLOCK_COUNT = "BLOCK_NUM";
    private static final String ONE_WEATHER_PACKAGE = "com.handmark.expressweather";
    private static final String ONE_WEATHER_BILLING_CLASS =
            "com.handmark.expressweather.billing.BillingUtils";
    private static final String VIAFREE_PACKAGE_TOKEN = "viafree.android";
    private static final String VIAFREE_AD_CLASS =
            "com.viafree.android.videoplayer.ad.models.Freewheel";
    private static final String TWO_CH_MATE_PACKAGE = "jp.co.airfront.android.a2chMate";
    private static final String TWO_CH_MATE_AD_VIEW =
            "jp.syoboi.a2chMate.view.MyAdView";
    private static final float MAX_PARENT_HEIGHT_DP = 51f;
    private static final long REPORT_DEDUP_WINDOW_MS = 1200L;

    private static final ExecutorService REPORTER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "RMMG-NameBlock-Reporter");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Banner identifiers extracted from the same 56-entry Main.blockers registry.
     * Keep these as data rather than instantiating legacy Blocker subclasses: a
     * few of those classes reference Xposed-only types that are not present in a
     * Zygisk-selected app process.
     */
    private static final BannerRule[] BANNER_RULES = {
            new BannerRule("Ad2iction", "com.ad2iction.mobileads.Ad2ictionView", "com.ad2iction.mobileads"),
            new BannerRule("Adbert", "com.adbert.AdbertADView", "com.adbert"),
            new BannerRule("Adfurikun", "jp.tjkapp.adfurikunsdk.AdfurikunBase", "jp.tjkapp.adfurikunsdk"),
            new BannerRule("AdMarvel", "com.admarvel.android.ads.AdMarvelView", "com.admarvel.android.ads"),
            new BannerRule("AppodealMRAID", "com.appodeal.iab.mraid.MRAIDView", "com.appodeal.iab.mraid"),
            new BannerRule("GoogleAdmob", "com.google.ads.AdView", "com.google.ads"),
            new BannerRule("GoogleGms", "com.google.android.gms.ads.AdView", "com.google.android.gms.ads"),
            new BannerRule("Adtech", "com.adtech.mobilesdk.publisher.view.AdtechBannerView", "com.adtech.mobilesdk.publisher.view"),
            new BannerRule("Amazon", "com.amazon.device.ads.AdLayout", "com.amazon.device.ads"),
            new BannerRule("Amobee", "com.amobee.adsdk.AdManager", "com.amobee.adsdk"),
            new BannerRule("Aotter", null, "com.aotter.net.trek.ads"),
            new BannerRule("AppBrain", "com.appbrain.AppBrainBanner", null),
            new BannerRule("Avocarrot", null, "com.avocarrot.androidsdk"),
            new BannerRule("Bonzai", "com.bonzai.view.BonzaiAdView", "com.bonzai.view"),
            new BannerRule("Chartboost", "com.chartboost.sdk.Chartboost", "com.chartboost.sdk"),
            new BannerRule("Clickforce", "com.adcustom.sdk.ads.AdBanner", "com.adcustom.sdk.ads"),
            new BannerRule("Domob", "cn.domob.android.ads.DomobAdView", "cn.domob.android.ads"),
            new BannerRule("Facebook", "com.facebook.ads.AdView", "com.facebook.ads"),
            new BannerRule("Flurry", "com.flurry.android.FlurryAds", "com.flurry.android"),
            new BannerRule("GoogleGmsDoubleClick", "com.google.android.gms.ads.doubleclick.PublisherAdView", "com.google.android.gms.ads.doubleclick"),
            new BannerRule("Hodo", "com.hodo.HodoADView", "com.hodo"),
            new BannerRule("Inmobi", "com.inmobi.ads.IMBanner", "com.inmobi.ads"),
            new BannerRule("Intowow", "com.intowow.sdk.BannerAD", "com.intowow.sdk"),
            new BannerRule("KuAd", "com.waystorm.ads.WSAdBanner", "com.waystorm.ads"),
            new BannerRule("mAdserve", "com.adsdk.sdk.banner.InAppWebView", "com.adsdk.sdk.banner"),
            new BannerRule("Madvertise", "de.madvertise.android.sdk.MadvertiseMraidView", "de.madvertise.android.sdk"),
            new BannerRule("MasAd", "mediba.ad.sdk.android.openx.MasAdView", "mediba.ad.sdk.android.openx"),
            new BannerRule("MdotM", "com.mdotm.android.view.MdotMAdView", "com.mdotm.android.view"),
            new BannerRule("Millennial", "com.millennialmedia.android.MMAdView", "com.millennialmedia.android"),
            new BannerRule("Mobclix", "com.mobclix.android.sdk.MobclixMMABannerXLAdView", "com.mobclix.android.sdk"),
            new BannerRule("MobFox", "com.adsdk.sdk.waterfall.Banner", "com.adsdk.sdk.waterfall"),
            new BannerRule("MoPub", "com.mopub.mobileads.MoPubView", "com.mopub.mobileads"),
            new BannerRule("Nend", "net.nend.android.NendAdView", "net.nend.android"),
            new BannerRule("Og", "com.og.wa.AdWebView", "com.og.wa"),
            new BannerRule("Onelouder", "com.onelouder.adlib.AdView", "com.onelouder.adlib"),
            new BannerRule("OpenX", "com.openx.ad.mobile.sdk.interfaces.OXMAdBannerView", "com.openx.ad.mobile.sdk.interfaces"),
            new BannerRule("SmartAdserver", "com.smartadserver.android.library.ui.SASAdView", "com.smartadserver.android.library.ui"),
            new BannerRule("SourcekitMRAID", "org.nexage.sourcekit.mraid.MRAIDView", "org.nexage.sourcekit.mraid"),
            new BannerRule("Startapp", "com.startapp.android.publish.HtmlAd", "com.startapp.android.publish"),
            new BannerRule("Tapfortap", "com.tapfortap.AdView", "com.tapfortap"),
            new BannerRule("TWMads", "com.taiwanmobile.pt.adp.view.TWMAdView", "com.taiwanmobile.pt.adp.view"),
            new BannerRule("Vpadn", "com.vpadn.ads.VpadnBanner", "com.vpadn.ads"),
            new BannerRule("Vpon", "com.vpon.ads.VponBanner", "com.vpon.ads"),
            new BannerRule("Waystorm", "com.waystorm.ads.WSAdBanner", "com.waystorm.ads"),
            new BannerRule("Yandex", "com.yandex.mobile.ads.AdView", "com.yandex.mobile.ads"),
            new BannerRule("Pangle", null, "com.bytedance.sdk.openadsdk"),
            new BannerRule("Mintegral", "com.mintegral.msdk.out.BannerView", "com.mintegral.msdk"),
            new BannerRule("Tapjoy", "com.tapjoy.TJAdView", "com.tapjoy"),
            new BannerRule("TencentGDT", "com.qq.e.ads.banner2.UnifiedBannerView", "com.qq.e")
    };

    private static final class BannerRule {
        final String name;
        final String banner;
        final String prefix;

        BannerRule(String name, String banner, String prefix) {
            this.name = name;
            this.banner = banner;
            this.prefix = prefix;
        }
    }

    private final Context targetContext;
    private final String targetPackage;
    private final ClassLoader targetClassLoader;
    private final List<String> userPrefixes = new ArrayList<>();
    private final Set<String> reportedNetworks = ConcurrentHashMap.newKeySet();
    private final Map<View, Long> recentlyReportedViews =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final int oneWeatherAdViewId;
    private final int oneWeatherShareAdCoverId;
    private final ThreadLocal<IdentityHashMap<View, Integer>> addViewDepth =
            ThreadLocal.withInitial(IdentityHashMap::new);

    private native boolean nativeInstallHook(
            Object targetExecutable, Object callbackObject, Method callbackMethod);

    public NameBlockingBridge(Context targetContext, String targetPackage,
                              ClassLoader targetClassLoader) {
        if (targetContext == null || targetPackage == null || targetPackage.isEmpty()
                || targetClassLoader == null) {
            throw new IllegalArgumentException("Name blocking runtime context is incomplete");
        }
        Context appContext = targetContext.getApplicationContext();
        this.targetContext = appContext != null ? appContext : targetContext;
        this.targetPackage = targetPackage;
        this.targetClassLoader = targetClassLoader;
        if (ONE_WEATHER_PACKAGE.equals(targetPackage)) {
            oneWeatherAdViewId = this.targetContext.getResources().getIdentifier(
                    "adview", "id", ONE_WEATHER_PACKAGE);
            oneWeatherShareAdCoverId = this.targetContext.getResources().getIdentifier(
                    "share_ad_cover", "id", ONE_WEATHER_PACKAGE);
        } else {
            oneWeatherAdViewId = 0;
            oneWeatherShareAdCoverId = 0;
        }
        loadCustomPrefixes();
    }

    /** Called by the native worker after registering nativeInstallHook(). */
    public boolean install() {
        Class<?> viewGroupClass = resolveFrameworkClass("android.view.ViewGroup");
        Class<?> activityClass = resolveFrameworkClass("android.app.Activity");
        Class<?> inflaterClass = resolveFrameworkClass("android.view.LayoutInflater");
        if (viewGroupClass == null || activityClass == null || inflaterClass == null) {
            Log.e(TAG, "event=name_blocking_install_result success=0 reason=framework_class_missing"
                    + " package=" + targetPackage);
            return false;
        }

        int addViewDiscovered = 0;
        int addViewInstalled = 0;
        int setContentViewDiscovered = 0;
        int setContentViewInstalled = 0;
        int inflateDiscovered = 0;
        int inflateInstalled = 0;

        for (Method method : safeDeclaredMethods(viewGroupClass)) {
            if (!"addView".equals(method.getName()) || Modifier.isStatic(method.getModifiers())
                    || method.getParameterTypes().length == 0
                    || !View.class.isAssignableFrom(method.getParameterTypes()[0])) {
                continue;
            }
            addViewDiscovered++;
            if (installMethod(method, HookCallback.KIND_ADD_VIEW)) addViewInstalled++;
        }

        for (Method method : safeDeclaredMethods(activityClass)) {
            if (!"setContentView".equals(method.getName())
                    || Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            setContentViewDiscovered++;
            if (installMethod(method, HookCallback.KIND_SET_CONTENT_VIEW)) {
                setContentViewInstalled++;
            }
        }

        for (Method method : safeDeclaredMethods(inflaterClass)) {
            if (!"inflate".equals(method.getName()) || Modifier.isStatic(method.getModifiers())
                    || !View.class.isAssignableFrom(method.getReturnType())) {
                continue;
            }
            inflateDiscovered++;
            if (installMethod(method, HookCallback.KIND_INFLATE)) inflateInstalled++;
        }

        int customHooksInstalled = installCustomModHooks();

        boolean success = addViewInstalled > 0
                && setContentViewInstalled > 0
                && inflateInstalled > 0;
        Log.i(TAG, "event=name_blocking_install_summary package=" + targetPackage
                + " add_view=" + addViewInstalled + "/" + addViewDiscovered
                + " set_content_view=" + setContentViewInstalled + "/" + setContentViewDiscovered
                + " inflate=" + inflateInstalled + "/" + inflateDiscovered
                + " custom_prefixes=" + userPrefixes.size()
                + " custom_mod_hooks=" + customHooksInstalled
                + " oneweather_adview_id=" + oneWeatherAdViewId
                + " oneweather_share_ad_cover_id=" + oneWeatherShareAdCoverId
                + " success=" + (success ? 1 : 0));
        return success;
    }

    /** Install app-specific v3 custom rules using the same LSPlant adapter. */
    private int installCustomModHooks() {
        int installed = 0;
        if (ONE_WEATHER_PACKAGE.equals(targetPackage)) {
            installed += installOneWeatherBillingHook();
            Log.i(TAG, "event=custom_mod_oneweather_layout_ready package=" + targetPackage
                    + " adview_id=" + oneWeatherAdViewId
                    + " share_ad_cover_id=" + oneWeatherShareAdCoverId);
        }
        if (targetPackage.contains(VIAFREE_PACKAGE_TOKEN)) {
            installed += installViafreeHook();
        }
        // 2chMate uses the already-installed ViewGroup.addView hook; its exact
        // MyAdView suppression is handled in HookCallback without affecting counts.
        if (TWO_CH_MATE_PACKAGE.equals(targetPackage)) {
            Log.i(TAG, "event=custom_mod_2chmate_ready package=" + targetPackage
                    + " ad_view=" + TWO_CH_MATE_AD_VIEW);
        }
        return installed;
    }

    private int installOneWeatherBillingHook() {
        Class<?> billingClass;
        try {
            billingClass = Class.forName(ONE_WEATHER_BILLING_CLASS, false, targetClassLoader);
        } catch (Throwable error) {
            Log.w(TAG, "event=custom_mod_oneweather_class_missing package=" + targetPackage,
                    error);
            return 0;
        }

        int discovered = 0;
        int installed = 0;
        for (Method method : safeDeclaredMethods(billingClass)) {
            if (!"isPurchased".equals(method.getName())) continue;
            Class<?> returnType = method.getReturnType();
            if (returnType != boolean.class && returnType != Boolean.class) continue;
            discovered++;
            if (installMethod(method, HookCallback.KIND_ONEWEATHER_PURCHASE)) installed++;
        }
        Log.i(TAG, "event=custom_mod_oneweather_billing package=" + targetPackage
                + " installed=" + installed + "/" + discovered);
        return installed;
    }

    private int installViafreeHook() {
        Class<?> freewheelClass;
        try {
            freewheelClass = Class.forName(VIAFREE_AD_CLASS, false, targetClassLoader);
        } catch (Throwable error) {
            Log.w(TAG, "event=custom_mod_viafree_class_missing package=" + targetPackage,
                    error);
            return 0;
        }

        for (Method method : safeDeclaredMethods(freewheelClass)) {
            if ("f".equals(method.getName()) && method.getParameterTypes().length == 0) {
                boolean installed = installMethod(method, HookCallback.KIND_VIAFREE_AD_LIST);
                Log.i(TAG, "event=custom_mod_viafree_hook package=" + targetPackage
                        + " installed=" + (installed ? 1 : 0)
                        + " target=" + method.toGenericString());
                return installed ? 1 : 0;
            }
        }
        Log.w(TAG, "event=custom_mod_viafree_method_missing package=" + targetPackage
                + " class=" + VIAFREE_AD_CLASS + " method=f()");
        return 0;
    }

    private void applyOneWeatherLayoutRules(View root) {
        if (!ONE_WEATHER_PACKAGE.equals(targetPackage) || root == null) return;
        hideOneWeatherView(root, oneWeatherAdViewId, "adview");
        hideOneWeatherView(root, oneWeatherShareAdCoverId, "share_ad_cover");
    }

    private void hideOneWeatherView(View root, int viewId, String name) {
        if (viewId == 0) return;
        try {
            View adView = root.findViewById(viewId);
            if (adView != null && adView.getVisibility() != View.GONE) {
                adView.setVisibility(View.GONE);
                Log.i(TAG, "event=custom_mod_oneweather_view_hidden package=" + targetPackage
                        + " view=" + name + " id=" + viewId);
            }
        } catch (Throwable error) {
            Log.w(TAG, "event=custom_mod_oneweather_view_hide_failed package=" + targetPackage
                    + " view=" + name, error);
        }
    }

    private boolean isTwoChMateAdView(View view) {
        return TWO_CH_MATE_PACKAGE.equals(targetPackage) && view != null
                && TWO_CH_MATE_AD_VIEW.equals(view.getClass().getName());
    }

    private Class<?> resolveFrameworkClass(String name) {
        try {
            return Class.forName(name, false, targetClassLoader);
        } catch (Throwable error) {
            Log.w(TAG, "event=name_blocking_class_lookup_failed package=" + targetPackage
                    + " class=" + name, error);
            return null;
        }
    }

    private Method[] safeDeclaredMethods(Class<?> type) {
        try {
            return type.getDeclaredMethods();
        } catch (Throwable error) {
            Log.w(TAG, "event=name_blocking_method_scan_failed package=" + targetPackage
                    + " class=" + type.getName(), error);
            return new Method[0];
        }
    }

    private boolean installMethod(Method target, int kind) {
        try {
            HookCallback callback = new HookCallback(this, kind);
            Method callbackMethod = HookCallback.class.getMethod("onHook", Object[].class);
            boolean installed = nativeInstallHook(target, callback, callbackMethod);
            if (installed) {
                Log.i(TAG, "event=name_blocking_hook_installed package=" + targetPackage
                        + " kind=" + kind + " target=" + target.toGenericString());
            } else {
                Log.w(TAG, "event=name_blocking_hook_failed package=" + targetPackage
                        + " kind=" + kind + " target=" + target.toGenericString());
            }
            return installed;
        } catch (Throwable error) {
            Log.w(TAG, "event=name_blocking_hook_exception package=" + targetPackage
                    + " target=" + target.toGenericString(), error);
            return false;
        }
    }

    private void loadCustomPrefixes() {
        Uri settingsUri = SETTINGS_BASE_URI.buildUpon().appendPath(targetPackage).build();
        try (Cursor cursor = targetContext.getContentResolver().query(
                settingsUri, new String[]{"user_block_prefixes"}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) {
                Log.d(TAG, "event=custom_prefix_query_empty package=" + targetPackage);
                return;
            }
            int index = cursor.getColumnIndex("user_block_prefixes");
            if (index < 0) {
                Log.w(TAG, "event=custom_prefix_column_missing package=" + targetPackage);
                return;
            }
            String value = cursor.getString(index);
            if (value == null || value.isEmpty()) return;
            for (String line : value.split("\\r?\\n")) {
                String prefix = line.trim();
                if (!prefix.isEmpty() && !userPrefixes.contains(prefix)) {
                    userPrefixes.add(prefix);
                }
            }
        } catch (Throwable error) {
            Log.w(TAG, "event=custom_prefix_query_failed package=" + targetPackage, error);
        }
    }

    private boolean isAdView(View view) {
        if (view == null) return false;
        String className = view.getClass().getName();
        if (className.startsWith("android")) return false;

        // Preserve the legacy Google Ads special case (it intentionally does not
        // emit a separate AD_NETWORKS event, matching the v3 implementation).
        if (className.startsWith("com.google.ads")) return true;

        for (String prefix : userPrefixes) {
            if (className.startsWith(prefix)) {
                reportAdNetwork("Custom");
                return true;
            }
        }

        for (BannerRule rule : BANNER_RULES) {
            if ((rule.banner != null && rule.banner.equals(className))
                    || (rule.prefix != null && className.startsWith(rule.prefix))) {
                reportAdNetwork(rule.name);
                return true;
            }
        }
        return false;
    }

    private void handleCandidate(View view, boolean countBlock) {
        if (view == null || !isAdView(view)) return;
        if (countBlock && shouldReportView(view)) reportBlockedView();
        collapseAdView(view, true, MAX_PARENT_HEIGHT_DP);
        Log.d(TAG, "event=ad_view_collapsed package=" + targetPackage
                + " class=" + view.getClass().getName());
    }

    private boolean shouldReportView(View view) {
        long now = SystemClock.elapsedRealtime();
        synchronized (recentlyReportedViews) {
            Long previous = recentlyReportedViews.get(view);
            if (previous != null && now - previous < REPORT_DEDUP_WINDOW_MS) return false;
            recentlyReportedViews.put(view, now);
            return true;
        }
    }

    private void scanInflatedTree(View root) {
        if (root == null) return;
        applyOneWeatherLayoutRules(root);
        handleCandidate(root, true);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            int childCount = group.getChildCount();
            for (int i = 0; i < childCount; i++) {
                scanInflatedTree(group.getChildAt(i));
            }
        }
    }

    private void scanActivityContent(Activity activity) {
        if (activity == null) return;
        try {
            if (activity.getWindow() == null) return;
            View decor = activity.getWindow().getDecorView();
            View root = decor == null ? null : decor.findViewById(android.R.id.content);
            scanInflatedTree(root);
        } catch (Throwable error) {
            Log.w(TAG, "event=set_content_view_scan_failed package=" + targetPackage, error);
        }
    }

    private void collapseAdView(View view, boolean first, float heightLimitDp) {
        if (view == null) return;
        try {
            float density = view.getResources().getDisplayMetrics().density;
            float heightDp = density > 0f ? view.getHeight() / density : 0f;
            if (first || (heightDp > 0f && heightDp <= heightLimitDp)) {
                ViewGroup.LayoutParams params = view.getLayoutParams();
                if (params == null) {
                    params = new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 0);
                } else {
                    params.height = 0;
                }
                view.setLayoutParams(params);
            }
            view.post(() -> {
                try {
                    float currentDensity = view.getResources().getDisplayMetrics().density;
                    float currentHeightDp = currentDensity > 0f
                            ? view.getHeight() / currentDensity : 0f;
                    if (first || (currentHeightDp > 0f && currentHeightDp <= heightLimitDp)) {
                        ViewGroup.LayoutParams params = view.getLayoutParams();
                        if (params == null) {
                            params = new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, 0);
                        } else {
                            params.height = 0;
                        }
                        view.setLayoutParams(params);
                    }
                } catch (Throwable error) {
                    Log.w(TAG, "event=ad_view_deferred_collapse_failed package="
                            + targetPackage, error);
                }
            });

            ViewParent parent = view.getParent();
            if (parent instanceof ViewGroup) {
                collapseAdView((ViewGroup) parent, false, heightLimitDp);
            }
        } catch (Throwable error) {
            Log.w(TAG, "event=ad_view_collapse_failed package=" + targetPackage
                    + " class=" + view.getClass().getName(), error);
        }
    }

    private void reportAdNetwork(String network) {
        if (network == null || network.isEmpty() || !reportedNetworks.add(network)) return;
        submitProviderUpdate(KEY_NETWORK, network);
    }

    private void reportBlockedView() {
        submitProviderUpdate(KEY_BLOCK_COUNT, 1);
    }

    private void submitProviderUpdate(String key, Object value) {
        try {
            REPORTER.execute(() -> {
                try {
                    ContentValues values = new ContentValues();
                    values.put(KEY_PACKAGE, targetPackage);
                    if (value instanceof Integer) values.put(key, (Integer) value);
                    else values.put(key, String.valueOf(value));
                    targetContext.getContentResolver().update(REPORT_URI, values, null, null);
                } catch (Throwable error) {
                    Log.w(TAG, "event=provider_update_failed package=" + targetPackage
                            + " field=" + key, error);
                }
            });
        } catch (Throwable error) {
            Log.w(TAG, "event=provider_update_enqueue_failed package=" + targetPackage
                    + " field=" + key, error);
        }
    }

    private boolean enterAddView(View view) {
        IdentityHashMap<View, Integer> depths = addViewDepth.get();
        Integer depth = depths.get(view);
        int next = depth == null ? 1 : depth + 1;
        depths.put(view, next);
        return next == 1;
    }

    private void exitAddView(View view) {
        IdentityHashMap<View, Integer> depths = addViewDepth.get();
        Integer depth = depths.get(view);
        if (depth == null || depth <= 1) depths.remove(view);
        else depths.put(view, depth - 1);
        if (depths.isEmpty()) addViewDepth.remove();
    }

    private Object invokeOriginal(Method backup, Object[] args) throws Throwable {
        if (backup == null) throw new IllegalStateException("LSPlant backup method is unavailable");
        if (args == null || args.length == 0) {
            throw new IllegalArgumentException("LSPlant callback arguments are missing");
        }
        Object[] callArguments = args.length > 1
                ? Arrays.copyOfRange(args, 1, args.length) : new Object[0];
        try {
            return backup.invoke(args[0], callArguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            throw cause == null ? error : cause;
        }
    }

    /** Per-method callback object. The native adapter supplies that method's LSPlant backup. */
    public static final class HookCallback {
        static final int KIND_ADD_VIEW = 1;
        static final int KIND_SET_CONTENT_VIEW = 2;
        static final int KIND_INFLATE = 3;
        static final int KIND_ONEWEATHER_PURCHASE = 4;
        static final int KIND_VIAFREE_AD_LIST = 5;

        private final NameBlockingBridge owner;
        private final int kind;
        private final CountDownLatch backupReady = new CountDownLatch(1);
        private volatile Method backup;

        HookCallback(NameBlockingBridge owner, int kind) {
            this.owner = owner;
            this.kind = kind;
        }

        public void setBackup(Method method) {
            if (method != null) {
                try {
                    method.setAccessible(true);
                } catch (Throwable ignored) {
                    // Keep the LSPlant generated backup and use best-effort reflection access.
                }
            }
            backup = method;
            backupReady.countDown();
        }

        /** LSPlant callback signature: Object callback(Object[] args). */
        public Object onHook(Object[] args) throws Throwable {
            if (!backupReady.await(1, TimeUnit.SECONDS)) {
                Log.e(TAG, "event=name_blocking_backup_not_ready kind=" + kind);
                return null;
            }
            Method original = backup;
            if (original == null) {
                Log.e(TAG, "event=name_blocking_backup_missing kind=" + kind);
                return null;
            }

            if (kind == KIND_ONEWEATHER_PURCHASE) {
                Log.d(TAG, "event=custom_mod_oneweather_purchase_bypassed package="
                        + owner.targetPackage);
                return Boolean.TRUE;
            }

            if (kind == KIND_VIAFREE_AD_LIST) {
                owner.reportBlockedView();
                Log.i(TAG, "event=custom_mod_viafree_ads_suppressed package="
                        + owner.targetPackage);
                return new ArrayList<Object>();
            }

            if (kind == KIND_ADD_VIEW) {
                View child = args != null && args.length > 1 && args[1] instanceof View
                        ? (View) args[1] : null;
                if (owner.isTwoChMateAdView(child)) {
                    Log.i(TAG, "event=custom_mod_2chmate_ad_view_suppressed package="
                            + owner.targetPackage + " class=" + TWO_CH_MATE_AD_VIEW);
                    return null;
                }
                if (child == null) return owner.invokeOriginal(original, args);

                boolean outerCall = owner.enterAddView(child);
                try {
                    owner.handleCandidate(child, outerCall);
                    Object result = owner.invokeOriginal(original, args);
                    owner.handleCandidate(child, false);
                    return result;
                } finally {
                    owner.exitAddView(child);
                }
            }

            if (kind == KIND_SET_CONTENT_VIEW) {
                Object result = owner.invokeOriginal(original, args);
                if (args != null && args.length > 0 && args[0] instanceof Activity) {
                    owner.scanActivityContent((Activity) args[0]);
                }
                return result;
            }

            if (kind == KIND_INFLATE) {
                Object result = owner.invokeOriginal(original, args);
                if (result instanceof View) owner.scanInflatedTree((View) result);
                return result;
            }

            return owner.invokeOriginal(original, args);
        }
    }
}
