package com.qinwei.devicemanager.service;

import com.qinwei.devicemanager.model.DeviceInfo;
import com.qinwei.devicemanager.service.CommandRunner.CommandResult;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AndroidDeviceService {
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(8);
    private static final Pattern IP_PATTERN = Pattern.compile("(\\d+\\.\\d+\\.\\d+\\.\\d+)");

    private final CommandRunner commandRunner;
    private final DeviceCache deviceCache;
    private final ScrcpySessionManager scrcpySessionManager;

    public AndroidDeviceService() {
        this(new CommandRunner(), new DeviceCache(defaultCachePath()));
    }

    AndroidDeviceService(CommandRunner commandRunner, DeviceCache deviceCache) {
        this.commandRunner = commandRunner;
        this.deviceCache = deviceCache;
        this.scrcpySessionManager = new ScrcpySessionManager(commandRunner);
    }

    public List<DeviceInfo> loadCachedDevices() {
        return deviceCache.load().stream()
            .map(DeviceInfo::asCachedDisconnected)
            .toList();
    }

    public List<DeviceInfo> discoverDevices() {
        return discoverDevicesResult().devices();
    }

    public DiscoveryResult discoverDevicesResult() {
        Map<String, DeviceInfo> merged = new LinkedHashMap<>();
        for (DeviceInfo cached : deviceCache.load()) {
            merged.put(cached.getDeviceId(), cached.asCachedDisconnected());
        }

        try {
            CommandResult result = commandRunner.run(List.of("adb", "devices", "-l"), COMMAND_TIMEOUT);
            if (result.exitCode() != 0) {
                return new DiscoveryResult(
                    new ArrayList<>(merged.values()),
                    false,
                    blankToFallback(result.stderr(), blankToFallback(result.stdout(), "ADB 查询失败。"))
                );
            }

            String[] lines = result.stdout().split("\\R");
            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.isBlank() || line.startsWith("List of devices attached")) {
                    continue;
                }

                DeviceInfo device = parseDevice(line);
                if (device == null) {
                    continue;
                }

                String name = "ONLINE".equals(device.getStatus())
                    ? resolveDeviceName(device.getSerial(), device.getName())
                    : device.getName();
                String ip = "ONLINE".equals(device.getStatus())
                    ? resolveIpAddress(device.getSerial())
                    : device.getIpAddress();
                String deviceId = "ONLINE".equals(device.getStatus())
                    ? resolveDeviceId(device.getSerial())
                    : device.getDeviceId();
                DeviceInfo existing = findConflictingDevice(merged, deviceId, device.getSerial());
                DeviceInfo resolved = new DeviceInfo(
                    deviceId,
                    device.getSerial(),
                    name,
                    existing != null ? existing.getRemarkName() : "",
                    ip,
                    device.getConnectionType(),
                    device.getStatus(),
                    false
                );
                removeConflictingEntries(merged, resolved);
                merged.put(resolved.getDeviceId(), resolved);
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return new DiscoveryResult(new ArrayList<>(merged.values()), false, "ADB 查询已被中断。");
        } catch (IOException ignored) {
            return new DiscoveryResult(new ArrayList<>(merged.values()), false, "无法执行 ADB 查询。");
        }

        List<DeviceInfo> devices = new ArrayList<>(merged.values());
        deviceCache.save(devices);
        return new DiscoveryResult(devices, true, "");
    }

    public ScrcpySessionManager.OpenResult openWithScrcpy(DeviceInfo device) {
        return scrcpySessionManager.open(device);
    }

    public CommandActionResult connectToDevice(String address) {
        String normalizedAddress = normalizeAddress(address);
        if (normalizedAddress == null) {
            return new CommandActionResult(false, "请输入有效的 IP:PORT，例如 192.168.1.20:5555。", "");
        }

        try {
            CommandResult result = commandRunner.run(List.of("adb", "connect", normalizedAddress), COMMAND_TIMEOUT);
            if (result.exitCode() == 0) {
                String message = result.stdout().isBlank() ? "连接成功: " + normalizedAddress : result.stdout();
                return new CommandActionResult(true, message, normalizedAddress);
            }
            String message = result.stderr().isBlank() ? result.stdout() : result.stderr();
            return new CommandActionResult(false, blankToFallback(message, "连接失败。"), normalizedAddress);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return new CommandActionResult(false, "连接已被中断。", normalizedAddress);
        } catch (IOException exception) {
            return new CommandActionResult(false, "无法执行 adb connect: " + exception.getMessage(), normalizedAddress);
        }
    }

    public CommandActionResult connectDevice(DeviceInfo device) {
        if (!device.isWifiConnection()) {
            return new CommandActionResult(false, "当前设备不是 Wi-Fi 连接设备。", "");
        }
        String reconnectAddress = device.getReconnectAddress();
        if (reconnectAddress == null) {
            return new CommandActionResult(false, "当前设备缺少可用 IP，请先修改 IP 后再连接。", "");
        }
        return connectToDevice(reconnectAddress);
    }

    public CommandActionResult disconnectDevice(DeviceInfo device) {
        if (!device.canDisconnect()) {
            return new CommandActionResult(false, "当前设备不是可断开的 Wi-Fi 连接。", device.getSerial());
        }

        try {
            CommandResult result = commandRunner.run(List.of("adb", "disconnect", device.getSerial()), COMMAND_TIMEOUT);
            if (result.exitCode() == 0) {
                String message = result.stdout().isBlank() ? "已断开: " + device.getSerial() : result.stdout();
                return new CommandActionResult(true, message, device.getSerial());
            }
            String message = result.stderr().isBlank() ? result.stdout() : result.stderr();
            return new CommandActionResult(false, blankToFallback(message, "断开失败。"), device.getSerial());
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return new CommandActionResult(false, "断开已被中断。", device.getSerial());
        } catch (IOException exception) {
            return new CommandActionResult(false, "无法执行 adb disconnect: " + exception.getMessage(), device.getSerial());
        }
    }

    public DeviceInfo updateRemark(DeviceInfo target, String remarkName) {
        return persistCachedDevice(target, remarkName == null ? "" : remarkName.trim(), target.getIpAddress());
    }

    public DeviceInfo updateIpAddress(DeviceInfo target, String ipAddress) {
        String normalizedIp = normalizeIp(ipAddress);
        if (normalizedIp == null) {
            throw new IllegalArgumentException("请输入有效的 IPv4 地址，例如 192.168.1.20。");
        }
        return persistCachedDevice(target, target.getRemarkName(), normalizedIp);
    }

    public DeviceInfo updateEditableFields(DeviceInfo target, String displayName, String ipAddress) {
        String normalizedIp = normalizeIp(ipAddress);
        if (normalizedIp == null) {
            throw new IllegalArgumentException("请输入有效的 IPv4 地址，例如 192.168.1.20。");
        }
        return persistCachedDevice(target, normalizeRemarkName(target, displayName), normalizedIp);
    }

    private DeviceInfo parseDevice(String line) {
        String[] parts = line.split("\\s+");
        if (parts.length < 2) {
            return null;
        }

        String serial = parts[0];
        String status = normalizeStatus(parts[1]);
        String name = extractNamedField(line, "model");
        if (name == null) {
            name = serial;
        }
        String ip = extractIpFromSerial(serial);
        return new DeviceInfo(
            serial,
            serial,
            name.replace('_', ' '),
            "",
            ip,
            DeviceInfo.inferConnectionType(serial),
            status,
            false
        );
    }

    private String resolveDeviceId(String serial) {
        try {
            CommandResult result = commandRunner.run(
                List.of("adb", "-s", serial, "shell", "getprop", "ro.serialno"),
                COMMAND_TIMEOUT
            );
            if (result.exitCode() == 0 && !result.stdout().isBlank()) {
                return result.stdout().trim();
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
        }
        return serial;
    }

    private String resolveDeviceName(String serial, String fallback) {
        try {
            CommandResult result = commandRunner.run(
                List.of("adb", "-s", serial, "shell", "getprop", "ro.product.model"),
                COMMAND_TIMEOUT
            );
            if (result.exitCode() == 0 && !result.stdout().isBlank()) {
                return result.stdout().trim();
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
        }
        return fallback;
    }

    private String resolveIpAddress(String serial) {
        String fromSerial = extractIpFromSerial(serial);
        if (!fromSerial.equals("-")) {
            return fromSerial;
        }

        List<List<String>> commands = List.of(
            List.of("adb", "-s", serial, "shell", "ip", "-f", "inet", "addr", "show", "wlan0"),
            List.of("adb", "-s", serial, "shell", "ip", "addr", "show", "wlan0"),
            List.of("adb", "-s", serial, "shell", "ifconfig", "wlan0")
        );

        for (List<String> command : commands) {
            try {
                CommandResult result = commandRunner.run(command, COMMAND_TIMEOUT);
                String candidate = firstIp(result.stdout());
                if (!candidate.equals("-")) {
                    return candidate;
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
            }
        }
        return "-";
    }

    private void removeConflictingEntries(Map<String, DeviceInfo> merged, DeviceInfo candidate) {
        merged.entrySet().removeIf(entry -> isSamePhysicalDevice(entry.getValue(), candidate));
    }

    private DeviceInfo findConflictingDevice(Map<String, DeviceInfo> merged, String deviceId, String serial) {
        DeviceInfo probe = new DeviceInfo(deviceId, serial, serial, "", "-", DeviceInfo.inferConnectionType(serial), "UNKNOWN", false);
        for (DeviceInfo device : merged.values()) {
            if (isSamePhysicalDevice(device, probe)) {
                return device;
            }
        }
        return null;
    }

    private boolean isSamePhysicalDevice(DeviceInfo existing, DeviceInfo candidate) {
        if (existing.getDeviceId().equals(candidate.getDeviceId())) {
            return true;
        }
        if (existing.getSerial().equals(candidate.getSerial())) {
            return true;
        }
        return existing.getDeviceId().equals(candidate.getSerial())
            || existing.getSerial().equals(candidate.getDeviceId());
    }

    private String extractNamedField(String line, String fieldName) {
        Matcher matcher = Pattern.compile(fieldName + ":(\\S+)").matcher(line);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    private String extractIpFromSerial(String serial) {
        if (serial.contains(":")) {
            String[] segments = serial.split(":");
            Matcher matcher = IP_PATTERN.matcher(segments[0]);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return "-";
    }

    private String firstIp(String output) {
        Matcher matcher = IP_PATTERN.matcher(output);
        while (matcher.find()) {
            String candidate = matcher.group(1);
            if (!candidate.startsWith("127.")) {
                return candidate;
            }
        }
        return "-";
    }

    private String normalizeStatus(String status) {
        return switch (status.toLowerCase()) {
            case "device" -> "ONLINE";
            case "offline" -> "OFFLINE";
            case "unauthorized" -> "UNAUTHORIZED";
            default -> status.toUpperCase();
        };
    }

    private static Path defaultCachePath() {
        return Path.of(System.getProperty("user.home"), ".devicemanager", "devices.properties");
    }

    private String normalizeAddress(String address) {
        if (address == null) {
            return null;
        }
        String trimmed = address.trim();
        if (trimmed.isBlank()) {
            return null;
        }
        if (!trimmed.contains(":")) {
            trimmed = trimmed + ":5555";
        }
        return trimmed.matches("\\d+\\.\\d+\\.\\d+\\.\\d+:\\d+") ? trimmed : null;
    }

    private String normalizeIp(String ipAddress) {
        if (ipAddress == null) {
            return null;
        }
        String trimmed = ipAddress.trim();
        if (trimmed.isBlank()) {
            return null;
        }
        if (trimmed.matches("\\d+\\.\\d+\\.\\d+\\.\\d+:\\d+")) {
            return trimmed.substring(0, trimmed.indexOf(':'));
        }
        return trimmed.matches("\\d+\\.\\d+\\.\\d+\\.\\d+") ? trimmed : null;
    }

    private String normalizeRemarkName(DeviceInfo target, String displayName) {
        if (displayName == null) {
            return "";
        }
        String trimmed = displayName.trim();
        if (trimmed.isBlank() || trimmed.equals(target.getName())) {
            return "";
        }
        return trimmed;
    }

    private DeviceInfo persistCachedDevice(DeviceInfo target, String remarkName, String ipAddress) {
        List<DeviceInfo> devices = new ArrayList<>(deviceCache.load());
        DeviceInfo updated = new DeviceInfo(
            target.getDeviceId(),
            target.getSerial(),
            target.getName(),
            remarkName,
            ipAddress,
            target.getConnectionType(),
            target.getStatus(),
            target.isCachedOnly()
        );

        boolean replaced = false;
        for (int i = 0; i < devices.size(); i++) {
            DeviceInfo device = devices.get(i);
            if (device.getDeviceId().equals(target.getDeviceId())) {
                devices.set(i, new DeviceInfo(
                    device.getDeviceId(),
                    device.getSerial(),
                    device.getName(),
                    updated.getRemarkName(),
                    updated.getIpAddress(),
                    device.getConnectionType(),
                    device.getStatus(),
                    device.isCachedOnly()
                ));
                replaced = true;
            }
        }
        if (!replaced) {
            devices.add(updated);
        }
        deviceCache.save(devices);
        return updated;
    }

    private String blankToFallback(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    public record CommandActionResult(boolean success, String message, String address) {
    }

    public record DiscoveryResult(List<DeviceInfo> devices, boolean success, String message) {
    }
}
