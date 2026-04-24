package com.qinwei.devicemanager.ui;

import com.qinwei.devicemanager.model.DeviceInfo;
import com.qinwei.devicemanager.service.AdbDeviceTracker;
import com.qinwei.devicemanager.service.AndroidDeviceService;
import com.qinwei.devicemanager.service.EnvironmentService;
import com.qinwei.devicemanager.service.EnvironmentService.DownloadResult;
import com.qinwei.devicemanager.service.EnvironmentService.ToolStatus;
import com.qinwei.devicemanager.service.EnvironmentService.ToolType;
import com.qinwei.devicemanager.service.ScrcpySessionManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Taskbar;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import javax.swing.AbstractCellEditor;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

public final class DeviceManagerFrame extends JFrame {
    private final AndroidDeviceService deviceService = new AndroidDeviceService();
    private final EnvironmentService environmentService = new EnvironmentService();
    private final DeviceTableModel tableModel = new DeviceTableModel();
    private final List<DeviceInfo> allDevices = new ArrayList<>();
    private final JLabel statusLabel = new JLabel("正在加载设备...");
    private final JTextField searchField = new JTextField(18);
    private final JComboBox<SortOption> sortCombo = new JComboBox<>(SortOption.values());
    private final JTable table = new JTable(tableModel);
    private final ExecutorService refreshExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "device-refresh-worker");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean refreshRequested = new AtomicBoolean(false);
    private final AtomicBoolean refreshRunning = new AtomicBoolean(false);
    private final AdbDeviceTracker deviceTracker = new AdbDeviceTracker(
        () -> queueRefresh("检测到设备连接变化，正在刷新...")
    );

    public DeviceManagerFrame() {
        super("Android Device Manager");
        initLookAndFeel();
        loadWindowIcon();
        initMenuBar();
        initUi();
        loadCachedDevices();
        queueRefresh("正在查询当前设备...");
        deviceTracker.start();
    }

    private void initMenuBar() {
        JMenuBar menuBar = new JMenuBar();
        JMenu environmentMenu = new JMenu("环境");
        JMenuItem environmentItem = new JMenuItem("环境配置");
        environmentItem.addActionListener(event -> showEnvironmentDialog());
        environmentMenu.add(environmentItem);

        menuBar.add(environmentMenu);
        setJMenuBar(menuBar);
    }

    private void initUi() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1080, 560);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(12, 12));

        JPanel topPanel = new JPanel(new BorderLayout(8, 8));
        topPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton refreshButton = new JButton("立即刷新");
        JButton connectButton = new JButton("连接设备");
        refreshButton.addActionListener(event -> queueRefresh("正在手动刷新设备列表..."));
        connectButton.addActionListener(event -> showConnectDialog());
        sortCombo.addActionListener(event -> applyFiltersAndSort());
        actionPanel.add(new JLabel("本地 Android 设备管理"));
        actionPanel.add(refreshButton);
        actionPanel.add(connectButton);
        actionPanel.add(new JLabel("排序"));
        actionPanel.add(sortCombo);

        JPanel searchPanel = new JPanel(new BorderLayout(8, 8));
        searchPanel.add(new JLabel("搜索"), BorderLayout.WEST);
        searchPanel.add(searchField, BorderLayout.CENTER);

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                applyFiltersAndSort();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                applyFiltersAndSort();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                applyFiltersAndSort();
            }
        });

        topPanel.add(actionPanel, BorderLayout.NORTH);
        topPanel.add(searchPanel, BorderLayout.SOUTH);

        table.setRowHeight(36);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(DeviceTableModel.ACTION_COLUMN).setCellRenderer(new ActionRenderer());
        table.getColumnModel().getColumn(DeviceTableModel.ACTION_COLUMN).setCellEditor(new ActionEditor(table));
        table.getColumnModel().getColumn(0).setPreferredWidth(180);
        table.getColumnModel().getColumn(1).setPreferredWidth(180);
        table.getColumnModel().getColumn(2).setPreferredWidth(150);
        table.getColumnModel().getColumn(3).setPreferredWidth(90);
        table.getColumnModel().getColumn(4).setPreferredWidth(120);
        table.getColumnModel().getColumn(5).setPreferredWidth(230);

        add(topPanel, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(statusLabel, BorderLayout.SOUTH);
    }

    private void loadCachedDevices() {
        replaceAllDevices(deviceService.loadCachedDevices());
        statusLabel.setText("已加载缓存设备列表");
    }

    private void queueRefresh(String statusMessage) {
        SwingUtilities.invokeLater(() -> statusLabel.setText(statusMessage));
        refreshRequested.set(true);
        if (refreshRunning.compareAndSet(false, true)) {
            refreshExecutor.execute(this::drainRefreshQueue);
        }
    }

    private void drainRefreshQueue() {
        try {
            while (refreshRequested.getAndSet(false)) {
                AndroidDeviceService.DiscoveryResult result = deviceService.discoverDevicesResult();
                SwingUtilities.invokeLater(() -> {
                    replaceAllDevices(result.devices());
                    if (result.success()) {
                        statusLabel.setText("设备数: " + result.devices().size() + "，等待设备连接变化");
                    } else {
                        statusLabel.setText("ADB 查询失败，当前展示缓存结果: " + summarize(result.message()));
                    }
                });
            }
        } finally {
            refreshRunning.set(false);
            if (refreshRequested.get() && refreshRunning.compareAndSet(false, true)) {
                refreshExecutor.execute(this::drainRefreshQueue);
            }
        }
    }

    private void openDevice(DeviceInfo device) {
        if (!"ONLINE".equals(device.getStatus())) {
            JOptionPane.showMessageDialog(
                this,
                "当前设备未在线，无法打开 scrcpy。",
                "打开失败",
                JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        ScrcpySessionManager.OpenResult result = deviceService.openWithScrcpy(device);
        if (result.status() == ScrcpySessionManager.OpenStatus.FAILED) {
            JOptionPane.showMessageDialog(
                this,
                result.message(),
                "打开失败",
                JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        statusLabel.setText(result.message());
    }

    private void disconnectDevice(DeviceInfo device) {
        if (!device.canDisconnect()) {
            JOptionPane.showMessageDialog(
                this,
                "当前设备不是可断开的 Wi-Fi 在线连接。",
                "无法断开",
                JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        statusLabel.setText("正在断开设备: " + device.getSerial());
        refreshExecutor.execute(() -> {
            AndroidDeviceService.CommandActionResult result = deviceService.disconnectDevice(device);
            SwingUtilities.invokeLater(() -> {
                statusLabel.setText(result.message());
                if (!result.success()) {
                    JOptionPane.showMessageDialog(this, result.message(), "断开失败", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                queueRefresh("断开成功，正在刷新设备列表...");
            });
        });
    }

    private void connectDevice(DeviceInfo device) {
        statusLabel.setText("正在连接设备: " + device.getDisplayName());
        refreshExecutor.execute(() -> {
            AndroidDeviceService.CommandActionResult result = deviceService.connectDevice(device);
            SwingUtilities.invokeLater(() -> {
                statusLabel.setText(result.message());
                if (!result.success()) {
                    JOptionPane.showMessageDialog(this, result.message(), "连接失败", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                queueRefresh("连接成功，正在刷新设备列表...");
            });
        });
    }

    private void showConnectDialog() {
        JPanel panel = new JPanel(new GridLayout(2, 1, 0, 8));
        JTextField addressField = new JTextField(18);
        panel.add(new JLabel("请输入设备地址，支持 `IP:PORT`，未填写端口时默认使用 5555。"));
        panel.add(addressField);

        int result = JOptionPane.showConfirmDialog(
            this,
            panel,
            "连接 Wi-Fi 设备",
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE
        );
        if (result != JOptionPane.OK_OPTION) {
            return;
        }

        String address = addressField.getText();
        statusLabel.setText("正在连接设备...");
        refreshExecutor.execute(() -> {
            AndroidDeviceService.CommandActionResult actionResult = deviceService.connectToDevice(address);
            SwingUtilities.invokeLater(() -> {
                statusLabel.setText(actionResult.message());
                if (!actionResult.success()) {
                    JOptionPane.showMessageDialog(this, actionResult.message(), "连接失败", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                queueRefresh("连接成功，正在刷新设备列表...");
            });
        });
    }

    private void showEditDialog(DeviceInfo device) {
        JPanel panel = new JPanel(new GridLayout(3, 2, 8, 8));
        JTextField displayNameField = new JTextField(device.getDisplayName(), 18);
        JTextField modelField = new JTextField(device.getName(), 18);
        JTextField ipField = new JTextField("-".equals(device.getIpAddress()) ? "" : device.getIpAddress(), 18);
        modelField.setEditable(false);

        panel.add(new JLabel("显示名称"));
        panel.add(displayNameField);
        panel.add(new JLabel("设备型号"));
        panel.add(modelField);
        panel.add(new JLabel("IP 地址"));
        panel.add(ipField);

        int result = JOptionPane.showConfirmDialog(
            this,
            panel,
            "修改设备信息",
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE
        );
        if (result != JOptionPane.OK_OPTION) {
            return;
        }

        statusLabel.setText("正在保存设备信息...");
        refreshExecutor.execute(() -> {
            try {
                DeviceInfo updated = deviceService.updateEditableFields(
                    device,
                    displayNameField.getText(),
                    ipField.getText()
                );
                SwingUtilities.invokeLater(() -> {
                    updateDeviceInMemory(updated);
                    applyFiltersAndSort();
                    statusLabel.setText("设备信息已更新");
                });
            } catch (IllegalArgumentException exception) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText(exception.getMessage());
                    JOptionPane.showMessageDialog(this, exception.getMessage(), "保存失败", JOptionPane.ERROR_MESSAGE);
                });
            }
        });
    }

    private void showEnvironmentDialog() {
        EnvironmentDialog dialog = new EnvironmentDialog();
        dialog.setVisible(true);
    }

    private void replaceAllDevices(List<DeviceInfo> devices) {
        allDevices.clear();
        allDevices.addAll(devices);
        applyFiltersAndSort();
    }

    private void updateDeviceInMemory(DeviceInfo updated) {
        for (int i = 0; i < allDevices.size(); i++) {
            DeviceInfo device = allDevices.get(i);
            if (device.getDeviceId().equals(updated.getDeviceId())) {
                allDevices.set(i, device.withRemarkName(updated.getRemarkName()).withIpAddress(updated.getIpAddress()));
            }
        }
    }

    private void applyFiltersAndSort() {
        String keyword = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        SortOption selectedSort = (SortOption) sortCombo.getSelectedItem();
        Comparator<DeviceInfo> comparator = selectedSort == null ? SortOption.DEFAULT.comparator() : selectedSort.comparator();
        List<DeviceInfo> filtered = allDevices.stream()
            .filter(device -> matchesKeyword(device, keyword))
            .sorted(comparator)
            .toList();
        tableModel.setDevices(filtered);
    }

    private void restartDeviceTracker() {
        deviceTracker.stop();
        deviceTracker.start();
    }

    private boolean matchesKeyword(DeviceInfo device, String keyword) {
        if (keyword.isBlank()) {
            return true;
        }
        return containsIgnoreCase(device.getDisplayName(), keyword)
            || containsIgnoreCase(device.getName(), keyword)
            || containsIgnoreCase(device.getRemarkName(), keyword)
            || containsIgnoreCase(device.getIpAddress(), keyword)
            || containsIgnoreCase(device.getSerial(), keyword);
    }

    private boolean containsIgnoreCase(String source, String keyword) {
        return source != null && source.toLowerCase(Locale.ROOT).contains(keyword);
    }

    private String summarize(String message) {
        if (message == null || message.isBlank()) {
            return "未知错误";
        }
        String oneLine = message.replace('\n', ' ').replace('\r', ' ').trim();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 120) + "...";
    }

    private int statusRank(DeviceInfo device) {
        return switch (device.getStatus()) {
            case "ONLINE" -> 0;
            case "UNAUTHORIZED" -> 1;
            case "OFFLINE" -> 2;
            case "DISCONNECTED" -> 3;
            default -> 4;
        };
    }

    private String sortableIp(DeviceInfo device) {
        return "-".equals(device.getIpAddress()) ? "999.999.999.999" : device.getIpAddress();
    }

    private enum SortOption {
        DEFAULT("默认排序") {
            @Override
            Comparator<DeviceInfo> comparator() {
                return Comparator.comparingInt((DeviceInfo device) -> statusRankStatic(device))
                    .thenComparingInt(device -> device.hasRemarkName() ? 0 : 1)
                    .thenComparing(DeviceInfo::getDisplayName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(DeviceInfo::getIpAddress, String.CASE_INSENSITIVE_ORDER);
            }
        },
        NAME("按名称") {
            @Override
            Comparator<DeviceInfo> comparator() {
                return Comparator.comparing(DeviceInfo::getDisplayName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparingInt(DeviceManagerFrame::statusRankStatic);
            }
        },
        IP("按 IP") {
            @Override
            Comparator<DeviceInfo> comparator() {
                return Comparator.comparing(DeviceManagerFrame::sortableIpStatic, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(DeviceInfo::getDisplayName, String.CASE_INSENSITIVE_ORDER);
            }
        };

        private final String label;

        SortOption(String label) {
            this.label = label;
        }

        abstract Comparator<DeviceInfo> comparator();

        @Override
        public String toString() {
            return label;
        }
    }

    private static int statusRankStatic(DeviceInfo device) {
        return switch (device.getStatus()) {
            case "ONLINE" -> 0;
            case "UNAUTHORIZED" -> 1;
            case "OFFLINE" -> 2;
            case "DISCONNECTED" -> 3;
            default -> 4;
        };
    }

    private static String sortableIpStatic(DeviceInfo device) {
        return "-".equals(device.getIpAddress()) ? "999.999.999.999" : device.getIpAddress();
    }

    private JPanel createActionPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 2));
        panel.setOpaque(true);
        return panel;
    }

    private JButton createCompactButton(String text) {
        JButton button = new JButton(text);
        button.setMargin(new Insets(2, 6, 2, 6));
        return button;
    }

    private void configureActionPanel(JPanel panel, DeviceInfo device, boolean clickable) {
        panel.removeAll();

        JButton openButton = new JButton("打开");
        JButton editButton = new JButton("修改");
        JButton connectionButton = new JButton(connectionButtonLabel(device));
        connectionButton.setEnabled(connectionButtonEnabled(device));

        if (clickable) {
            openButton.addActionListener(event -> openDevice(device));
            editButton.addActionListener(event -> showEditDialog(device));
            connectionButton.addActionListener(event -> handleConnectionAction(device));
        }

        panel.add(openButton);
        panel.add(editButton);
        panel.add(connectionButton);
    }

    private boolean connectionButtonEnabled(DeviceInfo device) {
        return device.shouldShowConnectAction() || device.canDisconnect();
    }

    private String connectionButtonLabel(DeviceInfo device) {
        return device.shouldShowConnectAction() ? "连接" : "断开";
    }

    private void handleConnectionAction(DeviceInfo device) {
        if (device.shouldShowConnectAction()) {
            connectDevice(device);
            return;
        }
        disconnectDevice(device);
    }

    @Override
    public void dispose() {
        deviceTracker.stop();
        refreshExecutor.shutdownNow();
        super.dispose();
    }

    private void initLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignoredAgain) {
            }
        }
    }

    private void loadWindowIcon() {
        try {
            Image image = ImageIO.read(DeviceManagerFrame.class.getResource("/icons/app-icon.png"));
            if (image != null) {
                setIconImage(image);
                if (Taskbar.isTaskbarSupported()) {
                    Taskbar taskbar = Taskbar.getTaskbar();
                    if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
                        taskbar.setIconImage(image);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private final class ActionRenderer implements TableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(
            JTable table,
            Object value,
            boolean isSelected,
            boolean hasFocus,
            int row,
            int column
        ) {
            JPanel panel = createActionPanel();
            DeviceInfo device = tableModel.getDeviceAt(row);
            configureActionPanel(panel, device, false);
            return panel;
        }
    }

    private final class ActionEditor extends AbstractCellEditor implements TableCellEditor {
        private final JTable table;
        private final JPanel panel = createActionPanel();
        private int currentRow = -1;

        private ActionEditor(JTable table) {
            this.table = table;
        }

        @Override
        public Object getCellEditorValue() {
            return "操作";
        }

        @Override
        public Component getTableCellEditorComponent(
            JTable table,
            Object value,
            boolean isSelected,
            int row,
            int column
        ) {
            currentRow = row;
            DeviceInfo device = tableModel.getDeviceAt(currentRow);
            configureActionPanel(panel, device, true);
            for (Component component : panel.getComponents()) {
                if (component instanceof JButton button) {
                    button.addActionListener(event -> fireEditingStopped());
                }
            }
            return panel;
        }
    }

    private final class EnvironmentDialog extends JDialog {
        private final JLabel adbStatusLabel = new JLabel();
        private final JLabel adbPathLabel = new JLabel();
        private final JButton adbActionButton = new JButton();
        private final JButton adbRefreshButton = new JButton("重新检测");
        private final JLabel scrcpyStatusLabel = new JLabel();
        private final JLabel scrcpyPathLabel = new JLabel();
        private final JButton scrcpyActionButton = new JButton();
        private final JButton scrcpyRefreshButton = new JButton("重新检测");

        private EnvironmentDialog() {
            super(DeviceManagerFrame.this, "环境配置", true);
            initEnvironmentUi();
            refreshStatuses();
        }

        private void initEnvironmentUi() {
            setSize(720, 260);
            setLocationRelativeTo(DeviceManagerFrame.this);
            setLayout(new BorderLayout(12, 12));

            JPanel content = new JPanel(new GridLayout(2, 1, 0, 12));
            content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            content.add(createToolPanel(ToolType.ADB, adbStatusLabel, adbPathLabel, adbActionButton, adbRefreshButton));
            content.add(createToolPanel(ToolType.SCRCPY, scrcpyStatusLabel, scrcpyPathLabel, scrcpyActionButton, scrcpyRefreshButton));

            add(content, BorderLayout.CENTER);
        }

        private JPanel createToolPanel(
            ToolType toolType,
            JLabel statusLabel,
            JLabel pathLabel,
            JButton actionButton,
            JButton refreshButton
        ) {
            JPanel panel = new JPanel(new BorderLayout(8, 8));
            panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder(toolType.displayName()),
                BorderFactory.createEmptyBorder(8, 8, 8, 8)
            ));

            JPanel infoPanel = new JPanel(new GridLayout(2, 1, 0, 6));
            infoPanel.add(statusLabel);
            infoPanel.add(pathLabel);

            JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            actionPanel.add(actionButton);
            actionPanel.add(refreshButton);

            actionButton.addActionListener(event -> handlePrimaryAction(toolType));
            refreshButton.addActionListener(event -> refreshStatuses());

            panel.add(infoPanel, BorderLayout.CENTER);
            panel.add(actionPanel, BorderLayout.EAST);
            return panel;
        }

        private void refreshStatuses() {
            updateStatusRow(environmentService.inspect(ToolType.ADB), adbStatusLabel, adbPathLabel, adbActionButton);
            updateStatusRow(environmentService.inspect(ToolType.SCRCPY), scrcpyStatusLabel, scrcpyPathLabel, scrcpyActionButton);
        }

        private void updateStatusRow(ToolStatus status, JLabel statusLabel, JLabel pathLabel, JButton actionButton) {
            statusLabel.setText("状态: " + status.statusText());
            pathLabel.setText("路径: " + (status.path().isBlank() ? "-" : status.path()));

            if (status.detectedOnly()) {
                actionButton.setText("使用当前路径");
                actionButton.setEnabled(true);
            } else if (status.available()) {
                actionButton.setText("重新下载");
                actionButton.setEnabled(true);
            } else {
                actionButton.setText("下载并配置");
                actionButton.setEnabled(true);
            }
        }

        private void handlePrimaryAction(ToolType toolType) {
            ToolStatus status = environmentService.inspect(toolType);
            if (status.detectedOnly()) {
                environmentService.saveConfiguredPath(toolType, java.nio.file.Path.of(status.path()));
                refreshStatuses();
                statusLabel.setText(toolType.displayName() + " 已保存当前路径。");
                if (toolType == ToolType.ADB) {
                    restartDeviceTracker();
                    queueRefresh("已保存 ADB 路径，正在刷新设备...");
                }
                return;
            }
            downloadAndConfigure(toolType);
        }

        private void downloadAndConfigure(ToolType toolType) {
            statusLabel.setText("正在下载并配置 " + toolType.displayName() + "...");
            setButtonsEnabled(false);
            refreshExecutor.execute(() -> {
                DownloadResult result = environmentService.downloadAndConfigure(toolType);
                SwingUtilities.invokeLater(() -> {
                    setButtonsEnabled(true);
                    refreshStatuses();
                    statusLabel.setText(result.message());
                    if (!result.success()) {
                        JOptionPane.showMessageDialog(
                            DeviceManagerFrame.this,
                            result.message(),
                            toolType.displayName() + " 配置失败",
                            JOptionPane.ERROR_MESSAGE
                        );
                        return;
                    }
                    if (toolType == ToolType.ADB) {
                        restartDeviceTracker();
                        queueRefresh("ADB 配置完成，正在刷新设备...");
                    }
                });
            });
        }

        private void setButtonsEnabled(boolean enabled) {
            adbActionButton.setEnabled(enabled);
            adbRefreshButton.setEnabled(enabled);
            scrcpyActionButton.setEnabled(enabled);
            scrcpyRefreshButton.setEnabled(enabled);
        }
    }

}
