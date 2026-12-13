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

public class GroundMaceCombatStrategy implements CombatStrategy {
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
        // 1s cooldown = 20 ticks. Let's do 25 ticks to be safe.
        boolean canUseCharge = (time - lastCharge) > 25;

        boolean falling = bot.getDeltaMovement().y < -0.1;
        boolean jumping = bot.getDeltaMovement().y > 0.1;
        boolean airborne = !bot.onGround() && (falling || jumping || yDiff < -1.0);

        if (lowHealth) {
            if (dist < 3.5) {
                ArmyAI.selectSwordOrWeapon(bot);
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

        bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());

        if (airborne) {
            Vec3 targetVel = target.getDeltaMovement();
            Vec3 predictedPos = target.position().add(targetVel.scale(2));
            double dx = predictedPos.x - bot.position().x;
            double dz = predictedPos.z - bot.position().z;
            
            dx = Math.max(-0.25, Math.min(0.25, dx * 0.15));
            dz = Math.max(-0.25, Math.min(0.25, dz * 0.15));
            ArmyAI.applyVelocityRaw(bot, dx, dz);

            if (falling && bot.fallDistance > 1.0f) {
                if (!ArmyAI.selectMace(bot)) {
                    ArmyAI.selectSwordOrWeapon(bot);
                }
                
                if (bot.fallDistance > 1.5f && dist < 4.5) {
                    // Minecraft mace smash can trigger regardless of full attack cooldown if fall distance > 1.5
                    ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                    bot.attack(target);
                }
            } else {
                ArmyAI.selectSwordOrWeapon(bot);
            }
        } else {
            if (dist <= 3.5 && canUseCharge && !lowHealth && !ArmyAI.isInKnockback(bot)
                    && ArmyAI.hasItem(bot, s -> s.is(Items.MACE))
                    && ArmyAI.selectItem(bot, Items.WIND_CHARGE)) {
                bot.setXRot(90.0f);
                bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
                ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                ArmyAI.windChargeCooldowns.put(bot.getUUID(), time);
                
                ArmyAI.tryJump(bot);
                ArmyAI.applyVelocityRaw(bot, 0, 0);
                return;
            } else {
                ArmyAI.selectSwordOrWeapon(bot);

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
                    if (bot.getAttackStrengthScale(0.0f) >= 1.0f) {
                        ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                        bot.attack(target);
                    }
                }
            }
        }
    }
}
