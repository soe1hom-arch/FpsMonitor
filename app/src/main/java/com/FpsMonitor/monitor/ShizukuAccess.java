package com.FpsMonitor;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;

import rikka.shizuku.Shizuku;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Minimal Shizuku UserService bridge used only for the built-in telemetry command. */
final class ShizukuAccess {
    static final int REQUEST_CODE = 7312;

    private static final Object LOCK = new Object();
    private static volatile IBinder remote;
    private static volatile CountDownLatch connecting;
    private static volatile String connectionError;
    private static ServiceConnection connection;
    private static Shizuku.UserServiceArgs args;

    private ShizukuAccess() {}

    static boolean isRunning() {
        try { return Shizuku.pingBinder(); }
        catch (Throwable ignored) { return false; }
    }

    static boolean hasPermission() {
        try {
            return isRunning() && (Shizuku.isPreV11()
                    || Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED);
        } catch (Throwable ignored) { return false; }
    }

    static int backendUid() {
        try { return Shizuku.getUid(); }
        catch (Throwable ignored) { return -1; }
    }

    static void requestPermission() {
        if (!isRunning()) throw new IllegalStateException("Shizuku is not running. Start it first.");
        if (!Shizuku.isPreV11() && Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(REQUEST_CODE);
        }
    }

    static RootShell.Result check() {
        return transact(ShellUserService.TRANSACTION_CHECK_UID);
    }

    static RootShell.Result collect() {
        return transact(ShellUserService.TRANSACTION_COLLECT);
    }

    static RootShell.Result prepareFrameStats() {
        return transact(ShellUserService.TRANSACTION_INIT_FRAME_STATS);
    }

    static void resetConnection() {
        ServiceConnection currentConn;
        Shizuku.UserServiceArgs currentArgs;
        synchronized (LOCK) {
            remote = null;
            connecting = null;
            connectionError = null;
            currentConn = connection;
            currentArgs = args;
            connection = null;
            args = null;
        }
        if (currentConn != null && currentArgs != null) {
            try {
                Shizuku.unbindUserService(currentArgs, currentConn, true);
            } catch (Throwable ignored) { }
        }
    }

    private static RootShell.Result transact(int transactionCode) {
        try {
            IBinder binder = connectAndWait();
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(ShellUserService.DESCRIPTOR);
                if (!binder.transact(transactionCode, data, reply, 0)) {
                    resetConnection();
                    return new RootShell.Result(126, "Shizuku service rejected telemetry request");
                }
                reply.readException();
                int code = reply.readInt();
                String output = reply.readString();
                return new RootShell.Result(code, output);
            } finally {
                data.recycle();
                reply.recycle();
            }
        } catch (Throwable e) {
            // FIX: catch Throwable (bukan hanya Exception) supaya Error juga tertangkap
            resetConnection();
            String msg = e.getMessage();
            if (msg == null || msg.isEmpty()) msg = e.getClass().getSimpleName();
            return new RootShell.Result(126, "Shizuku unavailable: " + msg);
        }
    }

    private static IBinder connectAndWait() throws Exception {
        if (!isRunning()) throw new IllegalStateException("Shizuku is not running");
        if (!hasPermission()) throw new SecurityException("FpsMonitor does not have Shizuku permission");
        IBinder current = remote;
        if (current != null && current.pingBinder()) return current;

        CountDownLatch latch;
        synchronized (LOCK) {
            current = remote;
            if (current != null && current.pingBinder()) return current;
            if (connecting == null) {
                CountDownLatch created = new CountDownLatch(1);
                connecting = created;
                connectionError = null;
                args = new Shizuku.UserServiceArgs(
                        new ComponentName("com.FpsMonitor", ShellUserService.class.getName()))
                        .tag("fpsmonitor-telemetry")
                        .version(3)
                        .daemon(false)
                        .processNameSuffix("fpsmonitor_shell");
                connection = new ServiceConnection() {
                    @Override public void onServiceConnected(ComponentName name, IBinder service) {
                        remote = service;
                        created.countDown();
                    }
                    @Override public void onServiceDisconnected(ComponentName name) {
                        remote = null;
                    }
                };
                try {
                    Shizuku.bindUserService(args, connection);
                } catch (Throwable e) {
                    connectionError = e.getMessage();
                    if (connecting == created) connecting = null;
                    created.countDown();
                }
                latch = created;
            } else {
                latch = connecting;
            }
        }

        boolean connected = latch.await(15, TimeUnit.SECONDS);
        current = remote;
        if (current != null && current.pingBinder()) {
            synchronized (LOCK) {
                if (connecting == latch) connecting = null;
            }
            return current;
        }
        if (!connected || current == null || !current.pingBinder()) {
            String reason = connectionError;
            synchronized (LOCK) {
                if (connecting == latch) connecting = null;
            }
            if (!connected) {
                throw new IllegalStateException("Timed out while starting the Shizuku telemetry service");
            }
            throw new IllegalStateException(reason == null
                    ? "Shizuku UserService did not connect" : reason);
        }
        synchronized (LOCK) {
            if (connecting == latch) connecting = null;
        }
        return current;
    }
}