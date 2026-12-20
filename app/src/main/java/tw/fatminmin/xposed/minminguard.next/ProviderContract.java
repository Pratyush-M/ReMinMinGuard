package tw.fatminmin.xposed.minminguard.next;

import android.net.Uri;

/**
 * Canonical URI contract shared by the manager app and its in-process runtime bridges.
 * Authorities are derived from the actual installed application ID; never hard-code them.
 */
public final class ProviderContract {
    private static final String MAIN_AUTHORITY = BuildConfig.APPLICATION_ID;
    private static final String SETTINGS_AUTHORITY = BuildConfig.APPLICATION_ID + ".settings";

    private ProviderContract() {
        throw new AssertionError("No instances");
    }

    /** Write-only statistics endpoint for one specific calling package. */
    public static Uri statisticsUri(String packageName) {
        return new Uri.Builder()
                .scheme("content")
                .authority(MAIN_AUTHORITY)
                .appendPath("stats")
                .appendPath(requirePackageName(packageName))
                .build();
    }

    /** Read-only settings endpoint for one specific target package. */
    public static Uri settingsUri(String packageName) {
        return new Uri.Builder()
                .scheme("content")
                .authority(SETTINGS_AUTHORITY)
                .appendPath("prefs")
                .appendPath(requirePackageName(packageName))
                .build();
    }

    private static String requirePackageName(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            throw new IllegalArgumentException("Package name must not be empty");
        }
        return packageName;
    }
}
