package tw.fatminmin.xposed.minminguard.next;


import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.util.Log;
import java.util.List;

public final class MinMinSettingsProvider extends ContentProvider
{
    private static final String[] COLUMNS = {
            "mode",
            "enabled",
            "url_enabled",
            "user_block_prefixes"
    };

    @Override
    public boolean onCreate()
    {
        return getContext() != null;
    }

    @Override
    public Cursor query(

            Uri uri,
            String[] projection,
            String selection,
            String[] selectionArgs,
            String sortOrder)
    {
        Log.i(
                "ReMinMinGuardProvider",
                "QUERY ENTER: uri=" + uri
                        + ", callingUid=" + Binder.getCallingUid()
                        + ", callingPackage=" + getCallingPackage()
        );
        // Identify and authenticate the requesting application.
        String caller = getCallingPackage();

        if (caller == null)
        {
            throw new SecurityException("Unknown provider caller");
        }

        List<String> segments = uri.getPathSegments();

        // Each application can request only its own settings URI.
        if (segments.size() != 2
                || !"prefs".equals(segments.get(0))
                || !caller.equals(segments.get(1)))
        {
            throw new SecurityException("Invalid settings URI");
        }

        // Confirm that the calling UID owns the identified package.
        int callingUid = Binder.getCallingUid();
        String[] packages = getContext()
                .getPackageManager()
                .getPackagesForUid(callingUid);

        boolean uidMatches = false;

        if (packages != null)
        {
            for (String packageName : packages)
            {
                if (caller.equals(packageName))
                {
                    uidMatches = true;
                    break;
                }
            }
        }

        if (!uidMatches)
        {
            throw new SecurityException("Caller UID mismatch");
        }

        // Open the preferences from the module's own DE storage.
        Context storageContext = getContext();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
        {
            storageContext = storageContext.createDeviceProtectedStorageContext();
        }

        SharedPreferences prefs = storageContext.getSharedPreferences(
                Common.MOD_PREFS,
                Context.MODE_PRIVATE
        );

        String mode = prefs.getString(
                Common.KEY_MODE,
                Common.VALUE_MODE_BLACKLIST
        );

        // Do not disclose settings to applications that are not enabled.
        boolean enabled = isEnabled(prefs, caller, mode);

        boolean urlEnabled = enabled
                && prefs.getBoolean(caller + "_url", false);

        String customPrefixes = enabled
                ? prefs.getString(Common.KEY_USER_BLOCK_PREFIXES, "")
                : "";

        MatrixCursor cursor = new MatrixCursor(COLUMNS);

        cursor.addRow(new Object[] {
                mode,
                enabled ? 1 : 0,
                urlEnabled ? 1 : 0,
                customPrefixes
        });
        Log.i(
                "ReMinMinGuardProvider",
                "QUERY RETURN: caller=" + caller
                        + ", mode=" + mode
                        + ", enabled=" + enabled
                        + ", urlEnabled=" + urlEnabled
                        + ", rows=" + cursor.getCount()
        );
        return cursor;
    }

    static boolean isEnabled(
            SharedPreferences prefs,
            String packageName,
            String mode)
    {
        if (Common.VALUE_MODE_AUTO.equals(mode))
        {
            return true;
        }
        else if (Common.VALUE_MODE_BLACKLIST.equals(mode))
        {
            return prefs.getBoolean(packageName, false);
        }
        else if (Common.VALUE_MODE_WHITELIST.equals(mode))
        {
            return !prefs.getBoolean(
                    Common.getWhiteListKey(packageName),
                    false
            );
        }

        return false;
    }

    @Override
    public String getType(Uri uri)
    {
        return "vnd.android.cursor.item/vnd.remingard.settings";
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
    public int update(
            Uri uri,
            ContentValues values,
            String selection,
            String[] selectionArgs)
    {
        throw new UnsupportedOperationException("Read-only provider");
    }
}