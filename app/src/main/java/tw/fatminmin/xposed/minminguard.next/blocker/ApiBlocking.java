package tw.fatminmin.xposed.minminguard.next.blocker;

/**
 * Shared v4 API-blocking declarations. The signatures intentionally mirror the
 * v3 helper methods so the ad-network rules can be retained while hook execution
 * is provided by LSPlant rather than XposedBridge.
 */
public final class ApiBlocking {
    private static volatile ApiBlockingRuntimeBridge runtimeBridge;

    private ApiBlocking() { }

    static void setRuntimeBridge(ApiBlockingRuntimeBridge bridge) {
        runtimeBridge = bridge;
    }

    static void clearRuntimeBridge(ApiBlockingRuntimeBridge bridge) {
        if (runtimeBridge == bridge) runtimeBridge = null;
    }

    public static boolean removeBanner(
            String packageName, String bannerClass, String bannerFunc,
            RuntimeLoadPackageParam lpparam) {
        return removeBannerWithResult(packageName, bannerClass, bannerFunc, new Object(), lpparam);
    }

    public static boolean removeBannerWithResult(
            String packageName, String bannerClass, String bannerFunc, Object result,
            RuntimeLoadPackageParam lpparam) {
        ApiBlockingRuntimeBridge bridge = runtimeBridge;
        return bridge != null && bridge.hookAllMethods(
                packageName, bannerClass, bannerFunc, ApiBlockingRuntimeBridge.BEHAVIOR_BANNER,
                result, true);
    }

    public static boolean blockAdFunction(
            String packageName, String adClass, String adFunc,
            RuntimeLoadPackageParam lpparam) {
        ApiBlockingRuntimeBridge bridge = runtimeBridge;
        return bridge != null && bridge.hookAllMethods(
                packageName, adClass, adFunc, ApiBlockingRuntimeBridge.BEHAVIOR_BLOCK,
                new Object(), true);
    }

    public static boolean blockAdFunctionExact(
            String packageName, String adClass, String adFunc, Object parameter,
            RuntimeLoadPackageParam lpparam) {
        return blockAdFunctionExact(
                packageName, adClass, adFunc, new Object[]{parameter}, lpparam);
    }

    public static boolean blockAdFunctionExact(
            String packageName, String adClass, String adFunc,
            Object parameter1, Object parameter2, RuntimeLoadPackageParam lpparam) {
        return blockAdFunctionExact(
                packageName, adClass, adFunc, new Object[]{parameter1, parameter2}, lpparam);
    }

    public static boolean blockAdFunctionExact(
            String packageName, String adClass, String adFunc,
            Object parameter1, Object parameter2, Object parameter3,
            RuntimeLoadPackageParam lpparam) {
        return blockAdFunctionExact(
                packageName, adClass, adFunc,
                new Object[]{parameter1, parameter2, parameter3}, lpparam);
    }

    private static boolean blockAdFunctionExact(
            String packageName, String adClass, String adFunc, Object[] parameters,
            RuntimeLoadPackageParam lpparam) {
        ApiBlockingRuntimeBridge bridge = runtimeBridge;
        return bridge != null && bridge.hookExactMethod(
                packageName, adClass, adFunc, parameters,
                ApiBlockingRuntimeBridge.BEHAVIOR_BLOCK, new Object(), true);
    }

    public static boolean blockAdFunctionWithResult(
            String packageName, String adClass, String adFunc, Object result,
            RuntimeLoadPackageParam lpparam) {
        ApiBlockingRuntimeBridge bridge = runtimeBridge;
        return bridge != null && bridge.hookAllMethods(
                packageName, adClass, adFunc, ApiBlockingRuntimeBridge.BEHAVIOR_BLOCK,
                result, true);
    }

    public static boolean blockAdFunctionWithResultExact(
            String packageName, String adClass, String adFunc,
            Object parameter, Object result, RuntimeLoadPackageParam lpparam) {
        ApiBlockingRuntimeBridge bridge = runtimeBridge;
        return bridge != null && bridge.hookExactMethod(
                packageName, adClass, adFunc, new Object[]{parameter},
                ApiBlockingRuntimeBridge.BEHAVIOR_BLOCK, result, true);
    }

    public static boolean blockAdFunctionWithResultExact(
            String packageName, String adClass, String adFunc,
            Object parameter1, Object parameter2, Object result,
            RuntimeLoadPackageParam lpparam) {
        ApiBlockingRuntimeBridge bridge = runtimeBridge;
        return bridge != null && bridge.hookExactMethod(
                packageName, adClass, adFunc, new Object[]{parameter1, parameter2},
                ApiBlockingRuntimeBridge.BEHAVIOR_BLOCK, result, true);
    }
}
