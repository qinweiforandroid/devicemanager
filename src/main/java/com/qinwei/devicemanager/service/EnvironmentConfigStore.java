package com.qinwei.devicemanager.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class EnvironmentConfigStore {
    private final Path configFile;

    public EnvironmentConfigStore(Path configFile) {
        this.configFile = configFile;
    }

    public synchronized String get(String key) {
        return load().getProperty(key, "").trim();
    }

    public synchronized void put(String key, String value) {
        Properties properties = load();
        if (value == null || value.isBlank()) {
            properties.remove(key);
        } else {
            properties.setProperty(key, value.trim());
        }
        save(properties);
    }

    private Properties load() {
        Properties properties = new Properties();
        if (!Files.exists(configFile)) {
            return properties;
        }

        try (InputStream input = Files.newInputStream(configFile)) {
            properties.load(input);
        } catch (IOException ignored) {
        }
        return properties;
    }

    private void save(Properties properties) {
        try {
            Files.createDirectories(configFile.getParent());
        } catch (IOException ignored) {
            return;
        }

        try (OutputStream output = Files.newOutputStream(configFile)) {
            properties.store(output, "Device Manager Environment");
        } catch (IOException ignored) {
        }
    }
}
