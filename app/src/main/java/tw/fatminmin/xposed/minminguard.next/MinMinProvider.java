package tw.fatminmin.xposed.minminguard.next;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Binder;
import android.util.Log;

import androidx.annotation.Nullable;

import tw.fatminmin.xposed.minminguard.next.orm.AppData;
import tw.fatminmin.xposed.minminguard.next.orm.AppDataDao;
import tw.fatminmin.xposed.minminguard.next.orm.DaoMaster;
import tw.fatminmin.xposed.minminguard.next.orm.DaoSession;

import java.util.List;

/**
 * Write-only statistics provider. A target process can report only its own
 * statistics, and only while it holds the app-specific settings URI grant
 * issued by SettingsUriGrantManager.
 */
public class MinMinProvider extends ContentProvider {
    private static final String TAG = "ReMinMinGuardProvider";
    private DaoMaster.DevOpenHelper helper;
    private SQLiteDatabase db;
    private DaoMaster daoMaster;
    private DaoSession daoSession;
    private AppDataDao appDataDao;

    @Override
    public boolean onCreate() {
        Context context = getContext();
        if (context == null) return false;

        helper = new DaoMaster.DevOpenHelper(context, "mmg", null);
        db = helper.getWritableDatabase();
        daoMaster = new DaoMaster(db);
        daoSession = daoMaster.newSession();
        appDataDao = daoSession.getAppDataDao();
        return true;
    }

    @Nullable
    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        // Statistics are intentionally not readable through this exported provider.
        return null;
    }

    @Nullable
    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Nullable
    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        String callerPackage = authenticateStatisticsWrite(uri, values);
        Integer blockNum = values.getAsInteger(Common.KEY_BLOCK_NUM);
        String network = values.getAsString(Common.KEY_NETWORK);

        if (blockNum == null && (network == null || network.trim().isEmpty())) {
            throw new IllegalArgumentException("Statistics update contains no supported fields");
        }
        if (blockNum != null && blockNum <= 0) {
            throw new IllegalArgumentException("Block count increment must be positive");
        }
        if (network != null && (network.trim().isEmpty() || network.length() > 128)) {
            throw new IllegalArgumentException("Invalid ad-network name");
        }

        List<AppData> list = appDataDao.queryBuilder()
                .where(AppDataDao.Properties.PkgName.eq(callerPackage))
                .list();

        final AppData appData;
        if (list.size() == 1) {
            appData = list.get(0);
        } else if (list.isEmpty()) {
            appData = new AppData(callerPackage, "", 0);
        } else {
            Log.e(TAG, "Duplicate statistics rows for package=" + callerPackage);
            throw new IllegalStateException("Duplicate statistics rows");
        }

        if (blockNum != null) {
            appData.setBlockNum(appData.getBlockNum() + blockNum);
        }
        if (network != null) {
            String current = appData.getAdNetworks();
            if (current == null) current = "";
            if (!current.contains(network)) {
                if (!current.isEmpty()) current += " ";
                appData.setAdNetworks(current + network);
            }
        }

        if (list.size() == 1) {
            appDataDao.update(appData);
        } else {
            appDataDao.insert(appData);
        }

        return 1;
    }

    /**
     * Authenticate the Binder caller and bind the statistics URI to that exact
     * package. The existing per-target settings read grant is the capability
     * proving that ReMinMinGuard currently has this package enabled for hooking.
     */
    private String authenticateStatisticsWrite(Uri uri, ContentValues values) {
        Context context = getContext();
        if (context == null || uri == null || values == null) {
            throw new SecurityException("Missing provider context or request data");
        }

        if (!"content".equals(uri.getScheme())
                || !BuildConfig.APPLICATION_ID.equals(uri.getAuthority())) {
            throw new SecurityException("Invalid statistics provider URI");
        }

        List<String> path = uri.getPathSegments();
        if (path.size() != 2 || !"stats".equals(path.get(0))) {
            throw new SecurityException("Invalid statistics URI path");
        }

        String uriPackage = path.get(1);
        String callerPackage = getCallingPackage();
        if (callerPackage == null || !callerPackage.equals(uriPackage)) {
            throw new SecurityException("Caller may report statistics only for itself");
        }

        String valuesPackage = values.getAsString(Common.KEY_PKG_NAME);
        if (!callerPackage.equals(valuesPackage)) {
            throw new SecurityException("Statistics package does not match Binder caller");
        }

        int callingUid = Binder.getCallingUid();
        String[] packagesForUid = context.getPackageManager().getPackagesForUid(callingUid);
        boolean uidOwnsCallerPackage = false;
        if (packagesForUid != null) {
            for (String packageName : packagesForUid) {
                if (callerPackage.equals(packageName)) {
                    uidOwnsCallerPackage = true;
                    break;
                }
            }
        }
        if (!uidOwnsCallerPackage) {
            throw new SecurityException("Binder UID does not own the calling package");
        }

        Uri settingsUri = ProviderContract.settingsUri(callerPackage);
        int grantResult = context.checkUriPermission(
                settingsUri, -1, callingUid, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (grantResult != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Caller has no active ReMinMinGuard settings grant");
        }

        return callerPackage;
    }
}
