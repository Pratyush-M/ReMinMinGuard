package tw.fatminmin.xposed.minminguard.next.blocker;

import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

import tw.fatminmin.xposed.minminguard.next.BuildConfig;

/** Small Android-only utilities shared with the manager UI. */
public final class Util {
    public static boolean DEBUG = BuildConfig.DEBUG;
    public static final String TAG = "MinMinGuard";
    private static final String PACKAGE = "tw.fatminmin.xposed.minminguard.next";

    private Util() {
        throw new AssertionError("No instances");
    }

    public static String getAppVersion(Context context) {
        if (context == null) return null;
        try {
            return context.getPackageManager().getPackageInfo(PACKAGE, 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return null;
        }
    }

    public static void log(String packageName, String message) {
        if (DEBUG) {
            Log.d(TAG, (packageName == null ? "" : packageName + ": ") + message);
        }
    }
}
