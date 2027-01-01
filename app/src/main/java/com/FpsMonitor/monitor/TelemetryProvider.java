package com.FpsMonitor;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Executes fixed telemetry commands through the device's superuser implementation (SukiSU/Magisk/etc.). */
final class RootShell {
    static final class Result {
        final int code;
        final String output;
        final String error;

        Result(int code, String output) {
            this(code, output, "");
        }

        Result(int code, String output, String error) {
            this.code = code;
            this.output = output == null ? "" : output.trim();
            this.error = error == null ? "" : error.trim();
        }

        boolean ok() { return code == 0; }

        String diagnostic() {
            if (output.isEmpty()) return error;
            if (error.isEmpty()) return output;
            return output + "\n" + error;
        }
    }

    private static final int MAX_OUTPUT_CHARS = 32000;
    private static final String ROOT_PATH = "/system/bin:/system/xbin:/vendor/bin:/vendor/xbin";

    private RootShell() { }

    /**
     * Verify actual privilege, not merely that the su process could be started.
     * A successful shell command with UID 2000 (or another non-zero UID) is not root.
     */
    static Result checkRoot() {
        Result result = run("id -u");
        if (!result.ok()) return result;

        String uid = lastNonEmptyLine(result.output);
        if ("0".equals(uid)) return new Result(0, "0", result.error);

        String detail = uid.isEmpty()
                ? "su returned no UID. Check the SukiSU superuser decision and su binary PATH."
                : "su started but returned UID " + uid + "; UID 0 is required for ROOT mode.";
        if (!result.error.isEmpty()) detail += "\n" + result.error;
        return new Result(77, detail);
    }

    /** Runs the collector only after verifying that this exact su shell has UID 0. */
    static Result runAsRoot(String command) {
        String guardedCommand = "ROOT_UID=$(id -u 2>/dev/null) || exit 126\n"
                + "if [ \"$ROOT_UID\" != \"0\" ]; then "
                + "echo \"su returned UID $ROOT_UID; UID 0 is required\" >&2; exit 77; fi\n"
                + command;
        return run(guardedCommand);
    }

    static Result run(String command) {
        Process process = null;
        StringBuilder stdout = new StringBuilder();
        StringBuilder stderr = new StringBuilder();
        Thread stdoutThread = null;
        Thread stderrThread = null;
        try {
            ProcessBuilder builder = new ProcessBuilder("su", "-c", command);
            String inheritedPath = builder.environment().get("PATH");
            String completePath = ROOT_PATH + (inheritedPath == null || inheritedPath.isEmpty()
                    ? "" : ":" + inheritedPath);
            builder.environment().put("PATH", completePath);
            process = builder.start();

            final Process running = process;
            stdoutThread = streamReader(running.getInputStream(), stdout, "FpsMonitor-Root-stdout");
            stderrThread = streamReader(running.getErrorStream(), stderr, "FpsMonitor-Root-stderr");
            stdoutThread.start();
            stderrThread.start();

            // A first-time SukiSU approval dialog may remain open until the user responds.
            long timeoutSeconds = "id -u".equals(command.trim()) ? 60 : 20;
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroy();
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly();
                joinQuietly(stdoutThread, 500);
                joinQuietly(stderrThread, 500);
                return new Result(124, snapshot(stdout), "Root command timed out after "
                        + timeoutSeconds + " seconds. Check the SukiSU prompt/decision.");
            }

            joinQuietly(stdoutThread, 1000);
            joinQuietly(stderrThread, 1000);
            return new Result(process.exitValue(), snapshot(stdout), snapshot(stderr));
        } catch (IOException e) {
            if (process != null) process.destroyForcibly();
            return new Result(126, "Unable to start su: " + e.getMessage(),
                    "Check that the SukiSU su binary is installed and available in PATH.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroyForcibly();
            interruptQuietly(stdoutThread);
            interruptQuietly(stderrThread);
            return new Result(130, "Root command interrupted");
        }
    }

    private static Thread streamReader(InputStream stream, StringBuilder target, String name) {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    synchronized (target) {
                        if (target.length() < MAX_OUTPUT_CHARS) target.append(line).append('\n');
                    }
                }
            } catch (IOException ignored) {
                // The process result and remaining captured output are still reported to the caller.
            }
        }, name);
        thread.setDaemon(true);
        return thread;
    }

    private static String snapshot(StringBuilder value) {
        synchronized (value) { return value.toString().trim(); }
    }

    private static String lastNonEmptyLine(String value) {
        if (value == null) return "";
        String[] lines = value.trim().split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (!line.isEmpty()) return line;
        }
        return "";
    }

    private static void joinQuietly(Thread thread, long millis) throws InterruptedException {
        if (thread != null) thread.join(millis);
    }

    private static void interruptQuietly(Thread thread) {
        if (thread != null) thread.interrupt();
    }
}
