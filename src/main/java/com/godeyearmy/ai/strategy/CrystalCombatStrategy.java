package com.godeyearmy.ai.strategy;

import com.godeyearmy.ai.ArmyAI;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class CrystalCombatStrategy implements CombatStrategy {

    private enum CrystalState {
        IDLE,
        CRYSTAL_COMBO_ACTIVE
    }

    private static final Map<UUID, CrystalState> botStates = new HashMap<>();
    private static final Map<UUID, Long> comboStartTimes = new HashMap<>();
    private static final Map<UUID, BlockPos> pendingObsidian = new HashMap<>();

    @Override
    public void tick(BotContext context) {
        ServerPlayer bot = context.bot;
        LivingEntity target = context.target;
        UUID id = bot.getUUID();
        long time = bot.level().getGameTime();

        botStates.putIfAbsent(id, CrystalState.IDLE);
        CrystalState state = botStates.get(id);

        double dist = bot.distanceTo(target);
        boolean lowHealth = bot.getHealth() < 8.0f;

        // Force Totem in Offhand explicitly
        if (bot.getOffhandItem().isEmpty() || bot.getOffhandItem().getItem() != Items.TOTEM_OF_UNDYING) {
            ItemStack inventoryTotems = bot.getInventory().getItem(13); // Slot 13 is Totem from equipBot
            if (inventoryTotems.getItem() == Items.TOTEM_OF_UNDYING && !inventoryTotems.isEmpty()) {
                bot.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                inventoryTotems.shrink(1);
            }
        }

        // --- MOBILITY & STUCK DETECTION ---
        if (bot.tickCount % 20 == 0) {
            Vec3 lastPos = ArmyAI.lastPositions.get(id);
            if (lastPos != null && lastPos.distanceTo(bot.position()) < 1.0 && dist > 3.0) {
                ArmyAI.stuckTicks.merge(id, 1, Integer::sum);
            } else {
                ArmyAI.stuckTicks.put(id, 0);
            }
            ArmyAI.lastPositions.put(id, bot.position());
        }

        int stuckCount = ArmyAI.stuckTicks.getOrDefault(id, 0);
        boolean isStuckInWater = bot.isInWater() && !target.isInWater();
        boolean isStuckInHole = stuckCount >= 2;

        if ((isStuckInWater || isStuckInHole) && dist > 5.0) {
            long lastPearl = ArmyAI.pearlCooldowns.getOrDefault(id, 0L);
            if ((time - lastPearl) > 60) {
                botStates.put(id, CrystalState.IDLE); // Abort any active combo
                if (ArmyAI.getSelectedSlot(bot) != 5) ArmyAI.setSelectedSlot(bot, 5);
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                bot.setXRot(-45.0f);
                bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
                bot.swing(InteractionHand.MAIN_HAND);
                ArmyAI.pearlCooldowns.put(id, time);
                ArmyAI.stuckTicks.put(id, 0);
                return;
            }
        }

        double yDiff = target.getY() - bot.getY();
        long lastCharge = ArmyAI.windChargeCooldowns.getOrDefault(id, 0L);
        boolean canUseCharge = (time - lastCharge) > 40;

        if (yDiff > 2.5 && dist < 5.0 && bot.horizontalCollision && canUseCharge) {
            botStates.put(id, CrystalState.IDLE); // Abort any active combo
            if (ArmyAI.getSelectedSlot(bot) != 2) ArmyAI.setSelectedSlot(bot, 2);
            bot.setXRot(90.0f);
            bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
            bot.swing(InteractionHand.MAIN_HAND);
            ArmyAI.windChargeCooldowns.put(id, time);
            return;
        }

        // Handle low health survival BEFORE combo
        if (lowHealth) {
            botStates.put(id, CrystalState.IDLE);
            if (dist < 3.5) {
                if (ArmyAI.getSelectedSlot(bot) != 0) ArmyAI.setSelectedSlot(bot, 0);
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                if (bot.getAttackStrengthScale(0.0f) >= 0.8f) {
                    bot.swing(InteractionHand.MAIN_HAND);
                    bot.attack(target);
                }
                return;
            }
            if (ArmyAI.getSelectedSlot(bot) != 1) ArmyAI.setSelectedSlot(bot, 1);
            if (!bot.isUsingItem()) bot.startUsingItem(InteractionHand.MAIN_HAND);

            Vec3 awayDir = bot.position().subtract(target.position()).normalize();
            Vec3 lookTarget = bot.position().add(awayDir.scale(5));
            bot.lookAt(EntityAnchorArgument.Anchor.EYES, lookTarget);

            Vec3 sep = ArmyAI.getSeparation(bot);
            ArmyAI.applyVelocityRaw(bot, (awayDir.x + sep.x) * 0.45, (awayDir.z + sep.z) * 0.45);
            bot.setSprinting(true);
            if (bot.horizontalCollision && bot.onGround()) bot.jumpFromGround();
            return;
        }

        // Ensure we are holding Sword unless combo is active
        if (state != CrystalState.CRYSTAL_COMBO_ACTIVE && ArmyAI.getSelectedSlot(bot) != 0) {
            ArmyAI.setSelectedSlot(bot, 0);
        }

        if (state == CrystalState.CRYSTAL_COMBO_ACTIVE) {
            // Verify combo didn't time out or target died
            long startTime = comboStartTimes.getOrDefault(id, 0L);
            if (!target.isAlive() || dist > 6.0 || (time - startTime) > 20) { // 1 sec timeout
                botStates.put(id, CrystalState.IDLE);
                ArmyAI.setSelectedSlot(bot, 0);
                pendingObsidian.remove(id);
                return;
            }

            // Phase B: Target is airborne from knockback. We need to find a ground position under them
            BlockPos targetPos = target.blockPosition();
            BlockPos obbyPos = pendingObsidian.get(id);

            // Step 1: Find ground position if we don't have one
            if (obbyPos == null) {
                BlockPos bestPos = null;
                double bestDist = Double.MAX_VALUE;

                // Search downward and horizontally for a valid solid surface
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dy = 0; dy >= -3; dy--) {
                            BlockPos check = targetPos.offset(dx, dy, dz);
                            BlockPos support = check.below();
                            
                            // 1. Is the support block solid/valid?
                            if (bot.level().getBlockState(support).isSolidRender()) {
                                // 2. Can we place Obsidian here? (No existing obsidian, just space)
                                // Handle replaceable blocks like grass/snow natively.
                                if ((bot.level().getBlockState(check).canBeReplaced() || bot.level().getBlockState(check).is(Blocks.OBSIDIAN)) && 
                                    bot.level().getBlockState(check.above()).canBeReplaced()) {
                                    
                                    // 3. Is it close enough to the bot?
                                    double d = bot.position().distanceTo(Vec3.atCenterOf(check));
                                    if (d < 4.5 && d < bestDist) {
                                        bestPos = check;
                                        bestDist = d;
                                    }
                                }
                            }
                        }
                    }
                }

                if (bestPos != null) {
                    obbyPos = bestPos;
                    pendingObsidian.put(id, obbyPos);
                } else {
                    // Abort combo - no valid ground placement exists
                    botStates.put(id, CrystalState.IDLE);
                    ArmyAI.setSelectedSlot(bot, 0);
                    return;
                }
            }

            // Step 2: Place Obsidian if needed
            if (!bot.level().getBlockState(obbyPos).is(Blocks.OBSIDIAN)) {
                if (ArmyAI.getSelectedSlot(bot) != 8) ArmyAI.setSelectedSlot(bot, 8); // Slot 8 is Obsidian
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(obbyPos));
                bot.gameMode.useItemOn(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(obbyPos), Direction.UP, obbyPos.below(), false));
                bot.swing(InteractionHand.MAIN_HAND);
                return; // Wait for next tick to place crystal
            }

            // Step 3: Place Crystal
            List<EndCrystal> crystals = bot.level().getEntitiesOfClass(EndCrystal.class, target.getBoundingBox().inflate(3.0));
            if (crystals.isEmpty()) {
                if (ArmyAI.getSelectedSlot(bot) != 7) ArmyAI.setSelectedSlot(bot, 7); // Slot 7 is Crystal
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(obbyPos));
                bot.gameMode.useItemOn(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(obbyPos), Direction.UP, obbyPos, false));
                bot.swing(InteractionHand.MAIN_HAND);
                return;
            }

            // Step 4: Detonate Crystal
            if (!crystals.isEmpty()) {
                EndCrystal crystal = crystals.get(0);
                if (ArmyAI.getSelectedSlot(bot) != 0) ArmyAI.setSelectedSlot(bot, 0);
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, crystal.position());
                bot.attack(crystal);
                bot.swing(InteractionHand.MAIN_HAND);
                
                // Combo Complete!
                botStates.put(id, CrystalState.IDLE);
                pendingObsidian.remove(id);
                return;
            }
        } else {
            // Normal Approach and Sword logic
            bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
            Vec3 separation = ArmyAI.getSeparation(bot);
            Vec3 jitter = ArmyAI.getRandomJitter(bot);

            if (dist > 3.0) {
                Vec3 dir = target.position().subtract(bot.position()).normalize();
                double moveX = dir.x * 0.28 + separation.x * 0.3 + jitter.x;
                double moveZ = dir.z * 0.28 + separation.z * 0.3 + jitter.z;
                ArmyAI.applyVelocityRaw(bot, moveX, moveZ);
                bot.setSprinting(true);
                if (bot.horizontalCollision && bot.onGround()) bot.jumpFromGround();
            } else {
                ArmyAI.applyVelocityRaw(bot, separation.x * 0.15 + jitter.x, separation.z * 0.15 + jitter.z);
                bot.setSprinting(false);

                if (bot.getAttackStrengthScale(0.0f) >= 1.0f) {
                    // MUST BE GROUNDED BEFORE COMBO STARTS
                    if (target.onGround()) {
                        bot.swing(InteractionHand.MAIN_HAND);
                        bot.attack(target);
                        // Trigger combo immediately after hit
                        botStates.put(id, CrystalState.CRYSTAL_COMBO_ACTIVE);
                        comboStartTimes.put(id, time);
                        pendingObsidian.remove(id);
                    }
                }
            }
        }
    }
}
