package com.godeyearmy.ai.strategy;

import com.godeyearmy.ai.ArmyAI;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ElytraMaceCombatStrategy implements CombatStrategy {

    private enum ElytraState {
        GROUND_COMBAT,
        EQUIP_ELYTRA,
        INITIATE_GLIDE,
        FIREWORK_BOOST,
        AERIAL_TRACKING,
        UNEQUIP_ELYTRA,
        FALLING_MACE_ATTACK,
        RECOVERY
    }

    private static final Map<UUID, ElytraState> botStates = new HashMap<>();
    private static final Map<UUID, Integer> stateTicks = new HashMap<>();
    private static final Map<UUID, Long> rocketCooldowns = new HashMap<>();
    private static final Map<UUID, Long> diveCooldowns = new HashMap<>();
    private static final Map<UUID, Integer> chestplateStorageSlot = new HashMap<>();

    @Override
    public void tick(BotContext context) {
        ServerPlayer bot = context.bot;
        LivingEntity target = context.target;
        UUID id = bot.getUUID();
        long time = bot.level().getGameTime();

        botStates.putIfAbsent(id, ElytraState.GROUND_COMBAT);
        ElytraState state = botStates.get(id);

        double dist = bot.distanceTo(target);
        boolean lowHealth = bot.getHealth() < 8.0f;

        ArmyAI.refillTotem(bot);

        // --- MOBILITY & STUCK DETECTION (Always Active) ---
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
            if ((time - lastPearl) > 60 && ArmyAI.selectItem(bot, Items.ENDER_PEARL)) {
                abortAttack(bot);
                ArmyAI.selectItem(bot, Items.ENDER_PEARL);
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                bot.setXRot(-45.0f);
                bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
                ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                ArmyAI.pearlCooldowns.put(id, time);
                ArmyAI.stuckTicks.put(id, 0);
                return;
            }
        }

        double yDiff = target.getY() - bot.getY();
        long lastCharge = ArmyAI.windChargeCooldowns.getOrDefault(id, 0L);
        boolean canUseCharge = (time - lastCharge) > 40;

        if (yDiff > 2.5 && dist < 5.0 && bot.horizontalCollision && canUseCharge && ArmyAI.selectItem(bot, Items.WIND_CHARGE)) {
            abortAttack(bot);
            ArmyAI.selectItem(bot, Items.WIND_CHARGE);
            bot.setXRot(90.0f);
            bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
            ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
            ArmyAI.windChargeCooldowns.put(id, time);
            return;
        }

        if (lowHealth) {
            abortAttack(bot);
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

        // --- ELYTRA MACE STATE MACHINE ---
        int ticksInState = stateTicks.getOrDefault(id, 0);
        stateTicks.put(id, ticksInState + 1);

        boolean hasRockets = ArmyAI.hasItem(bot, s -> s.is(Items.FIREWORK_ROCKET));
        boolean hasMace = ArmyAI.hasItem(bot, s -> s.is(Items.MACE));

        switch (state) {
            case GROUND_COMBAT:
                doGroundCombat(bot, target, dist, canUseCharge);
                
                // Decide to take off
                long lastDive = diveCooldowns.getOrDefault(id, 0L);
                if (hasRockets && hasMace && time > lastDive && bot.onGround() && !lowHealth && !ArmyAI.isInKnockback(bot) && target.isAlive()) {
                    ItemStack chestArmor = bot.getItemBySlot(EquipmentSlot.CHEST);
                    int elytraSlot = ArmyAI.findItemSlot(bot, Items.ELYTRA);
                    
                    if (elytraSlot >= 0 || chestArmor.getItem() == Items.ELYTRA) {
                        botStates.put(id, ElytraState.EQUIP_ELYTRA);
                        stateTicks.put(id, 0);
                    }
                }
                break;

            case EQUIP_ELYTRA:
                ItemStack chestItem = bot.getItemBySlot(EquipmentSlot.CHEST);
                if (chestItem.getItem() != Items.ELYTRA) {
                    int elytraSlot = ArmyAI.findItemSlot(bot, Items.ELYTRA);
                    if (elytraSlot < 0) {
                        abortAttack(bot);
                        return;
                    }
                    ItemStack stored = bot.getInventory().getItem(elytraSlot);
                    bot.setItemSlot(EquipmentSlot.CHEST, stored.copy());
                    bot.getInventory().setItem(elytraSlot, chestItem.copy());
                    chestplateStorageSlot.put(id, elytraSlot);
                }
                if (ticksInState > 2) { // Give a tiny delay for sanity
                    botStates.put(id, ElytraState.INITIATE_GLIDE);
                    stateTicks.put(id, 0);
                }
                break;

            case INITIATE_GLIDE:
                if (ticksInState == 1) {
                    ArmyAI.tryJump(bot);
                } else if (ticksInState == 4) {
                    bot.startFallFlying(); // Delayed trigger ensures we are physically off the ground
                }
                
                if (bot.isFallFlying()) {
                    botStates.put(id, ElytraState.FIREWORK_BOOST);
                    stateTicks.put(id, 0);
                } else if (ticksInState > 8) {
                    // Flight failed to engage, retry jump
                    stateTicks.put(id, 0); 
                }
                break;

            case FIREWORK_BOOST:
                if (!ArmyAI.selectItem(bot, Items.FIREWORK_ROCKET)) {
                    abortAttack(bot);
                    return;
                }
                bot.setXRot(-45.0f); // Look up 45 degrees
                bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
                ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                rocketCooldowns.put(id, time + 20); // 1s cooldown
                botStates.put(id, ElytraState.AERIAL_TRACKING);
                stateTicks.put(id, 0);
                break;

            case AERIAL_TRACKING:
                if (!bot.isFallFlying() && bot.onGround()) {
                    abortAttack(bot);
                    return;
                }

                if (!bot.isFallFlying()) {
                    bot.startFallFlying(); // Re-engage if knocked out
                }

                // Ensure we look in the direction we want to fly
                Vec3 botPos = bot.position();
                Vec3 targetPos = target.position();
                double horizDist = Math.sqrt(Math.pow(botPos.x - targetPos.x, 2) + Math.pow(botPos.z - targetPos.z, 2));

                // Collision detection (very simple forward raycast)
                Vec3 forward = bot.getLookAngle().scale(4.0);
                BlockPos forwardBlock = BlockPos.containing(botPos.add(forward));
                boolean imminentCollision = !bot.level().getBlockState(forwardBlock).getCollisionShape(bot.level(), forwardBlock).isEmpty();

                if (imminentCollision) {
                    bot.setXRot(-80.0f); // Pull up hard
                    if (time > rocketCooldowns.getOrDefault(id, 0L)) {
                        botStates.put(id, ElytraState.FIREWORK_BOOST);
                        stateTicks.put(id, 0);
                    }
                    return;
                }

                // If target is high up, or we need altitude, look up
                if (bot.getY() < target.getY() + 8) {
                    bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition().add(0, 20, 0));
                    if (time > rocketCooldowns.getOrDefault(id, 0L)) {
                        botStates.put(id, ElytraState.FIREWORK_BOOST);
                        stateTicks.put(id, 0);
                    }
                } else {
                    // Dive / Glide towards target's predicted location
                    Vec3 targetVel = target.getDeltaMovement();
                    Vec3 predicted = target.position().add(targetVel.scale(5));
                    bot.lookAt(EntityAnchorArgument.Anchor.EYES, predicted);
                    
                    // If we are high enough and almost above the target, prepare the strike
                    if (horizDist < 4.5 && bot.getY() > target.getY() + 4) {
                        botStates.put(id, ElytraState.UNEQUIP_ELYTRA);
                        stateTicks.put(id, 0);
                    }
                }

                if (ticksInState > 200) { // Timeout flying forever
                    abortAttack(bot);
                }
                break;

            case UNEQUIP_ELYTRA:
                // Instantly swap Elytra back to chestplate
                swapElytraToChestplate(bot);
                // Transition to sword to fall
                ArmyAI.selectSwordOrWeapon(bot);
                
                botStates.put(id, ElytraState.FALLING_MACE_ATTACK);
                stateTicks.put(id, 0);
                break;

            case FALLING_MACE_ATTACK:
                if (bot.onGround()) {
                    botStates.put(id, ElytraState.RECOVERY);
                    stateTicks.put(id, 0);
                    return;
                }

                // Track target during fall
                Vec3 targetVel = target.getDeltaMovement();
                Vec3 predictedPos = target.position().add(targetVel.scale(2));
                double dx = predictedPos.x - bot.position().x;
                double dz = predictedPos.z - bot.position().z;
                
                dx = Math.max(-0.3, Math.min(0.3, dx * 0.2));
                dz = Math.max(-0.3, Math.min(0.3, dz * 0.2));
                ArmyAI.applyVelocityRaw(bot, dx, dz);
                bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.getEyePosition());

                boolean falling = bot.getDeltaMovement().y < -0.1;
                
                if (falling && bot.fallDistance > 1.0f) {
                    if (!ArmyAI.selectMace(bot)) {
                        ArmyAI.selectSwordOrWeapon(bot);
                    }
                    
                    if (dist < 4.5 && target.isAlive()) {
                        ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                        bot.attack(target);
                        // Even if we miss or hit, we transition to recovery on impact
                        botStates.put(id, ElytraState.RECOVERY);
                        stateTicks.put(id, 0);
                    }
                } else {
                    ArmyAI.selectSwordOrWeapon(bot); // Keep sword while falling early
                }
                break;

            case RECOVERY:
                // Observe Wind Burst launch
                if (bot.getDeltaMovement().y > 0.4) {
                    // Huge upward velocity detected! Chain the attack.
                    botStates.put(id, ElytraState.EQUIP_ELYTRA);
                    stateTicks.put(id, 0);
                    return;
                }
                
                // If we land normally, reset to ground combat
                if (bot.onGround() || ticksInState > 20) {
                    diveCooldowns.put(id, time + 60 + ArmyAI.random.nextInt(40)); // 3-5 seconds cooldown before next flight
                    abortAttack(bot);
                }
                break;
        }
    }

    private void doGroundCombat(ServerPlayer bot, LivingEntity target, double dist, boolean canUseCharge) {
        ArmyAI.selectSwordOrWeapon(bot);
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
            if (bot.getAttackStrengthScale(0.0f) >= 1.0f) {
                if (ArmyAI.random.nextBoolean()) ArmyAI.tryJump(bot);
                ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                bot.attack(target);
            }
        }
    }

    private void swapElytraToChestplate(ServerPlayer bot) {
        UUID id = bot.getUUID();
        ItemStack chestItem = bot.getItemBySlot(EquipmentSlot.CHEST);
        if (chestItem.getItem() != Items.ELYTRA) {
            return;
        }

        int swapSlot = chestplateStorageSlot.getOrDefault(id, -1);
        if (swapSlot < 0 || swapSlot >= 36) {
            swapSlot = ArmyAI.findItemSlot(bot, stack -> {
                if (stack.is(Items.ELYTRA)) return false;
                var eq = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
                return eq != null && eq.slot() == EquipmentSlot.CHEST;
            });
        }
        if (swapSlot >= 0 && swapSlot < 36) {
            ItemStack stored = bot.getInventory().getItem(swapSlot);
            bot.setItemSlot(EquipmentSlot.CHEST, stored.copy());
            bot.getInventory().setItem(swapSlot, chestItem.copy());
            chestplateStorageSlot.remove(id);
        }
    }

    private void abortAttack(ServerPlayer bot) {
        UUID id = bot.getUUID();
        swapElytraToChestplate(bot);
        ArmyAI.selectSwordOrWeapon(bot);
        botStates.put(id, ElytraState.GROUND_COMBAT);
    }
}
