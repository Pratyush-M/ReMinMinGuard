package tw.fatminmin.xposed.minminguard.next.blocker;

import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodHook.MethodHookParam;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers.ClassNotFoundError;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import tw.fatminmin.xposed.minminguard.next.Main;

import java.net.URLDecoder;

import static de.robv.android.xposed.XposedHelpers.findClass;

public final class UrlFiltering
{
    private static boolean adExist = false;

    static public boolean removeWebViewAds(final String packageName, LoadPackageParam lpparam)
    {

        try
        {

            Class<?> adView = findClass("android.webkit.WebView", lpparam.classLoader);

            XposedBridge.hookAllMethods(adView, "loadUrl", new XC_MethodHook()
            {
                @Override
                protected void beforeHookedMethod(MethodHookParam param)
                {

                    String url = (String) param.args[0];
                    adExist = urlFiltering(url, "", param, packageName);
                    if (adExist)
                    {
                        param.setResult(new Object());
                    }
                }
            });

            XposedBridge.hookAllMethods(adView, "loadData", new XC_MethodHook()
            {

                @Override
                protected void beforeHookedMethod(MethodHookParam param)
                {

                    String data = (String) param.args[0];
                    adExist = urlFiltering("", data, param, packageName);
                    if (adExist)
                    {
                        param.setResult(new Object());
                    }
                }
            });

            XposedBridge.hookAllMethods(adView, "loadDataWithBaseURL", new XC_MethodHook()
            {
                @Override
                protected void beforeHookedMethod(MethodHookParam param)
                {
                    String url = (String) param.args[0];
                    String data = (String) param.args[1];
                    adExist = urlFiltering(url, data, param, packageName);
                    if (adExist)
                    {
                        param.setResult(new Object());
                    }
                }
            });
        }
        catch (ClassNotFoundError e)
        {
            Util.log(packageName, packageName + "can not clear webview ads");
            return false;
        }
        return adExist;
    }


    static private boolean urlFiltering(
            String url, String data, MethodHookParam param, String packageName)
    {
        UrlPatternMatcher matcher = Main.urlPatternMatcher;

        // If the matcher failed to initialize, don't interfere with WebView.
        if (matcher == null)
            return false;

        // Decode URL, preserving the original URLDecoder behaviour.
        try
        {
            if (url != null)
                url = URLDecoder.decode(url, "UTF-8");
            else
                url = "";
        }
        catch (Exception e)
        {
            url = url == null ? "" : url;
        }

        // Check the URL against all patterns in one scan.
        if (matcher.containsAny(url))
        {
            Util.log(packageName,
                    "Detected blocked URL pattern in WebView URL");

            ViewBlocking.removeAdView(
                    packageName, (View) param.thisObject);

            param.setResult(new Object());
            return true;
        }

        // Decode HTML/data.
        try
        {
            if (data != null)
                data = URLDecoder.decode(data, "UTF-8");
            else
                data = "";
        }
        catch (Exception e)
        {
            data = data == null ? "" : data;
        }

        // Check the HTML/data using the same prebuilt matcher.
        if (matcher.containsAny(data))
        {
            Util.log(packageName,
                    "Detected blocked URL pattern in WebView data");

            ViewBlocking.removeAdView(
                    packageName, (View) param.thisObject);

            param.setResult(new Object());
            return true;
        }

        return false;
    }

}
