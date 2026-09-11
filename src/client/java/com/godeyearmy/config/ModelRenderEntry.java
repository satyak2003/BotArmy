package com.godeyearmy.config;

import com.mojang.blaze3d.vertex.PoseStack;
import me.shedaniel.clothconfig2.api.AbstractConfigListEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import com.godeyearmy.ai.ArmyAI;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

public class ModelRenderEntry extends AbstractConfigListEntry<Void> {

    private final ArmyConfig config;
    private ArmorStand leftModel;
    private ArmorStand rightModel;
    
    private final Supplier<ArmyConfig.Difficulty> diffSupplier;
    private final Supplier<String> helmetSupplier;
    private final Supplier<String> chestSupplier;
    private final Supplier<String> legsSupplier;
    private final Supplier<String> bootsSupplier;
    private final Supplier<String> swordSupplier;

    public ModelRenderEntry(ArmyConfig config, Supplier<ArmyConfig.Difficulty> diffSupplier, Supplier<String> helmetSupplier, Supplier<String> chestSupplier, Supplier<String> legsSupplier, Supplier<String> bootsSupplier, Supplier<String> swordSupplier) {
        super(Component.empty(), false);
        this.config = config;
        this.diffSupplier = diffSupplier;
        this.helmetSupplier = helmetSupplier;
        this.chestSupplier = chestSupplier;
        this.legsSupplier = legsSupplier;
        this.bootsSupplier = bootsSupplier;
        this.swordSupplier = swordSupplier;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int index, int y, int x, int entryWidth, int entryHeight, int mouseX, int mouseY, boolean isHovered, float partialTicks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            graphics.centeredText(mc.font, "Enter a world to view 3D models.", x + entryWidth / 2, y + entryHeight / 2 - 4, 0xFF5555);
            return;
        }

        if (leftModel == null || rightModel == null) {
            leftModel = new ArmorStand(mc.level, 0, 0, 0);
            leftModel.setId(1000);
            leftModel.setShowArms(true);
            leftModel.setNoBasePlate(true);
            
            rightModel = new ArmorStand(mc.level, 0, 0, 0);
            rightModel.setId(1001);
            rightModel.setShowArms(true);
            rightModel.setNoBasePlate(true);
        }

        updateModels();

        int centerX = x + entryWidth / 2;
        int renderY = y + entryHeight - 10;
        int scale = 40;

        ArmyConfig.Difficulty diff = diffSupplier != null ? diffSupplier.get() : config.currentDifficulty;

        if (diff == ArmyConfig.Difficulty.HARD || diff == ArmyConfig.Difficulty.ANUBIS) {
            // Render TWO models side-by-side, use wide bounding box for scissor clipping
            InventoryScreen.extractEntityInInventoryFollowsMouse(graphics, centerX - 100, y, centerX - 20, renderY, scale, 0.0625f, (float)mouseX, (float)mouseY, leftModel);
            InventoryScreen.extractEntityInInventoryFollowsMouse(graphics, centerX + 20, y, centerX + 100, renderY, scale, 0.0625f, (float)mouseX, (float)mouseY, rightModel);
        } else {
            // Render ONE model in the center, wide bounding box
            InventoryScreen.extractEntityInInventoryFollowsMouse(graphics, centerX - 50, y, centerX + 50, renderY, scale, 0.0625f, (float)mouseX, (float)mouseY, leftModel);
        }
    }

    private void updateModels() {
        ArmyConfig.Difficulty diff = diffSupplier != null ? diffSupplier.get() : config.currentDifficulty;
        
        switch (diff) {
            case NOOB:
            case EASY:
            case MEDIUM:
                equip(leftModel, "diamond", "diamond", "diamond", "diamond", "diamond");
                break;
            case HARD:
                equip(leftModel, "diamond", "diamond", "diamond", "diamond", "diamond");
                equip(rightModel, "netherite", "netherite", "netherite", "netherite", "diamond");
                break;
            case ANUBIS:
                equip(leftModel, "netherite", "netherite", "netherite", "netherite", "netherite");
                equip(rightModel, "netherite", "netherite", "netherite", "netherite", "netherite");
                break;
            case CUSTOM:
                String h = helmetSupplier != null ? helmetSupplier.get() : config.customSettings.helmetMaterial;
                String c = chestSupplier != null ? chestSupplier.get() : config.customSettings.chestplateMaterial;
                String l = legsSupplier != null ? legsSupplier.get() : config.customSettings.leggingsMaterial;
                String b = bootsSupplier != null ? bootsSupplier.get() : config.customSettings.bootsMaterial;
                String s = swordSupplier != null ? swordSupplier.get() : config.customSettings.swordMaterial;
                equip(leftModel, h, c, l, b, s);
                break;
        }
    }

    private void equip(ArmorStand entity, String head, String chest, String legs, String boots, String sword) {
        try {
            java.lang.reflect.Method getArmorItem = ArmyAI.class.getDeclaredMethod("getArmorItem", String.class, EquipmentSlot.class);
            getArmorItem.setAccessible(true);
            java.lang.reflect.Method getSwordItem = ArmyAI.class.getDeclaredMethod("getSwordItem", String.class);
            getSwordItem.setAccessible(true);

            entity.setItemSlot(EquipmentSlot.HEAD, new ItemStack((net.minecraft.world.item.Item) getArmorItem.invoke(null, head, EquipmentSlot.HEAD)));
            entity.setItemSlot(EquipmentSlot.CHEST, new ItemStack((net.minecraft.world.item.Item) getArmorItem.invoke(null, chest, EquipmentSlot.CHEST)));
            entity.setItemSlot(EquipmentSlot.LEGS, new ItemStack((net.minecraft.world.item.Item) getArmorItem.invoke(null, legs, EquipmentSlot.LEGS)));
            entity.setItemSlot(EquipmentSlot.FEET, new ItemStack((net.minecraft.world.item.Item) getArmorItem.invoke(null, boots, EquipmentSlot.FEET)));
            entity.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack((net.minecraft.world.item.Item) getSwordItem.invoke(null, sword)));
            entity.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public Void getValue() { return null; }
    @Override
    public Optional<Void> getDefaultValue() { return Optional.empty(); }
    @Override
    public void save() {}
    @Override
    public List<? extends GuiEventListener> children() { return Collections.emptyList(); }
    @Override
    public List<? extends NarratableEntry> narratables() { return Collections.emptyList(); }
    @Override
    public void updateNarration(NarrationElementOutput narrationElementOutput) {}
    
    public int getItemHeight() {
        return 120;
    }
}
