package com.godeyearmy.inventory;

import com.godeyearmy.Godeyearmy;
import com.godeyearmy.config.ArmyConfig;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;

/**
 * Synchronized 41-slot menu for editing a {@link ArmyConfig.BotClass} loadout.
 * Slots 0-35: bot hotbar + main inventory.
 * Slots 36-39: bot armor (HEAD, CHEST, LEGS, FEET).
 * Slot 40: bot offhand.
 * Slots 41-76: read-only view of the editing player's inventory used purely as an item template source.
 */
public class BotInventoryMenu extends AbstractContainerMenu {
    public static final int BOT_SLOT_COUNT = BotInventoryManager.TOTAL_SLOTS; // 41
    public static final int PLAYER_SLOT_START = BOT_SLOT_COUNT; // 41
    public static final int PLAYER_SLOT_END = PLAYER_SLOT_START + 36; // 77

    public static final ExtendedMenuType<BotInventoryMenu, Integer> MENU_TYPE = Registry.register(
            BuiltInRegistries.MENU,
            Identifier.fromNamespaceAndPath(Godeyearmy.MOD_ID, "bot_inventory"),
            new ExtendedMenuType<>(BotInventoryMenu::clientCreate, ByteBufCodecs.VAR_INT)
    );

    private final Container botContainer;
    private final ArmyConfig.BotClass botClass;
    private int lastTouchedBotSlot = -1;
    private boolean carriedFromBot = false;
    private boolean savedOnClose = false;

    public static void register() {
        // Ensures static MENU_TYPE field is initialized and registered during mod startup.
    }

    public static BotInventoryMenu clientCreate(int syncId, Inventory playerInv, Integer botClassOrdinal) {
        ArmyConfig.BotClass[] classes = ArmyConfig.BotClass.values();
        int idx = (botClassOrdinal != null && botClassOrdinal >= 0 && botClassOrdinal < classes.length) ? botClassOrdinal : 0;
        return new BotInventoryMenu(syncId, playerInv, new SimpleContainer(BOT_SLOT_COUNT), classes[idx]);
    }

