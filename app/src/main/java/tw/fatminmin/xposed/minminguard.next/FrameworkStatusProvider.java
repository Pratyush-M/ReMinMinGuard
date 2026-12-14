package tw.fatminmin.xposed.minminguard.next;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import android.util.Log;

/**
 * Receives a one-way status report from Android's system_server process.
 * The manifest additionally requires android.permission.DUMP; the UID check
 * ensures only the Android system process can set the marker.
 */
public final class FrameworkStatusProvider extends ContentProvider
{
    private static final String TAG = "ReMinMinGuard";
    public static final String AUTHORITY =
            "tw.fatminmin.xposed.minminguard.next.frameworkstatus";
    public static final String METHOD_REPORT_ACTIVE = "report_framework_active";

    private static final String PREFS = "framework_status";

    @Override
    public boolean onCreate()
    {
        return getContext() != null;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras)
    {
        if (!METHOD_REPORT_ACTIVE.equals(method))
        {
            return super.call(method, arg, extras);
        }

        int callingUid = Binder.getCallingUid();
        if (callingUid != Process.SYSTEM_UID)
        {
            Log.w(TAG, "FrameworkStatusProvider rejected non-system caller uid=" + callingUid);
            throw new SecurityException("Only Android system_server may report framework status");
        }

        Context context = getContext();
        if (context == null)
        {
            throw new IllegalStateException("Provider context is unavailable");
        }

        Context storage = FrameworkInfo.getStorageContext(context);
        int bootCount = -1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
        {
            try
            {
                bootCount = Settings.Global.getInt(
                        context.getContentResolver(),
                        Settings.Global.BOOT_COUNT,
                        -1
                );
            }
            catch (Throwable ignored)
            {
            }
        }

        SharedPreferences.Editor editor = storage
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("active", true)
                .putInt("boot_count", bootCount)
                .putLong("reported_elapsed", SystemClock.elapsedRealtime())
                .putLong("reported_wall", System.currentTimeMillis());

        boolean saved = editor.commit();
        Bundle result = new Bundle();
        result.putBoolean("saved", saved);
        return result;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder)
    {
        return null;
    }

    @Override
    public String getType(Uri uri)
    {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values)
    {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs)
    {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs)
    {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
