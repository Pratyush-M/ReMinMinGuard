package tw.fatminmin.xposed.minminguard.next.blocker;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * One LSPlant hook pair for WebView.loadUrl overloads. It serves both the
 * optional host URL matcher and the legacy Og AdWebView receiver-specific rule,
 * avoiding overlapping hooks on android.webkit.WebView methods.
 */
public final class RuntimeHookBridge {
    private static final String TAG = "ReMinMinGuard-URLFilter";
    private static final Uri PROVIDER_URI =
            Uri.parse("content://tw.fatminmin.xposed.minminguard.next/");
    private static final String KEY_PACKAGE = "PKG_NAME";
    private static final String KEY_BLOCK_COUNT = "BLOCK_NUM";
    private static final ExecutorService REPORTER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "RMMG-URLFilter-Reporter");
        thread.setDaemon(true);
        return thread;
    });

    private final Context moduleContext;
    private final String targetPackage;
    private final UrlPatternMatcher matcher;
    private final int patternCount;
    private final boolean urlFilterRequested;
    private final Class<?> ogAdViewClass;

    private final CountDownLatch backupLoadUrlReady = new CountDownLatch(1);
    private final CountDownLatch backupLoadUrlWithHeadersReady = new CountDownLatch(1);
    private final CountDownLatch backupLoadDataReady = new CountDownLatch(1);
    private final CountDownLatch backupLoadDataWithBaseUrlReady = new CountDownLatch(1);

    private volatile Method backupLoadUrl;
    private volatile Method backupLoadUrlWithHeaders;
    private volatile Method backupLoadData;
    private volatile Method backupLoadDataWithBaseUrl;

    public RuntimeHookBridge(Context moduleContext, String targetPackage,
                             ClassLoader targetClassLoader, boolean urlFilterEnabled) {
        if (moduleContext == null || targetPackage == null || targetClassLoader == null) {
            throw new IllegalArgumentException("WebView runtime bridge context is incomplete");
        }
        this.moduleContext = moduleContext;
        this.targetPackage = targetPackage;
        this.urlFilterRequested = urlFilterEnabled;

        Class<?> resolvedOgClass = null;
        try {
            resolvedOgClass = Class.forName("com.og.wa.AdWebView", false, targetClassLoader);
        } catch (ClassNotFoundException | LinkageError ignored) {
            // Most apps do not contain this SDK; only install WebView hooks if another feature needs them.
        } catch (Throwable error) {
            Log.w(TAG, "event=og_class_resolution_failed package=" + targetPackage, error);
        }
        this.ogAdViewClass = resolvedOgClass;

        List<String> patterns = new ArrayList<>();
        if (urlFilterEnabled) {
            readPatterns("host/output_file", patterns);
            readPatterns("host/mmg_pattern", patterns);
        }
        this.patternCount = patterns.size();
        this.matcher = patterns.isEmpty() ? null : new UrlPatternMatcher(patterns);
        Log.i(TAG, "event=bridge_ready package=" + targetPackage
                + " patterns=" + patternCount + " matcher=" + (matcher != null)
                + " url_filter_requested=" + (urlFilterRequested ? 1 : 0)
                + " og_adview=" + (ogAdViewClass != null ? 1 : 0));
    }

    public boolean isReady() {
        return isUrlFilteringActive() || hasOgAdViewClass();
    }

    public boolean isUrlFilteringActive() {
        return urlFilterRequested && matcher != null && patternCount > 0;
    }

    public boolean hasOgAdViewClass() {
        return ogAdViewClass != null;
    }

    public void setBackup(Method method) {
        backupLoadUrl = method;
        backupLoadUrlReady.countDown();
    }

    public void setBackupLoadUrlWithHeaders(Method method) {
        backupLoadUrlWithHeaders = method;
        backupLoadUrlWithHeadersReady.countDown();
    }

    public void setBackupLoadData(Method method) {
        backupLoadData = method;
        backupLoadDataReady.countDown();
    }

    public void setBackupLoadDataWithBaseUrl(Method method) {
        backupLoadDataWithBaseUrl = method;
        backupLoadDataWithBaseUrlReady.countDown();
    }

    /** LSPlant callback for WebView.loadUrl(String). */
    public Object onWebViewLoadUrl(Object[] args) throws Throwable {
        View webView = getWebView(args);
        String url = getStringArg(args, 1);
        if (webView != null && blockOgAdView(webView, "loadUrl")) return null;
        if (webView != null && isUrlFilteringActive()
                && blockIfMatched(webView, url, null, "loadUrl")) return null;
        return invokeOriginal(backupLoadUrl, backupLoadUrlReady, args, "loadUrl");
    }

    /** LSPlant callback for WebView.loadUrl(String, Map<String, String>). */
    public Object onWebViewLoadUrlWithHeaders(Object[] args) throws Throwable {
        View webView = getWebView(args);
        String url = getStringArg(args, 1);
        if (webView != null && blockOgAdView(webView, "loadUrlWithHeaders")) return null;
        if (webView != null && isUrlFilteringActive()
                && blockIfMatched(webView, url, null, "loadUrlWithHeaders")) return null;
        return invokeOriginal(backupLoadUrlWithHeaders, backupLoadUrlWithHeadersReady,
                args, "loadUrlWithHeaders");
    }

    /** LSPlant callback for WebView.loadData(String, String, String). */
    public Object onWebViewLoadData(Object[] args) throws Throwable {
        View webView = getWebView(args);
        String data = getStringArg(args, 1);
        if (webView != null && isUrlFilteringActive()
                && blockIfMatched(webView, null, data, "loadData")) return null;
        return invokeOriginal(backupLoadData, backupLoadDataReady, args, "loadData");
    }

    /** LSPlant callback for WebView.loadDataWithBaseURL(String, String, String, String, String). */
    public Object onWebViewLoadDataWithBaseUrl(Object[] args) throws Throwable {
        View webView = getWebView(args);
        String baseUrl = getStringArg(args, 1);
        String data = getStringArg(args, 2);
        if (webView != null && isUrlFilteringActive()
                && blockIfMatched(webView, baseUrl, data, "loadDataWithBaseURL")) return null;
        return invokeOriginal(backupLoadDataWithBaseUrl, backupLoadDataWithBaseUrlReady,
                args, "loadDataWithBaseURL");
    }

    private View getWebView(Object[] args) {
        return args != null && args.length > 0 && args[0] instanceof View
                ? (View) args[0] : null;
    }

    private String getStringArg(Object[] args, int index) {
        return args != null && index < args.length && args[index] instanceof String
                ? (String) args[index] : null;
    }

    private boolean blockOgAdView(View webView, String source) {
        Class<?> adViewClass = ogAdViewClass;
        if (adViewClass == null || !adViewClass.isInstance(webView)) return false;
        Log.i(TAG, "event=blocked package=" + targetPackage
                + " network=Og source=" + source + " class=" + webView.getClass().getName());
        removeAdView(webView, true, 51f);
        reportBlockedRequest(webView.getContext());
        return true;
    }

    private boolean blockIfMatched(View webView, String url, String data, String source) {
        String decodedUrl = decode(url);
        String decodedData = decode(data);
        boolean urlMatched = matcher != null && matcher.containsAny(decodedUrl);
        boolean dataMatched = matcher != null && matcher.containsAny(decodedData);
        if (!urlMatched && !dataMatched) return false;

        String host = null;
        if (url != null) {
            try {
                host = Uri.parse(url).getHost();
            } catch (Throwable ignored) {
                // The URL may be malformed or may be an opaque URI.
            }
        }
        Log.i(TAG, "event=blocked package=" + targetPackage
                + " source=" + source
                + " component=" + (urlMatched ? "url" : "data")
                + " host=" + (host == null ? "<embedded-data>" : host));
        removeAdView(webView, true, 51f);
        reportBlockedRequest(webView.getContext());
        return true;
    }

    private String decode(String value) {
        if (value == null) return "";
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (Exception error) {
            return value;
        }
    }

    private Object invokeOriginal(
            Method original, CountDownLatch ready, Object[] args, String methodName) throws Throwable {
        if (!ready.await(1000, TimeUnit.MILLISECONDS)) {
            Log.e(TAG, "event=backup_not_ready package=" + targetPackage + " method=" + methodName);
            return null;
        }
        if (original == null || args == null || args.length == 0) {
            Log.e(TAG, "event=backup_missing package=" + targetPackage + " method=" + methodName);
            return null;
        }

        Object receiver = args[0];
        Object[] callArguments = Arrays.copyOfRange(args, 1, args.length);
        try {
            return original.invoke(receiver, callArguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            throw cause == null ? error : cause;
        }
    }

    private void readPatterns(String assetPath, Collection<String> target) {
        try (InputStream input = moduleContext.getAssets().open(assetPath);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isEmpty()) target.add(line);
            }
        } catch (Exception error) {
            Log.w(TAG, "event=pattern_asset_unavailable asset=" + assetPath, error);
        }
    }

    private void removeAdView(final View view, final boolean first, final float heightLimitDp) {
        if (view == null) return;
        Runnable collapse = () -> {
            float heightDp = convertPixelsToDp(view, view.getHeight());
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
        };
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            collapse.run();
        } else {
            view.post(collapse);
        }

        ViewParent parent = view.getParent();
        if (parent instanceof ViewGroup) {
            removeAdView((ViewGroup) parent, false, heightLimitDp);
        }
    }

    private float convertPixelsToDp(View view, float pixels) {
        if (view.getContext() == null) return 0f;
        float density = view.getResources().getDisplayMetrics().density;
        return density > 0f ? pixels / density : 0f;
    }

    private void reportBlockedRequest(Context targetContext) {
        try {
            Context reportingContext = targetContext.getApplicationContext();
            REPORTER.execute(() -> {
                try {
                    ContentValues values = new ContentValues();
                    values.put(KEY_PACKAGE, targetPackage);
                    values.put(KEY_BLOCK_COUNT, 1);
                    reportingContext.getContentResolver().update(
                            PROVIDER_URI, values, null, null);
                } catch (Throwable error) {
                    Log.w(TAG, "event=counter_update_failed package=" + targetPackage, error);
                }
            });
        } catch (Throwable error) {
            Log.w(TAG, "event=counter_enqueue_failed package=" + targetPackage, error);
        }
    }
}
