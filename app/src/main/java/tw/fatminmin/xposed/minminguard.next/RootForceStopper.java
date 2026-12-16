package tw.fatminmin.xposed.minminguard.next;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Executes one validated force-stop command through the configured root manager.
 * Commands run on a worker thread; callbacks are always delivered on the main thread.
 */
public final class RootForceStopper
{
    public static final class Result
    {
        public final boolean success;
        public final int exitCode;
        public final String output;
        public final String error;

        Result(boolean success, int exitCode, String output, String error)
        {
            this.success = success;
            this.exitCode = exitCode;
            this.output = output;
            this.error = error;
        }
    }

    public interface Callback
    {
        void onResult(Result result);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long TIMEOUT_SECONDS = 60L;
    private static final java.util.regex.Pattern PACKAGE_NAME =
            java.util.regex.Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");

    private RootForceStopper()
    {
        throw new AssertionError("No instances");
    }

    public static void forceStop(String packageName, Callback callback)
    {
        EXECUTOR.execute(() ->
        {
            Result result = performForceStop(packageName);
            if (callback != null)
            {
                MAIN.post(() -> callback.onResult(result));
            }
        });
    }

    private static Result performForceStop(String packageName)
    {
        if (packageName == null || !PACKAGE_NAME.matcher(packageName).matches())
        {
            return new Result(false, -1, "", "Invalid Android package name.");
        }

        Process process = null;
        try
        {
            String command = "am force-stop --user current " + packageName;
            process = new ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true)
                    .start();

            long deadline = SystemClock.elapsedRealtime() + TIMEOUT_SECONDS * 1000L;
            boolean finished = false;
            while (SystemClock.elapsedRealtime() < deadline)
            {
                try
                {
                    process.exitValue();
                    finished = true;
                    break;
                }
                catch (IllegalThreadStateException stillRunning)
                {
                    Thread.sleep(100L);
                }
            }

            if (!finished)
            {
                process.destroy();
                return new Result(false, -1, readOutput(process.getInputStream()),
                        "Root command timed out after " + TIMEOUT_SECONDS + " seconds.");
            }

            String output = readOutput(process.getInputStream());
            int exitCode = process.exitValue();
            return new Result(exitCode == 0, exitCode, output,
                    exitCode == 0 ? null : "Root command exited with code " + exitCode + ".");
        }
        catch (IOException e)
        {
            return new Result(false, -1, "", e.getMessage() == null
                    ? "Unable to start the su command." : e.getMessage());
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            if (process != null)
            {
                process.destroy();
            }
            return new Result(false, -1, "", "Root command was interrupted.");
        }
        catch (Throwable e)
        {
            if (process != null)
            {
                process.destroy();
            }
            return new Result(false, -1, "", e.toString());
        }
    }

    private static String readOutput(InputStream input)
    {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream())
        {
            byte[] buffer = new byte[512];
            int count;
            while ((count = in.read(buffer)) != -1)
            {
                out.write(buffer, 0, count);
            }
            return out.toString("UTF-8");
        }
        catch (Exception ignored)
        {
            return "";
        }
    }
}