    public BotInventoryMenu(int syncId, Inventory playerInv, Container botContainer, ArmyConfig.BotClass botClass) {
        super(MENU_TYPE, syncId);
        checkContainerSize(botContainer, BOT_SLOT_COUNT);
        this.botContainer = botContainer;
        this.botClass = botClass;
        botContainer.startOpen(playerInv.player);

        // 0-8: Bot Hotbar
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(botContainer, col, 8 + col * 18, 98));
        }

        // 9-35: Bot Main Inventory
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(botContainer, 9 + row * 9 + col, 8 + col * 18, 40 + row * 18));
            }
        }

        // 36-39: Bot Armor (HEAD, CHEST, LEGS, FEET)
        this.addSlot(new BotArmorSlot(botContainer, BotInventoryManager.HELMET_SLOT, 8, 18, EquipmentSlot.HEAD, InventoryMenu.EMPTY_ARMOR_SLOT_HELMET));
        this.addSlot(new BotArmorSlot(botContainer, BotInventoryManager.CHEST_SLOT, 26, 18, EquipmentSlot.CHEST, InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE));
        this.addSlot(new BotArmorSlot(botContainer, BotInventoryManager.LEGS_SLOT, 44, 18, EquipmentSlot.LEGS, InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS));
        this.addSlot(new BotArmorSlot(botContainer, BotInventoryManager.BOOTS_SLOT, 62, 18, EquipmentSlot.FEET, InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS));

        // 40: Bot Offhand
        this.addSlot(new Slot(botContainer, BotInventoryManager.OFFHAND_SLOT, 88, 18) {
            @Override
            public Identifier getNoItemIcon() {
                return InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD;
            }
        });

        // 41-67: Player Main Inventory (read-only template source)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new ReadOnlyPlayerSlot(playerInv, 9 + row * 9 + col, 8 + col * 18, 132 + row * 18));
            }
        }

        // 68-76: Player Hotbar (read-only template source)
        for (int col = 0; col < 9; col++) {
            this.addSlot(new ReadOnlyPlayerSlot(playerInv, col, 8 + col * 18, 190));
        }
    }

    public ArmyConfig.BotClass getBotClass() {
        return botClass;
    }

    public Container getBotContainer() {
        return botContainer;
    }

    public ItemStack[] snapshotLayout() {
        ItemStack[] layout = BotInventoryManager.createEmptyLayout();
        for (int i = 0; i < BOT_SLOT_COUNT; i++) {
            layout[i] = botContainer.getItem(i).copy();
        }
        return layout;
    }

    public boolean markSavedOnClose() {
        if (savedOnClose) {
            return false;
        }
        savedOnClose = true;
        return true;
    }

    @Override
    public boolean stillValid(Player player) {
        if (player instanceof ServerPlayer sp) {
            return BotInventorySessionManager.isSessionMenu(sp, this);
        }
        return !player.isDeadOrDying();
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return slot.index >= 0 && slot.index < BOT_SLOT_COUNT;
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput clickType, Player player) {
        // Clicking outside discards carried bot items cleanly instead of dropping into the world
        if (slotId == SLOT_CLICKED_OUTSIDE) {
            ItemStack carried = getCarried();
            if (!carried.isEmpty()) {
                if (button == 1 && carried.getCount() > 1) {
                    carried.shrink(1);
                } else {
                    setCarried(ItemStack.EMPTY);
                    carriedFromBot = false;
                }
            }
            return;
        }

        // Prevent THROW from dropping bot items into the world; instead delete from bot slot cleanly
        if (clickType == ContainerInput.THROW) {
            if (slotId >= 0 && slotId < BOT_SLOT_COUNT) {
                ItemStack stack = botContainer.getItem(slotId);
                if (!stack.isEmpty()) {
                    if (button == 1) {
                        botContainer.setItem(slotId, ItemStack.EMPTY);
                    } else {
                        stack.shrink(1);
                        if (stack.isEmpty()) {
                            botContainer.setItem(slotId, ItemStack.EMPTY);
                        }
                    }
                    botContainer.setChanged();
                }
            }
            return;
        }

        // Intercept SWAP (number keys 1-9 / F offhand) so items swap inside botContainer, never with playerInv
        if (clickType == ContainerInput.SWAP) {
            if (slotId >= 0 && slotId < BOT_SLOT_COUNT) {
                int targetSlot = (button >= 0 && button < 9) ? button
                        : (button == 40 ? BotInventoryManager.OFFHAND_SLOT : -1);
                if (targetSlot >= 0 && targetSlot != slotId) {
                    Slot source = this.slots.get(slotId);
                    Slot dest = this.slots.get(targetSlot);
                    ItemStack sourceStack = source.getItem();
                    ItemStack destStack = dest.getItem();
                    if ((destStack.isEmpty() || source.mayPlace(destStack))
                            && (sourceStack.isEmpty() || dest.mayPlace(sourceStack))) {
                        source.setByPlayer(destStack);
                        dest.setByPlayer(sourceStack);
                        botContainer.setChanged();
                    }
                }
            }
            return;
        }

        // Creative middle-click clone
        if (clickType == ContainerInput.CLONE) {
            if (player.hasInfiniteMaterials() && getCarried().isEmpty() && slotId >= 0 && slotId < PLAYER_SLOT_END) {
                ItemStack source = this.slots.get(slotId).getItem();
                if (!source.isEmpty()) {
                    setCarried(source.copyWithCount(source.getMaxStackSize()));
                    carriedFromBot = false;
                }
            }
            return;
        }

        // Read-only template interactions on the player's own inventory (slots 41-76)
        if (slotId >= PLAYER_SLOT_START && slotId < PLAYER_SLOT_END) {
            ItemStack template = this.slots.get(slotId).getItem();
            if (clickType == ContainerInput.PICKUP) {
                if (getCarried().isEmpty() && !template.isEmpty()) {
                    setCarried(button == 1 ? template.copyWithCount(1) : template.copy());
                    carriedFromBot = false;
                }
            } else if (clickType == ContainerInput.QUICK_MOVE) {
                if (!template.isEmpty()) {
                    insertTemplateIntoBotContainer(template.copy());
                }
            }
            return;
        }

        // Track interactions inside bot slots (0-40)
        if (slotId >= 0 && slotId < BOT_SLOT_COUNT) {
            lastTouchedBotSlot = slotId;
            boolean hadCarried = !getCarried().isEmpty();
            super.clicked(slotId, button, clickType, player);
            if (!hadCarried && !getCarried().isEmpty()) {
                carriedFromBot = true;
            } else if (getCarried().isEmpty()) {
                carriedFromBot = false;
            }
            return;
        }

        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= BOT_SLOT_COUNT) {
            return ItemStack.EMPTY;
        }

        Slot sourceSlot = this.slots.get(index);
        if (!sourceSlot.hasItem()) {
            return ItemStack.EMPTY;
        }

        ItemStack stack = sourceSlot.getItem();
        ItemStack original = stack.copy();

        if (index >= BotInventoryManager.HELMET_SLOT && index <= BotInventoryManager.OFFHAND_SLOT) {
            // Armor/offhand -> bot main/hotbar
            if (!this.moveItemStackTo(stack, 0, BotInventoryManager.MAIN_SLOTS, false)) {
                return ItemStack.EMPTY;
            }
        } else {
            // Try matching armor slot first if equippable
            EquipmentSlot eqSlot = getEquipmentSlotForStack(stack);
            boolean movedToArmor = false;
            if (eqSlot != null) {
                int armorIndex = switch (eqSlot) {
                    case HEAD -> BotInventoryManager.HELMET_SLOT;
                    case CHEST -> BotInventoryManager.CHEST_SLOT;
                    case LEGS -> BotInventoryManager.LEGS_SLOT;
                    case FEET -> BotInventoryManager.BOOTS_SLOT;
                    default -> -1;
                };
                if (armorIndex >= 0 && !this.slots.get(armorIndex).hasItem()) {
                    movedToArmor = this.moveItemStackTo(stack, armorIndex, armorIndex + 1, false);
                }
            }

            if (!movedToArmor) {
                if (index < 9) {
                    // Hotbar -> main bot inventory
                    if (!this.moveItemStackTo(stack, 9, BotInventoryManager.MAIN_SLOTS, false)) {
                        return ItemStack.EMPTY;
                    }
                } else {
                    // Main bot inventory -> hotbar
                    if (!this.moveItemStackTo(stack, 0, 9, false)) {
                        return ItemStack.EMPTY;
                    }
                }
            }
        }

        if (stack.isEmpty()) {
            sourceSlot.setByPlayer(ItemStack.EMPTY);
        } else {
            sourceSlot.setChanged();
        }
        return original;
    }

    @Override
    public void removed(Player player) {
        // Restore carried item into the bot container (never drop into player inventory or world!)
        restoreCarriedToBotContainer();
        botContainer.stopOpen(player);

        if (player instanceof ServerPlayer serverPlayer) {
            BotInventorySessionManager.onMenuClosed(serverPlayer, this);
        }
    }

    public void restoreCarriedToBotContainer() {
        ItemStack carried = getCarried();
        if (carried.isEmpty()) {
            return;
        }

        if (carriedFromBot) {
            if (lastTouchedBotSlot >= 0 && lastTouchedBotSlot < BOT_SLOT_COUNT) {
                Slot preferred = this.slots.get(lastTouchedBotSlot);
                if (!preferred.hasItem() && preferred.mayPlace(carried)) {
                    int max = Math.min(carried.getCount(), preferred.getMaxStackSize(carried));
                    preferred.set(carried.split(max));
                }
            }
            if (!carried.isEmpty()) {
                this.moveItemStackTo(carried, 0, BotInventoryManager.MAIN_SLOTS, false);
            }
            if (!carried.isEmpty()) {
                this.moveItemStackTo(carried, BotInventoryManager.OFFHAND_SLOT, BotInventoryManager.OFFHAND_SLOT + 1, false);
            }
        }

        setCarried(ItemStack.EMPTY);
        carriedFromBot = false;
    }

    private void insertTemplateIntoBotContainer(ItemStack copy) {
        EquipmentSlot eqSlot = getEquipmentSlotForStack(copy);
        if (eqSlot != null) {
            int armorIndex = switch (eqSlot) {
                case HEAD -> BotInventoryManager.HELMET_SLOT;
                case CHEST -> BotInventoryManager.CHEST_SLOT;
                case LEGS -> BotInventoryManager.LEGS_SLOT;
                case FEET -> BotInventoryManager.BOOTS_SLOT;
                default -> -1;
            };
            if (armorIndex >= 0 && !this.slots.get(armorIndex).hasItem()) {
                this.moveItemStackTo(copy, armorIndex, armorIndex + 1, false);
            }
        }
        if (!copy.isEmpty()) {
            this.moveItemStackTo(copy, 0, BotInventoryManager.MAIN_SLOTS, false);
        }
    }

    private static EquipmentSlot getEquipmentSlotForStack(ItemStack stack) {
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        return equippable != null ? equippable.slot() : null;
    }

    private static class BotArmorSlot extends Slot {
        private final EquipmentSlot equipmentSlot;
        private final Identifier emptyIcon;

        BotArmorSlot(Container container, int slot, int x, int y, EquipmentSlot equipmentSlot, Identifier emptyIcon) {
            super(container, slot, x, y);
            this.equipmentSlot = equipmentSlot;
            this.emptyIcon = emptyIcon;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
            return equippable != null && equippable.slot() == equipmentSlot;
        }

        @Override
        public Identifier getNoItemIcon() {
            return emptyIcon;
        }
    }

    private static class ReadOnlyPlayerSlot extends Slot {
        ReadOnlyPlayerSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }
    }
}
