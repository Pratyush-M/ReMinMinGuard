package tw.fatminmin.xposed.minminguard.next.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import tw.fatminmin.xposed.minminguard.next.Common;
import tw.fatminmin.xposed.minminguard.next.R;
import tw.fatminmin.xposed.minminguard.next.RootAccessChecker;
import tw.fatminmin.xposed.minminguard.next.ZygiskBackendInstaller;

/** Mandatory v4 first-run gate for root access and the Zygisk companion. */
public final class SetupActivity extends AppCompatActivity
{
    private static final String PREFS = "rmmg_v4_setup";
    private static final String KEY_COMPLETE = "complete";
    private static final String KEY_PENDING_REBOOT = "pending_reboot";
    private static final String KEY_INSTALL_BOOT_COUNT = "install_boot_count";
    private static final String KEY_PROVIDER_CONFIRMED = "provider_confirmed";

    private SharedPreferences preferences;
    private TextView statusView;
    private Button rootButton;
    private Button installButton;
    private Button verifyButton;
    private CheckBox providerCheck;
    private boolean rootAvailable;
    private boolean checking;
    private boolean pendingReboot;

    public static boolean isSetupComplete(Context context)
    {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_COMPLETE, false);
    }

    private int getBootCount()
    {
        try
        {
            return Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT);
        }
        catch (Settings.SettingNotFoundException ignored)
        {
            return -1;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState)
    {
        String theme = getSharedPreferences(Common.UI_PREFS, Common.getPrefMode())
                .getString(Common.KEY_THEME, Common.VALUE_THEME_SYSTEM);
        boolean darkTheme = Common.isDarkTheme(theme);
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppTheme);
        if (darkTheme)
        {
            EdgeToEdge.enable(this, SystemBarStyle.dark(Color.TRANSPARENT));
        }
        else
        {
            EdgeToEdge.enable(this, SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT));
        }

        super.onCreate(savedInstanceState);
        if (isSetupComplete(this))
        {
            openMainApp();
            return;
        }
        setContentView(R.layout.activity_setup);

        preferences = getSharedPreferences(PREFS, MODE_PRIVATE);
        statusView = findViewById(R.id.setup_status);
        rootButton = findViewById(R.id.setup_root_button);
        installButton = findViewById(R.id.setup_install_button);
        verifyButton = findViewById(R.id.setup_verify_button);
        providerCheck = findViewById(R.id.setup_provider_confirm);

        View setupRoot = findViewById(R.id.setup_root);
        final int baseLeft = setupRoot.getPaddingLeft();
        final int baseTop = setupRoot.getPaddingTop();
        final int baseRight = setupRoot.getPaddingRight();
        final int baseBottom = setupRoot.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(setupRoot, (view, insets) ->
        {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars());
            view.setPadding(baseLeft + bars.left, baseTop + bars.top,
                    baseRight + bars.right, baseBottom + bars.bottom);
            return insets;
        });

        providerCheck.setChecked(preferences.getBoolean(KEY_PROVIDER_CONFIRMED, false));
        providerCheck.setOnCheckedChangeListener((button, checked) ->
        {
            preferences.edit().putBoolean(KEY_PROVIDER_CONFIRMED, checked).apply();
            updateInstallButton();
        });
        rootButton.setOnClickListener(view -> checkRootAccess());
        installButton.setOnClickListener(view -> installCompanion());
        verifyButton.setOnClickListener(view -> verifyAfterReboot());

        pendingReboot = preferences.getBoolean(KEY_PENDING_REBOOT, false);
        int installBootCount = preferences.getInt(KEY_INSTALL_BOOT_COUNT, -1);
        int currentBootCount = getBootCount();
        boolean deviceHasRebooted = pendingReboot
                && installBootCount >= 0
                && currentBootCount >= 0
                && currentBootCount != installBootCount;

        if (deviceHasRebooted)
        {
            verifyAfterReboot();
        }
        else if (pendingReboot)
        {
            showWaitingForReboot();
        }
        else
        {
            showInitialInstructions();
        }
    }

    private void showInitialInstructions()
    {
        pendingReboot = false;
        statusView.setText(R.string.setup_status_root_required);
        rootButton.setVisibility(View.VISIBLE);
        updateRootButton();
        installButton.setVisibility(View.VISIBLE);
        installButton.setEnabled(false);
        verifyButton.setVisibility(View.GONE);
        updateInstallButton();
    }

    private void showWaitingForReboot()
    {
        pendingReboot = true;
        rootAvailable = false;
        statusView.setText(R.string.setup_waiting_reboot);
        rootButton.setVisibility(View.GONE);
        installButton.setVisibility(View.GONE);
        // Do not allow an early verification to unlock the app in the same boot.
        verifyButton.setVisibility(View.GONE);
    }

    private void updateRootButton()
    {
        if (rootButton == null) return;

        if (rootAvailable)
        {
            rootButton.setText(R.string.setup_root_granted_button);
            rootButton.setEnabled(false);
            rootButton.setClickable(false);
            rootButton.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(46, 125, 50)));
            rootButton.setTextColor(Color.WHITE);
            rootButton.setAlpha(1f);
        }
        else
        {
            rootButton.setText(R.string.setup_check_root);
            rootButton.setEnabled(!checking);
            rootButton.setClickable(!checking);
        }
    }

    private void updateInstallButton()
    {
        if (installButton == null || pendingReboot) return;
        installButton.setVisibility(View.VISIBLE);
        installButton.setEnabled(rootAvailable
                && providerCheck != null
                && providerCheck.isChecked()
                && !checking);
    }

    private void checkRootAccess()
    {
        if (checking) return;
        checking = true;
        rootAvailable = false;
        updateRootButton();
        rootButton.setText(R.string.runtime_root_checking);
        installButton.setEnabled(false);
        statusView.setText(R.string.setup_checking_root);

        RootAccessChecker.check(status ->
        {
            if (isFinishing() || isDestroyed()) return;
            checking = false;
            rootAvailable = status == RootAccessChecker.Status.AVAILABLE;
            updateRootButton();
            if (rootAvailable)
            {
                statusView.setText(R.string.setup_root_available);
            }
            else
            {
                statusView.setText(getString(R.string.setup_root_not_available, status.name()));
            }
            updateInstallButton();
        });
    }

    private void installCompanion()
    {
        if (checking || !rootAvailable || !providerCheck.isChecked()) return;
        checking = true;
        rootButton.setEnabled(false);
        installButton.setEnabled(false);
        statusView.setText(R.string.setup_installing_backend);

        ZygiskBackendInstaller.install(this, result ->
        {
            if (isFinishing() || isDestroyed()) return;
            checking = false;
            updateRootButton();
            if (result.success)
            {
                preferences.edit()
                        .putBoolean(KEY_PENDING_REBOOT, true)
                        .putInt(KEY_INSTALL_BOOT_COUNT, getBootCount())
                        .apply();
                showWaitingForReboot();
            }
            else
            {
                String detail = result.error == null ? "Unknown error" : result.error;
                String output = result.output == null ? "" : result.output.trim();
                if (!output.isEmpty()) detail += "\n\n" + output;
                statusView.setText(getString(R.string.setup_install_failed, detail));
                updateInstallButton();
            }
        });
    }

    private void verifyAfterReboot()
    {
        if (checking) return;
        checking = true;
        rootButton.setVisibility(View.GONE);
        installButton.setVisibility(View.GONE);
        verifyButton.setVisibility(View.VISIBLE);
        verifyButton.setEnabled(false);
        statusView.setText(R.string.setup_verifying_after_reboot);

        RootAccessChecker.check(rootStatus ->
        {
            if (isFinishing() || isDestroyed()) return;
            if (rootStatus != RootAccessChecker.Status.AVAILABLE)
            {
                checking = false;
                verifyButton.setEnabled(true);
                statusView.setText(getString(R.string.setup_root_not_available, rootStatus.name()));
                return;
            }

            ZygiskBackendInstaller.checkInstalled(this, result ->
            {
                if (isFinishing() || isDestroyed()) return;
                checking = false;
                if (result.success && providerCheck.isChecked())
                {
                    preferences.edit()
                            .putBoolean(KEY_PENDING_REBOOT, false)
                            .putBoolean(KEY_COMPLETE, true)
                            .apply();
                    statusView.setText(R.string.setup_complete);
                    rootButton.setVisibility(View.GONE);
                    installButton.setVisibility(View.GONE);
                    verifyButton.setText(R.string.setup_continue);
                    verifyButton.setEnabled(true);
                    verifyButton.setOnClickListener(view -> openMainApp());
                }
                else
                {
                    String detail = result.error == null
                            ? getString(R.string.setup_provider_confirmation_required)
                            : result.error;
                    statusView.setText(getString(R.string.setup_backend_not_ready, detail));
                    verifyButton.setText(R.string.setup_retry_verification);
                    verifyButton.setEnabled(true);
                    verifyButton.setOnClickListener(view -> retrySetup());
                }
            });
        });
    }

    private void retrySetup()
    {
        pendingReboot = false;
        preferences.edit().putBoolean(KEY_PENDING_REBOOT, false).apply();
        providerCheck.setVisibility(View.VISIBLE);
        showInitialInstructions();
        statusView.setText(R.string.setup_backend_not_ready_retry);
    }

    private void openMainApp()
    {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    @Override
    public void onBackPressed()
    {
        Toast.makeText(this, R.string.setup_required_toast, Toast.LENGTH_LONG).show();
    }
}
