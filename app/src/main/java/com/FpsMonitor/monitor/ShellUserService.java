package com.FpsMonitor;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/** Shizuku UserService. Runs the app's fixed collector as shell UID or root UID. */
public final class ShellUserService extends Binder {
    static final int TRANSACTION_CHECK_UID = IBinder.FIRST_CALL_TRANSACTION;
    static final int TRANSACTION_COLLECT = IBinder.FIRST_CALL_TRANSACTION + 1;
    static final int TRANSACTION_INIT_FRAME_STATS = IBinder.FIRST_CALL_TRANSACTION + 2;
    static final String DESCRIPTOR = "com.FpsMonitor.monitor.ShellUserService";

    public ShellUserService() {
        attachInterface(null, DESCRIPTOR);
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == TRANSACTION_CHECK_UID || code == TRANSACTION_COLLECT
                || code == TRANSACTION_INIT_FRAME_STATS) {
            data.enforceInterface(DESCRIPTOR);
            String command;
            if (code == TRANSACTION_CHECK_UID) {
                command = "id -u";
            } else if (code == TRANSACTION_INIT_FRAME_STATS) {
                command = "dumpsys SurfaceFlinger --timestats -clear -enable";
            } else {
                command = TelemetryCommand.build(System.nanoTime());
            }
            Execution result = execute(command);
            reply.writeNoException();
            reply.writeInt(result.code);
            reply.writeString(result.output);
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    private static Execution execute(String command) {
        Process process = null;
        StringBuilder output = new StringBuilder();
        Thread readerThread = null;
        try {
            process = new ProcessBuilder("/system/bin/sh", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            final Process running = process;
            readerThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(running.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        synchronized (output) {
                            if (output.length() < 32000) output.append(line).append('\n');
                        }
                    }
                } catch (Exception ignored) { }
            }, "FpsMonitor-Shizuku-output");
            readerThread.setDaemon(true);
            readerThread.start();

            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroy();
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly();
                readerThread.join(500);
                return new Execution(124, "Telemetry command timed out");
            }
            readerThread.join(1000);
            String text;
            synchronized (output) { text = output.toString().trim(); }
            return new Execution(process.exitValue(), text);
        } catch (Exception e) {
            if (process != null) process.destroyForcibly();
            if (readerThread != null) readerThread.interrupt();
            return new Execution(126, "Shizuku command failed: " + e.getMessage());
        }
    }

    private static final class Execution {
        final int code;
        final String output;
        Execution(int code, String output) { this.code = code; this.output = output; }
    }
}