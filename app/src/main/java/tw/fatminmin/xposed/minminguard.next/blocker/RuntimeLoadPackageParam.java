package tw.fatminmin.xposed.minminguard.next.blocker;

/**
 * Minimal package context passed to the existing ad-network rule declarations.
 * This replaces XC_LoadPackage.LoadPackageParam in the v4 Zygisk runtime.
 */
public final class RuntimeLoadPackageParam {
    public final String packageName;
    public final String processName;
    public final ClassLoader classLoader;

    public RuntimeLoadPackageParam(String packageName, ClassLoader classLoader) {
        this(packageName, packageName, classLoader);
    }

    public RuntimeLoadPackageParam(String packageName, String processName, ClassLoader classLoader) {
        if (packageName == null || packageName.isEmpty()) {
            throw new IllegalArgumentException("packageName is required");
        }
        if (classLoader == null) {
            throw new IllegalArgumentException("classLoader is required");
        }
        this.packageName = packageName;
        this.processName = processName == null || processName.isEmpty() ? packageName : processName;
        this.classLoader = classLoader;
    }
}
