package tw.fatminmin.xposed.minminguard.next;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Reads the System Framework initialization marker written by FrameworkStatusProvider
 * and formats the independent root-access status shown in the main screen.
 */
public final class FrameworkInfo
{
    private static final String STATUS_PREFS = "framework_status";
    private static final String KEY_ACTIVE = "active";
    private static final String KEY_BOOT_COUNT = "boot_count";
    private static final String KEY_ELAPSED = "reported_elapsed";
    private static final String KEY_WALL = "reported_wall";

    private FrameworkInfo()
    {
        throw new AssertionError("No instances");
    }

    public static boolean isFrameworkActive(Context context)
    {
        if (context == null)
        {
            return false;
        }

        try
        {
            Context storage = getStorageContext(context);
            SharedPreferences prefs = storage.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE);
            if (!prefs.getBoolean(KEY_ACTIVE, false))
            {
                return false;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            {
                int currentBootCount = Settings.Global.getInt(
                        context.getContentResolver(),
                        Settings.Global.BOOT_COUNT,
                        -1
                );
                int reportedBootCount = prefs.getInt(KEY_BOOT_COUNT, -2);
                return currentBootCount >= 0 && currentBootCount == reportedBootCount;
            }

            // BOOT_COUNT is unavailable before Android 7. Compare wall-clock and
            // elapsed-time deltas to reject a marker left behind by a previous boot.
            long elapsedDelta = SystemClock.elapsedRealtime() - prefs.getLong(KEY_ELAPSED, -1L);
            long wallDelta = System.currentTimeMillis() - prefs.getLong(KEY_WALL, -1L);
            return elapsedDelta >= 0L
                    && wallDelta >= 0L
                    && Math.abs(wallDelta - elapsedDelta) <= 120000L;
        }
        catch (Throwable ignored)
        {
            return false;
        }
    }

    public static String describe(Context context, RootAccessChecker.Status rootStatus)
    {
        if (context == null)
        {
            return "";
        }

        String framework = isFrameworkActive(context)
                ? context.getString(R.string.runtime_framework_active)
                : context.getString(R.string.runtime_framework_not_active);

        String root;
        switch (rootStatus)
        {
            case AVAILABLE:
                root = context.getString(R.string.runtime_root_available);
                break;
            case DENIED:
                root = context.getString(R.string.runtime_root_denied);
                break;
            case UNAVAILABLE:
                root = context.getString(R.string.runtime_root_unavailable);
                break;
            case FAILED:
                root = context.getString(R.string.runtime_root_failed);
                break;
            case CHECKING:
                root = context.getString(R.string.runtime_root_checking);
                break;
            case NOT_CHECKED:
            default:
                root = context.getString(R.string.runtime_root_not_checked);
                break;
        }

        return context.getString(R.string.msg_runtime, framework, root);
    }

    static Context getStorageContext(Context context)
    {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                ? context.createDeviceProtectedStorageContext()
                : context;
    }
}
