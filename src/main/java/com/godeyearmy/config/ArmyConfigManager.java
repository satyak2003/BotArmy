package com.godeyearmy.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.godeyearmy.Godeyearmy;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

public class ArmyConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final File CONFIG_FILE = new File(FabricLoader.getInstance().getConfigDir().toFile(), "godeyearmy.json");
    private static ArmyConfig config = new ArmyConfig();

    public static void load() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                ArmyConfig loaded = GSON.fromJson(reader, ArmyConfig.class);
                if (loaded != null) {
                    if (loaded.customSettings == null) {
                        loaded.customSettings = new ArmyConfig.CustomDifficulty();
                    }
                    if (loaded.classSettings == null) {
                        loaded.classSettings = new ArmyConfig.ClassSettings();
                    }
                    config = loaded;
                }
            } catch (IOException e) {
                Godeyearmy.LOGGER.error("Failed to load Army config", e);
            }
        } else {
            save();
        }
    }

    public static void save() {
        if (config.classSettings.enableSingleClassMode || config.classSettings.enableCustomClasses) {
            config.currentDifficulty = ArmyConfig.Difficulty.CUSTOM;
        }
        try (FileWriter writer = new FileWriter(CONFIG_FILE)) {
            GSON.toJson(config, writer);
        } catch (IOException e) {
            Godeyearmy.LOGGER.error("Failed to save Army config", e);
        }
    }

    public static ArmyConfig getConfig() {
        return config;
    }
}
