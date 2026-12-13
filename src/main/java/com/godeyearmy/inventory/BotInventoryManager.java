package com.godeyearmy.inventory;

import com.godeyearmy.Godeyearmy;
import com.godeyearmy.config.ArmyConfig;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.Map;

/**
 * Persists custom 41-slot bot loadouts per {@link ArmyConfig.BotClass} in
 * {@code config/godeyearmy-inventories.json} using Minecraft's registry-aware {@link ItemStack#OPTIONAL_CODEC}.
 */
public class BotInventoryManager {
    public static final int MAIN_SLOTS = 36;
    public static final int HELMET_SLOT = 36;
    public static final int CHEST_SLOT = 37;
    public static final int LEGS_SLOT = 38;
    public static final int BOOTS_SLOT = 39;
    public static final int OFFHAND_SLOT = 40;
    public static final int TOTAL_SLOTS = 41;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path INVENTORIES_PATH = FabricLoader.getInstance().getConfigDir().resolve("godeyearmy-inventories.json");

    private static final Map<ArmyConfig.BotClass, ItemStack[]> CUSTOM_LAYOUTS = new EnumMap<>(ArmyConfig.BotClass.class);
    private static boolean loaded = false;

    public static synchronized void ensureLoaded(HolderLookup.Provider registries) {
        if (!loaded) {
            load(registries);
        }
    }

    public static synchronized void load(HolderLookup.Provider registries) {
        CUSTOM_LAYOUTS.clear();
        loaded = true;

        if (!Files.exists(INVENTORIES_PATH)) {
            return;
        }

        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);

        try (Reader reader = Files.newBufferedReader(INVENTORIES_PATH, StandardCharsets.UTF_8)) {
            JsonElement rootElement = JsonParser.parseReader(reader);
            if (rootElement == null || !rootElement.isJsonObject()) {
                Godeyearmy.LOGGER.warn("Ignoring malformed {} (root is not a JSON object).", INVENTORIES_PATH.getFileName());
                return;
            }

            JsonObject root = rootElement.getAsJsonObject();
            for (ArmyConfig.BotClass botClass : ArmyConfig.BotClass.values()) {
                JsonElement classElement = root.get(botClass.name());
                if (classElement == null || !classElement.isJsonObject()) {
                    continue;
                }
                JsonObject classObj = classElement.getAsJsonObject();
                JsonElement slotsElement = classObj.get("slots");
                if (slotsElement == null || !slotsElement.isJsonArray()) {
                    Godeyearmy.LOGGER.warn("Skipping invalid inventory layout for class {}: missing 'slots' array.", botClass);
                    continue;
                }

                JsonArray slotsArray = slotsElement.getAsJsonArray();
                ItemStack[] decoded = createEmptyLayout();
                int count = Math.min(TOTAL_SLOTS, slotsArray.size());
                for (int i = 0; i < count; i++) {
                    JsonElement slotElem = slotsArray.get(i);
                    if (slotElem == null || slotElem.isJsonNull()) {
                        continue;
                    }
                    final int slotIndex = i;
                    DataResult<ItemStack> parsed = ItemStack.OPTIONAL_CODEC.parse(ops, slotElem);
                    decoded[i] = parsed.resultOrPartial(err ->
                            Godeyearmy.LOGGER.warn("Failed to decode slot {} for {} loadout: {}", slotIndex, botClass, err))
                            .orElse(ItemStack.EMPTY);
                }
                CUSTOM_LAYOUTS.put(botClass, decoded);
            }
        } catch (Exception e) {
            Godeyearmy.LOGGER.error("Failed to load custom bot inventories from {}; falling back to defaults.", INVENTORIES_PATH, e);
        }
    }

    public static synchronized boolean hasCustomLayout(HolderLookup.Provider registries, ArmyConfig.BotClass botClass) {
        ensureLoaded(registries);
        return CUSTOM_LAYOUTS.containsKey(botClass);
    }

    /**
     * Returns a defensive copy of the saved 41-slot layout for {@code botClass}, or {@code null} if none is saved.
     */
    public static synchronized ItemStack[] getCustomLayout(HolderLookup.Provider registries, ArmyConfig.BotClass botClass) {
        ensureLoaded(registries);
        ItemStack[] stored = CUSTOM_LAYOUTS.get(botClass);
        return stored != null ? copyLayout(stored) : null;
    }

    public static synchronized void saveCustomLayout(HolderLookup.Provider registries, ArmyConfig.BotClass botClass, ItemStack[] layout) {
        ensureLoaded(registries);
        ItemStack[] copy = createEmptyLayout();
        if (layout != null) {
            for (int i = 0; i < Math.min(TOTAL_SLOTS, layout.length); i++) {
                copy[i] = layout[i] == null ? ItemStack.EMPTY : layout[i].copy();
            }
        }
        CUSTOM_LAYOUTS.put(botClass, copy);
        writeAll(registries);
    }

    private static void writeAll(HolderLookup.Provider registries) {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        JsonObject root = new JsonObject();

        for (Map.Entry<ArmyConfig.BotClass, ItemStack[]> entry : CUSTOM_LAYOUTS.entrySet()) {
            JsonObject classObj = new JsonObject();
            JsonArray slotsArray = new JsonArray();
            ItemStack[] layout = entry.getValue();

            for (int i = 0; i < TOTAL_SLOTS; i++) {
                final int slotIndex = i;
                ItemStack stack = (layout != null && i < layout.length && layout[i] != null) ? layout[i] : ItemStack.EMPTY;
                DataResult<JsonElement> encoded = ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack);
                JsonElement element = encoded.resultOrPartial(err ->
                        Godeyearmy.LOGGER.warn("Failed to encode slot {} for {} loadout: {}", slotIndex, entry.getKey(), err))
                        .orElseGet(JsonObject::new);
                slotsArray.add(element);
            }

            classObj.add("slots", slotsArray);
            root.add(entry.getKey().name(), classObj);
        }

        try {
            Path parent = INVENTORIES_PATH.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tempPath = INVENTORIES_PATH.resolveSibling(INVENTORIES_PATH.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tempPath, StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
            }
            try {
                Files.move(tempPath, INVENTORIES_PATH, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempPath, INVENTORIES_PATH, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            Godeyearmy.LOGGER.error("Failed to save custom bot inventories to {}", INVENTORIES_PATH, e);
        }
    }

    public static ItemStack[] createEmptyLayout() {
        ItemStack[] arr = new ItemStack[TOTAL_SLOTS];
        for (int i = 0; i < TOTAL_SLOTS; i++) {
            arr[i] = ItemStack.EMPTY;
        }
        return arr;
    }

    public static ItemStack[] copyLayout(ItemStack[] source) {
        ItemStack[] copy = createEmptyLayout();
        if (source != null) {
            for (int i = 0; i < Math.min(TOTAL_SLOTS, source.length); i++) {
                copy[i] = source[i] == null ? ItemStack.EMPTY : source[i].copy();
            }
        }
        return copy;
    }
}
