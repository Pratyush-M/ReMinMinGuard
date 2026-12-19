package tw.fatminmin.xposed.minminguard.next.blocker;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.*;
import tw.fatminmin.xposed.minminguard.next.blocker.custom_mod.NextMedia;

/**
 * Production v4 runtime adapter for the v3 API-based ad-network rule registry.
 * It is loaded from ReMinMinGuard's APK into a selected target process, resolves
 * SDK methods with that process's ClassLoader and delegates the actual ART hook
 * installation to LSPlant through nativeInstallHook().
 */
public final class ApiBlockingRuntimeBridge {
    private static final String TAG = "ReMinMinGuard-ApiBlocker";
    private static final Uri PROVIDER_URI = Uri.parse("content://tw.fatminmin.xposed.minminguard.next/");
    private static final String KEY_PACKAGE = "PKG_NAME";
    private static final String KEY_NETWORK = "AD_NETWORKS";
    private static final String KEY_BLOCK_COUNT = "BLOCK_NUM";

    static final int BEHAVIOR_BLOCK = 0;
    static final int BEHAVIOR_BANNER = 1;

    private static final ExecutorService REPORTER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "RMMG-ApiBlock-Reporter");
        thread.setDaemon(true);
        return thread;
    });

    private final Context targetContext;
    private final String targetPackage;
    private final ClassLoader targetClassLoader;
    private final Set<String> registeredMethods = new HashSet<>();
    private final Set<String> reportedNetworks = new HashSet<>();
    private int installedHooks;
    private int failedHooks;
    private int detectedNetworks;
    private String currentNetwork = "Unknown";
    private boolean installed;

    private native boolean nativeInstallHook(Object targetExecutable, Object callbackObject, Method callbackMethod);

    public ApiBlockingRuntimeBridge(Context targetContext, String targetPackage,
                                    ClassLoader targetClassLoader) {
        if (targetContext == null || targetPackage == null || targetPackage.isEmpty()
                || targetClassLoader == null) {
            throw new IllegalArgumentException("API blocking runtime context is incomplete");
        }
        Context appContext = targetContext.getApplicationContext();
        this.targetContext = appContext != null ? appContext : targetContext;
        this.targetPackage = targetPackage;
        this.targetClassLoader = targetClassLoader;
    }

    /** Called by the native worker after registering nativeInstallHook(). */
    public boolean install() {
        if (installed) return true;
        RuntimeLoadPackageParam loadPackageParam =
                new RuntimeLoadPackageParam(targetPackage, targetClassLoader);
        ApiBlocking.setRuntimeBridge(this);
        try {
            // Preserve the v3 registry and rule order. All ordinary shared-helper
            // rules run through the LSPlant adapter; the three former direct-Xposed
            // rules are installed below through dedicated LSPlant callbacks.
            Blocker[] blockers = new Blocker[]{
                    new Ad2iction(), new Adbert(), new Adcolony(), new Adfurikun(),
                    new AdMarvel(), new AppodealMRAID(), new GoogleAdmob(), new GoogleGms(),
                    new Adtech(), new Amazon(), new Amobee(), new Aotter(), new AppBrain(),
                    new Applovin(), new Appnext(), new Avocarrot(), new Bonzai(), new Chartboost(),
                    new Clickforce(), new Domob(), new Facebook(), new Freewheel(), new Flurry(),
                    new GoogleGmsDoubleClick(), new Hodo(), new Inmobi(), new Intowow(),
                    new Ironsource(), new KuAd(), new Madvertise(), new MasAd(), new MdotM(),
                    new Millennial(), new Mobclix(), new MobFox(), new MoPub(), new Nend(),
                    new OpenX(), new SmartAdserver(), new SourcekitMRAID(), new Startapp(),
                    new Tapfortap(), new TWMads(), new UnityAds(), new Vpadn(), new Vpon(),
                    new Vungle(), new Waystorm(), new Yandex(), new Pangle(), new Mintegral(),
                    new Tapjoy(), new TencentGDT()
            };

            for (Blocker blocker : blockers) {
                currentNetwork = blocker.getName();
                try {
                    if (blocker.handleLoadPackage(targetPackage, loadPackageParam)) {
                        reportAdNetwork(currentNetwork);
                        detectedNetworks++;
                    }
                } catch (Throwable error) {
                    Log.w(TAG, "event=network_rule_error package=" + targetPackage
                            + " network=" + currentNetwork, error);
                } finally {
                    currentNetwork = "Unknown";
                }
            }

            // This custom rule uses the same shared API helpers and can be migrated
            // without invoking any Xposed callback API.
            currentNetwork = "NextMedia";
            try {
                if (NextMedia.handleLoadPackage(targetPackage, loadPackageParam)) {
                    reportAdNetwork(currentNetwork);
                    detectedNetworks++;
                }
            } catch (Throwable error) {
                Log.w(TAG, "event=network_rule_error package=" + targetPackage
                        + " network=NextMedia", error);
            } finally {
                currentNetwork = "Unknown";
            }

            currentNetwork = "mAdserve";
            try {
                if (installMAdserveRule()) {
                    reportAdNetwork(currentNetwork);
                    detectedNetworks++;
                }
            } catch (Throwable error) {
                Log.w(TAG, "event=network_rule_error package=" + targetPackage
                        + " network=mAdserve", error);
            } finally {
                currentNetwork = "Unknown";
            }

            currentNetwork = "Og";
            try {
                // Og uses the same WebView.loadUrl ART hook as URL filtering. The
                // RuntimeHookBridge applies an AdWebView receiver check there, so
                // no second LSPlant hook is installed on WebView methods.
                if (resolveClass("com.og.wa.AdWebView") != null) {
                    reportAdNetwork(currentNetwork);
                    detectedNetworks++;
                    Log.i(TAG, "event=custom_network_rule_detected package=" + targetPackage
                            + " network=Og integration=shared_webview_hook");
                }
            } catch (Throwable error) {
                Log.w(TAG, "event=network_rule_error package=" + targetPackage
                        + " network=Og", error);
            } finally {
                currentNetwork = "Unknown";
            }

            currentNetwork = "Onelouder";
            try {
                if (installOnelouderRule()) {
                    reportAdNetwork(currentNetwork);
                    detectedNetworks++;
                }
            } catch (Throwable error) {
                Log.w(TAG, "event=network_rule_error package=" + targetPackage
                        + " network=Onelouder", error);
            } finally {
                currentNetwork = "Unknown";
            }

            installed = true; // true means the registry scan completed; hook totals report partial failures.
            Log.i(TAG, "event=api_blocking_scan_summary package=" + targetPackage
                    + " registry=53 api_rule_classes=49 name_only_rules=4 custom_rules=3 detected_networks=" + detectedNetworks
                    + " installed_hooks=" + installedHooks + " failed_hooks=" + failedHooks
                    + " skipped_direct_xposed=0 scan_complete=1");
            return true;
        } finally {
            ApiBlocking.clearRuntimeBridge(this);
        }
    }

    private boolean installMAdserveRule() {
        Class<?> adViewClass = resolveClass("com.adsdk.sdk.banner.InAppWebView");
        if (adViewClass == null) return false;

        Constructor<?>[] constructors;
        try {
            constructors = adViewClass.getDeclaredConstructors();
        } catch (Throwable error) {
            Log.w(TAG, "event=madserve_constructor_scan_failed package=" + targetPackage, error);
            return false;
        }

        int installed = 0;
        for (Constructor<?> constructor : constructors) {
            try {
                MAdserveConstructorCallback callback =
                        new MAdserveConstructorCallback(targetPackage);
                Method callbackMethod = MAdserveConstructorCallback.class.getMethod(
                        "onConstructor", Object[].class);
                if (nativeInstallHook(constructor, callback, callbackMethod)) {
                    installed++;
                    installedHooks++;
                    Log.i(TAG, "event=custom_api_hook_installed package=" + targetPackage
                            + " network=mAdserve target=" + constructor.toGenericString());
                } else {
                    failedHooks++;
                    Log.w(TAG, "event=custom_api_hook_failed package=" + targetPackage
                            + " network=mAdserve target=" + constructor.toGenericString());
                }
            } catch (Throwable error) {
                failedHooks++;
                Log.w(TAG, "event=madserve_constructor_hook_error package=" + targetPackage
                        + " target=" + constructor.toGenericString(), error);
            }
        }
        Log.i(TAG, "event=madserve_constructor_summary package=" + targetPackage
                + " installed=" + installed + " expected=" + constructors.length);
        return constructors.length > 0 && installed > 0;
    }

    private boolean installOnelouderRule() {
        Class<?> adViewClass = resolveClass("com.onelouder.adlib.AdView");
        Class<?> interstitialClass = resolveClass("com.onelouder.adlib.AdInterstitial");
        if (adViewClass == null) return false;

        int installed = 0;
        // The v3 implementation first hooked methods declared on AdView, then
        // looked up setVisibility through the class hierarchy for its internal
        // calls. Resolve the nearest implementation so inherited View methods
        // are also covered, while the callback guards the receiver type.
        Method visibility = resolveVisibilityMethod(adViewClass);
        if (visibility != null) {
            installed += installOnelouderMethod(
                    adViewClass, visibility, "onSetVisibility");
        } else {
            Log.w(TAG, "event=onelouder_visibility_method_missing package=" + targetPackage
                    + " class=" + adViewClass.getName());
        }
        installed += installOnelouderMethods(adViewClass, "addProxiedAdView", "onHideAndSuppress");
        installed += installOnelouderMethods(adViewClass, "resume", "onHideAndSuppress");
        if (interstitialClass != null) {
            installed += installOnelouderMethods(
                    interstitialClass, "displayInterstitial", "onSuppress");
        }

        Log.i(TAG, "event=onelouder_hook_summary package=" + targetPackage
                + " installed=" + installed + " expected_at_least=4"
                + " visibility_declaring_class="
                + (visibility == null ? "<missing>" : visibility.getDeclaringClass().getName()));
        return installed > 0;
    }

    private Method resolveVisibilityMethod(Class<?> targetClass) {
        // Prefer the primitive Android API signature; support SDK wrappers that
        // expose a boxed Integer overload as a compatibility fallback.
        for (Class<?> parameterType : new Class<?>[]{Integer.TYPE, Integer.class}) {
            for (Class<?> current = targetClass; current != null; current = current.getSuperclass()) {
                try {
                    Method method = current.getDeclaredMethod("setVisibility", parameterType);
                    if (!Modifier.isStatic(method.getModifiers())
                            && !Modifier.isAbstract(method.getModifiers())) {
                        return method;
                    }
                } catch (NoSuchMethodException ignored) {
                    // Continue up the hierarchy to the nearest implementation.
                } catch (Throwable error) {
                    Log.w(TAG, "event=onelouder_visibility_lookup_failed package="
                            + targetPackage + " class=" + current.getName(), error);
                    return null;
                }
            }
        }
        return null;
    }

    private int installOnelouderMethods(Class<?> targetClass, String methodName,
                                        String callbackName) {
        Method[] methods;
        try {
            methods = targetClass.getDeclaredMethods();
        } catch (Throwable error) {
            Log.w(TAG, "event=onelouder_method_scan_failed package=" + targetPackage
                    + " class=" + targetClass.getName(), error);
            return 0;
        }

        int installed = 0;
        for (Method method : methods) {
            if (!method.getName().equals(methodName)
                    || Modifier.isAbstract(method.getModifiers())
                    || Modifier.isStatic(method.getModifiers())) continue;
            installed += installOnelouderMethod(targetClass, method, callbackName);
        }
        return installed;
    }

    private int installOnelouderMethod(Class<?> receiverFilterClass, Method method,
                                       String callbackName) {
        String methodName = method.getName();
        try {
            OnelouderHookCallback callback = new OnelouderHookCallback(
                    targetPackage, methodName, method, receiverFilterClass);
            Method callbackMethod = OnelouderHookCallback.class.getMethod(
                    callbackName, Object[].class);
            if (nativeInstallHook(method, callback, callbackMethod)) {
                installedHooks++;
                Log.i(TAG, "event=custom_api_hook_installed package=" + targetPackage
                        + " network=Onelouder target=" + method.toGenericString()
                        + " receiver_filter=" + receiverFilterClass.getName());
                return 1;
            }
            failedHooks++;
            Log.w(TAG, "event=custom_api_hook_failed package=" + targetPackage
                    + " network=Onelouder target=" + method.toGenericString());
        } catch (Throwable error) {
            failedHooks++;
            Log.w(TAG, "event=onelouder_hook_error package=" + targetPackage
                    + " target=" + method.toGenericString(), error);
        }
        return 0;
    }

    boolean hookAllMethods(String packageName, String className, String methodName,
                           int behavior, Object result, boolean hasResult) {
        Class<?> targetClass = resolveClass(className);
        if (targetClass == null) return false;

        int matched = 0;
        Method[] methods;
        try {
            methods = targetClass.getDeclaredMethods();
        } catch (Throwable error) {
            Log.w(TAG, "event=api_method_scan_failed package=" + packageName
                    + " class=" + className, error);
            return false;
        }

        for (Method method : methods) {
            if (!method.getName().equals(methodName)
                    || Modifier.isAbstract(method.getModifiers())) {
                continue;
            }
            matched++;
            installHook(packageName, className, method, behavior, result, hasResult);
        }

        if (matched == 0) {
            // Match v3 hookAllMethods detection semantics: class presence is still
            // enough to identify the SDK even if this SDK revision lacks a method.
            Log.d(TAG, "event=api_method_not_present package=" + packageName
                    + " class=" + className + " method=" + methodName);
        }
        return true;
    }

    boolean hookExactMethod(String packageName, String className, String methodName,
                            Object[] parameterTypes, int behavior, Object result,
                            boolean hasResult) {
        Class<?> targetClass = resolveClass(className);
        if (targetClass == null) return false;
        Class<?>[] resolvedTypes = resolveParameterTypes(parameterTypes);
        if (resolvedTypes == null) return false;

        Method target = null;
        for (Class<?> current = targetClass; current != null; current = current.getSuperclass()) {
            try {
                target = current.getDeclaredMethod(methodName, resolvedTypes);
                break;
            } catch (NoSuchMethodException ignored) {
                // Search superclasses to preserve XposedHelpers exact-method lookup behavior.
            } catch (Throwable error) {
                Log.w(TAG, "event=api_exact_method_lookup_failed package=" + packageName
                        + " class=" + className + " method=" + methodName, error);
                return false;
            }
        }
        if (target == null || Modifier.isAbstract(target.getModifiers())) {
            Log.d(TAG, "event=api_exact_method_not_present package=" + packageName
                    + " class=" + className + " method=" + methodName);
            return false;
        }
        installHook(packageName, className, target, behavior, result, hasResult);
        return true;
    }

    private Class<?> resolveClass(String className) {
        try {
            return Class.forName(className, false, targetClassLoader);
        } catch (ClassNotFoundException | LinkageError error) {
            Log.d(TAG, "event=api_class_not_present package=" + targetPackage
                    + " class=" + className + " reason=" + error.getClass().getSimpleName());
            return null;
        } catch (Throwable error) {
            Log.w(TAG, "event=api_class_resolution_error package=" + targetPackage
                    + " class=" + className, error);
            return null;
        }
    }

    private Class<?>[] resolveParameterTypes(Object[] parameters) {
        Class<?>[] resolved = new Class<?>[parameters == null ? 0 : parameters.length];
        for (int i = 0; i < resolved.length; i++) {
            Object parameter = parameters[i];
            if (parameter instanceof Class<?>) {
                resolved[i] = (Class<?>) parameter;
            } else if (parameter instanceof String) {
                resolved[i] = resolveTypeName((String) parameter);
            } else {
                Log.w(TAG, "event=api_parameter_type_invalid package=" + targetPackage
                        + " index=" + i + " value=" + parameter);
                return null;
            }
            if (resolved[i] == null) return null;
        }
        return resolved;
    }

    private Class<?> resolveTypeName(String name) {
        switch (name) {
            case "boolean": return Boolean.TYPE;
            case "byte": return Byte.TYPE;
            case "char": return Character.TYPE;
            case "short": return Short.TYPE;
            case "int": return Integer.TYPE;
            case "long": return Long.TYPE;
            case "float": return Float.TYPE;
            case "double": return Double.TYPE;
            default:
                try {
                    return Class.forName(name, false, targetClassLoader);
                } catch (Throwable error) {
                    Log.w(TAG, "event=api_parameter_class_missing package=" + targetPackage
                            + " class=" + name, error);
                    return null;
                }
        }
    }

    private void installHook(String packageName, String className, Method target,
                             int behavior, Object result, boolean hasResult) {
        String key = target.toGenericString();
        synchronized (registeredMethods) {
            if (registeredMethods.contains(key)) return;
            registeredMethods.add(key);
        }

        try {
            ApiHookCallback callback = new ApiHookCallback(
                    this, packageName, currentNetwork, className, target,
                    behavior, result, hasResult);
            Method callbackMethod = ApiHookCallback.class.getMethod("onHook", Object[].class);
            if (nativeInstallHook(target, callback, callbackMethod)) {
                synchronized (registeredMethods) { installedHooks++; }
                Log.i(TAG, "event=api_hook_installed package=" + packageName
                        + " target=" + target.toGenericString());
            } else {
                synchronized (registeredMethods) {
                    registeredMethods.remove(key);
                    failedHooks++;
                }
                Log.e(TAG, "event=api_hook_install_failed package=" + packageName
                        + " target=" + target.toGenericString());
            }
        } catch (Throwable error) {
            synchronized (registeredMethods) {
                registeredMethods.remove(key);
                failedHooks++;
            }
            Log.w(TAG, "event=api_hook_install_exception package=" + packageName
                    + " target=" + target.toGenericString(), error);
        }
    }

    void reportBlocked() {
        submitProviderUpdate(KEY_BLOCK_COUNT, 1);
    }

    private void reportAdNetwork(String network) {
        synchronized (reportedNetworks) {
            if (!reportedNetworks.add(network)) return;
        }
        submitProviderUpdate(KEY_NETWORK, network);
    }

    private void submitProviderUpdate(String key, Object value) {
        try {
            REPORTER.execute(() -> {
                try {
                    ContentValues values = new ContentValues();
                    values.put(KEY_PACKAGE, targetPackage);
                    if (value instanceof Integer) values.put(key, (Integer) value);
                    else values.put(key, String.valueOf(value));
                    targetContext.getContentResolver().update(PROVIDER_URI, values, null, null);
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

    void removeAdView(View view) {
        if (view == null) return;
        reportBlocked();
        collapseAdView(view, true, 51f);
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
                    Log.w(TAG, "event=banner_collapse_failed package=" + targetPackage, error);
                }
            });
            ViewParent parent = view.getParent();
            if (parent instanceof ViewGroup) {
                collapseAdView((ViewGroup) parent, false, heightLimitDp);
            }
        } catch (Throwable error) {
            Log.w(TAG, "event=banner_collapse_failed package=" + targetPackage, error);
        }
    }
}
