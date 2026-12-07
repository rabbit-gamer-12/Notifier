package com.kodari.modupdatenotifier;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class Settings {
    private final Path path;
    public boolean automatic;
    public String curseKey = "";

    public Settings(Path path) {
        this.path = path;
        Properties properties = new Properties();
        if (Files.isRegularFile(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                properties.load(in);
                automatic = Boolean.parseBoolean(properties.getProperty("automatic", "false"));
                curseKey = properties.getProperty("curseforgeKey", "");
            } catch (IOException | IllegalArgumentException e) {
                System.err.println("Could not load update notifier settings: " + e.getMessage());
            }
        }
    }

    public void save() {
        Properties properties = new Properties();
        properties.setProperty("automatic", Boolean.toString(automatic));
        properties.setProperty("curseforgeKey", curseKey);
        try {
            Files.createDirectories(path.getParent());
            try (OutputStream out = Files.newOutputStream(path)) {
                properties.store(out, "Mod Update Notifier settings (CurseForge key is stored in plain text)");
            }
        } catch (IOException e) {
            System.err.println("Could not save update notifier settings: " + e.getMessage());
        }
    }
}