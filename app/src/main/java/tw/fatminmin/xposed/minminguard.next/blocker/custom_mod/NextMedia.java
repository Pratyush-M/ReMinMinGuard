package tw.fatminmin.xposed.minminguard.next.blocker.custom_mod;

import tw.fatminmin.xposed.minminguard.next.blocker.RuntimeLoadPackageParam;

import tw.fatminmin.xposed.minminguard.next.blocker.ApiBlocking;

/**
 * Created by fatminmin on 2016/2/7.
 */
//FIXME What is this?
public final class NextMedia
{

    private static final String AD_UTILS = "com.nextmediatw.data.AdUtils";

    private NextMedia() throws InstantiationException
    {
        throw new InstantiationException("This class is not for instantiation");
    }

    static public boolean handleLoadPackage(final String packageName, RuntimeLoadPackageParam lpparam)
    {
        return ApiBlocking.blockAdFunctionWithResult(packageName, AD_UTILS, "skipAd", true, lpparam);
    }
}
