package tw.fatminmin.xposed.minminguard.next;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Installs and verifies the app-embedded Zygisk backend using the active root
 * manager's module installer. The module payload is a standard Zygisk module
 * and is compatible with KernelSU, APatch and Magisk module packaging.
 */
public final class ZygiskBackendInstaller
{
    private static final String MODULE_ID = "reminminguard_zygisk";
    private static final String PRODUCTION_APPLICATION_ID = "io.github.reminminguard.app";
    private static final long COMMAND_TIMEOUT_MS = 120_000L;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final class Result
    {
        public final boolean success;
        public final int exitCode;
        public final String output;
        public final String error;
        public final boolean rebootRequired;

        private Result(
                boolean success,
                int exitCode,
                String output,
                String error,
                boolean rebootRequired)
        {
            this.success = success;
            this.exitCode = exitCode;
            this.output = output;
            this.error = error;
            this.rebootRequired = rebootRequired;
        }
    }

    public interface Callback
    {
        void onResult(Result result);
    }

    private ZygiskBackendInstaller()
    {
        throw new AssertionError("No instances");
    }

    public static void install(Context context, Callback callback)
    {
        Context appContext = context.getApplicationContext();
        if (!isProductionBuild(appContext)) {
            if (callback != null) {
                MAIN.post(() -> callback.onResult(new Result(
                        false, -1, "",
                        "The Zygisk companion can only be installed by the signed production ReMinMinGuard build.",
                        false)));
            }
            return;
        }
        EXECUTOR.execute(() ->
        {
            Result result = installNow(appContext);
            if (callback != null)
            {
                MAIN.post(() -> callback.onResult(result));
            }
        });
    }

    /**
     * Checks that the companion has been activated by the root manager after
     * a reboot. A staged modules_update copy is deliberately not treated as
     * active, and disabled or removal-pending modules are rejected.
     */
    public static void checkInstalled(Context context, Callback callback)
    {
        if (!isProductionBuild(context)) {
            if (callback != null) {
                MAIN.post(() -> callback.onResult(new Result(
                        false, -1, "",
                        "The production Zygisk companion is unavailable to debug builds.",
                        false)));
            }
            return;
        }
        EXECUTOR.execute(() ->
        {
            Result result = checkInstalledNow();
            if (callback != null)
            {
                MAIN.post(() -> callback.onResult(result));
            }
        });
    }

    private static boolean isProductionBuild(Context context)
    {
        return context != null
                && !BuildConfig.DEBUG
                && PRODUCTION_APPLICATION_ID.equals(context.getPackageName());
    }

