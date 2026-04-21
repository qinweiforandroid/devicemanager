package com.qinwei.devicemanager.service;

import com.qinwei.devicemanager.model.DeviceInfo;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

public final class DeviceCache {
    private static final String COUNT_KEY = "count";
    private final Path cacheFile;

    public DeviceCache(Path cacheFile) {
        this.cacheFile = cacheFile;
    }

    public List<DeviceInfo> load() {
        if (!Files.exists(cacheFile)) {
            return List.of();
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(cacheFile)) {
            properties.load(input);
        } catch (IOException ignored) {
            return List.of();
        }

        int count = parseInt(properties.getProperty(COUNT_KEY));
        List<DeviceInfo> devices = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String prefix = "device." + i + ".";
            String deviceId = properties.getProperty(prefix + "deviceId");
            String serial = properties.getProperty(prefix + "serial");
            String name = properties.getProperty(prefix + "name");
            String remarkName = properties.getProperty(prefix + "remarkName");
            String ip = properties.getProperty(prefix + "ip");
            String connectionType = properties.getProperty(prefix + "connectionType");
            String status = properties.getProperty(prefix + "status");
            if (serial != null) {
                devices.add(new DeviceInfo(deviceId, serial, name, remarkName, ip, connectionType, status, true));
            }
        }
        return devices;
    }

    public void save(List<DeviceInfo> devices) {
        try {
            Files.createDirectories(cacheFile.getParent());
        } catch (IOException ignored) {
            return;
        }

        List<DeviceInfo> sorted = devices.stream()
            .sorted(Comparator.comparing(DeviceInfo::getDeviceId).thenComparing(DeviceInfo::getSerial))
            .toList();

        Properties properties = new Properties();
        properties.setProperty(COUNT_KEY, String.valueOf(sorted.size()));
        for (int i = 0; i < sorted.size(); i++) {
            DeviceInfo device = sorted.get(i);
            String prefix = "device." + i + ".";
            properties.setProperty(prefix + "deviceId", device.getDeviceId());
            properties.setProperty(prefix + "serial", device.getSerial());
            properties.setProperty(prefix + "name", device.getName());
            properties.setProperty(prefix + "remarkName", device.getRemarkName());
            properties.setProperty(prefix + "ip", device.getIpAddress());
            properties.setProperty(prefix + "connectionType", device.getConnectionType());
            properties.setProperty(prefix + "status", device.getStatus());
        }

        try (OutputStream output = Files.newOutputStream(cacheFile)) {
            properties.store(output, "Device Manager Cache");
        } catch (IOException ignored) {
        }
    }

    private int parseInt(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
