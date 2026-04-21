package com.qinwei.devicemanager.ui;

import com.qinwei.devicemanager.model.DeviceInfo;
import java.util.ArrayList;
import java.util.List;
import javax.swing.table.AbstractTableModel;

public final class DeviceTableModel extends AbstractTableModel {
    public static final int ACTION_COLUMN = 5;
    private static final String[] COLUMNS = {"显示名称", "设备型号", "IP 地址", "连接方式", "连接状态", "操作"};
    private final List<DeviceInfo> devices = new ArrayList<>();

    @Override
    public int getRowCount() {
        return devices.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        DeviceInfo device = devices.get(rowIndex);
        return switch (columnIndex) {
            case 0 -> device.getDisplayName();
            case 1 -> device.getName();
            case 2 -> device.getIpAddress();
            case 3 -> device.getConnectionType();
            case 4 -> device.getStatus() + (device.isCachedOnly() ? " (缓存)" : "");
            case 5 -> "操作";
            default -> "";
        };
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return columnIndex == ACTION_COLUMN;
    }

    public DeviceInfo getDeviceAt(int row) {
        return devices.get(row);
    }

    public void setDevices(List<DeviceInfo> items) {
        devices.clear();
        devices.addAll(items);
        fireTableDataChanged();
    }
}
