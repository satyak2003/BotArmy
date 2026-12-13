package com.godeyearmy.inventory;

import carpet.patches.EntityPlayerMPFake;
import com.godeyearmy.Godeyearmy;
import com.godeyearmy.ai.ArmyAI;
import com.godeyearmy.config.ArmyConfig;
import com.godeyearmy.config.ArmyConfigManager;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Manages server-authoritative inventory editing sessions, per-class locks,
 * player movement locking while editing, and reliable save/unlock cleanup.
 */
public class BotInventorySessionManager {
    private static final Identifier MOVEMENT_LOCK_ID = Identifier.fromNamespaceAndPath(Godeyearmy.MOD_ID, "inventory_editor_lock");
    private static final AttributeModifier ZERO_MULTIPLIER = new AttributeModifier(
            MOVEMENT_LOCK_ID, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
    );

    private static final Map<UUID, EditingSession> ACTIVE_BY_PLAYER = new HashMap<>();
    private static final Map<ArmyConfig.BotClass, UUID> ACTIVE_BY_CLASS = new EnumMap<>(ArmyConfig.BotClass.class);
    private static boolean eventsRegistered = false;

    private record EditingSession(
            UUID playerId,
            ArmyConfig.BotClass botClass,
            BotInventoryMenu menu,
            Vec3 anchorPos
    ) {}

    public static void registerEvents() {
        if (eventsRegistered) {
            return;
        }
        eventsRegistered = true;

        ServerLifecycleEvents.SERVER_STARTING.register(server ->
                BotInventoryManager.load(server.registryAccess()));

        ServerLifecycleEvents.SERVER_STOPPING.register(BotInventorySessionManager::closeAllSessions);

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                abortOrSaveOnInterrupt(handler.getPlayer(), false));

        ServerPlayerEvents.LEAVE.register(player -> {
            if (player instanceof EntityPlayerMPFake) {
                ArmyAI.cleanupBot(player.getUUID());
            } else {
                abortOrSaveOnInterrupt(player, false);
            }
        });

        ServerPlayerEvents.JOIN.register(BotInventorySessionManager::unlockMovement);

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (entity instanceof ServerPlayer sp) {
                if (sp instanceof EntityPlayerMPFake) {
                    ArmyAI.cleanupBot(sp.getUUID());
                } else {
                    abortOrSaveOnInterrupt(sp, false);
                }
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(BotInventorySessionManager::tickSessions);
    }

    public static boolean openEditor(ServerPlayer player, ArmyConfig.BotClass botClass) {
        if (player == null || player instanceof EntityPlayerMPFake) {
            return false;
        }
        if (player.isDeadOrDying()) {
            player.sendSystemMessage(Component.literal("You cannot open the inventory editor while dead."));
            return false;
        }

        UUID playerId = player.getUUID();
        if (ACTIVE_BY_PLAYER.containsKey(playerId)) {
            player.sendSystemMessage(Component.literal("You already have an active bot inventory editing session."));
            return false;
        }

        UUID ownerId = ACTIVE_BY_CLASS.get(botClass);
        if (ownerId != null && !ownerId.equals(playerId)) {
            ServerPlayer owner = player.level().getServer().getPlayerList().getPlayer(ownerId);
            if (owner != null && owner.containerMenu instanceof BotInventoryMenu) {
                player.sendSystemMessage(Component.literal("Another player (" + owner.getName().getString()
                        + ") is currently editing the " + botClass.name() + " inventory."));
                return false;
            }
            // Stale lock cleanup if owner is no longer editing
            ACTIVE_BY_CLASS.remove(botClass);
            ACTIVE_BY_PLAYER.remove(ownerId);
        }

        ItemStack[] initialLayout = BotInventoryManager.getCustomLayout(player.level().getServer().registryAccess(), botClass);
        if (initialLayout == null) {
            initialLayout = ArmyAI.createDefaultLoadoutForEditor(
                    player.level().getServer().registryAccess(),
                    botClass,
                    ArmyConfigManager.getConfig()
            );
        }

        SimpleContainer container = new SimpleContainer(BotInventoryManager.TOTAL_SLOTS);
        for (int i = 0; i < BotInventoryManager.TOTAL_SLOTS; i++) {
            container.setItem(i, initialLayout[i] == null ? ItemStack.EMPTY : initialLayout[i].copy());
        }

        // Lock movement before opening menu
        Vec3 anchor = player.position();
        lockMovement(player);

        final BotInventoryMenu[] openedMenu = new BotInventoryMenu[1];
        ACTIVE_BY_CLASS.put(botClass, playerId);

        player.openMenu(new ExtendedMenuProvider<Integer>() {
            @Override
            public Integer getScreenOpeningData(ServerPlayer sp) {
                return botClass.ordinal();
            }

            @Override
            public Component getDisplayName() {
                return Component.literal("Bot Loadout: " + botClass.name());
            }

            @Override
            public AbstractContainerMenu createMenu(int syncId, Inventory playerInv, Player p) {
                BotInventoryMenu menu = new BotInventoryMenu(syncId, playerInv, container, botClass);
                openedMenu[0] = menu;
                return menu;
            }
        });

        if (openedMenu[0] == null || player.containerMenu != openedMenu[0]) {
            ACTIVE_BY_CLASS.remove(botClass, playerId);
            unlockMovement(player);
            player.sendSystemMessage(Component.literal("Failed to open the bot inventory editor."));
            return false;
        }

        ACTIVE_BY_PLAYER.put(playerId, new EditingSession(playerId, botClass, openedMenu[0], anchor));
        return true;
    }

