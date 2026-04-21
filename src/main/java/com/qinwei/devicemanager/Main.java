package com.qinwei.devicemanager;

import com.qinwei.devicemanager.ui.DeviceManagerFrame;
import javax.swing.SwingUtilities;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            DeviceManagerFrame frame = new DeviceManagerFrame();
            frame.setVisible(true);
        });
    }
}
