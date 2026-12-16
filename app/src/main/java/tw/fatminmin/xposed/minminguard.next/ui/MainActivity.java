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
import android.provider.Settings;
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
import tw.fatminmin.xposed.minminguard.next.RootForceStopper;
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

    // Coalesce multiple checkbox changes (including batch selection) into one grant-sync job.
    private final Handler grantSyncHandler = new Handler(Looper.getMainLooper());
    private final Set<String> pendingGrantPackages = new HashSet<>();
    private boolean fullGrantSyncPending;

    private final Runnable grantSyncRunnable = this::runPendingGrantSync;

    private final SharedPreferences.OnSharedPreferenceChangeListener modPrefListener =
            (sharedPreferences, key) -> queueGrantSync(key);

    /*
     * App switches are staged here until the user completes the manual
     * force-stop flow. Keys are the exact SharedPreferences keys used by the
     * module (package name for blacklist, package_whitelist for whitelist).
     */
    private final Map<String, Boolean> stagedBooleanSettings = new HashMap<>();
    private ArrayList<String> packagesAwaitingForceStop = new ArrayList<>();
    private int forceStopPackageIndex;
    private String applyingMode;
    private static final int REQUEST_APP_DETAILS = 8401;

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
    }

    @Override
    public void onResume()
    {
        refresh(false);
        super.onResume();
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
    protected void onActivityResult(int requestCode, int resultCode, Intent data)
    {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_APP_DETAILS && applyingMode != null
                && forceStopPackageIndex < packagesAwaitingForceStop.size())
        {
            showForceStopConfirmation();
        }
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

    /** Start applying the staged configuration for the selected mode tab. */
    public void applyPendingChanges(MainFragment.FragmentMode mode)
    {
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
            List<PackageInfo> installedPackages = getPackageManager().getInstalledPackages(0);
            for (PackageInfo info : installedPackages)
            {
                if (info == null || info.packageName == null || getPackageName().equals(info.packageName))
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
            String forceStopMethod = uiPref.getString(
                    Common.KEY_FORCE_STOP_METHOD,
                    Common.VALUE_FORCE_STOP_MANUAL
            );
            if (Common.VALUE_FORCE_STOP_ROOT.equals(forceStopMethod))
            {
                showRootForceStopOverview();
            }
            else
            {
                showForceStopOverview();
            }
        }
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
                .setNeutralButton(R.string.root_force_stop_use_manual,
                        (dialog, which) -> showForceStopStep())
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

    private void showForceStopOverview()
    {
        if (applyingMode == null)
        {
            return;
        }

        int count = packagesAwaitingForceStop.size();
        new AlertDialog.Builder(this)
                .setTitle("Apps need to be force-stopped")
                .setMessage("The proposed configuration changes the active blocking state of " + count
                        + " installed apps. ReMinMinGuard will open each app's App info page one at a time.\n\n"
                        + "Tap Force stop where it is available, return here, and confirm each app. If Force stop is disabled, you can continue; a protected system app may keep its old configuration until Android restarts its process.\n\n"
                        + "No settings will be saved until you complete every step.")
                .setPositiveButton("Continue", (dialog, which) -> showForceStopStep())
                .setNegativeButton("Cancel apply", (dialog, which) -> cancelApplyWorkflow())
                .setOnCancelListener(dialog -> cancelApplyWorkflow())
                .show();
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

    private void showForceStopStep()
    {
        if (applyingMode == null)
        {
            return;
        }
        if (forceStopPackageIndex >= packagesAwaitingForceStop.size())
        {
            commitPendingSettings();
            return;
        }

        final String packageName = packagesAwaitingForceStop.get(forceStopPackageIndex);
        final String appName = getDisplayName(packageName);
        final int step = forceStopPackageIndex + 1;
        final int total = packagesAwaitingForceStop.size();

        new AlertDialog.Builder(this)
                .setTitle("Force-stop app (" + step + " of " + total + ")")
                .setMessage("The configuration change affects " + appName + ".\n\nOpen its App info page and tap Force stop, then return to ReMinMinGuard. If Force stop is disabled because the app is not running, you can still confirm and continue.\n\nYour settings have not been saved yet.")
                .setPositiveButton("Open App Info", (dialog, which) -> openAppInfo(packageName))
                .setNegativeButton("Cancel apply", (dialog, which) -> cancelApplyWorkflow())
                .setOnCancelListener(dialog -> cancelApplyWorkflow())
                .show();
    }

    private void openAppInfo(String packageName)
    {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", packageName, null));
        try
        {
            startActivityForResult(intent, REQUEST_APP_DETAILS);
        }
        catch (Exception e)
        {
            new AlertDialog.Builder(this)
                    .setTitle("Could not open App info")
                    .setMessage("No settings were saved. ReMinMinGuard could not open App info for " + getDisplayName(packageName) + ".\n\n" + e.getMessage())
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> showForceStopStep())
                    .setNegativeButton("Cancel apply", (dialog, which) -> cancelApplyWorkflow())
                    .show();
        }
    }

    private void showForceStopConfirmation()
    {
        if (applyingMode == null || forceStopPackageIndex >= packagesAwaitingForceStop.size())
        {
            return;
        }

        String packageName = packagesAwaitingForceStop.get(forceStopPackageIndex);
        String appName = getDisplayName(packageName);
        new AlertDialog.Builder(this)
                .setTitle("Confirm force stop")
                .setMessage("Did you tap Force stop for " + appName + "? If Force stop was disabled, you can confirm and continue. If Android does not allow this app to be stopped, its running process may retain the old configuration until it restarts.\n\nNothing has been applied yet.")
                .setPositiveButton("Yes, continue", (dialog, which) ->
                {
                    forceStopPackageIndex++;
                    showForceStopStep();
                })
                .setNeutralButton("Open App Info again", (dialog, which) -> showForceStopStep())
                .setNegativeButton("Cancel apply", (dialog, which) -> cancelApplyWorkflow())
                .setOnCancelListener(dialog -> cancelApplyWorkflow())
                .show();
    }

    private void cancelApplyWorkflow()
    {
        dismissRootForceStopProgress();
        applyingMode = null;
        packagesAwaitingForceStop.clear();
        forceStopPackageIndex = 0;
        Toast.makeText(this, "Apply cancelled. Your staged changes are still pending and were not saved.", Toast.LENGTH_LONG).show();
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
