package com.godeyearmy.inventory;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * Client container screen for editing a bot class's 41-slot loadout
 * alongside a read-only view of the player's own inventory.
 */
public class BotInventoryScreen extends AbstractContainerScreen<BotInventoryMenu> {

    public BotInventoryScreen(BotInventoryMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, 176, 216);
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = 8;
        this.inventoryLabelY = 121;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
        int x = this.leftPos;
        int y = this.topPos;

        // Vanilla-style beveled gray dialog frame
        graphics.fill(x, y, x + this.imageWidth, y + this.imageHeight, 0xFF000000);
        graphics.fill(x + 1, y + 1, x + this.imageWidth - 1, y + this.imageHeight - 1, 0xFFC6C6C6);
        graphics.fill(x + 1, y + 1, x + this.imageWidth - 2, y + 2, 0xFFFFFFFF);
        graphics.fill(x + 1, y + 1, x + 2, y + this.imageHeight - 2, 0xFFFFFFFF);
        graphics.fill(x + 2, y + this.imageHeight - 2, x + this.imageWidth - 1, y + this.imageHeight - 1, 0xFF555555);
        graphics.fill(x + this.imageWidth - 2, y + 2, x + this.imageWidth - 1, y + this.imageHeight - 1, 0xFF555555);

        // Separator line between bot loadout (slots 0-40) and player template inventory (slots 41-76)
        graphics.fill(x + 7, y + 118, x + this.imageWidth - 7, y + 119, 0xFF8B8B8B);

        // Draw 18x18 slot frames for all 77 menu slots
        for (Slot slot : this.menu.slots) {
            drawSlotFrame(graphics, x + slot.x - 1, y + slot.y - 1);
        }

        // Helper hint next to armor/offhand slots
        graphics.text(this.font, "ESC = Save", x + 112, y + 23, 0xFF404040, false);
    }

    private static void drawSlotFrame(GuiGraphicsExtractor graphics, int sx, int sy) {
        graphics.fill(sx, sy, sx + 18, sy + 18, 0xFF373737);
        graphics.fill(sx + 1, sy + 1, sx + 18, sy + 18, 0xFFFFFFFF);
        graphics.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF8B8B8B);
    }
}
