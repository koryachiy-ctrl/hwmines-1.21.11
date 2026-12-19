package com.hwmines;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class MineConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("hwmines.json");

    public boolean hudEnabled = true;
    public boolean onlyMines = true;
    public String serverFilter = "ALL";
    public String apiUrl = "https://api.holyworld.me/v1/events";
    public int pollIntervalSeconds = 20;
    public int hudX = 8;
    public int hudY = 8;
    public int maxRows = 10;

    public static MineConfig load() {
        if (Files.exists(CONFIG_PATH)) {
            try {
                String json = Files.readString(CONFIG_PATH, StandardCharsets.UTF_8);
                MineConfig cfg = GSON.fromJson(json, MineConfig.class);
                if (cfg != null) {
                    cfg.normalize();
                    return cfg;
                }
            } catch (Exception ignored) {
                // Fall back to defaults if config file is corrupted.
            }
        }
        MineConfig defaults = new MineConfig();
        defaults.save();
        return defaults;
    }

    public void normalize() {
        if (pollIntervalSeconds < 5) pollIntervalSeconds = 5;
        if (maxRows < 1) maxRows = 1;
        if (maxRows > 30) maxRows = 30;
        if (serverFilter == null || serverFilter.isBlank()) serverFilter = "ALL";
        if (apiUrl == null || apiUrl.isBlank()) apiUrl = "https://api.holyworld.me/v1/events";
    }

    public void save() {
        try {
            normalize();
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }
}