    public static boolean isSessionMenu(ServerPlayer player, BotInventoryMenu menu) {
        EditingSession session = ACTIVE_BY_PLAYER.get(player.getUUID());
        return session != null && session.menu() == menu && !player.isDeadOrDying();
    }

    public static void onMenuClosed(ServerPlayer player, BotInventoryMenu menu) {
        EditingSession session = ACTIVE_BY_PLAYER.get(player.getUUID());
        if (session == null || session.menu() != menu) {
            unlockMovement(player);
            return;
        }
        finalizeSession(player, session, true);
    }

    private static void abortOrSaveOnInterrupt(ServerPlayer player, boolean sendFeedback) {
        if (player == null) {
            return;
        }
        EditingSession session = ACTIVE_BY_PLAYER.get(player.getUUID());
        if (session != null) {
            session.menu().restoreCarriedToBotContainer();
            finalizeSession(player, session, sendFeedback);
        } else {
            unlockMovement(player);
        }
    }

    private static void closeAllSessions(MinecraftServer server) {
        for (EditingSession session : new ArrayList<>(ACTIVE_BY_PLAYER.values())) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.playerId());
            if (player != null) {
                session.menu().restoreCarriedToBotContainer();
                finalizeSession(player, session, false);
            } else {
                ACTIVE_BY_PLAYER.remove(session.playerId());
                ACTIVE_BY_CLASS.remove(session.botClass(), session.playerId());
            }
        }
    }

    private static void finalizeSession(ServerPlayer player, EditingSession session, boolean sendFeedback) {
        ACTIVE_BY_PLAYER.remove(session.playerId());
        ACTIVE_BY_CLASS.remove(session.botClass(), session.playerId());
        unlockMovement(player);

        if (session.menu().markSavedOnClose()) {
            ItemStack[] layout = session.menu().snapshotLayout();
            BotInventoryManager.saveCustomLayout(player.level().getServer().registryAccess(), session.botClass(), layout);
            if (sendFeedback) {
                player.sendSystemMessage(Component.literal("Saved custom inventory for " + session.botClass().name() + " bots."));
            }
        }
    }

    private static void tickSessions(MinecraftServer server) {
        if (ACTIVE_BY_PLAYER.isEmpty()) {
            return;
        }
        for (EditingSession session : new ArrayList<>(ACTIVE_BY_PLAYER.values())) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.playerId());
            if (player == null || player.isRemoved() || player.isDeadOrDying()) {
                ACTIVE_BY_PLAYER.remove(session.playerId());
                ACTIVE_BY_CLASS.remove(session.botClass(), session.playerId());
                if (player != null) {
                    session.menu().restoreCarriedToBotContainer();
                    unlockMovement(player);
                }
                continue;
            }

            if (player.containerMenu != session.menu()) {
                session.menu().restoreCarriedToBotContainer();
                finalizeSession(player, session, true);
                continue;
            }

            player.setDeltaMovement(Vec3.ZERO);
            player.setSprinting(false);
            if (player.position().distanceToSqr(session.anchorPos()) > 0.0025) {
                player.connection.teleport(
                        session.anchorPos().x,
                        session.anchorPos().y,
                        session.anchorPos().z,
                        player.getYRot(),
                        player.getXRot()
                );
            }
        }
    }

    private static void lockMovement(ServerPlayer player) {
        player.setDeltaMovement(Vec3.ZERO);
        player.setSprinting(false);
        addLock(player.getAttribute(Attributes.MOVEMENT_SPEED));
        addLock(player.getAttribute(Attributes.JUMP_STRENGTH));
        addLock(player.getAttribute(Attributes.FLYING_SPEED));
    }

    private static void unlockMovement(ServerPlayer player) {
        removeLock(player.getAttribute(Attributes.MOVEMENT_SPEED));
        removeLock(player.getAttribute(Attributes.JUMP_STRENGTH));
        removeLock(player.getAttribute(Attributes.FLYING_SPEED));
    }

    private static void addLock(AttributeInstance instance) {
        if (instance != null) {
            instance.addOrUpdateTransientModifier(ZERO_MULTIPLIER);
        }
    }

    private static void removeLock(AttributeInstance instance) {
        if (instance != null) {
            instance.removeModifier(MOVEMENT_LOCK_ID);
        }
    }
}
