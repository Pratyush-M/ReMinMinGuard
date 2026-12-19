package tw.fatminmin.xposed.minminguard.next;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

/**
 * Restores the selected applications' settings-provider URI grants after boot.
 * This must run before a selected app tries to create ReMinMinGuard's package
 * context to load the v4 runtime bridge.
 */
public final class SettingsGrantBootReceiver extends BroadcastReceiver
{
    private static final String TAG = "ReMinMinGuard";

    @Override
    public void onReceive(Context context, Intent intent)
    {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()))
        {
            return;
        }

        final BroadcastReceiver.PendingResult pendingResult = goAsync();
        final Context appContext = context.getApplicationContext();

        Thread worker = new Thread(() ->
        {
            try
            {
                Context preferencesContext = appContext;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                {
                    Context deviceProtectedContext =
                            appContext.createDeviceProtectedStorageContext();
                    if (deviceProtectedContext != null)
                    {
                        preferencesContext = deviceProtectedContext;
                    }
                }

                SharedPreferences prefs = preferencesContext.getSharedPreferences(
                        Common.MOD_PREFS,
                        Common.getPrefMode()
                );

                Log.i(TAG, "Boot completed; restoring selected-app settings URI grants");
                SettingsUriGrantManager.syncNow(appContext, prefs);
            }
            catch (Throwable error)
            {
                Log.e(TAG, "Boot settings URI grant synchronization failed", error);
            }
            finally
            {
                pendingResult.finish();
            }
        }, "RMMG-BootGrantSync");

        worker.start();
    }
}
