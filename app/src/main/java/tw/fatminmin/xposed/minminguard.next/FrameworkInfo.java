package tw.fatminmin.xposed.minminguard.next;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Reads the boot-scoped System Framework initialization marker written by the System Server hook
 * and formats the independent root-access status shown in the main screen.
 */
public final class FrameworkInfo
{
    public static final String FRAMEWORK_STATUS_KEY = "reminminguard_framework_status_v1";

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
            // The marker is written directly by system_server into Settings.Global.
            // This avoids starting the app process just to reach a ContentProvider
            // during early boot (which timed out on the tested Android 17 ROM).
            String marker = Settings.Global.getString(
                    context.getContentResolver(),
                    FRAMEWORK_STATUS_KEY
            );
            if (marker == null)
            {
                return false;
            }

            // Parse the three pipe-delimited fields without a regular expression.
            // This avoids escaping differences between Java string literals and regex syntax.
            int firstSeparator = marker.indexOf('|');
            int secondSeparator = firstSeparator < 0
                    ? -1 : marker.indexOf('|', firstSeparator + 1);

            if (firstSeparator <= 0
                    || secondSeparator <= firstSeparator + 1
                    || secondSeparator >= marker.length() - 1
                    || marker.indexOf('|', secondSeparator + 1) >= 0)
            {
                return false;
            }

            int reportedBootCount = Integer.parseInt(marker.substring(0, firstSeparator));
            long reportedElapsed = Long.parseLong(
                    marker.substring(firstSeparator + 1, secondSeparator));
            long reportedWall = Long.parseLong(marker.substring(secondSeparator + 1));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            {
                int currentBootCount = Settings.Global.getInt(
                        context.getContentResolver(),
                        Settings.Global.BOOT_COUNT,
                        -1
                );
                if (currentBootCount >= 0 && reportedBootCount >= 0)
                {
                    return currentBootCount == reportedBootCount;
                }
            }

            // Fallback for devices where BOOT_COUNT is unavailable.
            long elapsedDelta = SystemClock.elapsedRealtime() - reportedElapsed;
            long wallDelta = System.currentTimeMillis() - reportedWall;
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

}
