# Device Manager

一个本地 Java Swing 桌面工具，用于自动发现 Android 设备、缓存历史设备，并通过 `scrcpy` 直接打开选中的设备。

## 功能

- 启动时执行一次 `adb devices -l` 查询当前设备
- 后台监听 `adb track-devices`，在设备连接变化时触发刷新
- 展示设备名称、IP 地址、连接状态
- 将已发现设备缓存到本地，下次启动可直接展示历史列表
- 点击表格中的“打开”按钮，通过 `scrcpy` 打开对应设备

## 环境要求

- JDK 17+
- `adb` 已加入 PATH
- `scrcpy` 已加入 PATH

## 环境配置

应用提供“环境 -> 环境配置”菜单，可检测并显示以下依赖：

- `adb`
- `scrcpy`

如果本机未配置，应用支持在 macOS 下通过“下载并配置”自动完成安装与路径配置。配置文件会写入：

```bash
~/.devicemanager/environment.properties
```

## 依赖资源

自动配置功能当前使用以下官方资源：

- Android SDK Platform-Tools 官方说明：https://developer.android.com/tools/releases/platform-tools
- Android SDK Platform-Tools macOS 下载直链：https://dl.google.com/android/repository/platform-tools-latest-darwin.zip
- scrcpy 官方发布页：https://github.com/Genymobile/scrcpy/releases
- scrcpy latest release API：https://api.github.com/repos/Genymobile/scrcpy/releases/latest

## 启动

```bash
./scripts/run.sh
```

## 编译

```bash
./scripts/compile.sh
```

## 缓存位置

设备缓存会写入：

```bash
~/.devicemanager/devices.properties
```
