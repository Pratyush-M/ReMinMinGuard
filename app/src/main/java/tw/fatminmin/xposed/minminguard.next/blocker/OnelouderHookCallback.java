package tw.fatminmin.xposed.minminguard.next.blocker;

import android.util.Log;
import android.view.View;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * LSPlant callbacks preserving the v3 Onelouder behavior. setVisibility changes
 * the first argument to GONE and invokes the original implementation; the other
 * ad methods hide the view where required and suppress their original bodies.
 */
public final class OnelouderHookCallback {
    private static final String TAG = "ReMinMinGuard-ApiBlocker";

    private final String packageName;
    private final String methodName;
    private final Class<?> returnType;
    private final Class<?> receiverFilterClass;
    private final CountDownLatch backupReady = new CountDownLatch(1);
    private volatile Method backup;

    public OnelouderHookCallback(String packageName, String methodName, Method target,
                                  Class<?> receiverFilterClass) {
        this.packageName = packageName == null ? "<unknown>" : packageName;
        this.methodName = methodName == null ? "<unknown>" : methodName;
        this.returnType = target == null ? Void.TYPE : target.getReturnType();
        this.receiverFilterClass = receiverFilterClass;
    }

    /** Called by the native LSPlant installer with the generated original-method backup. */
    public void setBackup(Method method) {
        if (method != null) {
            try {
                method.setAccessible(true);
            } catch (Throwable ignored) {
                // Best-effort access; LSPlant normally generates an accessible backup.
            }
        }
        backup = method;
        backupReady.countDown();
    }

    /** Legacy Onelouder AdView.setVisibility: change the argument, then run original code. */
    public Object onSetVisibility(Object[] args) throws Throwable {
        if (args == null || args.length < 2 || !(args[0] instanceof View)) {
            Log.w(TAG, "event=onelouder_bad_visibility_args package=" + packageName);
            return defaultValue();
        }
        // setVisibility may be inherited from android.view.View. In that case
        // LSPlant necessarily hooks the shared base implementation in this app
        // process, so preserve every non-Onelouder view unchanged.
        if (receiverFilterClass == null || !receiverFilterClass.isInstance(args[0])) {
            return invokeOriginal(args);
        }
        args[1] = Integer.valueOf(View.GONE);
        Log.i(TAG, "event=onelouder_visibility_forced_gone package=" + packageName);
        return invokeOriginal(args);
    }

    /** Legacy addProxiedAdView: hide the AdView, then skip the original method. */
    public Object onHideAndSuppress(Object[] args) throws Throwable {
        if (!isTargetReceiver(args)) return invokeOriginal(args);
        hideReceiver(args);
        Log.i(TAG, "event=onelouder_method_suppressed package=" + packageName
                + " method=" + methodName);
        return defaultValue();
    }

    /** Legacy displayInterstitial: suppress the interstitial display method. */
    public Object onSuppress(Object[] args) throws Throwable {
        if (!isTargetReceiver(args)) return invokeOriginal(args);
        Log.i(TAG, "event=onelouder_method_suppressed package=" + packageName
                + " method=" + methodName);
        return defaultValue();
    }

    private boolean isTargetReceiver(Object[] args) {
        return args != null && args.length > 0 && receiverFilterClass != null
                && receiverFilterClass.isInstance(args[0]);
    }

    private void hideReceiver(Object[] args) {
        if (args != null && args.length > 0 && args[0] instanceof View) {
            try {
                ((View) args[0]).setVisibility(View.GONE);
            } catch (Throwable error) {
                Log.w(TAG, "event=onelouder_hide_failed package=" + packageName
                        + " method=" + methodName, error);
            }
        }
    }

    private Object invokeOriginal(Object[] args) throws Throwable {
        if (!backupReady.await(1, TimeUnit.SECONDS)) {
            Log.e(TAG, "event=onelouder_backup_not_ready package=" + packageName
                    + " method=" + methodName);
            return defaultValue();
        }
        Method original = backup;
        if (original == null || args == null || args.length == 0) {
            Log.e(TAG, "event=onelouder_backup_missing package=" + packageName
                    + " method=" + methodName);
            return defaultValue();
        }
        Object[] callArgs = args.length > 1
                ? Arrays.copyOfRange(args, 1, args.length) : new Object[0];
        try {
            return original.invoke(args[0], callArgs);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            throw cause == null ? error : cause;
        }
    }

    private Object defaultValue() {
        if (returnType == null || !returnType.isPrimitive() || returnType == Void.TYPE) return null;
        if (returnType == Boolean.TYPE) return Boolean.FALSE;
        if (returnType == Character.TYPE) return Character.valueOf('\0');
        if (returnType == Byte.TYPE) return Byte.valueOf((byte) 0);
        if (returnType == Short.TYPE) return Short.valueOf((short) 0);
        if (returnType == Integer.TYPE) return Integer.valueOf(0);
        if (returnType == Long.TYPE) return Long.valueOf(0L);
        if (returnType == Float.TYPE) return Float.valueOf(0f);
        if (returnType == Double.TYPE) return Double.valueOf(0d);
        return null;
    }
}
