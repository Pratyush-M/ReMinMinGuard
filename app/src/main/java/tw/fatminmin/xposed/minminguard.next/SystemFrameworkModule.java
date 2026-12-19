package tw.fatminmin.xposed.minminguard.next;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * Modern libxposed API 102 entry point, scoped only to the special "system"
 * package (system_server). Target application processes remain the responsibility
 * of the existing Zygisk/LSPlant backend.
 */
public final class SystemFrameworkModule extends XposedModule {
    private static final String TAG = "ReMinMinGuard-Framework";
    private static final String PREF_GROUP = "ModSettings";
    private static final String KEY_MODE = "mode";
    private static final String MODE_AUTO = "auto";
    private static final String MODE_BLACKLIST = "blacklist";
    private static final String MODE_WHITELIST = "whitelist";
    private static final String QUERY_ALL_PACKAGES = "android.permission.QUERY_ALL_PACKAGES";
    private static final String FRAMEWORK_STATUS_KEY = "reminminguard_framework_status_v1";

    private static final String[] PERMISSION_SERVICE_CLASSES = {
            "com.android.server.pm.permission.PermissionManagerServiceImpl",
            "com.android.server.pm.permission.PermissionManagerService"
    };

    private final Set<Method> installedHooks = ConcurrentHashMap.newKeySet();
    private volatile SharedPreferences modulePreferences;

    private final SharedPreferences.OnSharedPreferenceChangeListener preferencesListener =
            (sharedPreferences, key) -> log(
                    Log.DEBUG,
                    TAG,
                    "event=remote_preferences_changed key=" + key
            );

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        if (!param.isSystemServer()) {
            log(Log.WARN, TAG,
                    "event=module_loaded_unexpected_process process=" + param.getProcessName());
            return;
        }

        int runtimeApi = getApiVersion();
        long frameworkProperties = getFrameworkProperties();
        log(Log.INFO, TAG,
                "event=module_loaded api=" + runtimeApi
                        + " framework=" + getFrameworkName()
                        + " version=" + getFrameworkVersion()
                        + " properties=" + frameworkProperties);

        if (runtimeApi < 102) {
            log(Log.ERROR, TAG, "API 102 is required; runtime API is " + runtimeApi);
            return;
        }

        if ((frameworkProperties & XposedInterface.PROP_CAP_SYSTEM) == 0L) {
            log(Log.ERROR, TAG,
                    "Framework does not advertise system_server hook capability");
        }

        if ((frameworkProperties & XposedInterface.PROP_CAP_REMOTE) == 0L) {
            log(Log.ERROR, TAG,
                    "Framework does not advertise Remote Preferences; permission policy will fail closed");
        }

