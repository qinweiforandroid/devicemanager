package com.qinwei.devicemanager.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class EnvironmentService {
    private static final String ADB_DOWNLOAD_URL = "https://dl.google.com/android/repository/platform-tools-latest-darwin.zip";
    private static final String SCRCPY_LATEST_API = "https://api.github.com/repos/Genymobile/scrcpy/releases/latest";
    private static final Duration NETWORK_TIMEOUT = Duration.ofMinutes(5);
    private static final String USER_AGENT = "DeviceManager/0.5.0";

    private final EnvironmentConfigStore configStore;
    private final HttpClient httpClient;

    public EnvironmentService() {
        this(new EnvironmentConfigStore(configPath()), HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(30))
            .build());
    }

    EnvironmentService(EnvironmentConfigStore configStore, HttpClient httpClient) {
        this.configStore = configStore;
        this.httpClient = httpClient;
    }

    public Map<ToolType, ToolStatus> inspectAll() {
        Map<ToolType, ToolStatus> statuses = new EnumMap<>(ToolType.class);
        for (ToolType toolType : ToolType.values()) {
            statuses.put(toolType, inspect(toolType));
        }
        return statuses;
    }

    public ToolStatus inspect(ToolType toolType) {
        Path configuredPath = configuredPath(toolType);
        if (configuredPath != null && isExecutable(configuredPath)) {
            return new ToolStatus(toolType, true, true, configuredPath.toString(), "已配置", false);
        }

        Path detectedPath = detect(toolType);
        if (detectedPath != null) {
            return new ToolStatus(toolType, true, false, detectedPath.toString(), "已自动检测", true);
        }

        return new ToolStatus(toolType, false, false, "", "未配置", false);
    }

    public String resolveExecutable(String executable) {
        ToolType toolType = ToolType.fromExecutable(executable);
        if (toolType == null) {
            return null;
        }

        ToolStatus status = inspect(toolType);
        return status.available() ? status.path() : null;
    }

    public List<String> configuredDirectories() {
        List<String> directories = new ArrayList<>();
        for (ToolType toolType : ToolType.values()) {
            Path configuredPath = configuredPath(toolType);
            if (configuredPath != null && configuredPath.getParent() != null) {
                String directory = configuredPath.getParent().toString();
                if (!directories.contains(directory)) {
                    directories.add(directory);
                }
            }
        }
        return directories;
    }

    public void saveConfiguredPath(ToolType toolType, Path path) {
        configStore.put(toolType.configKey(), path == null ? "" : path.toAbsolutePath().toString());
    }

    public DownloadResult downloadAndConfigure(ToolType toolType) {
        if (!isMac()) {
            return new DownloadResult(false, "当前仅实现了 macOS 自动下载与配置。", "");
        }

        try {
            return switch (toolType) {
                case ADB -> downloadAdb();
                case SCRCPY -> downloadScrcpy();
            };
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return new DownloadResult(false, toolType.displayName() + " 下载失败: " + exception.getMessage(), "");
        }
    }

    private DownloadResult downloadAdb() throws IOException, InterruptedException {
        Path downloadsDir = baseDir().resolve("downloads");
        Path toolsDir = baseDir().resolve("tools");
        Path archive = downloadsDir.resolve("platform-tools-latest-darwin.zip");
        downloadToFile(URI.create(ADB_DOWNLOAD_URL), archive);

        Path targetRoot = toolsDir;
        deleteDirectory(targetRoot.resolve("platform-tools"));
        unzip(archive, targetRoot);

        Path adbPath = targetRoot.resolve("platform-tools").resolve("adb");
        if (!isExecutable(adbPath)) {
            throw new IOException("解压后未找到 adb 可执行文件。");
        }

        saveConfiguredPath(ToolType.ADB, adbPath);
        return new DownloadResult(true, "ADB 下载并配置完成。", adbPath.toString());
    }

    private DownloadResult downloadScrcpy() throws IOException, InterruptedException {
        Path downloadsDir = baseDir().resolve("downloads");
        Path toolsDir = baseDir().resolve("tools").resolve("scrcpy");
        String archMarker = isAppleSilicon() ? "scrcpy-macos-aarch64-" : "scrcpy-macos-x86_64-";
        String assetUrl = resolveLatestScrcpyAssetUrl(archMarker);
        String fileName = assetUrl.substring(assetUrl.lastIndexOf('/') + 1);
        Path archive = downloadsDir.resolve(fileName);

        downloadToFile(URI.create(assetUrl), archive);
        Files.createDirectories(toolsDir);
        clearChildren(toolsDir);
        untarGz(archive, toolsDir);

        Path executable = findScrcpyExecutable(toolsDir);
        if (!isExecutable(executable)) {
            throw new IOException("解压后未找到 scrcpy 可执行文件。");
        }

        saveConfiguredPath(ToolType.SCRCPY, executable);
        return new DownloadResult(true, "scrcpy 下载并配置完成。", executable.toString());
    }

    private String resolveLatestScrcpyAssetUrl(String archMarker) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(SCRCPY_LATEST_API))
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .timeout(NETWORK_TIMEOUT)
            .GET()
            .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() >= 400) {
            throw new IOException("无法获取 scrcpy 最新版本信息，HTTP " + response.statusCode());
        }

        Matcher matcher = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"").matcher(response.body());
        while (matcher.find()) {
            String candidate = matcher.group(1);
            if (candidate.contains(archMarker) && candidate.endsWith(".tar.gz")) {
                return candidate;
            }
        }
        throw new IOException("未找到适用于当前架构的 scrcpy 安装包。");
    }

    private void downloadToFile(URI uri, Path targetFile) throws IOException, InterruptedException {
        Files.createDirectories(targetFile.getParent());
        Path tempFile = targetFile.resolveSibling(targetFile.getFileName() + ".part");

        HttpRequest request = HttpRequest.newBuilder(uri)
            .header("User-Agent", USER_AGENT)
            .timeout(NETWORK_TIMEOUT)
            .GET()
            .build();
        HttpResponse<Path> response = httpClient.send(request, HttpResponse.BodyHandlers.ofFile(tempFile));
        if (response.statusCode() >= 400) {
            throw new IOException("下载失败，HTTP " + response.statusCode() + ": " + uri);
        }

        Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
    }

    private void unzip(Path archive, Path targetDirectory) throws IOException {
        Files.createDirectories(targetDirectory);
        try (InputStream input = Files.newInputStream(archive); ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                Path targetPath = safeResolve(targetDirectory, entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(targetPath);
                } else {
                    Files.createDirectories(targetPath.getParent());
                    try (OutputStream output = Files.newOutputStream(targetPath)) {
                        zip.transferTo(output);
                    }
                    if (targetPath.getFileName().toString().equals("adb")) {
                        setExecutable(targetPath);
                    }
                }
                zip.closeEntry();
            }
        }
    }

    private void untarGz(Path archive, Path targetDirectory) throws IOException {
        Files.createDirectories(targetDirectory);
        try (InputStream input = Files.newInputStream(archive);
             GZIPInputStream gzip = new GZIPInputStream(input)) {
            byte[] header = new byte[512];
            while (readFully(gzip, header) == header.length) {
                if (isZeroBlock(header)) {
                    break;
                }

                String name = readString(header, 0, 100);
                String prefix = readString(header, 345, 155);
                if (!prefix.isBlank()) {
                    name = prefix + "/" + name;
                }
                long size = parseOctal(header, 124, 12);
                long mode = parseOctal(header, 100, 8);
                char typeFlag = (char) header[156];
                Path targetPath = safeResolve(targetDirectory, name);

                if (typeFlag == '5') {
                    Files.createDirectories(targetPath);
                } else if (typeFlag == '0' || typeFlag == '\0') {
                    Files.createDirectories(targetPath.getParent());
                    try (OutputStream output = Files.newOutputStream(targetPath)) {
                        copyExact(gzip, output, size);
                    }
                    applyMode(targetPath, mode);
                } else {
                    skipExact(gzip, size);
                }

                long padding = (512 - (size % 512)) % 512;
                skipExact(gzip, padding);
            }
        }
    }

    private Path findScrcpyExecutable(Path root) throws IOException {
        try (var stream = Files.walk(root)) {
            return stream
                .filter(path -> Files.isRegularFile(path))
                .filter(path -> path.getFileName().toString().equals("scrcpy"))
                .findFirst()
                .orElseThrow(() -> new IOException("未找到 scrcpy 文件。"));
        }
    }

    private Path detect(ToolType toolType) {
        for (String candidate : candidateSearchPaths(toolType)) {
            Path path = Path.of(candidate);
            if (isExecutable(path)) {
                return path.toAbsolutePath();
            }
        }
        return null;
    }

    private List<String> candidateSearchPaths(ToolType toolType) {
        List<String> candidates = new ArrayList<>();
        addCandidate(candidates, toolType.executableName());
        addCandidate(candidates, "/usr/local/bin/" + toolType.executableName());
        addCandidate(candidates, "/opt/homebrew/bin/" + toolType.executableName());
        addCandidate(candidates, "/usr/bin/" + toolType.executableName());

        if (toolType == ToolType.ADB) {
            addCandidate(candidates, sdkExecutable("ANDROID_HOME", "platform-tools/adb"));
            addCandidate(candidates, sdkExecutable("ANDROID_SDK_ROOT", "platform-tools/adb"));
        }

        return candidates;
    }

    private void addCandidate(List<String> candidates, String candidate) {
        if (candidate != null && !candidate.isBlank() && !candidates.contains(candidate)) {
            candidates.add(candidate);
        }
    }

    private String sdkExecutable(String sdkEnv, String relativePath) {
        String sdkHome = System.getenv(sdkEnv);
        if (sdkHome == null || sdkHome.isBlank()) {
            return null;
        }
        return Path.of(sdkHome, relativePath).toString();
    }

    private Path configuredPath(ToolType toolType) {
        String configured = configStore.get(toolType.configKey());
        if (configured.isBlank()) {
            return null;
        }
        return Path.of(configured);
    }

    private boolean isExecutable(Path path) {
        return path != null && Files.isRegularFile(path) && Files.isExecutable(path);
    }

    private void deleteDirectory(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (var stream = Files.walk(directory)) {
            stream.sorted((left, right) -> right.getNameCount() - left.getNameCount())
                .forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                });
        }
    }

    private void clearChildren(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (var stream = Files.list(directory)) {
            for (Path child : stream.toList()) {
                if (Files.isDirectory(child)) {
                    deleteDirectory(child);
                } else {
                    Files.deleteIfExists(child);
                }
            }
        }
    }

    private Path safeResolve(Path root, String child) throws IOException {
        Path resolved = root.resolve(child).normalize();
        if (!resolved.startsWith(root.normalize())) {
            throw new IOException("非法路径: " + child);
        }
        return resolved;
    }

    private int readFully(InputStream input, byte[] buffer) throws IOException {
        int offset = 0;
        while (offset < buffer.length) {
            int read = input.read(buffer, offset, buffer.length - offset);
            if (read < 0) {
                return offset;
            }
            offset += read;
        }
        return offset;
    }

    private boolean isZeroBlock(byte[] block) {
        for (byte value : block) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }

    private String readString(byte[] buffer, int offset, int length) {
        int end = offset;
        while (end < offset + length && buffer[end] != 0) {
            end++;
        }
        return new String(buffer, offset, end - offset, StandardCharsets.UTF_8).trim();
    }

    private long parseOctal(byte[] buffer, int offset, int length) {
        String value = readString(buffer, offset, length).replace("\u0000", "").trim();
        if (value.isEmpty()) {
            return 0L;
        }
        return Long.parseLong(value, 8);
    }

    private void copyExact(InputStream input, OutputStream output, long bytes) throws IOException {
        byte[] buffer = new byte[8192];
        long remaining = bytes;
        while (remaining > 0) {
            int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (read < 0) {
                throw new IOException("压缩包提前结束。");
            }
            output.write(buffer, 0, read);
            remaining -= read;
        }
    }

    private void skipExact(InputStream input, long bytes) throws IOException {
        long remaining = bytes;
        while (remaining > 0) {
            long skipped = input.skip(remaining);
            if (skipped <= 0) {
                if (input.read() < 0) {
                    throw new IOException("压缩包提前结束。");
                }
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    private void applyMode(Path path, long mode) {
        if ((mode & 0111) != 0) {
            setExecutable(path);
        }
    }

    private void setExecutable(Path path) {
        try {
            Set<PosixFilePermission> permissions = EnumSet.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ,
                PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ,
                PosixFilePermission.OTHERS_EXECUTE
            );
            Files.setPosixFilePermissions(path, permissions);
        } catch (IOException | UnsupportedOperationException ignored) {
            path.toFile().setExecutable(true, false);
        }
    }

    private static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    private static boolean isAppleSilicon() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        return arch.contains("aarch64") || arch.contains("arm64");
    }

    private static Path baseDir() {
        return Path.of(System.getProperty("user.home"), ".devicemanager");
    }

    private static Path configPath() {
        return baseDir().resolve("environment.properties");
    }

    public enum ToolType {
        ADB("adb", "adbPath", "ADB"),
        SCRCPY("scrcpy", "scrcpyPath", "scrcpy");

        private final String executableName;
        private final String configKey;
        private final String displayName;

        ToolType(String executableName, String configKey, String displayName) {
            this.executableName = executableName;
            this.configKey = configKey;
            this.displayName = displayName;
        }

        public String executableName() {
            return executableName;
        }

        public String configKey() {
            return configKey;
        }

        public String displayName() {
            return displayName;
        }

        static ToolType fromExecutable(String executable) {
            for (ToolType toolType : values()) {
                if (toolType.executableName.equals(executable)) {
                    return toolType;
                }
            }
            return null;
        }
    }

    public record ToolStatus(
        ToolType toolType,
        boolean available,
        boolean configured,
        String path,
        String statusText,
        boolean detectedOnly
    ) {
    }

    public record DownloadResult(boolean success, String message, String configuredPath) {
    }
}
