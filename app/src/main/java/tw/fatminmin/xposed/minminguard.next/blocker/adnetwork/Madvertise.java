package tw.fatminmin.xposed.minminguard.next.blocker.adnetwork;

import tw.fatminmin.xposed.minminguard.next.blocker.ApiBlocking;
import tw.fatminmin.xposed.minminguard.next.blocker.Blocker;
import tw.fatminmin.xposed.minminguard.next.blocker.RuntimeLoadPackageParam;

/** Madvertise API blocker; resource-layout interception is not part of the v4 runtime. */
public class Madvertise extends Blocker {
    private static final String BANNER = "de.madvertise.android.sdk.MadvertiseMraidView";
    private static final String BANNER_PREFIX = "de.madvertise.android.sdk";

    @Override
    public boolean handleLoadPackage(String packageName, RuntimeLoadPackageParam lpparam) {
        return ApiBlocking.removeBanner(packageName, BANNER, "loadAd", lpparam);
    }

    @Override
    public String getBannerPrefix() {
        return BANNER_PREFIX;
    }

    @Override
    public String getBanner() {
        return BANNER;
    }
}
