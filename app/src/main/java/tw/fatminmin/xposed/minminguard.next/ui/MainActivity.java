package tw.fatminmin.xposed.minminguard.next.ui;

import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.graphics.Color;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import android.view.View;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.core.view.MenuItemCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.viewpager.widget.ViewPager;

import com.google.android.material.navigation.NavigationView;
import com.google.android.material.tabs.TabLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tw.fatminmin.xposed.minminguard.next.Common;
import tw.fatminmin.xposed.minminguard.next.PrefFileManager;
import tw.fatminmin.xposed.minminguard.next.RootAccessChecker;
import tw.fatminmin.xposed.minminguard.next.RootForceStopper;
import tw.fatminmin.xposed.minminguard.next.BuildConfig;
import tw.fatminmin.xposed.minminguard.next.ZygiskBackendInstaller;
import tw.fatminmin.xposed.minminguard.next.R;
import tw.fatminmin.xposed.minminguard.next.ui.adapter.ModeFragmentAdapter;
import tw.fatminmin.xposed.minminguard.next.ui.dialog.SettingsDialogFragment;
import tw.fatminmin.xposed.minminguard.next.ui.dialog.StatsDialogFragment;
import tw.fatminmin.xposed.minminguard.next.ui.fragments.MainFragment;
import tw.fatminmin.xposed.minminguard.next.ui.models.AppDetails;
import tw.fatminmin.xposed.minminguard.next.SettingsUriGrantManager;

public class MainActivity extends AppCompatActivity
{

    public volatile ArrayList<AppDetails> masterAppList;

    private ArrayList<AppDetails> filteredAppList;
    private SharedPreferences uiPref;
    public SharedPreferences modPref;
    private ViewPager mViewPager;
    private ModeFragmentAdapter mAdapter;
    private DrawerLayout mDrawerLayout;
    private final NavigationView.OnNavigationItemSelectedListener mNavListener = new NavigationView.OnNavigationItemSelectedListener()
    {
        @Override
        public boolean onNavigationItemSelected(MenuItem menuItem)
        {
            mDrawerLayout.closeDrawers();
            switch (menuItem.getItemId())
            {
                case R.id.action_settings:
                    SettingsDialogFragment.newInstance().show(getSupportFragmentManager(), "dialog");
                    break;
                case R.id.action_statistics:
                    StatsDialogFragment.newInstance().show(getSupportFragmentManager(), "stats");
                    break;
                case R.id.action_tutorial:
                    showIntro();
                    break;
                case R.id.action_donate:
                    Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/rushiranpise/MinMinGuard-Next"));
                    startActivity(it);
                    break;
                case R.id.action_about:
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Pratyush-M/ReMinMinGuard")));
                    break;
                default:
                    break;
            }
            return true;
        }
    };
    private ActionBarDrawerToggle mToggle;
    private ProgressDialog progressDialog;
    private ProgressDialog rootForceStopProgress;
    private SwipeRefreshLayout swipeRefreshLayout;
    private PrefFileManager prefFileManager;
    private RootAccessChecker.Status rootAccessStatus = RootAccessChecker.Status.CHECKING;
    private boolean rootCheckInFlight;
    private boolean activityResumed;
    private boolean companionCheckInFlight;
    private boolean companionDialogShowing;
    private boolean companionInstallInFlight;
    private ProgressDialog companionInstallProgress;

    // Coalesce multiple checkbox changes (including batch selection) into one grant-sync job.
    private final Handler grantSyncHandler = new Handler(Looper.getMainLooper());
    private final Set<String> pendingGrantPackages = new HashSet<>();
    private boolean fullGrantSyncPending;

    private final Runnable grantSyncRunnable = this::runPendingGrantSync;

    private final SharedPreferences.OnSharedPreferenceChangeListener modPrefListener =
            (sharedPreferences, key) -> queueGrantSync(key);

    /*
     * App switches are staged until the root force-stop transaction completes.
     * Keys are the exact SharedPreferences keys used by the module (package
     * name for blacklist, package_whitelist for whitelist).
     */
    private final Map<String, Boolean> stagedBooleanSettings = new HashMap<>();
    private ArrayList<String> packagesAwaitingForceStop = new ArrayList<>();
    private int forceStopPackageIndex;
    private String applyingMode;
    private static final String STATE_STAGED_KEYS = "rmmg_staged_keys";
    private static final String STATE_STAGED_VALUES = "rmmg_staged_values";
    private static final String STATE_FORCE_STOP_PACKAGES = "rmmg_force_stop_packages";
    private static final String STATE_FORCE_STOP_INDEX = "rmmg_force_stop_index";
    private static final String STATE_APPLYING_MODE = "rmmg_applying_mode";

    @Override
    public void attachBaseContext(Context newBase)
    {
        super.attachBaseContext(newBase);
        prefFileManager = PrefFileManager.getInstance(this);
    }

    @Override
    protected void onStart()
    {
        super.onStart();

        if (modPref != null)
        {
            modPref.registerOnSharedPreferenceChangeListener(modPrefListener);
        }

        prefFileManager.onResume();
    }