    private static Result checkInstalledNow()
    {
        String modulePath = "/data/adb/modules/" + MODULE_ID;
        String updatePath = "/data/adb/modules_update/" + MODULE_ID;
        String expectedVersionCode = Integer.toString(BuildConfig.VERSION_CODE);
        String command = "if [ -d '" + updatePath + "' ]; then echo pending_reboot; "
                + "elif [ ! -d '" + modulePath + "' ]; then echo missing; "
                + "elif [ -f '" + modulePath + "/disable' ]; then echo disabled; "
                + "elif [ -f '" + modulePath + "/remove' ]; then echo pending_removal; "
                + "elif grep -Fqx 'versionCode=" + expectedVersionCode + "' '" + modulePath + "/module.prop' "
                + "&& { [ -s '" + modulePath + "/zygisk/arm64-v8a.so' ] "
                + "|| [ -s '" + modulePath + "/zygisk/armeabi-v7a.so' ]; }; then echo active; "
                + "else echo incomplete; fi";

        Process process = null;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread outputReader = null;
        try
        {
            process = new ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            final Process runningProcess = process;
            outputReader = new Thread(() -> copyOutput(runningProcess, output),
                    "ReMinMinGuard-ZygiskVerifyOutput");
            outputReader.setDaemon(true);
            outputReader.start();

            long deadline = SystemClock.elapsedRealtime() + 30_000L;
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
                if (outputReader != null) outputReader.join(1_000L);
                return new Result(false, -1, outputText(output),
                        "Timed out while checking the installed Zygisk companion.", false);
            }
            if (outputReader != null) outputReader.join(1_000L);

            int exitCode = process.exitValue();
            String state = outputText(output).trim();
            boolean active = exitCode == 0 && "active".equals(state);
            String error;
            switch (state)
            {
                case "pending_reboot":
                    error = "The Zygisk companion update is still waiting for a reboot.";
                    break;
                case "disabled":
                    error = "The ReMinMinGuard Zygisk companion is installed but disabled in the root manager.";
                    break;
                case "pending_removal":
                    error = "The ReMinMinGuard Zygisk companion is marked for removal.";
                    break;
                case "incomplete":
                    error = "The installed companion is incomplete or missing its native Zygisk library.";
                    break;
                case "missing":
                    error = "The ReMinMinGuard Zygisk companion was not found in /data/adb/modules.";
                    break;
                default:
                    error = active ? null : "Could not verify the installed Zygisk companion (exit "
                            + exitCode + ").";
                    break;
            }
            return new Result(active, exitCode, state, error, false);
        }
        catch (IOException e)
        {
            return new Result(false, -1, outputText(output),
                    e.getMessage() == null ? "Unable to run the root verification command." : e.getMessage(),
                    false);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            if (process != null) process.destroy();
            return new Result(false, -1, outputText(output),
                    "Companion verification was interrupted.", false);
        }
        catch (Throwable e)
        {
            if (process != null) process.destroy();
            return new Result(false, -1, outputText(output), e.toString(), false);
        }
    }

    private static Result installNow(Context context)
    {
        File moduleZip = null;
        Process process = null;
        Thread outputReader = null;
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        try
        {
            moduleZip = buildModuleZip(context);

            String path = shellQuote(moduleZip.getAbsolutePath());
            String command = "if command -v ksud >/dev/null 2>&1; then "
                    + "echo 'Root manager: KernelSU'; ksud module install " + path
                    + "; elif [ -x /data/adb/ksud ]; then "
                    + "echo 'Root manager: KernelSU'; /data/adb/ksud module install " + path
                    + "; elif command -v apd >/dev/null 2>&1; then "
                    + "echo 'Root manager: APatch'; apd module install " + path
                    + "; elif [ -x /data/adb/ap/bin/apd ]; then "
                    + "echo 'Root manager: APatch'; /data/adb/ap/bin/apd module install " + path
                    + "; elif command -v magisk >/dev/null 2>&1; then "
                    + "echo 'Root manager: Magisk'; magisk --install-module " + path
                    + "; elif [ -x /data/adb/magisk ]; then "
                    + "echo 'Root manager: Magisk'; /data/adb/magisk --install-module " + path
                    + "; else echo 'No supported module installer CLI found (KernelSU ksud, APatch apd or Magisk)'; exit 127; fi";

            process = new ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true)
                    .start();

            final Process runningProcess = process;
            final ByteArrayOutputStream capturedOutput = output;
            outputReader = new Thread(() -> copyOutput(runningProcess, capturedOutput),
                    "ReMinMinGuard-ZygiskInstallOutput");
            outputReader.setDaemon(true);
            outputReader.start();

            long deadline = SystemClock.elapsedRealtime() + COMMAND_TIMEOUT_MS;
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
                if (outputReader != null) outputReader.join(2_000L);
                return new Result(false, -1, outputText(output),
                        "Root-manager module installation timed out.", false);
            }

            if (outputReader != null)
            {
                outputReader.join(2_000L);
            }

            int exitCode = process.exitValue();
            String commandOutput = outputText(output).trim();
            return new Result(exitCode == 0, exitCode, commandOutput,
                    exitCode == 0 ? null : "Zygisk companion installation failed with exit code " + exitCode + ".",
                    exitCode == 0);
        }
        catch (IOException e)
        {
            return new Result(false, -1, outputText(output),
                    e.getMessage() == null ? "Unable to start the root command." : e.getMessage(),
                    false);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            if (process != null) process.destroy();
            return new Result(false, -1, outputText(output),
                    "Zygisk companion installation was interrupted.", false);
        }
        catch (Throwable e)
        {
            if (process != null) process.destroy();
            return new Result(false, -1, outputText(output), e.toString(), false);
        }
        finally
        {
            if (moduleZip != null) moduleZip.delete();
        }
    }

    private static File buildModuleZip(Context context) throws IOException
    {
        ApplicationInfo appInfo = context.getApplicationInfo();
        File zipFile = new File(context.getCacheDir(), "reminminguard-zygisk-backend.zip");

        String moduleProp = "id=" + MODULE_ID + "\n"
                + "name=ReMinMinGuard Zygisk Backend\n"
                + "version=" + BuildConfig.VERSION_NAME + "\n"
                + "versionCode=" + BuildConfig.VERSION_CODE + "\n"
                + "author=ReMinMinGuard\n"
                + "description=Selective app-process ad-blocking runtime using LSPlant for ReMinMinGuard v4.\n";

        try (ZipFile apk = new ZipFile(appInfo.sourceDir);
             ZipOutputStream zip = new ZipOutputStream(
                     new BufferedOutputStream(new FileOutputStream(zipFile))))
        {
            addBytes(zip, "module.prop", moduleProp.getBytes(StandardCharsets.UTF_8));
            addBytes(zip, "skip_mount", new byte[0]);

            addApkLibrary(apk, zip, "arm64-v8a");
            addApkLibrary(apk, zip, "armeabi-v7a");
        }
        catch (Throwable e)
        {
            zipFile.delete();
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("Unable to package the embedded Zygisk libraries.", e);
        }

        return zipFile;
    }

    private static void addApkLibrary(ZipFile apk, ZipOutputStream zip, String abi)
            throws IOException
    {
        String apkEntryName = "lib/" + abi + "/libreminminguard_zygisk.so";
        ZipEntry sourceEntry = apk.getEntry(apkEntryName);
        if (sourceEntry == null)
        {
            throw new IOException("The APK is missing its " + abi + " Zygisk library.");
        }

        zip.putNextEntry(new ZipEntry("zygisk/" + abi + ".so"));
        try (InputStream input = new BufferedInputStream(apk.getInputStream(sourceEntry)))
        {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1)
            {
                zip.write(buffer, 0, count);
            }
        }
        zip.closeEntry();
    }

    private static void addBytes(ZipOutputStream zip, String name, byte[] contents)
            throws IOException
    {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(contents);
        zip.closeEntry();
    }

    private static String shellQuote(String value)
    {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String outputText(ByteArrayOutputStream output)
    {
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void copyOutput(Process process, ByteArrayOutputStream output)
    {
        try (InputStream input = process.getInputStream())
        {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1)
            {
                output.write(buffer, 0, count);
            }
        }
        catch (IOException ignored)
        {
        }
    }
}
