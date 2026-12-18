package tw.fatminmin.xposed.minminguard.next.blocker;

import android.util.Log;
import android.view.View;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Per-method LSPlant callback used by the v4 generic API-blocking adapter. */
public final class ApiHookCallback {
    private static final String TAG = "ReMinMinGuard-ApiBlocker";

    private final ApiBlockingRuntimeBridge bridge;
    private final String packageName;
    private final String adNetwork;
    private final String targetClass;
    private final String targetMethod;
    private final int behavior;
    private final Object requestedResult;
    private final boolean hasRequestedResult;
    private final Class<?> returnType;

    ApiHookCallback(
            ApiBlockingRuntimeBridge bridge,
            String packageName,
            String adNetwork,
            String targetClass,
            Method target,
            int behavior,
            Object requestedResult,
            boolean hasRequestedResult) {
        this.bridge = bridge;
        this.packageName = packageName;
        this.adNetwork = adNetwork;
        this.targetClass = targetClass;
        this.targetMethod = target.getName();
        this.behavior = behavior;
        this.requestedResult = requestedResult;
        this.hasRequestedResult = hasRequestedResult;
        this.returnType = target.getReturnType();
    }

    /** LSPlant callback contract: public Object callback(Object[] args). */
    public Object onHook(Object[] args) {
        try {
            if (behavior == ApiBlockingRuntimeBridge.BEHAVIOR_BANNER) {
                View receiverView = getReceiverView(args);
                if (receiverView != null) {
                    bridge.removeAdView(receiverView);
                } else {
                    bridge.reportBlocked();
                }
            } else {
                bridge.reportBlocked();
            }
            Log.d(TAG, "event=api_blocked package=" + packageName
                    + " network=" + adNetwork + " target=" + targetClass + "." + targetMethod);
        } catch (Throwable error) {
            Log.w(TAG, "event=api_callback_error package=" + packageName
                    + " target=" + targetClass + "." + targetMethod, error);
        }
        return safeReturnValue();
    }

    private View getReceiverView(Object[] args) {
        if (args == null || args.length == 0) return null;
        Object receiver = args[0];
        return receiver instanceof View ? (View) receiver : null;
    }

    private Object safeReturnValue() {
        Class<?> type = returnType;
        if (type == Void.TYPE) return null;

        if (hasRequestedResult) {
            if (requestedResult == null) return type.isPrimitive() ? primitiveDefault(type) : null;
            if (isCompatible(type, requestedResult)) return requestedResult;
            // v3's no-result helpers used new Object() as their generic sentinel.
            // Preserve that only when the declared return type can accept Object.
            if (requestedResult.getClass() == Object.class && !type.isPrimitive()) {
                return type.isAssignableFrom(Object.class) ? requestedResult : null;
            }
            Log.w(TAG, "event=api_return_type_mismatch requested="
                    + requestedResult.getClass().getName() + " declared=" + type.getName()
                    + " target=" + targetClass + "." + targetMethod);
        }
        return primitiveDefault(type);
    }

    private static boolean isCompatible(Class<?> type, Object value) {
        if (!type.isPrimitive()) return type.isInstance(value);
        if (type == Boolean.TYPE) return value instanceof Boolean;
        if (type == Byte.TYPE) return value instanceof Byte;
        if (type == Short.TYPE) return value instanceof Short;
        if (type == Integer.TYPE) return value instanceof Integer;
        if (type == Long.TYPE) return value instanceof Long;
        if (type == Float.TYPE) return value instanceof Float;
        if (type == Double.TYPE) return value instanceof Double;
        if (type == Character.TYPE) return value instanceof Character;
        return false;
    }

    private static Object primitiveDefault(Class<?> type) {
        if (!type.isPrimitive() || type == Void.TYPE) return null;
        if (type == Boolean.TYPE) return Boolean.FALSE;
        if (type == Character.TYPE) return Character.valueOf('\0');
        if (type == Byte.TYPE) return Byte.valueOf((byte) 0);
        if (type == Short.TYPE) return Short.valueOf((short) 0);
        if (type == Integer.TYPE) return Integer.valueOf(0);
        if (type == Long.TYPE) return Long.valueOf(0L);
        if (type == Float.TYPE) return Float.valueOf(0f);
        if (type == Double.TYPE) return Double.valueOf(0d);
        return null;
    }
}
