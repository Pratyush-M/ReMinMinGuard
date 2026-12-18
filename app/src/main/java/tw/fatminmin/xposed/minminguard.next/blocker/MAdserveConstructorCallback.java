package tw.fatminmin.xposed.minminguard.next.blocker;

import android.util.Log;

/** LSPlant callback for the legacy mAdserve InAppWebView constructors. */
public final class MAdserveConstructorCallback {
    private static final String TAG = "ReMinMinGuard-ApiBlocker";
    private final String packageName;

    public MAdserveConstructorCallback(String packageName) {
        this.packageName = packageName == null ? "<unknown>" : packageName;
    }

    /** LSPlant callback contract. Returning from this constructor hook suppresses its body. */
    public Object onConstructor(Object[] args) {
        Log.i(TAG, "event=madserve_constructor_blocked package=" + packageName);
        return null;
    }
}
