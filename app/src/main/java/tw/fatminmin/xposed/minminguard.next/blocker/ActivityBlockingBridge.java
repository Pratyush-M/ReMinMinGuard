package tw.fatminmin.xposed.minminguard.next.blocker;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * LSPlant replacement for the legacy ActivityBlocking Xposed hook.
 * Hooks android.app.Activity.onCreate(Bundle), finishes Activities whose class
 * name matches a built-in SDK prefix or a user-defined prefix, and reports one
 * blocked item through the existing ReMinMinGuard provider.
 */
public final class ActivityBlockingBridge {
    private static final String TAG = "ReMinMinGuard-ActivityBlocker";
    private static final Uri REPORT_URI = Uri.parse(
            "content://tw.fatminmin.xposed.minminguard.next/");
    private static final Uri SETTINGS_BASE_URI = Uri.parse(
            "content://tw.fatminmin.xposed.minminguard.next.settings/prefs/");

    private static final String[] KNOWN_ACTIVITY_PREFIXES = {
            // AdMob / Google Mobile Ads.
            "com.google.android.gms.ads.AdActivity",
            // Pangle / ByteDance.
            "com.bytedance.sdk.openadsdk.activity.TTInterstitialActivity",
            "com.bytedance.sdk.openadsdk.activity.TTFullScreenVideoActivity",
            "com.bytedance.sdk.openadsdk.activity.TTRewardVideoActivity",
            "com.bytedance.sdk.openadsdk.activity.TTAppOpenAdActivity",
            // Mintegral.
            "com.mintegral.msdk.activity.MTGInterstitialActivity",
            "com.mintegral.msdk.activity.MTGRewardActivity",
            // Tapjoy.
            "com.tapjoy.TJAdUnitActivity",
            "com.tapjoy.TJContentActivity",
            // Tencent GDT.
            "com.qq.e.ads.ADActivity",
            "com.qq.e.ads.rewardvideo.RewardVideoADActivity",
            // Unity Ads.
            "com.unity3d.services.ads.adunit.AdUnitActivity"
    };

    private static final ExecutorService REPORTER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "RMMG-ActivityBlock-Reporter");
        thread.setDaemon(true);
        return thread;
    });

    private final Context targetContext;
    private final String targetPackage;
    private final List<String> prefixes = new ArrayList<>();
    private final CountDownLatch backupReady = new CountDownLatch(1);
    private volatile Method backupOnCreate;

    public ActivityBlockingBridge(Context targetContext, String targetPackage) {
        if (targetContext == null || targetPackage == null) {
            throw new IllegalArgumentException("Activity blocking context is incomplete");
        }
        this.targetContext = targetContext.getApplicationContext() != null
                ? targetContext.getApplicationContext() : targetContext;
        this.targetPackage = targetPackage;
        prefixes.addAll(Arrays.asList(KNOWN_ACTIVITY_PREFIXES));
        loadCustomPrefixes();
        Log.i(TAG, "event=bridge_ready package=" + targetPackage
                + " known_prefixes=" + KNOWN_ACTIVITY_PREFIXES.length
                + " custom_prefixes="
                + (prefixes.size() - KNOWN_ACTIVITY_PREFIXES.length));
    }

    public boolean isReady() {
        return !prefixes.isEmpty();
    }

    public void setBackupOnCreate(Method method) {
        if (method != null) {
            try {
                method.setAccessible(true);
            } catch (Throwable ignored) {
                // LSPlant-generated backup methods are normally public; retain best-effort access.
            }
        }
        backupOnCreate = method;
        backupReady.countDown();
    }

    /** LSPlant callback signature must be Object callback(Object[] args). */
    public Object onActivityCreate(Object[] args) throws Throwable {
        if (args != null && args.length > 0 && args[0] instanceof Activity) {
            Activity activity = (Activity) args[0];
            String className = activity.getClass().getName();
            if (matches(className)) {
                Log.i(TAG, "event=activity_match package=" + targetPackage
                        + " activity=" + className);
                try {
                    // Preserve legacy behavior: finish before the original base onCreate runs.
                    activity.finish();
                    boolean finishing = activity.isFinishing();
                    Log.i(TAG, "event=activity_finish_requested package=" + targetPackage
                            + " activity=" + className
                            + " is_finishing=" + (finishing ? 1 : 0));
                    if (finishing) {
                        Log.i(TAG, "event=activity_blocked package=" + targetPackage
                                + " activity=" + className);
                        reportBlockedActivity();
                    } else {
                        Log.w(TAG, "event=activity_finish_not_confirmed package=" + targetPackage
                                + " activity=" + className);
                    }
                } catch (Throwable error) {
                    Log.w(TAG, "event=activity_finish_failed package=" + targetPackage
                            + " activity=" + className, error);
                }
            }
        }
        return invokeOriginal(args);
    }

    private boolean matches(String className) {
        if (className == null || className.isEmpty()) return false;
        for (String prefix : prefixes) {
            if (className.startsWith(prefix)) return true;
        }
        return false;
    }

    private void loadCustomPrefixes() {
        Uri settingsUri = SETTINGS_BASE_URI.buildUpon()
                .appendPath(targetPackage)
                .build();

        // The manager offers a persistable URI grant. Take it in the target
        // application process so it survives force-stop and device restart.
        // A failed persist attempt should not prevent use of a still-valid
        // temporary grant, so continue to the query either way.
        try {
            targetContext.getContentResolver().takePersistableUriPermission(
                    settingsUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Log.i(TAG, "event=custom_prefix_uri_permission_persisted package="
                    + targetPackage);
        } catch (Throwable persistError) {
            Log.w(TAG, "event=custom_prefix_uri_permission_persist_failed package="
                    + targetPackage, persistError);
        }

        try (Cursor cursor = targetContext.getContentResolver().query(
                settingsUri, new String[]{"user_block_prefixes"}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) {
                Log.w(TAG, "event=custom_prefix_query_empty package=" + targetPackage);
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
                if (!prefix.isEmpty() && !prefixes.contains(prefix)) {
                    prefixes.add(prefix);
                }
            }
        } catch (Throwable error) {
            // Built-in prefixes remain active even if custom settings are unavailable.
            Log.w(TAG, "event=custom_prefix_query_failed package=" + targetPackage, error);
        }
    }

    private Object invokeOriginal(Object[] args) throws Throwable {
        if (!backupReady.await(1, TimeUnit.SECONDS)) {
            Log.e(TAG, "event=activity_backup_not_ready package=" + targetPackage);
            return null;
        }
        Method original = backupOnCreate;
        if (original == null || args == null || args.length == 0) {
            Log.e(TAG, "event=activity_backup_missing package=" + targetPackage);
            return null;
        }
        Object[] callArguments = args.length > 1
                ? Arrays.copyOfRange(args, 1, args.length) : new Object[0];
        try {
            return original.invoke(args[0], callArguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            throw cause == null ? error : cause;
        }
    }

    private void reportBlockedActivity() {
        REPORTER.execute(() -> {
            try {
                ContentValues values = new ContentValues();
                values.put("PKG_NAME", targetPackage);
                values.put("BLOCK_NUM", 1);
                targetContext.getContentResolver().update(REPORT_URI, values, null, null);
            } catch (Throwable error) {
                Log.w(TAG, "event=counter_update_failed package=" + targetPackage, error);
            }
        });
    }
}
