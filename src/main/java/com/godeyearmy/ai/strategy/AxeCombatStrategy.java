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

public class AxeCombatStrategy implements CombatStrategy {
    @Override
    public void tick(BotContext context) {
        ServerPlayer bot = context.bot;
        LivingEntity target = context.target;

        double dist = bot.distanceTo(target);
        boolean lowHealth = bot.getHealth() < 8.0f;
        long time = bot.level().getGameTime();

        ArmyAI.refillTotem(bot);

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
            if ((time - lastPearl) > 60 && ArmyAI.selectItem(bot, Items.ENDER_PEARL)) {
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                bot.setXRot(-45.0f);
                bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
                ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                ArmyAI.pearlCooldowns.put(bot.getUUID(), time);
                ArmyAI.stuckTicks.put(bot.getUUID(), 0);
                return;
            }
        }

        double yDiff = target.getY() - bot.getY();
        long lastCharge = ArmyAI.windChargeCooldowns.getOrDefault(bot.getUUID(), 0L);
        boolean canUseCharge = (time - lastCharge) > 40;

        if (yDiff > 2.5 && dist < 5.0 && bot.horizontalCollision && canUseCharge && ArmyAI.selectItem(bot, Items.WIND_CHARGE)) {
            bot.setXRot(90.0f);
            bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
            ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
            ArmyAI.windChargeCooldowns.put(bot.getUUID(), time);
            return;
        }

        if (lowHealth) {
            if (dist < 3.5) {
                if (target.isBlocking()) {
                    if (!ArmyAI.selectAxe(bot)) {
                        ArmyAI.selectSwordOrWeapon(bot);
                    }
                } else {
                    if (bot.getMainHandItem().is(net.minecraft.tags.ItemTags.AXES)) {
                        if (bot.getAttackStrengthScale(0.0f) < 0.2f) ArmyAI.selectSwordOrWeapon(bot);
                    } else {
                        ArmyAI.selectSwordOrWeapon(bot);
                    }
                }
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                if (bot.getAttackStrengthScale(0.0f) >= 0.8f) {
                    ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                    bot.attack(target);
                }
                return;
            }
            if (ArmyAI.selectFood(bot)) {
                if (!bot.isUsingItem()) bot.startUsingItem(InteractionHand.MAIN_HAND);
            }

            Vec3 awayDir = bot.position().subtract(target.position()).normalize();
            Vec3 lookTarget = bot.position().add(awayDir.scale(5));
            bot.lookAt(EntityAnchorArgument.Anchor.EYES, lookTarget);

            Vec3 sep = ArmyAI.getSeparation(bot);
            ArmyAI.applyVelocityRaw(bot, (awayDir.x + sep.x) * 0.45, (awayDir.z + sep.z) * 0.45);
            bot.setSprinting(true);
            if (bot.horizontalCollision) ArmyAI.tryJump(bot);
            return;
        }

        boolean targetBlocking = target.isBlocking();
        if (targetBlocking && dist < 5.0) {
            if (!ArmyAI.selectAxe(bot)) {
                ArmyAI.selectSwordOrWeapon(bot);
            }
        } else {
            if (bot.getMainHandItem().is(net.minecraft.tags.ItemTags.AXES)) {
                if (bot.getAttackStrengthScale(0.0f) < 0.2f) {
                    ArmyAI.selectSwordOrWeapon(bot);
                }
            } else {
                ArmyAI.selectSwordOrWeapon(bot);
            }
        }
        boolean isAttackReady = bot.getAttackStrengthScale(0.0f) >= 1.0f;
        boolean isShieldUser = true;

        if (isShieldUser) {
            ItemStack offhand = bot.getOffhandItem();
            if (offhand.getItem() == Items.SHIELD) {
                if (!bot.isUsingItem() && !isAttackReady && ArmyAI.random.nextFloat() < 0.3f) {
                    bot.startUsingItem(InteractionHand.OFF_HAND);
                } else if (isAttackReady && bot.isBlocking()) {
                    bot.stopUsingItem();
                }
            }
        }

        bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        Vec3 separation = ArmyAI.getSeparation(bot);
        Vec3 jitter = ArmyAI.getRandomJitter(bot);

        if (dist > 3.0) {
            Vec3 dir = target.position().subtract(bot.position()).normalize();
            double moveX = dir.x * 0.28 + separation.x * 0.3 + jitter.x;
            double moveZ = dir.z * 0.28 + separation.z * 0.3 + jitter.z;
            ArmyAI.applyVelocityRaw(bot, moveX, moveZ);
            bot.setSprinting(true);
            if (bot.horizontalCollision) ArmyAI.tryJump(bot);
        } else {
            ArmyAI.applyVelocityRaw(bot, separation.x * 0.15 + jitter.x, separation.z * 0.15 + jitter.z);
            bot.setSprinting(false);
            if (isAttackReady) {
                if (bot.isBlocking()) bot.stopUsingItem();
                if (ArmyAI.random.nextBoolean()) ArmyAI.tryJump(bot);
                ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                bot.attack(target);
            }
        }

        boolean isSweaty = (Math.abs(bot.getUUID().hashCode()) % 4) == 0;
        long lastBlock = ArmyAI.blockPlaceCooldowns.getOrDefault(bot.getUUID(), 0L);
        if (isSweaty && dist > 6.0 && bot.isSprinting() && (time - lastBlock) > 20) {
            if (bot.onGround() && !ArmyAI.isInKnockback(bot) && ArmyAI.random.nextFloat() < 0.15f) {
                int prevSlot = ArmyAI.getSelectedSlot(bot);
                if (ArmyAI.selectBlock(bot)) {
                    ArmyAI.tryJump(bot);
                    BlockPos placePos = bot.blockPosition().below();
                    if (bot.level().getBlockState(placePos).isAir()) {
                        bot.gameMode.useItemOn(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(placePos), Direction.UP, placePos, false));
                        ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                    }
                    ArmyAI.setSelectedSlot(bot, prevSlot);
                    ArmyAI.blockPlaceCooldowns.put(bot.getUUID(), time);
                }
            }
        }
    }
}
