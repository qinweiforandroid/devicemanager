package com.qinwei.devicemanager.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AdbDeviceTracker {
    private static final Duration RESTART_DELAY = Duration.ofSeconds(2);
    private static final Duration TRIGGER_INTERVAL = Duration.ofMillis(500);

    private final Runnable onDeviceChanged;
    private final CommandRunner commandRunner = new CommandRunner();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Process process;
    private volatile Thread workerThread;
    private volatile Instant lastTriggerTime = Instant.EPOCH;

    public AdbDeviceTracker(Runnable onDeviceChanged) {
        this.onDeviceChanged = onDeviceChanged;
    }

    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }

        Thread thread = new Thread(this::watchLoop, "adb-device-tracker");
        thread.setDaemon(true);
        workerThread = thread;
        thread.start();
    }

    public void stop() {
        running.set(false);

        Process currentProcess = process;
        if (currentProcess != null) {
            currentProcess.destroyForcibly();
        }

        Thread currentThread = workerThread;
        if (currentThread != null) {
            currentThread.interrupt();
        }
    }

    private void watchLoop() {
        while (running.get()) {
            try {
                watchOnce();
            } catch (IOException ignored) {
            }

            if (!running.get()) {
                break;
            }

            try {
                Thread.sleep(RESTART_DELAY.toMillis());
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void watchOnce() throws IOException {
        Process currentProcess = commandRunner.startTracked(List.of("adb", "track-devices"));
        process = currentProcess;

        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(currentProcess.getInputStream(), StandardCharsets.UTF_8)
        )) {
            String line;
            while (running.get() && (line = reader.readLine()) != null) {
                if (!line.isBlank() || shouldTriggerForEmptySnapshot()) {
                    notifyDeviceChanged();
                }
            }
        } finally {
            process = null;
            currentProcess.destroyForcibly();
        }
    }

    private boolean shouldTriggerForEmptySnapshot() {
        return Duration.between(lastTriggerTime, Instant.now()).compareTo(TRIGGER_INTERVAL) > 0;
    }

    private void notifyDeviceChanged() {
        Instant now = Instant.now();
        if (Duration.between(lastTriggerTime, now).compareTo(TRIGGER_INTERVAL) <= 0) {
            return;
        }
        lastTriggerTime = now;
        onDeviceChanged.run();
    }
}
