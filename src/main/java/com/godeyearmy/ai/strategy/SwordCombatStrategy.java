package com.godeyearmy.ai.strategy;

import com.godeyearmy.ai.ArmyAI;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class SwordCombatStrategy implements CombatStrategy {
    @Override
    public void tick(BotContext context) {
        ServerPlayer bot = context.bot;
        LivingEntity target = context.target;

        double dist = bot.distanceTo(target);
        boolean lowHealth = bot.getHealth() < 8.0f;
        long time = bot.level().getGameTime();

        if (bot.tickCount % 20 == 0) {
            Vec3 lastPos = ArmyAI.lastPositions.get(bot.getUUID());
            if (lastPos != null && lastPos.distanceTo(bot.position()) < 1.0 && dist > 3.0) {
                ArmyAI.stuckTicks.merge(bot.getUUID(), 1, Integer::sum);
            } else {
                ArmyAI.stuckTicks.put(bot.getUUID(), 0);
            }
            ArmyAI.lastPositions.put(bot.getUUID(), bot.position());
        }

        int stuckCount = ArmyAI.stuckTicks.getOrDefault(bot.getUUID(), 0);
        boolean isStuckInWater = bot.isInWater() && !target.isInWater();
        boolean isStuckInHole = stuckCount >= 2;

        if ((isStuckInWater || isStuckInHole) && dist > 5.0) {
            long lastPearl = ArmyAI.pearlCooldowns.getOrDefault(bot.getUUID(), 0L);
            if ((time - lastPearl) > 60) {
                if (ArmyAI.getSelectedSlot(bot) != 5) ArmyAI.setSelectedSlot(bot, 5);
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                bot.setXRot(-45.0f);
                bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
                bot.swing(InteractionHand.MAIN_HAND);
                ArmyAI.pearlCooldowns.put(bot.getUUID(), time);
                ArmyAI.stuckTicks.put(bot.getUUID(), 0);
                return;
            }
        }

        double yDiff = target.getY() - bot.getY();
        long lastCharge = ArmyAI.windChargeCooldowns.getOrDefault(bot.getUUID(), 0L);
        boolean canUseCharge = (time - lastCharge) > 40;

        if (yDiff > 2.5 && dist < 5.0 && bot.horizontalCollision && canUseCharge) {
            if (ArmyAI.getSelectedSlot(bot) != 2) ArmyAI.setSelectedSlot(bot, 2);
            bot.setXRot(90.0f);
            bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
            bot.swing(InteractionHand.MAIN_HAND);
            ArmyAI.windChargeCooldowns.put(bot.getUUID(), time);
            return;
        }

        if (bot.getOffhandItem().isEmpty() || bot.getOffhandItem().getItem() != Items.TOTEM_OF_UNDYING) {
            ItemStack inventoryTotems = bot.getInventory().getItem(13); // Slot 13 has Totems
            if (inventoryTotems.getItem() == Items.TOTEM_OF_UNDYING && !inventoryTotems.isEmpty()) {
                bot.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                inventoryTotems.shrink(1);
            }
        }

        boolean needsStrength = !bot.hasEffect(net.minecraft.world.effect.MobEffects.STRENGTH);
        boolean needsSpeed = !bot.hasEffect(net.minecraft.world.effect.MobEffects.SPEED);
        long lastPot = ArmyAI.potionCooldowns.getOrDefault(bot.getUUID(), 0L);

        if ((needsStrength || needsSpeed) && (time - lastPot) > 20 && bot.onGround() && !lowHealth) {
            int slotToUse = needsStrength ? 7 : 6;
            ItemStack pot = bot.getInventory().getItem(slotToUse);
            if (!pot.isEmpty() && pot.getItem() == Items.SPLASH_POTION) {
                if (ArmyAI.getSelectedSlot(bot) != slotToUse) ArmyAI.setSelectedSlot(bot, slotToUse);
                bot.setXRot(90.0f); // Look down
                bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
                bot.swing(InteractionHand.MAIN_HAND);
                ArmyAI.potionCooldowns.put(bot.getUUID(), time);
                return; // skip other actions this tick
            }
        }

        if (lowHealth) {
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

        if (ArmyAI.getSelectedSlot(bot) != 0) ArmyAI.setSelectedSlot(bot, 0);
        boolean isAttackReady = bot.getAttackStrengthScale(0.0f) >= 1.0f;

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
            if (isAttackReady) {
                if (bot.isBlocking()) bot.stopUsingItem();
                if (bot.onGround() && ArmyAI.random.nextBoolean()) bot.jumpFromGround();
                bot.swing(InteractionHand.MAIN_HAND);
                bot.attack(target);
            }
        }

        boolean isSweaty = (Math.abs(bot.getUUID().hashCode()) % 4) == 0;
        long lastBlock = ArmyAI.blockPlaceCooldowns.getOrDefault(bot.getUUID(), 0L);
        if (isSweaty && dist > 6.0 && bot.isSprinting() && (time - lastBlock) > 20) {
            if (bot.onGround() && ArmyAI.random.nextFloat() < 0.15f) {
                bot.jumpFromGround();
                int prevSlot = ArmyAI.getSelectedSlot(bot);
                ArmyAI.setSelectedSlot(bot, 8);
                BlockPos placePos = bot.blockPosition().below();
                if (bot.level().getBlockState(placePos).isAir()) {
                    bot.gameMode.useItemOn(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(placePos), Direction.UP, placePos, false));
                    bot.swing(InteractionHand.MAIN_HAND);
                }
                ArmyAI.setSelectedSlot(bot, prevSlot);
                ArmyAI.blockPlaceCooldowns.put(bot.getUUID(), time);
            }
        }
    }
}
