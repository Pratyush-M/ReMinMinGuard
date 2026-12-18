package tw.fatminmin.xposed.minminguard.next.blocker;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Debug-only proof bridge for migrating v3 ApiBlocking semantics to LSPlant.
 * It exercises no-argument and exact-signature hooks with one, two and three
 * parameters, plus a callback that supplies a custom return value.
 */
public final class ApiBlockingTestBridge {
    private static final String TAG = "ReMinMinGuard-ApiBlocker";
    private static final Uri REPORT_URI = Uri.parse(
            "content://tw.fatminmin.xposed.minminguard.next/");
    private static final ExecutorService REPORTER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "RMMG-ApiBlock-Reporter");
        thread.setDaemon(true);
        return thread;
    });

    private final Context targetContext;
    private final String targetPackage;

    public ApiBlockingTestBridge(Context targetContext, String targetPackage) {
        if (targetContext == null || targetPackage == null || targetPackage.isEmpty()) {
            throw new IllegalArgumentException("API blocking bridge context is incomplete");
        }
        Context appContext = targetContext.getApplicationContext();
        this.targetContext = appContext != null ? appContext : targetContext;
        this.targetPackage = targetPackage;
    }

    public boolean isReady() {
        return targetContext != null;
    }

    /** Simulates v3 removeBanner(): collapse the banner View and suppress loadAd(). */
    public Object onBannerLoad(Object[] args) {
        View view = getReceiverView(args);
        if (view != null) collapseAdView(view, true, 51f);
        blocked("GoogleAdMob", "AdView.loadAd", args);
        return null;
    }

    /** Simulates an exact one-argument banner hook. */
    public Object onBannerLoadWithRequest(Object[] args) {
        View view = getReceiverView(args);
        if (view != null) collapseAdView(view, true, 51f);
        blocked("GoogleAdMob", "AdView.loadAd(String)", args);
        return null;
    }

    /** Simulates blockAdFunctionExact() with two method parameters. */
    public Object onInterstitialLoad(Object[] args) {
        blocked("GoogleAdMob", "InterstitialAd.loadAd(String,Integer)", args);
        return null;
    }

    /** Simulates blockAdFunctionExact() with three method parameters. */
    public Object onInterstitialShow(Object[] args) {
        blocked("GoogleAdMob", "InterstitialAd.show(String,Integer,Boolean)", args);
        return null;
    }

    /** Simulates blockAdFunctionWithResult(..., false). */
    public Object onInterstitialIsLoaded(Object[] args) {
        blocked("GoogleAdMob", "InterstitialAd.isLoaded", args);
        return Boolean.FALSE;
    }

    /** Simulates blockAdFunctionExact() with three method parameters. */
    public Object onAdLoaderLoad(Object[] args) {
        blocked("GoogleAdMob", "AdLoader.loadAd(String,Integer,Boolean)", args);
        return null;
    }

    private View getReceiverView(Object[] args) {
        return args != null && args.length > 0 && args[0] instanceof View
                ? (View) args[0] : null;
    }

    private void blocked(String sdk, String method, Object[] args) {
        int argumentCount = args == null ? 0 : Math.max(0, args.length - 1);
        Log.i(TAG, "event=api_blocked package=" + targetPackage
                + " sdk=" + sdk + " method=" + method
                + " argument_count=" + argumentCount);
        try {
            REPORTER.execute(() -> {
                try {
                    ContentValues values = new ContentValues();
                    values.put("PKG_NAME", targetPackage);
                    values.put("BLOCK_NUM", 1);
                    targetContext.getContentResolver().update(REPORT_URI, values, null, null);
                } catch (Throwable error) {
                    Log.w(TAG, "event=counter_update_failed package=" + targetPackage
                            + " method=" + method, error);
                }
            });
        } catch (Throwable error) {
            Log.w(TAG, "event=counter_enqueue_failed package=" + targetPackage
                    + " method=" + method, error);
        }
    }

    private void collapseAdView(View view, boolean first, float heightLimitDp) {
        if (view == null) return;
        try {
            float density = view.getResources().getDisplayMetrics().density;
            float heightDp = density > 0f ? view.getHeight() / density : 0f;
            if (first || (heightDp > 0f && heightDp <= heightLimitDp)) {
                ViewGroup.LayoutParams params = view.getLayoutParams();
                if (params == null) {
                    params = new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 0);
                } else {
                    params.height = 0;
                }
                view.setLayoutParams(params);
            }
            view.post(() -> {
                try {
                    float currentDensity = view.getResources().getDisplayMetrics().density;
                    float currentHeightDp = currentDensity > 0f
                            ? view.getHeight() / currentDensity : 0f;
                    if (first || (currentHeightDp > 0f && currentHeightDp <= heightLimitDp)) {
                        ViewGroup.LayoutParams params = view.getLayoutParams();
                        if (params == null) {
                            params = new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, 0);
                        } else {
                            params.height = 0;
                        }
                        view.setLayoutParams(params);
                    }
                } catch (Throwable error) {
                    Log.w(TAG, "event=banner_collapse_failed package=" + targetPackage, error);
                }
            });
            ViewParent parent = view.getParent();
            if (parent instanceof ViewGroup) {
                collapseAdView((ViewGroup) parent, false, heightLimitDp);
            }
        } catch (Throwable error) {
            Log.w(TAG, "event=banner_collapse_failed package=" + targetPackage, error);
        }
    }
}
