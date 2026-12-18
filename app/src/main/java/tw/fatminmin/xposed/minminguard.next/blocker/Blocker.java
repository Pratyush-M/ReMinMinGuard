package tw.fatminmin.xposed.minminguard.next.blocker;


/**
 * Created by fatminmin on 2015/10/27.
 */
public abstract class Blocker
{
    /**
     * @param packageName
     * @param lpparam
     * @return True if currrent handling app using this adnetwork. False otherwise.
     */
    abstract public boolean handleLoadPackage(final String packageName, RuntimeLoadPackageParam lpparam);

    abstract public String getBanner();

    abstract public String getBannerPrefix();

    public String getName()
    {
        return getClass().getSimpleName();
    }
}



