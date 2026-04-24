package com.qinwei.devicemanager.model;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DeviceInfo {
    private static final String DEFAULT_WIFI_PORT = "5555";
    private static final Pattern SERIAL_PORT_PATTERN = Pattern.compile("^\\d+\\.\\d+\\.\\d+\\.\\d+:(\\d+)$");
    private final String deviceId;
    private final String serial;
    private final String name;
    private final String remarkName;
    private final String ipAddress;
    private final String connectionType;
    private final String status;
    private final boolean cachedOnly;

    public DeviceInfo(String serial, String name, String ipAddress, String status, boolean cachedOnly) {
        this(serial, serial, name, "", ipAddress, inferConnectionType(serial), status, cachedOnly);
    }

    public DeviceInfo(
        String deviceId,
        String serial,
        String name,
        String remarkName,
        String ipAddress,
        String connectionType,
        String status,
        boolean cachedOnly
    ) {
        this.deviceId = blankToDefault(deviceId, serial);
        this.serial = blankToDefault(serial, "unknown");
        this.name = blankToDefault(name, "Unknown Device");
        this.remarkName = blankToDefault(remarkName, "");
        this.ipAddress = blankToDefault(ipAddress, "-");
        this.connectionType = blankToDefault(connectionType, inferConnectionType(serial));
        this.status = blankToDefault(status, "UNKNOWN");
        this.cachedOnly = cachedOnly;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getSerial() {
        return serial;
    }

    public String getName() {
        return name;
    }

    public String getRemarkName() {
        return remarkName;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getConnectionType() {
        return connectionType;
    }

    public String getStatus() {
        return status;
    }

    public boolean isCachedOnly() {
        return cachedOnly;
    }

    public String getDisplayName() {
        return hasRemarkName() ? remarkName : name;
    }

    public boolean hasRemarkName() {
        return !remarkName.isBlank();
    }

    public boolean isWifiConnection() {
        return "Wi-Fi".equals(connectionType);
    }

    public boolean isDisconnected() {
        return "DISCONNECTED".equals(status);
    }

    public boolean hasIpAddress() {
        return !"-".equals(ipAddress) && !ipAddress.isBlank();
    }

    public boolean canDisconnect() {
        return "ONLINE".equals(status) && isWifiConnection();
    }

    public boolean shouldShowConnectAction() {
        return isWifiConnection() && isDisconnected();
    }

    public String getReconnectAddress() {
        if (!isWifiConnection() || !hasIpAddress()) {
            return null;
        }
        return ipAddress + ":" + resolveWifiPort();
    }

    public DeviceInfo withConnection(String ipAddress, String status, boolean cachedOnly) {
        return new DeviceInfo(deviceId, serial, name, remarkName, ipAddress, connectionType, status, cachedOnly);
    }

    public DeviceInfo withName(String name) {
        return new DeviceInfo(deviceId, serial, name, remarkName, ipAddress, connectionType, status, cachedOnly);
    }

    public DeviceInfo withRemarkName(String remarkName) {
        return new DeviceInfo(deviceId, serial, name, remarkName, ipAddress, connectionType, status, cachedOnly);
    }

    public DeviceInfo withIpAddress(String ipAddress) {
        return new DeviceInfo(deviceId, serial, name, remarkName, ipAddress, connectionType, status, cachedOnly);
    }

    public DeviceInfo asCachedDisconnected() {
        return new DeviceInfo(deviceId, serial, name, remarkName, ipAddress, connectionType, "DISCONNECTED", true);
    }

    private String resolveWifiPort() {
        Matcher matcher = SERIAL_PORT_PATTERN.matcher(serial);
        if (matcher.matches()) {
            return matcher.group(1);
        }
        return DEFAULT_WIFI_PORT;
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    public static String inferConnectionType(String serial) {
        if (serial == null || serial.isBlank()) {
            return "Unknown";
        }
        return serial.contains(":") ? "Wi-Fi" : "USB";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DeviceInfo that)) {
            return false;
        }
        return cachedOnly == that.cachedOnly
            && deviceId.equals(that.deviceId)
            && serial.equals(that.serial)
            && name.equals(that.name)
            && remarkName.equals(that.remarkName)
            && ipAddress.equals(that.ipAddress)
            && connectionType.equals(that.connectionType)
            && status.equals(that.status);
    }

    @Override
    public int hashCode() {
        return Objects.hash(deviceId, serial, name, remarkName, ipAddress, connectionType, status, cachedOnly);
    }
}
