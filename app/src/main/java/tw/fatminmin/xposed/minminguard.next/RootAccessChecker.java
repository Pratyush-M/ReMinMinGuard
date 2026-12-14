package tw.fatminmin.xposed.minminguard.next;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Performs an explicit, non-blocking check that su can execute a root command. */
public final class RootAccessChecker
{
    public enum Status
    {
        NOT_CHECKED,
        CHECKING,
        AVAILABLE,
        DENIED,
        UNAVAILABLE,
        FAILED
    }

    public interface Callback
    {
        void onResult(Status status);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long TIMEOUT_SECONDS = 60L;

    private RootAccessChecker()
    {
        throw new AssertionError("No instances");
    }

    public static void check(Callback callback)
    {
        EXECUTOR.execute(() ->
        {
            Status result = performCheck();
            if (callback != null)
            {
                MAIN.post(() -> callback.onResult(result));
            }
        });
    }

    private static Status performCheck()
    {
        Process process = null;
        try
        {
            process = new ProcessBuilder("su", "-c", "id")
                    .redirectErrorStream(true)
                    .start();

            long deadline = SystemClock.elapsedRealtime() + (TIMEOUT_SECONDS * 1000L);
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
                return Status.FAILED;
            }

            String output = readOutput(process.getInputStream()).toLowerCase(java.util.Locale.ROOT);
            int exitCode = process.exitValue();

            if (exitCode == 0 && (output.contains("uid=0(") || output.contains("uid=0 ")))
            {
                return Status.AVAILABLE;
            }

            if (output.contains("denied")
                    || output.contains("permission")
                    || output.contains("not allowed"))
            {
                return Status.DENIED;
            }

            if (exitCode == 127
                    || output.contains("not found")
                    || output.contains("no such file")
                    || output.contains("cannot run program"))
            {
                return Status.UNAVAILABLE;
            }

            return exitCode == 0 ? Status.DENIED : Status.UNAVAILABLE;
        }
        catch (IOException e)
        {
            String message = e.getMessage() == null ? "" : e.getMessage().toLowerCase(java.util.Locale.ROOT);
            return message.contains("no such file") || message.contains("error=2")
                    ? Status.UNAVAILABLE : Status.FAILED;
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            if (process != null)
            {
                process.destroy();
            }
            return Status.FAILED;
        }
        catch (Throwable ignored)
        {
            if (process != null)
            {
                process.destroy();
            }
            return Status.FAILED;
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
