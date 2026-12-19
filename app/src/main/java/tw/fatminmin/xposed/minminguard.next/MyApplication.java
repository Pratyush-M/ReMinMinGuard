package tw.fatminmin.xposed.minminguard.next;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.UserManager;
import android.util.Log;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** Application initialization and the module-app to framework preference bridge. */
public class MyApplication extends Application {
    private static final String TAG = "ReMinMinGuard-RemotePrefs";

    private final CopyOnWriteArrayList<XposedService> frameworkServices =
            new CopyOnWriteArrayList<>();

    private final ExecutorService preferenceWorker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "RMMG-RemotePrefs");
        thread.setDaemon(true);
        return thread;
    });

    private SharedPreferences modulePreferences;

    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> {
                if (key == null) {
                    syncAllFrameworkPreferences();
                } else {
                    syncChangedFrameworkPreference(key);
                }
            };

    @Override
    public void onCreate() {
        super.onCreate();

        // ModSettings is intentionally device-protected so the selected-app policy
        // remains available during Direct Boot.
        Context deviceContext = getDeviceProtectedContext();
        modulePreferences = deviceContext.getSharedPreferences(
                Common.MOD_PREFS, Context.MODE_PRIVATE);
        modulePreferences.registerOnSharedPreferenceChangeListener(preferenceListener);

        registerFrameworkServiceListener();
        installCrashHandlerWhenAvailable();
    }

    private Context getDeviceProtectedContext() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Context deviceContext = createDeviceProtectedStorageContext();
            if (deviceContext != null) {
                return deviceContext;
            }
        }
        return this;
    }

    private void registerFrameworkServiceListener() {
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override
                public void onServiceBind(XposedService service) {
                    if (service != null && frameworkServices.addIfAbsent(service)) {
                        Log.i(TAG, "event=framework_service_connected api="
                                + service.getApiVersion());
                        enqueueFullSync(service);
                    }
                }

                @Override
                public void onServiceDied(XposedService service) {
                    frameworkServices.remove(service);
                    Log.w(TAG, "event=framework_service_died");
                }
            });
            Log.i(TAG, "event=framework_service_listener_registered");
        } catch (Throwable error) {
            Log.e(TAG, "event=framework_service_listener_registration_failed", error);
        }
    }

    private void syncAllFrameworkPreferences() {
        for (XposedService service : frameworkServices) {
            enqueueFullSync(service);
        }
    }

    private void enqueueFullSync(XposedService service) {
        preferenceWorker.execute(() -> {
            try {
                SharedPreferences remote = service.getRemotePreferences(Common.MOD_PREFS);
                Map<String, ?> values = modulePreferences.getAll();
                SharedPreferences.Editor editor = remote.edit().clear();
                for (Map.Entry<String, ?> entry : values.entrySet()) {
                    putPreferenceValue(editor, entry.getKey(), entry.getValue());
                }
                boolean committed = editor.commit();
                Log.i(TAG, "event=remote_preferences_full_sync success=" + committed
                        + " keys=" + values.size());
            } catch (Throwable error) {
                Log.e(TAG, "event=remote_preferences_full_sync_failed", error);
            }
        });
    }

    private void syncChangedFrameworkPreference(String key) {
        for (XposedService service : frameworkServices) {
            preferenceWorker.execute(() -> {
                try {
                    SharedPreferences remote = service.getRemotePreferences(Common.MOD_PREFS);
                    Map<String, ?> values = modulePreferences.getAll();
                    SharedPreferences.Editor editor = remote.edit();
                    if (values.containsKey(key)) {
                        putPreferenceValue(editor, key, values.get(key));
                    } else {
                        editor.remove(key);
                    }
                    boolean committed = editor.commit();
                    Log.d(TAG, "event=remote_preference_synced key=" + key
                            + " success=" + committed);
                } catch (Throwable error) {
                    Log.e(TAG, "event=remote_preference_sync_failed key=" + key, error);
                }
            });
        }
    }

    private static void putPreferenceValue(
            SharedPreferences.Editor editor, String key, Object value) {
        if (value instanceof String) {
            editor.putString(key, (String) value);
        } else if (value instanceof Boolean) {
            editor.putBoolean(key, (Boolean) value);
        } else if (value instanceof Integer) {
            editor.putInt(key, (Integer) value);
        } else if (value instanceof Long) {
            editor.putLong(key, (Long) value);
        } else if (value instanceof Float) {
            editor.putFloat(key, (Float) value);
        } else if (value instanceof Set<?>) {
            Set<String> copy = new HashSet<>();
            for (Object item : (Set<?>) value) {
                if (item instanceof String) {
                    copy.add((String) item);
                }
            }
            editor.putStringSet(key, copy);
        } else if (value == null) {
            editor.remove(key);
        } else {
            Log.w(TAG, "event=unsupported_preference_type key=" + key
                    + " type=" + value.getClass().getName());
            editor.remove(key);
        }
    }

    private void installCrashHandlerWhenAvailable() {
        boolean unlocked = true;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                UserManager userManager = (UserManager) getSystemService(Context.USER_SERVICE);
                unlocked = userManager == null || userManager.isUserUnlocked();
            }
        } catch (Throwable error) {
            unlocked = false;
            Log.w(TAG, "Unable to query user unlock state; skipping crash-report preference", error);
        }

        // UI_PREFS is credential-protected. Never touch it from a Direct Boot callback.
        if (!unlocked) {
            return;
        }

        try {
            SharedPreferences uiPreferences = getSharedPreferences(
                    Common.UI_PREFS, Context.MODE_PRIVATE);
            if (uiPreferences.getBoolean(Common.KEY_ENABLE_CRASH_REPORT, false)) {
                Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                    private final Thread.UncaughtExceptionHandler defaultHandler =
                            Thread.getDefaultUncaughtExceptionHandler();

                    @Override
                    public void uncaughtException(Thread thread, Throwable throwable) {
                        try {
                            StringWriter writer = new StringWriter();
                            throwable.printStackTrace(new PrintWriter(writer));
                            Log.e("ReMinMinGuard", "Application crash in "
                                    + thread.getName() + ":\n" + writer, throwable);
                        } catch (Throwable ignored) {
                        }
                        if (defaultHandler != null) {
                            defaultHandler.uncaughtException(thread, throwable);
                        }
                    }
                });
            }
        } catch (Throwable error) {
            Log.e(TAG, "Unable to initialize crash reporting", error);
        }
    }
}