    @Override
    protected void onStop()
    {
        if (modPref != null)
        {
            modPref.unregisterOnSharedPreferenceChangeListener(modPrefListener);
        }

        prefFileManager.onPause();
        super.onStop();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState)
    {
        /* Deterministic theme selection. The saved pref maps 1:1 to one of two
           EXPLICIT Material 3 themes (AppTheme = light palette, AppThemeDark =
           dark palette) via setTheme(). There is no AppCompat night-mode
           machinery and no night-qualified resource variants, so nothing can go
           stale or half-apply: every recreate - including right after a theme
           switch - inflates with the exact theme chosen here. "System" is
           resolved against the real device state by Common.isDarkTheme(). */
        String theme = getSharedPreferences(Common.UI_PREFS, Common.getPrefMode())
                .getString(Common.KEY_THEME, Common.VALUE_THEME_SYSTEM);
        boolean darkTheme = Common.isDarkTheme(theme);
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppTheme);

        /* Android 15+ (and mandatory for targetSdk 35+/36) edge-to-edge.
           The status/nav bar icon color is chosen from the SAME resolved theme
           (dark theme -> light icons, light theme -> dark icons), so it can
           never disagree with the applied palette - including right after a
           theme switch. SystemBarStyle.auto is NOT used because it evaluates
           the device configuration, which may differ from the forced theme. */
        if (darkTheme)
        {
            EdgeToEdge.enable(this, SystemBarStyle.dark(Color.TRANSPARENT));
        }
        else
        {
            EdgeToEdge.enable(this, SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT));
        }

        super.onCreate(savedInstanceState);

        // v4 requires working root access and the app's Zygisk companion.
        // Keep the main interface behind the mandatory first-run setup gate.
        if (!SetupActivity.isSetupComplete(this))
        {
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }

        prefFileManager.fixFolderPermissionsAsync();

        Context ctx = ContextCompat.createDeviceProtectedStorageContext(this);
        if (ctx == null) ctx = this;

        uiPref = getSharedPreferences(Common.UI_PREFS, Common.getPrefMode());
        modPref = ctx.getSharedPreferences(Common.MOD_PREFS, Common.getPrefMode());
        restorePendingApplyState(savedInstanceState);

        SettingsUriGrantManager.syncAsync(this, modPref);

        progressDialog = new ProgressDialog(this, R.style.MainSpinnerDialogStyle);
        progressDialog.setProgressStyle(ProgressDialog.STYLE_SPINNER);
        progressDialog.setMessage(getString(R.string.msg_wait));
        progressDialog.setCancelable(false);

        if (uiPref.getBoolean(Common.KEY_FIRST_TIME, true))
        {
            uiPref.edit().putBoolean(Common.KEY_FIRST_TIME, false).apply();
            showIntro();
        }

        setContentView(R.layout.activity_main);

        // Material 3 top app bar
        Toolbar toolbar = findViewById(R.id.top_toolbar);
        if (toolbar instanceof com.google.android.material.appbar.MaterialToolbar)
        {
            /* M3 toolbar content insets: keeps the nav button and the action
               icons clear of the screen edges / rounded corners. The theme
               has no Toolbar style so the defaults are not applied. */
            com.google.android.material.appbar.MaterialToolbar mt =
                (com.google.android.material.appbar.MaterialToolbar) toolbar;
            int inset = (int) (16 * getResources().getDisplayMetrics().density + 0.5f);
            mt.setContentInsetStartWithNavigation(inset);
            mt.setContentInsetEndWithActions(inset);
        }
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null)
        {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setHomeButtonEnabled(true);
        }

        // drawer view and navigation view setup
        NavigationView mNavigationView = findViewById(R.id.navigation_view);
        mNavigationView.setNavigationItemSelectedListener(mNavListener);

        mDrawerLayout = findViewById(R.id.drawer_layout);
        mToggle = new ActionBarDrawerToggle(this, mDrawerLayout, R.string.app_name, R.string.app_name);
        mDrawerLayout.addDrawerListener(mToggle);
        mToggle.syncState();

        // setup tab view
        mAdapter = new ModeFragmentAdapter(getSupportFragmentManager(), MainActivity.this);
        mViewPager = findViewById(R.id.viewpager);
        mViewPager.setAdapter(mAdapter);
        mViewPager.addOnPageChangeListener(new ViewPager.OnPageChangeListener()
        {
            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels)
            {
            }

            @Override
            public void onPageSelected(int position)
            {
                MainFragment fragment = getFragmentAt(position);
                if (fragment != null && fragment.isAlive)
                {
                    fragment.refreshUI();
                }
                refresh(true);
            }

            @Override
            public void onPageScrollStateChanged(int state)
            {
                if (state == 1)
                {
                    swipeRefreshLayout.setEnabled(false);
                }
                else if (state == 0)
                {
                    swipeRefreshLayout.setEnabled(true);
                }
            }
        });

        TabLayout mTabLayout = findViewById(R.id.sliding_tabs);
        mTabLayout.setupWithViewPager(mViewPager);

        switch (modPref.getString(Common.KEY_MODE, Common.VALUE_MODE_BLACKLIST))
        {
            case Common.VALUE_MODE_AUTO:
                mViewPager.setCurrentItem(0);
                break;
            case Common.VALUE_MODE_BLACKLIST:
                mViewPager.setCurrentItem(1);
                break;
            case Common.VALUE_MODE_WHITELIST:
                mViewPager.setCurrentItem(2);
                break;
            default:
                break;
        }

        /* Keep the content above the system bars (edge-to-edge).
           The DrawerLayout has fitsSystemWindows="true" so the NavigationView
           drawer draws behind the status bar; the top app bar gets the status
           bar inset and the list gets the navigation bar inset. */
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.drawer_layout), (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            );
            /* The AppBarLayout handles the status bar inset for the toolbar;
               we only keep the list above the navigation bar, and the toolbar
               icons clear of display cutouts / rounded corners. */
            View toolbar2 = findViewById(R.id.top_toolbar);
            if (toolbar2 != null) {
                toolbar2.setPadding(bars.left, 0, bars.right, 0);
            }
            View content = findViewById(R.id.swipeRefresh);
            if (content != null) {
                content.setPadding(0, 0, 0, bars.bottom);
            }
            return insets;
        });

        masterAppList = new ArrayList<>();
        filteredAppList = new ArrayList<>();

        swipeRefreshLayout = findViewById(R.id.swipeRefresh);
        swipeRefreshLayout.setOnRefreshListener(new SwipeRefreshLayout.OnRefreshListener()
        {
            @Override
            public void onRefresh()
            {
                refresh(false);
            }
        });

        refresh(true);
        checkRootAccess();
    }

    @Override
    public void onResume()
    {
        super.onResume();
        activityResumed = true;
        refresh(false);
        if (rootAccessStatus == RootAccessChecker.Status.AVAILABLE)
        {
            checkCompanionStatus();
        }
    }

    @Override
    protected void onPause()
    {
        activityResumed = false;
        super.onPause();
    }

    @Override
    protected void onDestroy()
    {
        if (companionInstallProgress != null && companionInstallProgress.isShowing())
        {
            companionInstallProgress.dismiss();
        }
        companionInstallProgress = null;
        super.onDestroy();
    }

    private void checkCompanionStatus()
    {
        if (BuildConfig.DEBUG || !activityResumed || companionCheckInFlight || companionDialogShowing
                || companionInstallInFlight || rootAccessStatus != RootAccessChecker.Status.AVAILABLE
                || !SetupActivity.isSetupComplete(this))
        {
            return;
        }

        companionCheckInFlight = true;
        ZygiskBackendInstaller.checkInstalled(this, result ->
        {
            companionCheckInFlight = false;
            if (!activityResumed || isFinishing() || isDestroyed()) return;
            if (result.success) return;

            String state = result.output == null ? "" : result.output.trim();
            switch (state)
            {
                case "pending_reboot":
                    showCompanionRebootDialog();
                    break;
                case "missing":
                case "outdated":
                case "incomplete":
                    showCompanionUpdateDialog();
                    break;
                case "disabled":
                    showCompanionInfoDialog(R.string.zygisk_companion_disabled_message);
                    break;
                case "pending_removal":
                    showCompanionInfoDialog(R.string.zygisk_companion_pending_removal_message);
                    break;
                case "newer":
                    showCompanionInfoDialog(R.string.zygisk_companion_newer_message);
                    break;
                default:
                    showCompanionCheckFailedDialog(result.error);
                    break;
            }
        });
    }

    private void showCompanionUpdateDialog()
    {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.zygisk_companion_update_required_title)
                .setMessage(R.string.zygisk_companion_update_required_message)
                .setPositiveButton(R.string.zygisk_companion_update_button,
                        (ignored, which) -> installCompanionFromPrompt())
                .setNegativeButton(R.string.zygisk_companion_later, null)
                .create();
        showCompanionDialog(dialog);
    }

    private void showCompanionRebootDialog()
    {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.zygisk_companion_reboot_required_title)
                .setMessage(R.string.zygisk_companion_reboot_required_message)
                .setPositiveButton(R.string.zygisk_companion_reboot_now,
                        (ignored, which) -> requestCompanionReboot())
                .setNegativeButton(R.string.zygisk_companion_later, null)
                .create();
        showCompanionDialog(dialog);
    }

    private void showCompanionInfoDialog(int messageRes)
    {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.zygisk_companion_status_title)
                .setMessage(messageRes)
                .setPositiveButton(R.string.btn_ok, null)
                .create();
        showCompanionDialog(dialog);
    }

    private void showCompanionCheckFailedDialog(String error)
    {
        String message = getString(R.string.zygisk_companion_check_failed_message);
        if (error != null && !error.trim().isEmpty()) message += "\n\n" + error.trim();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.zygisk_companion_status_title)
                .setMessage(message)
                .setPositiveButton(R.string.zygisk_companion_retry,
                        (ignored, which) -> grantSyncHandler.post(this::checkCompanionStatus))
                .setNegativeButton(R.string.zygisk_companion_later, null)
                .create();
        showCompanionDialog(dialog);
    }

    private void showCompanionDialog(AlertDialog dialog)
    {
        companionDialogShowing = true;
        dialog.setOnDismissListener(ignored ->
        {
            companionDialogShowing = false;
        });
        dialog.show();
    }

    private void installCompanionFromPrompt()
    {
        if (companionInstallInFlight || isFinishing() || isDestroyed()) return;
        companionInstallInFlight = true;
        companionInstallProgress = new ProgressDialog(this, R.style.MainSpinnerDialogStyle);
        companionInstallProgress.setProgressStyle(ProgressDialog.STYLE_SPINNER);
        companionInstallProgress.setMessage(getString(R.string.zygisk_companion_installing));
        companionInstallProgress.setCancelable(false);
        companionInstallProgress.show();

        ZygiskBackendInstaller.install(this, result ->
        {
            companionInstallInFlight = false;
            if (companionInstallProgress != null && companionInstallProgress.isShowing())
            {
                companionInstallProgress.dismiss();
            }
            companionInstallProgress = null;
            if (!activityResumed || isFinishing() || isDestroyed()) return;

            if (result.success)
            {
                showCompanionRebootDialog();
            }
            else
            {
                String detail = result.error == null ? "Unknown error" : result.error;
                String output = result.output == null ? "" : result.output.trim();
                if (output.length() > 1200) output = output.substring(0, 1200);
                String message = getString(R.string.zygisk_companion_install_failed, detail, output);
                AlertDialog dialog = new AlertDialog.Builder(this)
                        .setTitle(R.string.zygisk_companion_status_title)
                        .setMessage(message)
                        .setPositiveButton(R.string.zygisk_companion_retry,
                                (ignored, which) -> installCompanionFromPrompt())
                        .setNegativeButton(R.string.zygisk_companion_later, null)
                        .create();
                showCompanionDialog(dialog);
            }
        });
    }

    private void requestCompanionReboot()
    {
        ZygiskBackendInstaller.reboot(this, result ->
        {
            if (!activityResumed || isFinishing() || isDestroyed()) return;
            if (result.success)
            {
                Toast.makeText(this, R.string.zygisk_companion_rebooting, Toast.LENGTH_LONG).show();
            }
            else
            {
                String detail = result.error == null ? "Unknown error" : result.error;
                new AlertDialog.Builder(this)
                        .setTitle(R.string.zygisk_companion_status_title)
                        .setMessage(getString(R.string.zygisk_companion_reboot_failed, detail))
                        .setPositiveButton(R.string.btn_ok, null)
                        .show();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState)
    {
        ArrayList<String> keys = new ArrayList<>(stagedBooleanSettings.keySet());
        boolean[] values = new boolean[keys.size()];
        for (int i = 0; i < keys.size(); i++)
        {
            values[i] = stagedBooleanSettings.get(keys.get(i));
        }
        outState.putStringArrayList(STATE_STAGED_KEYS, keys);
        outState.putBooleanArray(STATE_STAGED_VALUES, values);
        outState.putStringArrayList(STATE_FORCE_STOP_PACKAGES, packagesAwaitingForceStop);
        outState.putInt(STATE_FORCE_STOP_INDEX, forceStopPackageIndex);
        outState.putString(STATE_APPLYING_MODE, applyingMode);
        super.onSaveInstanceState(outState);
    }


    @Override
    public void onBackPressed()
    {
        if (mDrawerLayout.isDrawerOpen(GravityCompat.START))
        {
            mDrawerLayout.closeDrawer(GravityCompat.START);
            return;
        }
        else if (mDrawerLayout.isDrawerOpen(GravityCompat.END))
        {
            mDrawerLayout.closeDrawer(GravityCompat.END);
            return;
        }

        moveTaskToBack(true);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu)
    {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        SearchView searchView = (SearchView) MenuItemCompat.getActionView(menu.findItem(R.id.action_search));
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener()
        {
            @Override
            public boolean onQueryTextSubmit(String query)
            {
                return false;
            }

            @Override
            public boolean onQueryTextChange(String query)
            {
                filterAppList(query);
                return true;
            }
        });

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item)
    {
        return mToggle.onOptionsItemSelected(item) || super.onOptionsItemSelected(item);
    }

    private MainFragment getCurrentFragment()
    {
        /* After an activity recreate (theme change / rotation) the pager
           adapter's pre-created instances are NOT the fragments actually
           attached to the FragmentManager - the manager restores its own
           instances with the standard ViewPager tag. Resolve the attached
           fragment, otherwise refresh() would hit a phantom fragment with
           no view/adapter and the app list would never load. */
        androidx.fragment.app.Fragment f = getSupportFragmentManager().findFragmentByTag(
                "android:switcher:" + R.id.viewpager + ":" + mViewPager.getCurrentItem());
        if (f instanceof MainFragment)
        {
            return (MainFragment) f;
        }
        return (MainFragment) mAdapter.getItem(mViewPager.getCurrentItem());
    }

    private MainFragment getFragmentAt(int position)
    {
        androidx.fragment.app.Fragment f = getSupportFragmentManager().findFragmentByTag(
                "android:switcher:" + R.id.viewpager + ":" + position);
        if (f instanceof MainFragment)
        {
            return (MainFragment) f;
        }
        return (MainFragment) mAdapter.getItem(position);
    }

    private void restorePendingApplyState(Bundle state)
    {
        if (state == null)
        {
            return;
        }

        ArrayList<String> keys = state.getStringArrayList(STATE_STAGED_KEYS);
        boolean[] values = state.getBooleanArray(STATE_STAGED_VALUES);
        if (keys != null && values != null)
        {
            int count = Math.min(keys.size(), values.length);
            for (int i = 0; i < count; i++)
            {
                stagedBooleanSettings.put(keys.get(i), values[i]);
            }
        }

        ArrayList<String> packages = state.getStringArrayList(STATE_FORCE_STOP_PACKAGES);
        if (packages != null)
        {
            packagesAwaitingForceStop = new ArrayList<>(packages);
        }
        forceStopPackageIndex = state.getInt(STATE_FORCE_STOP_INDEX, 0);
        applyingMode = state.getString(STATE_APPLYING_MODE);
    }

    /** Stage a package checkbox change without writing to module preferences. */
    public void stagePackageSetting(String packageName, MainFragment.FragmentMode mode, boolean checked)
    {
        if (packageName == null || mode == null || mode == MainFragment.FragmentMode.AUTO || modPref == null)
        {
            return;
        }

        String key = mode == MainFragment.FragmentMode.BLACKLIST
                ? packageName
                : Common.getWhiteListKey(packageName);
        boolean committedValue = modPref.getBoolean(key, false);

        if (checked == committedValue)
        {
            stagedBooleanSettings.remove(key);
        }
        else
        {
            stagedBooleanSettings.put(key, checked);
        }
    }

    private boolean getProposedBoolean(String key, boolean defaultValue, boolean includeStaged)
    {
        if (includeStaged)
        {
            Boolean staged = stagedBooleanSettings.get(key);
            if (staged != null)
            {
                return staged;
            }
        }
        return modPref.getBoolean(key, defaultValue);
    }

    /** Returns the actual hook-enabled state, matching Main.isEnabled(). */
    private boolean isBlockingEnabled(String packageName, String mode, boolean includeStaged)
    {
        if (Common.VALUE_MODE_AUTO.equals(mode))
        {
            return true;
        }
        if (Common.VALUE_MODE_BLACKLIST.equals(mode))
        {
            return getProposedBoolean(packageName, false, includeStaged);
        }
        if (Common.VALUE_MODE_WHITELIST.equals(mode))
        {
            return !getProposedBoolean(Common.getWhiteListKey(packageName), false, includeStaged);
        }
        return false;
    }

    /** Current root state shared by all three main-screen tabs. */
    public RootAccessChecker.Status getRootAccessStatus()
    {
        return rootAccessStatus;
    }

    /** Run one root check and publish the result to every attached tab. */
    public void checkRootAccess()
    {
        if (rootCheckInFlight)
        {
            return;
        }

        rootCheckInFlight = true;
        rootAccessStatus = RootAccessChecker.Status.CHECKING;
        updateRootAccessStatusOnFragments();

        RootAccessChecker.check(status ->
        {
            if (isFinishing() || isDestroyed())
            {
                return;
            }
            rootCheckInFlight = false;
            rootAccessStatus = status;
            updateRootAccessStatusOnFragments();
            if (status == RootAccessChecker.Status.AVAILABLE && activityResumed)
            {
                checkCompanionStatus();
            }
        });
    }

    private void updateRootAccessStatusOnFragments()
    {
        if (mAdapter == null || mViewPager == null)
        {
            return;
        }
        for (int i = 0; i < mAdapter.getCount(); i++)
        {
            MainFragment fragment = getFragmentAt(i);
            if (fragment != null)
            {
                fragment.setRootAccessStatus(rootAccessStatus);
            }
        }
    }

    /** Start applying the staged configuration for the selected mode tab. */
    public void applyPendingChanges(MainFragment.FragmentMode mode)
    {
        if (rootCheckInFlight)
        {
            Toast.makeText(this, "Root access is still being checked. Please try again shortly.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (rootAccessStatus != RootAccessChecker.Status.AVAILABLE)
        {
            new AlertDialog.Builder(this)
                    .setTitle("Root access required")
                    .setMessage("ReMinMinGuard needs working root access to apply changes and force-stop affected apps. Enable root access for ReMinMinGuard in your root manager, then check again.")
                    .setPositiveButton(R.string.root_check_access, (dialog, which) -> checkRootAccess())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }

        if (applyingMode != null)
        {
            Toast.makeText(this, "An apply operation is already in progress.", Toast.LENGTH_SHORT).show();
            return;
        }

        final String targetMode = Common.getModeString(mode);
        final String currentMode = modPref.getString(Common.KEY_MODE, Common.VALUE_MODE_BLACKLIST);
        if (stagedBooleanSettings.isEmpty() && targetMode.equals(currentMode))
        {
            Toast.makeText(this, "There are no pending changes.", Toast.LENGTH_SHORT).show();
            return;
        }

        LinkedHashSet<String> affectedPackages = new LinkedHashSet<>();
        try
        {
            Set<String> protectedPackages = getProtectedForceStopPackages();
            List<PackageInfo> installedPackages = getPackageManager().getInstalledPackages(0);
            for (PackageInfo info : installedPackages)
            {
                if (info == null || info.packageName == null
                        || getPackageName().equals(info.packageName)
                        || isProtectedFromRootForceStop(info, protectedPackages))
                {
                    continue;
                }

                boolean wasBlockingEnabled = isBlockingEnabled(info.packageName, currentMode, false);
                boolean willBeBlockingEnabled = isBlockingEnabled(info.packageName, targetMode, true);
                if (wasBlockingEnabled != willBeBlockingEnabled)
                {
                    affectedPackages.add(info.packageName);
                }
            }
        }
        catch (Exception e)
        {
            new AlertDialog.Builder(this)
                    .setTitle("Unable to prepare changes")
                    .setMessage("ReMinMinGuard could not read the installed-app list, so it cannot safely determine which apps need to be force-stopped. No settings were saved.\n\n" + e.getMessage())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }

        packagesAwaitingForceStop = new ArrayList<>(affectedPackages);
        forceStopPackageIndex = 0;
        applyingMode = targetMode;

        if (packagesAwaitingForceStop.isEmpty())
        {
            commitPendingSettings();
        }
        else
        {
            showRootForceStopOverview();
        }
    }

    /**
     * Protect Android core processes and launcher surfaces from bulk automatic
     * force-stops, especially when the user switches into Auto mode.
     */
    private Set<String> getProtectedForceStopPackages()
    {
        Set<String> protectedPackages = new HashSet<>();
        protectedPackages.add("android");
        protectedPackages.add("com.android.systemui");
        protectedPackages.add("com.android.phone");
        protectedPackages.add("com.android.server.telecom");

        // Protect the user's selected dialer as well as the preloaded system
        // dialer. Either may be a separate, non-persistent app with a UID above
        // the system range, so the generic UID checks below may not catch it.
        TelecomManager telecomManager =
                (TelecomManager) getSystemService(Context.TELECOM_SERVICE);
        if (telecomManager != null)
        {
            String defaultDialerPackage = telecomManager.getDefaultDialerPackage();
            if (defaultDialerPackage != null && !defaultDialerPackage.isEmpty())
            {
                protectedPackages.add(defaultDialerPackage);
            }

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q)
            {
                String systemDialerPackage = telecomManager.getSystemDialerPackage();
                if (systemDialerPackage != null && !systemDialerPackage.isEmpty())
                {
                    protectedPackages.add(systemDialerPackage);
                }
            }
        }

        // The selected SMS app may also be a user-installed package.
        String defaultSmsPackage = Telephony.Sms.getDefaultSmsPackage(this);
        if (defaultSmsPackage != null && !defaultSmsPackage.isEmpty())
        {
            protectedPackages.add(defaultSmsPackage);
        }

        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        for (android.content.pm.ResolveInfo resolveInfo
                : getPackageManager().queryIntentActivities(homeIntent, 0))
        {
            if (resolveInfo != null && resolveInfo.activityInfo != null
                    && resolveInfo.activityInfo.packageName != null)
            {
                protectedPackages.add(resolveInfo.activityInfo.packageName);
            }
        }
        return protectedPackages;
    }

    private boolean isProtectedFromRootForceStop(
            PackageInfo info,
            Set<String> protectedPackages)
    {
        if (info.applicationInfo == null || protectedPackages.contains(info.packageName))
        {
            return true;
        }

        if ((info.applicationInfo.flags & ApplicationInfo.FLAG_PERSISTENT) != 0)
        {
            return true;
        }

        // Android reserves app IDs below 10000 for core/system UIDs in each user range.
        int appId = info.applicationInfo.uid % 100000;
        return appId < 10000;
    }

    private void showRootForceStopOverview()
    {
        if (applyingMode == null)
        {
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.root_force_stop_overview_title)
                .setMessage(getString(
                        R.string.root_force_stop_overview_message,
                        packagesAwaitingForceStop.size()
                ))
                .setPositiveButton(R.string.root_force_stop_continue,
                        (dialog, which) -> forceStopNextPackageWithRoot())
                .setNegativeButton(R.string.root_force_stop_cancel_apply,
                        (dialog, which) -> cancelApplyWorkflow())
                .setOnCancelListener(dialog -> cancelApplyWorkflow())
                .show();
    }

    private void forceStopNextPackageWithRoot()
    {
        if (applyingMode == null)
        {
            dismissRootForceStopProgress();
            return;
        }

        if (forceStopPackageIndex >= packagesAwaitingForceStop.size())
        {
            dismissRootForceStopProgress();
            commitPendingSettings();
            return;
        }

        final String packageName = packagesAwaitingForceStop.get(forceStopPackageIndex);
        final int step = forceStopPackageIndex + 1;
        final int total = packagesAwaitingForceStop.size();

        if (rootForceStopProgress == null)
        {
            rootForceStopProgress = new ProgressDialog(this);
            rootForceStopProgress.setProgressStyle(ProgressDialog.STYLE_SPINNER);
            rootForceStopProgress.setTitle(R.string.root_force_stop_overview_title);
            rootForceStopProgress.setCancelable(false);
            rootForceStopProgress.setCanceledOnTouchOutside(false);
        }

        rootForceStopProgress.setMessage(getString(
                R.string.root_force_stop_progress,
                step,
                total,
                getDisplayName(packageName)
        ));
        if (!rootForceStopProgress.isShowing())
        {
            rootForceStopProgress.show();
        }

        RootForceStopper.forceStop(packageName, result ->
        {
            dismissRootForceStopProgress();

            if (applyingMode == null)
            {
                return;
            }

            if (result.success)
            {
                forceStopPackageIndex++;
                forceStopNextPackageWithRoot();
            }
            else
            {
                showRootForceStopFailure(packageName, result);
            }
        });
    }

    private void showRootForceStopFailure(
            String packageName,
            RootForceStopper.Result result)
    {
        String details = result.error;
        if (details == null || details.trim().isEmpty())
        {
            details = "Exit code: " + result.exitCode;
            if (result.output != null && !result.output.trim().isEmpty())
            {
                details += "\\n" + result.output.trim();
            }
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.root_force_stop_failed_title)
                .setMessage(getString(
                        R.string.root_force_stop_failed_message,
                        getDisplayName(packageName),
                        details
                ))
                .setPositiveButton(R.string.root_force_stop_retry,
                        (dialog, which) -> forceStopNextPackageWithRoot())
                .setNegativeButton(R.string.root_force_stop_cancel_apply,
                        (dialog, which) -> cancelApplyWorkflow())
                .setOnCancelListener(dialog -> cancelApplyWorkflow())
                .show();
    }

    private void dismissRootForceStopProgress()
    {
        if (rootForceStopProgress != null && rootForceStopProgress.isShowing())
        {
            rootForceStopProgress.dismiss();
        }
    }

    private String getDisplayName(String packageName)
    {
        try
        {
            ApplicationInfo info = getPackageManager().getApplicationInfo(packageName, 0);
            CharSequence label = getPackageManager().getApplicationLabel(info);
            return label == null ? packageName : label.toString();
        }
        catch (Exception ignored)
        {
            return packageName;
        }
    }

    /** Cancel the root force-stop transaction without discarding staged UI changes. */
    private void cancelApplyWorkflow()
    {
        dismissRootForceStopProgress();
        applyingMode = null;
        packagesAwaitingForceStop.clear();
        forceStopPackageIndex = 0;
        Toast.makeText(this,
                "Apply cancelled. Your staged changes are still pending and were not saved.",
                Toast.LENGTH_LONG).show();
    }

    private void commitPendingSettings()
    {
        dismissRootForceStopProgress();
        if (applyingMode == null || modPref == null)
        {
            return;
        }

        SharedPreferences.Editor editor = modPref.edit();
        for (Map.Entry<String, Boolean> entry : stagedBooleanSettings.entrySet())
        {
            editor.putBoolean(entry.getKey(), entry.getValue());
        }
        editor.putString(Common.KEY_MODE, applyingMode);

        boolean saved = editor.commit();
        if (!saved)
        {
            applyingMode = null;
            packagesAwaitingForceStop.clear();
            forceStopPackageIndex = 0;
            new AlertDialog.Builder(this)
                    .setTitle("Could not save settings")
                    .setMessage("Android could not save the staged settings. The changes remain pending in ReMinMinGuard; no new configuration was confirmed.")
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }

        stagedBooleanSettings.clear();
        applyingMode = null;
        packagesAwaitingForceStop.clear();
        forceStopPackageIndex = 0;
        Toast.makeText(this, "Settings applied successfully.", Toast.LENGTH_SHORT).show();
        refresh(false);
    }

    /**
     * Convert preference changes into targeted URI grant updates.
     * The SharedPreferences callback may arrive from a worker thread, so all
     * batching state is updated on the main thread.
     */
    private void queueGrantSync(String key)
    {
        grantSyncHandler.post(() ->
        {
            if (key == null || Common.KEY_MODE.equals(key))
            {
                // A mode switch can change the enabled state of every application.
                fullGrantSyncPending = true;
                pendingGrantPackages.clear();
            }
            else if (!Common.KEY_USER_BLOCK_PREFIXES.equals(key)
                    && !key.endsWith("_url"))
            {
                String packageName = key;
                final String whitelistSuffix = "_whitelist";

                if (packageName.endsWith(whitelistSuffix))
                {
                    packageName = packageName.substring(
                            0,
                            packageName.length() - whitelistSuffix.length()
                    );
                }

                if (!packageName.isEmpty())
                {
                    pendingGrantPackages.add(packageName);
                }
            }
            else
            {
                // Prefix and URL-filter preferences do not change provider access.
                return;
            }

            grantSyncHandler.removeCallbacks(grantSyncRunnable);
            grantSyncHandler.postDelayed(grantSyncRunnable, 250L);
        });
    }

    private void runPendingGrantSync()
    {
        if (modPref == null)
        {
            return;
        }

        if (fullGrantSyncPending)
        {
            fullGrantSyncPending = false;
            pendingGrantPackages.clear();
            SettingsUriGrantManager.syncAsync(this, modPref);
            return;
        }

        if (!pendingGrantPackages.isEmpty())
        {
            Set<String> packagesToSync = new HashSet<>(pendingGrantPackages);
            pendingGrantPackages.clear();
            SettingsUriGrantManager.syncPackagesAsync(this, modPref, packagesToSync);
        }
    }

    private void showIntro()
    {
        Intent intent = new Intent(this, MinMinGuardIntro.class);
        startActivity(intent);
    }

    public void refresh(final boolean displayProgressDialog)
    {
        new AsyncTask<Void, Void, Void>()
        {

            @Override
            protected void onPreExecute()
            {
                if (displayProgressDialog)
                {
                    progressDialog.show();
                }
            }

            @Override
            protected Void doInBackground(Void... voids)
            {
                updateAppList(getPackageManager());
                return null;
            }

            @Override
            protected void onPostExecute(Void aVoid)
            {
                getCurrentFragment().updateAndNotify(masterAppList);
                progressDialog.dismiss();
                swipeRefreshLayout.setRefreshing(false);
            }
        }.execute();
    }

    private void updateAppList(final PackageManager pm)
    {

        boolean showSystemApps = uiPref.getBoolean(Common.KEY_SHOW_SYSTEM_APPS, false);
        String sortKey = uiPref.getString(Common.KEY_SORT, Common.VALUE_SORT_NAME);
        ArrayList<AppDetails> temp = new ArrayList<>();
        MainFragment currentFragment = getCurrentFragment();
        MainFragment.FragmentMode displayMode = currentFragment == null
                ? MainFragment.FragmentMode.BLACKLIST
                : currentFragment.getMode();

        for (PackageInfo info : pm.getInstalledPackages(0))
        {
            if (showSystemApps || (info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0)
            {
                String name = (String) info.applicationInfo.loadLabel(pm);
                String packageName = info.packageName;
                boolean isEnabled = isPackageEnabled(packageName, displayMode);

                temp.add(new AppDetails(name, packageName, info.applicationInfo, isEnabled));
            }

            // setting initial value for system apps
            if ((info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 1 && !modPref.contains(info.packageName))
            {
                modPref.edit().putBoolean(info.packageName, false).putBoolean(Common.getWhiteListKey(info.packageName), true).apply();
            }
        }

        if (Common.VALUE_SORT_PACKAGE.equals(sortKey))
        {
            Collections.sort(temp, new Comparator<AppDetails>()
            {
                @Override
                public int compare(AppDetails l, AppDetails r)
                {
                    return l.getPackageName().compareToIgnoreCase(r.getPackageName());
                }
            });
        }
        else if (Common.VALUE_SORT_BLOCKED.equals(sortKey))
        {
            /* Read the block counts from the provider DB (same data the
               adapter shows) so the list can be sorted by most-blocked. */
            final java.util.Map<String, Integer> blockCounts = new java.util.HashMap<>();
            try
            {
                tw.fatminmin.xposed.minminguard.next.orm.DaoMaster.DevOpenHelper helper =
                        new tw.fatminmin.xposed.minminguard.next.orm.DaoMaster.DevOpenHelper(this, "mmg", null);
                tw.fatminmin.xposed.minminguard.next.orm.DaoSession session =
                        new tw.fatminmin.xposed.minminguard.next.orm.DaoMaster(helper.getWritableDatabase()).newSession();
                for (tw.fatminmin.xposed.minminguard.next.orm.AppData data : session.getAppDataDao().loadAll())
                {
                    blockCounts.put(data.getPkgName(), data.getBlockNum());
                }
                helper.close();
            }
            catch (Exception ignored)
            {
            }
            Collections.sort(temp, new Comparator<AppDetails>()
            {
                @Override
                public int compare(AppDetails l, AppDetails r)
                {
                    int lc = blockCounts.containsKey(l.getPackageName()) ? blockCounts.get(l.getPackageName()) : 0;
                    int rc = blockCounts.containsKey(r.getPackageName()) ? blockCounts.get(r.getPackageName()) : 0;
                    int byBlocked = Integer.compare(rc, lc);
                    return byBlocked != 0 ? byBlocked : l.getName().compareToIgnoreCase(r.getName());
                }
            });
        }
        else
        {
            Collections.sort(temp, new Comparator<AppDetails>()
            {
                @Override
                public int compare(AppDetails l, AppDetails r)
                {
                    return l.getName().compareToIgnoreCase(r.getName());
                }
            });
        }

        /*
         * Keep the user's selected sort order, but place checked/enabled apps
         * before unchecked/disabled apps. Collections.sort is stable, so the
         * existing order (name, package name, or blocked count) is preserved
         * within each group. In AUTO mode every app is enabled, so its current
         * ordering remains unchanged.
         */
        Collections.sort(temp, new Comparator<AppDetails>()
        {
            @Override
            public int compare(AppDetails left, AppDetails right)
            {
                boolean leftEnabled = left.isEnabled();
                boolean rightEnabled = right.isEnabled();

                if (leftEnabled == rightEnabled)
                {
                    return 0;
                }
                return leftEnabled ? -1 : 1;
            }
        });

        masterAppList = temp;
    }

    private boolean isPackageEnabled(String pkgName, MainFragment.FragmentMode mode)
    {
        if (mode == MainFragment.FragmentMode.AUTO)
        {
            return true;
        }

        String key = mode == MainFragment.FragmentMode.BLACKLIST
                ? pkgName
                : Common.getWhiteListKey(pkgName);
        return getProposedBoolean(key, false, true);
    }

    private void filterAppList(String keyword)
    {
        filteredAppList.clear();

        String kw = keyword.toLowerCase();
        for (AppDetails info : masterAppList)
        {
            if (info.getName().toLowerCase().contains(kw)
                    || info.getPackageName().toLowerCase().contains(kw))
            {
                filteredAppList.add(info);
            }
        }

        getCurrentFragment().updateAndNotify(filteredAppList);
    }
}
