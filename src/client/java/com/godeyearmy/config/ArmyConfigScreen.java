package com.godeyearmy.config;

import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

public class ArmyConfigScreen {
    public static Screen create(Screen parent) {
        ArmyConfig config = ArmyConfigManager.getConfig();

        ConfigBuilder builder = ConfigBuilder.create()
                .setParentScreen(parent)
                .setTitle(Component.literal("Bot Army Configuration"));

        builder.setSavingRunnable(ArmyConfigManager::save);

        ConfigEntryBuilder entryBuilder = builder.entryBuilder();

        ConfigCategory general = builder.getOrCreateCategory(Component.literal("General"));
        
        var diffEntry = entryBuilder.startEnumSelector(Component.literal("Global Difficulty"), ArmyConfig.Difficulty.class, config.currentDifficulty)
                .setDefaultValue(ArmyConfig.Difficulty.MEDIUM)
                .setSaveConsumer(newValue -> config.currentDifficulty = newValue)
                .build();

        general.addEntry(new ModelRenderEntry(config, diffEntry::getValue, null, null, null, null, null));
        general.addEntry(diffEntry);

        ConfigCategory custom = builder.getOrCreateCategory(Component.literal("Custom Difficulty Settings"));

        var helmetEntry = entryBuilder.startSelector(Component.literal("Helmet Material"), new String[]{"diamond", "netherite", "iron", "gold", "leather", "chainmail"}, config.customSettings.helmetMaterial)
                .setDefaultValue("diamond")
                .setSaveConsumer(newValue -> config.customSettings.helmetMaterial = newValue)
                .build();

        var chestplateEntry = entryBuilder.startSelector(Component.literal("Chestplate Material"), new String[]{"diamond", "netherite", "iron", "gold", "leather", "chainmail"}, config.customSettings.chestplateMaterial)
                .setDefaultValue("diamond")
                .setSaveConsumer(newValue -> config.customSettings.chestplateMaterial = newValue)
                .build();

        var leggingsEntry = entryBuilder.startSelector(Component.literal("Leggings Material"), new String[]{"diamond", "netherite", "iron", "gold", "leather", "chainmail"}, config.customSettings.leggingsMaterial)
                .setDefaultValue("diamond")
                .setSaveConsumer(newValue -> config.customSettings.leggingsMaterial = newValue)
                .build();

        var bootsEntry = entryBuilder.startSelector(Component.literal("Boots Material"), new String[]{"diamond", "netherite", "iron", "gold", "leather", "chainmail"}, config.customSettings.bootsMaterial)
                .setDefaultValue("diamond")
                .setSaveConsumer(newValue -> config.customSettings.bootsMaterial = newValue)
                .build();

        var swordEntry = entryBuilder.startSelector(Component.literal("Sword Material"), new String[]{"diamond", "netherite", "iron", "gold", "wooden", "stone"}, config.customSettings.swordMaterial)
                .setDefaultValue("diamond")
                .setSaveConsumer(newValue -> config.customSettings.swordMaterial = newValue)
                .build();

        custom.addEntry(new ModelRenderEntry(config, () -> ArmyConfig.Difficulty.CUSTOM, helmetEntry::getValue, chestplateEntry::getValue, leggingsEntry::getValue, bootsEntry::getValue, swordEntry::getValue));
        
        custom.addEntry(helmetEntry);
        custom.addEntry(chestplateEntry);
        custom.addEntry(leggingsEntry);
        custom.addEntry(bootsEntry);
        custom.addEntry(swordEntry);

        custom.addEntry(entryBuilder.startBooleanToggle(Component.literal("Prot 4 Armor"), config.customSettings.prot4)
                .setDefaultValue(true)
                .setSaveConsumer(newValue -> config.customSettings.prot4 = newValue)
                .build());

        custom.addEntry(entryBuilder.startBooleanToggle(Component.literal("Unbreaking 3 Armor"), config.customSettings.unbreaking3)
                .setDefaultValue(true)
                .setSaveConsumer(newValue -> config.customSettings.unbreaking3 = newValue)
                .build());

        custom.addEntry(entryBuilder.startBooleanToggle(Component.literal("Sharpness 5 Sword"), config.customSettings.sharp5)
                .setDefaultValue(true)
                .setSaveConsumer(newValue -> config.customSettings.sharp5 = newValue)
                .build());

        custom.addEntry(entryBuilder.startBooleanToggle(Component.literal("Random Prot (Easy Mode)"), config.customSettings.randomProt)
                .setDefaultValue(false)
                .setSaveConsumer(newValue -> config.customSettings.randomProt = newValue)
                .build());

        ConfigCategory classes = builder.getOrCreateCategory(Component.literal("PvP Classes"));

        classes.addEntry(entryBuilder.startBooleanToggle(Component.literal("Enable Single Class Mode"), config.classSettings.enableSingleClassMode)
                .setDefaultValue(false)
                .setSaveConsumer(newValue -> config.classSettings.enableSingleClassMode = newValue)
                .build());

        classes.addEntry(entryBuilder.startEnumSelector(Component.literal("Single Class Type"), ArmyConfig.BotClass.class, config.classSettings.singleClassType)
                .setDefaultValue(ArmyConfig.BotClass.SWORD)
                .setSaveConsumer(newValue -> config.classSettings.singleClassType = newValue)
                .build());

        classes.addEntry(entryBuilder.startBooleanToggle(Component.literal("Enable Custom Class Counts"), config.classSettings.enableCustomClasses)
                .setDefaultValue(false)
                .setSaveConsumer(newValue -> config.classSettings.enableCustomClasses = newValue)
                .build());

        classes.addEntry(entryBuilder.startIntField(Component.literal("Classic Bots"), config.classSettings.classicCount)
                .setDefaultValue(0).setMin(0)
                .setSaveConsumer(newValue -> config.classSettings.classicCount = newValue).build());

        classes.addEntry(entryBuilder.startIntField(Component.literal("Sword Bots"), config.classSettings.swordCount)
                .setDefaultValue(0).setMin(0)
                .setSaveConsumer(newValue -> config.classSettings.swordCount = newValue).build());

        classes.addEntry(entryBuilder.startIntField(Component.literal("Axe Bots"), config.classSettings.axeCount)
                .setDefaultValue(0).setMin(0)
                .setSaveConsumer(newValue -> config.classSettings.axeCount = newValue).build());

        classes.addEntry(entryBuilder.startIntField(Component.literal("Crystal Bots"), config.classSettings.crystalCount)
                .setDefaultValue(0).setMin(0)
                .setSaveConsumer(newValue -> config.classSettings.crystalCount = newValue).build());

        classes.addEntry(entryBuilder.startIntField(Component.literal("Ground Mace Bots (Max 1)"), config.classSettings.groundMaceCount)
                .setDefaultValue(0).setMin(0).setMax(1)
                .setSaveConsumer(newValue -> config.classSettings.groundMaceCount = newValue).build());

        classes.addEntry(entryBuilder.startIntField(Component.literal("Elytra Mace Bots (Max 1)"), config.classSettings.elytraMaceCount)
                .setDefaultValue(0).setMin(0).setMax(1)
                .setSaveConsumer(newValue -> config.classSettings.elytraMaceCount = newValue).build());

        classes.addEntry(entryBuilder.startIntField(Component.literal("Minecart Bots (Max 1)"), config.classSettings.minecartCount)
                .setDefaultValue(0).setMin(0).setMax(1)
                .setSaveConsumer(newValue -> config.classSettings.minecartCount = newValue).build());

        ConfigCategory totems = builder.getOrCreateCategory(Component.literal("Totem Settings"));
        addTotemField(totems, entryBuilder, "Classic Bot Totems", config.classSettings.classicTotems, v -> config.classSettings.classicTotems = v);
        addTotemField(totems, entryBuilder, "Sword Bot Totems", config.classSettings.swordTotems, v -> config.classSettings.swordTotems = v);
        addTotemField(totems, entryBuilder, "Axe Bot Totems", config.classSettings.axeTotems, v -> config.classSettings.axeTotems = v);
        addTotemField(totems, entryBuilder, "Ground Mace Bot Totems", config.classSettings.groundMaceTotems, v -> config.classSettings.groundMaceTotems = v);
        addTotemField(totems, entryBuilder, "Elytra Mace Bot Totems", config.classSettings.elytraMaceTotems, v -> config.classSettings.elytraMaceTotems = v);
        addTotemField(totems, entryBuilder, "Crystal Bot Totems", config.classSettings.crystalTotems, v -> config.classSettings.crystalTotems = v);
        addTotemField(totems, entryBuilder, "Minecart Bot Totems", config.classSettings.minecartTotems, v -> config.classSettings.minecartTotems = v);

        ConfigCategory formation = builder.getOrCreateCategory(Component.literal("Formation"));
        
        formation.addEntry(entryBuilder.startEnumSelector(Component.literal("Default Assembly Pattern"), ArmyConfig.AssemblyPattern.class, config.defaultAssemblyPattern)
                .setDefaultValue(ArmyConfig.AssemblyPattern.SQUARE)
                .setSaveConsumer(newValue -> config.defaultAssemblyPattern = newValue)
                .setTooltip(
                    Component.literal("LINE: * * * * *"),
                    Component.literal("SQUARE: Hollow Box"),
                    Component.literal("FILLED_SQUARE: Solid Box"),
                    Component.literal("TRIANGLE: V-Shape"),
                    Component.literal("FILLED_TRIANGLE: Solid Pyramid")
                )
                .build());

        return builder.build();
    }

    private static void addTotemField(ConfigCategory category, ConfigEntryBuilder entryBuilder, String label, int currentValue, Consumer<Integer> setter) {
        int clamped = Math.max(0, Math.min(64, currentValue));
        category.addEntry(entryBuilder.startIntField(Component.literal(label), clamped)
                .setDefaultValue(4)
                .setMin(0)
                .setMax(64)
                .setSaveConsumer(val -> setter.accept(Math.max(0, Math.min(64, val))))
                .build());
    }
}