        try {
            modulePreferences = getRemotePreferences(PREF_GROUP);
            modulePreferences.registerOnSharedPreferenceChangeListener(preferencesListener);
            log(Log.INFO, TAG,
                    "event=remote_preferences_ready group=" + PREF_GROUP
                            + " keys=" + modulePreferences.getAll().size());
        } catch (Throwable error) {
            modulePreferences = null;
            log(Log.ERROR, TAG, "event=remote_preferences_unavailable", error);
        }
    }

    @Override
    public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        ClassLoader systemServerClassLoader = param.getClassLoader();
        log(Log.INFO, TAG, "event=system_server_starting");

        // Install as early as possible, then retry after services have been created.
        installPermissionStateHooks(systemServerClassLoader);
        hookSystemServerLifecycle(systemServerClassLoader);
    }

    /**
     * Hooks restorePermissionState on every available PermissionManager implementation.
     * We retry after SystemServer.startOtherServices because Android releases differ in
     * when the permission service implementation classes become loadable.
     */
    private void installPermissionStateHooks(ClassLoader classLoader) {
        if (classLoader == null) {
            log(Log.WARN, TAG, "event=permission_hook_skipped reason=null_class_loader");
            return;
        }

        int totalInstalled = 0;
        for (String className : PERMISSION_SERVICE_CLASSES) {
            Class<?> serviceClass;
            try {
                serviceClass = Class.forName(className, false, classLoader);
            } catch (ClassNotFoundException error) {
                log(Log.DEBUG, TAG,
                        "event=permission_service_class_not_found class=" + className);
                continue;
            } catch (Throwable error) {
                log(Log.WARN, TAG,
                        "event=permission_service_class_load_error class=" + className,
                        error);
                continue;
            }

            int installed = 0;
            for (Method method : serviceClass.getDeclaredMethods()) {
                if (!"restorePermissionState".equals(method.getName())
                        || method.getParameterCount() == 0
                        || !installedHooks.add(method)) {
                    continue;
                }

                try {
                    hook(method)
                            .setPriority(PRIORITY_HIGHEST)
                            .intercept(chain -> {
                                try {
                                    addQueryAllPackagesIfSelected(chain);
                                } catch (Throwable error) {
                                    log(Log.WARN, TAG,
                                            "event=permission_hook_callback_error method="
                                                    + chain.getExecutable(),
                                            error);
                                }
                                return chain.proceed();
                            });
                    installed++;
                    totalInstalled++;
                } catch (Throwable error) {
                    installedHooks.remove(method);
                    log(Log.ERROR, TAG,
                            "event=permission_hook_install_failed method=" + method,
                            error);
                }
            }

            log(Log.INFO, TAG,
                    "event=permission_hook_install_summary class=" + className
                            + " installed=" + installed);
        }

        log(Log.INFO, TAG,
                "event=permission_hook_install_total installed=" + totalInstalled
                        + " tracked=" + installedHooks.size());
    }

    private void addQueryAllPackagesIfSelected(XposedInterface.Chain chain) {
        SharedPreferences preferences = modulePreferences;
        if (preferences == null) {
            return;
        }

        List<Object> arguments = chain.getArgs();
        if (arguments.isEmpty() || arguments.get(0) == null) {
            return;
        }

        Object packageState = arguments.get(0);
        String packageName = readPackageName(packageState);
        if (packageName == null || packageName.isEmpty()
                || !isEnabled(preferences, packageName)) {
            return;
        }

        Object requestedPermissions = readRequestedPermissions(packageState);
        if (!(requestedPermissions instanceof Collection<?>)) {
            log(Log.DEBUG, TAG,
                    "event=requested_permissions_unavailable package=" + packageName);
            return;
        }

        Collection<?> permissions = (Collection<?>) requestedPermissions;
        if (permissions.contains(QUERY_ALL_PACKAGES)) {
            return;
        }

        try {
            @SuppressWarnings("unchecked")
            Collection<Object> mutablePermissions = (Collection<Object>) permissions;
            mutablePermissions.add(QUERY_ALL_PACKAGES);
            log(Log.INFO, TAG,
                    "event=query_all_packages_added package=" + packageName);
        } catch (UnsupportedOperationException | ClassCastException error) {
            log(Log.WARN, TAG,
                    "event=query_all_packages_add_failed package=" + packageName,
                    error);
        }
    }

    private static boolean isEnabled(SharedPreferences preferences, String packageName) {
        String mode = preferences.getString(KEY_MODE, MODE_BLACKLIST);
        if (MODE_AUTO.equals(mode)) {
            return true;
        }
        if (MODE_BLACKLIST.equals(mode)) {
            return preferences.getBoolean(packageName, false);
        }
        if (MODE_WHITELIST.equals(mode)) {
            return !preferences.getBoolean(packageName + "_whitelist", false);
        }
        return false;
    }

    private static String readPackageName(Object packageState) {
        Object value = invokeNoArg(packageState, "getPackageName");
        if (value instanceof String) {
            return (String) value;
        }
        value = readField(packageState, "packageName");
        return value instanceof String ? (String) value : null;
    }

    private static Object readRequestedPermissions(Object packageState) {
        Object value = readField(packageState, "requestedPermissions");
        if (value instanceof Collection<?>) {
            return value;
        }
        return invokeNoArg(packageState, "getRequestedPermissions");
    }

    private static Object invokeNoArg(Object receiver, String methodName) {
        for (Class<?> type = receiver.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Method method = type.getDeclaredMethod(methodName);
                method.setAccessible(true);
                return method.invoke(receiver);
            } catch (NoSuchMethodException ignored) {
                // Continue through the superclass chain.
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static Object readField(Object receiver, String fieldName) {
        for (Class<?> type = receiver.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field.get(receiver);
            } catch (NoSuchFieldException ignored) {
                // Continue through the superclass chain.
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private void hookSystemServerLifecycle(ClassLoader classLoader) {
        try {
            Class<?> systemServerClass = Class.forName(
                    "com.android.server.SystemServer", false, classLoader);
            int statusHooksInstalled = 0;

            for (Method method : systemServerClass.getDeclaredMethods()) {
                String methodName = method.getName();
                boolean afterBootstrap = "startBootstrapServices".equals(methodName);
                boolean afterOtherServices = "startOtherServices".equals(methodName);
                if ((!afterBootstrap && !afterOtherServices) || !installedHooks.add(method)) {
                    continue;
                }

                try {
                    hook(method)
                            .setPriority(PRIORITY_LOWEST)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                if (afterOtherServices) {
                                    try {
                                        reportFrameworkStatus(chain.getThisObject());
                                    } catch (Throwable error) {
                                        log(Log.WARN, TAG,
                                                "event=framework_status_report_failed", error);
                                    }
                                }
                                installPermissionStateHooks(classLoader);
                                log(Log.INFO, TAG,
                                        "event=permission_hook_bootstrap_retry stage=" + methodName);
                                return result;
                            });
                    statusHooksInstalled++;
                } catch (Throwable error) {
                    installedHooks.remove(method);
                    log(Log.ERROR, TAG,
                            "event=system_server_status_hook_install_failed method=" + method,
                            error);
                }
            }

            log(Log.INFO, TAG,
                    "event=system_server_status_hook_install_summary installed="
                            + statusHooksInstalled);
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "event=system_server_class_load_failed", error);
        }
    }

    private void reportFrameworkStatus(Object systemServer) {
        Object contextObject = readField(systemServer, "mSystemContext");
        if (!(contextObject instanceof Context)) {
            log(Log.WARN, TAG, "event=system_context_unavailable");
            return;
        }

        Context systemContext = (Context) contextObject;
        Thread reporter = new Thread(() -> {
            try {
                int bootCount = Settings.Global.getInt(
                        systemContext.getContentResolver(),
                        Settings.Global.BOOT_COUNT,
                        -1);
                String marker = bootCount
                        + "|" + SystemClock.elapsedRealtime()
                        + "|" + System.currentTimeMillis();
                boolean written = Settings.Global.putString(
                        systemContext.getContentResolver(),
                        FRAMEWORK_STATUS_KEY,
                        marker);
                log(written ? Log.INFO : Log.WARN, TAG,
                        "event=framework_status_reported success=" + written
                                + " boot_count=" + bootCount);
            } catch (Throwable error) {
                log(Log.ERROR, TAG, "event=framework_status_write_failed", error);
            }
        }, "ReMinMinGuard-FrameworkStatus");
        reporter.setDaemon(true);
        reporter.start();
    }
}
