package com.qinwei.devicemanager.service;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class CommandRunner {
    private final EnvironmentService environmentService = new EnvironmentService();

    public CommandResult run(List<String> command, Duration timeout) throws IOException, InterruptedException {
        Process process = buildProcess(command).start();
        boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("Command timed out: " + String.join(" ", command));
        }
        String stdout = read(process.getInputStream());
        String stderr = read(process.getErrorStream());
        return new CommandResult(process.exitValue(), stdout, stderr);
    }

    public Process start(List<String> command) throws IOException {
        ProcessBuilder builder = buildProcess(command);
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        return builder.start();
    }

    public Process startTracked(List<String> command) throws IOException {
        return buildProcess(command).start();
    }

    public void startDetached(List<String> command) throws IOException {
        start(command);
    }

    private ProcessBuilder buildProcess(List<String> command) {
        List<String> resolvedCommand = new ArrayList<>(command);
        if (!resolvedCommand.isEmpty()) {
            resolvedCommand.set(0, resolveExecutable(resolvedCommand.get(0)));
        }

        ProcessBuilder builder = new ProcessBuilder(resolvedCommand);
        builder.environment().put("PATH", buildRuntimePath());
        return builder;
    }

    private String resolveExecutable(String executable) {
        if (executable == null || executable.isBlank()) {
            return executable;
        }
        if (executable.contains(File.separator)) {
            return executable;
        }

        String configured = environmentService.resolveExecutable(executable);
        if (configured != null && !configured.isBlank()) {
            return configured;
        }

        for (String directory : candidateSearchPaths(executable)) {
            File file = new File(directory, executable);
            if (file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }
        return executable;
    }

    private List<String> candidateSearchPaths(String executable) {
        List<String> paths = new ArrayList<>();
        String runtimePath = buildRuntimePath();
        for (String entry : runtimePath.split(File.pathSeparator)) {
            if (!entry.isBlank() && !paths.contains(entry)) {
                paths.add(entry);
            }
        }

        if ("adb".equals(executable)) {
            addIfPresent(paths, sdkPlatformTools(System.getenv("ANDROID_HOME")));
            addIfPresent(paths, sdkPlatformTools(System.getenv("ANDROID_SDK_ROOT")));
        }
        return paths;
    }

    private String buildRuntimePath() {
        List<String> paths = new ArrayList<>();
        addPathEntries(paths, System.getenv("PATH"));
        addPathEntries(paths, "/usr/local/bin:/opt/homebrew/bin:/usr/bin:/bin:/usr/sbin:/sbin");
        for (String configuredDirectory : environmentService.configuredDirectories()) {
            addIfPresent(paths, configuredDirectory);
        }
        addIfPresent(paths, sdkPlatformTools(System.getenv("ANDROID_HOME")));
        addIfPresent(paths, sdkPlatformTools(System.getenv("ANDROID_SDK_ROOT")));
        return String.join(File.pathSeparator, paths);
    }

    private void addPathEntries(List<String> paths, String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return;
        }
        for (String entry : rawPath.split(File.pathSeparator)) {
            addIfPresent(paths, entry);
        }
    }

    private void addIfPresent(List<String> paths, String entry) {
        if (entry == null || entry.isBlank() || paths.contains(entry)) {
            return;
        }
        paths.add(entry);
    }

    private String sdkPlatformTools(String sdkHome) {
        if (sdkHome == null || sdkHome.isBlank()) {
            return null;
        }
        return new File(sdkHome, "platform-tools").getAbsolutePath();
    }

    private String read(InputStream stream) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line).append(System.lineSeparator());
            }
            return builder.toString().trim();
        }
    }

    public record CommandResult(int exitCode, String stdout, String stderr) {
    }
}
