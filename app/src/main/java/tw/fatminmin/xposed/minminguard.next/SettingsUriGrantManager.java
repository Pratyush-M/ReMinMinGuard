package tw.fatminmin.xposed.minminguard.next;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsUriGrantManager
{
    private static final String TAG = "ReMinMinGuard";

    private static final String AUTHORITY =
            Common.PACKAGE_NAME + ".settings";

    private static final int READ_PERMISSION =
            Intent.FLAG_GRANT_READ_URI_PERMISSION;

    private static final int PERSISTABLE_PERMISSION =
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;

    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor();

    private SettingsUriGrantManager()
    {
        // Utility class.
    }

    /**
     * Schedule a full grant synchronization for all installed applications.
     * Used at startup and whenever the global mode changes.
     */
    public static void syncAsync(Context context, SharedPreferences prefs)
    {
        if (context == null || prefs == null)
        {
            return;
        }

        Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> syncAll(appContext, prefs));
    }

    /**
     * Schedule grant synchronization only for the supplied applications.
     * Package names are copied so the caller can safely reuse its collection.
     */
    public static void syncPackagesAsync(
            Context context,
            SharedPreferences prefs,
            Collection<String> packageNames)
    {
        if (context == null || prefs == null || packageNames == null || packageNames.isEmpty())
        {
            return;
        }

        Context appContext = context.getApplicationContext();
        Set<String> packages = new HashSet<>(packageNames);
        EXECUTOR.execute(() -> syncPackages(appContext, prefs, packages));
    }

    /**
     * Run a full grant synchronization synchronously. Intended for a receiver
     * that holds a PendingResult with goAsync() while the work is performed.
     */
    public static void syncNow(Context context, SharedPreferences prefs)
    {
        if (context == null || prefs == null)
        {
            return;
        }

        syncAll(context.getApplicationContext(), prefs);
    }

    /**
     * Synchronize provider access for every installed application.
     */
    private static void syncAll(Context context, SharedPreferences prefs)
    {
        PackageManager packageManager = context.getPackageManager();
        List<PackageInfo> installedPackages;

        try
        {
            installedPackages = packageManager.getInstalledPackages(0);
        }
        catch (RuntimeException e)
        {
            Log.e(TAG, "Unable to retrieve installed packages", e);
            return;
        }

        String mode = getMode(prefs);
        SyncCounts counts = new SyncCounts();

        for (PackageInfo packageInfo : installedPackages)
        {
            if (packageInfo == null || packageInfo.packageName == null
                    || packageInfo.packageName.equals(context.getPackageName())
                    || packageInfo.applicationInfo == null)
            {
                counts.skipped++;
                continue;
            }

            syncOneSafely(
                    context,
                    prefs,
                    mode,
                    packageInfo.packageName,
                    packageInfo.applicationInfo.uid,
                    counts
            );
        }

        Log.i(
                TAG,
                "Settings URI grant sync complete: scope=all"
                        + ", installed=" + installedPackages.size()
                        + ", granted=" + counts.granted
                        + ", revoked=" + counts.revoked
                        + ", failed=" + counts.failed
                        + ", skipped=" + counts.skipped
        );
    }

    /**
     * Synchronize provider access only for applications whose selection changed.
     */
    private static void syncPackages(
            Context context,
            SharedPreferences prefs,
            Collection<String> packageNames)
    {
        PackageManager packageManager = context.getPackageManager();
        String mode = getMode(prefs);
        SyncCounts counts = new SyncCounts();

        for (String packageName : packageNames)
        {
            if (packageName == null || packageName.trim().isEmpty()
                    || packageName.equals(context.getPackageName()))
            {
                counts.skipped++;
                continue;
            }

            try
            {
                ApplicationInfo applicationInfo =
                        packageManager.getApplicationInfo(packageName, 0);

                syncOneSafely(
                        context,
                        prefs,
                        mode,
                        packageName,
                        applicationInfo.uid,
                        counts
                );
            }
            catch (PackageManager.NameNotFoundException e)
            {
                // The application may have been uninstalled between selection and sync.
                counts.skipped++;
                Log.i(TAG, "Skipping URI grant sync for missing package " + packageName);
            }
            catch (RuntimeException e)
            {
                counts.failed++;
                Log.w(TAG, "Could not retrieve application info for " + packageName, e);
            }
        }

        Log.i(
                TAG,
                "Settings URI grant sync complete: scope=changed_packages"
                        + ", requested=" + packageNames.size()
                        + ", granted=" + counts.granted
                        + ", revoked=" + counts.revoked
                        + ", failed=" + counts.failed
                        + ", skipped=" + counts.skipped
        );
    }

    private static String getMode(SharedPreferences prefs)
    {
        return prefs.getString(
                Common.KEY_MODE,
                Common.VALUE_MODE_BLACKLIST
        );
    }

    private static void syncOneSafely(
            Context context,
            SharedPreferences prefs,
            String mode,
            String packageName,
            int targetUid,
            SyncCounts counts)
    {
        try
        {
            SyncResult result = syncOne(
                    context,
                    prefs,
                    mode,
                    packageName,
                    targetUid
            );

            switch (result)
            {
                case GRANTED:
                    counts.granted++;
                    break;
                case REVOKED:
                    counts.revoked++;
                    break;
                case FAILED:
                    counts.failed++;
                    break;
                case SKIPPED:
                default:
                    counts.skipped++;
                    break;
            }
        }
        catch (RuntimeException e)
        {
            counts.failed++;
            Log.w(TAG, "Could not synchronize URI grant for " + packageName, e);
        }
    }

    private static SyncResult syncOne(
            Context context,
            SharedPreferences prefs,
            String mode,
            String packageName,
            int targetUid)
    {
        Uri settingsUri = new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("prefs")
                .appendPath(packageName)
                .build();

        boolean enabled = MinMinSettingsProvider.isEnabled(
                prefs,
                packageName,
                mode
        );

        if (enabled)
        {
            Log.i(
                    TAG,
                    "URI GRANT ATTEMPT: package=" + packageName
                            + ", uid=" + targetUid
                            + ", uri=" + settingsUri
            );

            // Every selected target receives a grant that it can persist itself.
            int grantFlags = READ_PERMISSION | PERSISTABLE_PERMISSION;

            context.grantUriPermission(
                    packageName,
                    settingsUri,
                    grantFlags
            );

            Log.i(
                    TAG,
                    "URI GRANT FLAGS: package=" + packageName
                            + ", read=true"
                            + ", persistableOffered=true"
            );

            int permissionResult = context.checkUriPermission(
                    settingsUri,
                    -1,
                    targetUid,
                    READ_PERMISSION
            );

            if (permissionResult == PackageManager.PERMISSION_GRANTED)
            {
                Log.i(
                        TAG,
                        "URI GRANT VERIFICATION: package=" + packageName
                                + ", result=GRANTED"
                );
                return SyncResult.GRANTED;
            }

            Log.w(
                    TAG,
                    "URI GRANT VERIFICATION: package=" + packageName
                            + ", result=DENIED"
            );
            return SyncResult.FAILED;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        {
            // Revokes this package's explicit grant, including its persisted modes.
            context.revokeUriPermission(
                    packageName,
                    settingsUri,
                    READ_PERMISSION
            );
        }
        else
        {
            context.revokeUriPermission(settingsUri, READ_PERMISSION);
        }

        int permissionResult = context.checkUriPermission(
                settingsUri,
                -1,
                targetUid,
                READ_PERMISSION
        );

        if (permissionResult != PackageManager.PERMISSION_GRANTED)
        {
            Log.i(
                    TAG,
                    "URI REVOKE VERIFICATION: package=" + packageName
                            + ", result=REVOKED"
            );
            return SyncResult.REVOKED;
        }

        Log.w(
                TAG,
                "URI REVOKE VERIFICATION: package=" + packageName
                        + ", result=STILL_GRANTED"
        );
        return SyncResult.FAILED;
    }

    private enum SyncResult
    {
        GRANTED,
        REVOKED,
        FAILED,
        SKIPPED
    }

    private static final class SyncCounts
    {
        int granted;
        int revoked;
        int failed;
        int skipped;
    }
}
