package com.qinwei.devicemanager.service;

import com.qinwei.devicemanager.model.DeviceInfo;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ScrcpySessionManager {
    private static final Duration FOCUS_TIMEOUT = Duration.ofSeconds(2);

    private final CommandRunner commandRunner;
    private final Map<String, ProcessHandle> sessions = new ConcurrentHashMap<>();

    public ScrcpySessionManager(CommandRunner commandRunner) {
        this.commandRunner = commandRunner;
    }

    public OpenResult open(DeviceInfo device) {
        ProcessHandle existing = sessions.get(device.getDeviceId());
        if (existing != null && existing.isAlive()) {
            focusExistingWindow(existing);
            return new OpenResult(OpenStatus.ALREADY_RUNNING, "该设备已在运行中。");
        }

        try {
            Process process = commandRunner.start(List.of("scrcpy", "-s", device.getSerial()));
            ProcessHandle handle = process.toHandle();
            sessions.put(device.getDeviceId(), handle);
            process.onExit().thenRun(() -> removeIfSame(device.getDeviceId(), handle));
            return new OpenResult(OpenStatus.STARTED, "已打开设备。");
        } catch (IOException exception) {
            return new OpenResult(OpenStatus.FAILED, "无法启动 scrcpy: " + exception.getMessage());
        }
    }

    private void removeIfSame(String deviceId, ProcessHandle handle) {
        sessions.computeIfPresent(deviceId, (key, current) -> current.equals(handle) ? null : current);
    }

    private void focusExistingWindow(ProcessHandle handle) {
        if (!System.getProperty("os.name", "").toLowerCase().contains("mac")) {
            return;
        }

        try {
            commandRunner.run(
                List.of(
                    "osascript",
                    "-e",
                    "tell application \"System Events\" to set frontmost of first process whose unix id is "
                        + handle.pid() + " to true"
                ),
                FOCUS_TIMEOUT
            );
        } catch (IOException | InterruptedException ignored) {
            if (ignored instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public enum OpenStatus {
        STARTED,
        ALREADY_RUNNING,
        FAILED
    }

    public record OpenResult(OpenStatus status, String message) {
    }
}
