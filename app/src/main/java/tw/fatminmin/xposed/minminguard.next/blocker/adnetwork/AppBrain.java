package tw.fatminmin.xposed.minminguard.next.blocker.adnetwork;

import tw.fatminmin.xposed.minminguard.next.blocker.RuntimeLoadPackageParam;
import tw.fatminmin.xposed.minminguard.next.blocker.ApiBlocking;
import tw.fatminmin.xposed.minminguard.next.blocker.Blocker;

public class AppBrain extends Blocker
{
    private static final String BANNER = "com.appbrain.AppBrainBanner";

    private static final String INTER_ADS = "com.appbrain.AppBrain";

    public boolean handleLoadPackage(final String packageName, RuntimeLoadPackageParam lpparam)
    {
        boolean result = false;

        result = ApiBlocking.removeBanner(packageName, BANNER, "requestAd", lpparam);
        result |= ApiBlocking.blockAdFunction(packageName, INTER_ADS, "getAds", lpparam);

        return result;
    }

    @Override
    public String getBannerPrefix()
    {
        return null;
    }

    @Override
    public String getBanner()
    {
        return BANNER;
    }
}
