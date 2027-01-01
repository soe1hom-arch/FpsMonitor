package com.FpsMonitor;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/** Executes telemetry through an explicitly approved su shell. */
final class RootShell {
    static final class Result {
        final int code;
        final String output;

        Result(int code, String output) {
            this.code = code;
            this.output = output == null ? "" : output;
        }

        boolean ok() { return code == 0; }
    }

    private RootShell() { }

    static Result run(String command) {
        Process process = null;
        StringBuilder output = new StringBuilder();
        Thread readerThread = null;
        try {
            process = new ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            final Process running = process;
            readerThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(running.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        synchronized (output) {
                            if (output.length() < 32000) output.append(line).append('\n');
                        }
                    }
                } catch (IOException ignored) { }
            }, "FpsMonitor-Root-output");
            readerThread.setDaemon(true);
            readerThread.start();

            // Give the user enough time to approve the initial superuser prompt.
            long timeoutSeconds = "id -u".equals(command.trim()) ? 60 : 15;
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroy();
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly();
                readerThread.join(500);
                return new Result(124, "Root command timed out");
            }
            readerThread.join(1000);
            String text;
            synchronized (output) { text = output.toString().trim(); }
            return new Result(process.exitValue(), text);
        } catch (IOException e) {
            if (process != null) process.destroyForcibly();
            return new Result(126, "Unable to start su: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroyForcibly();
            if (readerThread != null) readerThread.interrupt();
            return new Result(130, "Root command interrupted");
        }
    }
}
