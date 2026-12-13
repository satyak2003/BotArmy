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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class MinecartCombatStrategy implements CombatStrategy {

    private enum CartState {
        NORMAL_SWORD,
        PLACE_BLOCK,
        PLACE_RAIL,
        PLACE_MINECART,
        MOVE_BACK,
        SELECT_BOW,
        DRAW_BOW,
        FIRE_ARROW
    }

    private static final Map<UUID, CartState> botStates = new HashMap<>();
    private static final Map<UUID, Long> cartCooldowns = new HashMap<>();
    private static final Map<UUID, BlockPos> pendingRailPos = new HashMap<>();
    private static final Map<UUID, UUID> pendingMinecartId = new HashMap<>();
    private static final Map<UUID, Integer> stateTicks = new HashMap<>();

    @Override
    public void tick(BotContext context) {
        ServerPlayer bot = context.bot;
        LivingEntity target = context.target;
        UUID id = bot.getUUID();
        long time = bot.level().getGameTime();

        botStates.putIfAbsent(id, CartState.NORMAL_SWORD);
        CartState state = botStates.get(id);

        double dist = bot.distanceTo(target);
        boolean lowHealth = bot.getHealth() < 8.0f;

        ArmyAI.refillTotem(bot);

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
            if ((time - lastPearl) > 60 && ArmyAI.selectItem(bot, Items.ENDER_PEARL)) {
                abortCartAttack(bot);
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
            abortCartAttack(bot);
            ArmyAI.selectItem(bot, Items.WIND_CHARGE);
            bot.setXRot(90.0f);
            bot.getMainHandItem().use(bot.level(), bot, InteractionHand.MAIN_HAND);
            ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
            ArmyAI.windChargeCooldowns.put(id, time);
            return;
        }

        // Handle low health survival
        if (lowHealth) {
            abortCartAttack(bot);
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

        // --- CART PVP STATE MACHINE ---
        boolean hasCarts = ArmyAI.hasItem(bot, s -> s.is(Items.TNT_MINECART));
        boolean hasRails = ArmyAI.hasItem(bot, s -> s.is(net.minecraft.tags.ItemTags.RAILS));
        boolean hasBowAndArrows = ArmyAI.hasItem(bot, s -> s.is(Items.BOW)) && ArmyAI.hasArrows(bot);
        boolean canCartCombo = hasCarts && hasRails && hasBowAndArrows;

        if (state == CartState.NORMAL_SWORD || !canCartCombo) {
            if (state != CartState.NORMAL_SWORD) {
                abortCartAttack(bot);
            }
            // Normal Approach and Sword logic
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

            // Check Cart Opportunity
            long cooldown = cartCooldowns.getOrDefault(id, 0L);
            if (canCartCombo && time > cooldown && dist >= 3.5 && dist <= 5.5 && bot.onGround() && target.onGround()) {
                // Determine placement spot (1.5 block in front of bot, towards target)
                Vec3 dirToTarget = target.position().subtract(bot.position()).normalize();
                BlockPos placePos = BlockPos.containing(bot.position().add(dirToTarget.scale(1.5)));
                
                // If the alternate block setup is chosen and blocks exist
                boolean hasBlock = ArmyAI.hasItem(bot, s -> s.getItem() instanceof net.minecraft.world.item.BlockItem
                        && !s.is(net.minecraft.tags.ItemTags.RAILS)
                        && !ArmyAI.isHazardousBlock(((net.minecraft.world.item.BlockItem) s.getItem()).getBlock().defaultBlockState()));
                boolean altSetup = hasBlock && ArmyAI.random.nextBoolean();
                
                if (altSetup) {
                    if (bot.level().getBlockState(placePos).canBeReplaced() && bot.level().getBlockState(placePos.below()).isSolidRender()) {
                        pendingRailPos.put(id, placePos.above());
                        botStates.put(id, CartState.PLACE_BLOCK);
                        stateTicks.put(id, 0);
                    }
                } else {
                    if (bot.level().getBlockState(placePos).canBeReplaced() && bot.level().getBlockState(placePos.below()).isSolidRender()) {
                        pendingRailPos.put(id, placePos);
                        botStates.put(id, CartState.PLACE_RAIL);
                        stateTicks.put(id, 0);
                    }
                }
            }
        } else {
            // In a Cart state - must be interruptible
            int ticksInState = stateTicks.getOrDefault(id, 0);
            stateTicks.put(id, ticksInState + 1);
            
            // Abort if taking too long or target died/moved too far
            if (ticksInState > 40 || !target.isAlive() || dist > 12.0) {
                abortCartAttack(bot);
                return;
            }

            BlockPos railPos = pendingRailPos.get(id);
            if (railPos == null) {
                abortCartAttack(bot);
                return;
            }

            bot.setSprinting(false);
            
            switch (state) {
                case PLACE_BLOCK:
                    if (!ArmyAI.selectBlock(bot)) {
                        abortCartAttack(bot);
                        return;
                    }
                    BlockPos blockPos = railPos.below();
                    bot.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(blockPos));
                    bot.gameMode.useItemOn(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(blockPos), Direction.UP, blockPos.below(), false));
                    ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                    botStates.put(id, CartState.PLACE_RAIL);
                    stateTicks.put(id, 0);
                    break;

                case PLACE_RAIL:
                    if (!ArmyAI.selectRail(bot)) {
                        abortCartAttack(bot);
                        return;
                    }
                    bot.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(railPos));
                    bot.gameMode.useItemOn(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(railPos), Direction.UP, railPos.below(), false));
                    ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                    botStates.put(id, CartState.PLACE_MINECART);
                    stateTicks.put(id, 0);
                    break;

                case PLACE_MINECART:
                    if (!ArmyAI.selectItem(bot, Items.TNT_MINECART)) {
                        abortCartAttack(bot);
                        return;
                    }
                    bot.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(railPos));
                    bot.gameMode.useItemOn(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(railPos), Direction.UP, railPos, false));
                    ArmyAI.swingHand(bot, InteractionHand.MAIN_HAND);
                    
                    // Track minecart - just look for any entity that isn't a player (it's the only new thing we placed)
                    java.util.List<net.minecraft.world.entity.Entity> carts = bot.level().getEntitiesOfClass(net.minecraft.world.entity.Entity.class, new net.minecraft.world.phys.AABB(railPos).inflate(1.0), e -> !(e instanceof net.minecraft.world.entity.player.Player));
                    if (!carts.isEmpty()) {
                        pendingMinecartId.put(id, carts.get(0).getUUID());
                    }
                    botStates.put(id, CartState.MOVE_BACK);
                    stateTicks.put(id, 0);
                    break;

                case MOVE_BACK:
                    // Move backwards
                    Vec3 awayDir = bot.position().subtract(Vec3.atCenterOf(railPos)).normalize();
                    ArmyAI.applyVelocityRaw(bot, awayDir.x * 0.2, awayDir.z * 0.2);
                    bot.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(railPos));
                    
                    if (ticksInState > 8 || bot.position().distanceTo(Vec3.atCenterOf(railPos)) > 3.0) {
                        ArmyAI.applyVelocityRaw(bot, 0, 0);
                        botStates.put(id, CartState.SELECT_BOW);
                        stateTicks.put(id, 0);
                    }
                    break;

                case SELECT_BOW:
                    if (!ArmyAI.selectBow(bot)) {
                        abortCartAttack(bot);
                        return;
                    }
                    UUID cartId = pendingMinecartId.get(id);
                    if (cartId == null) {
                        abortCartAttack(bot);
                        return;
                    }
                    
                    net.minecraft.world.entity.Entity cart = bot.level().getEntity(cartId);
                    if (cart == null) {
                        abortCartAttack(bot);
                        return;
                    }
                    
                    bot.lookAt(EntityAnchorArgument.Anchor.EYES, cart.position().add(0, 0.5, 0));
                    bot.startUsingItem(InteractionHand.MAIN_HAND);
                    botStates.put(id, CartState.DRAW_BOW);
                    stateTicks.put(id, 0);
                    break;

                case DRAW_BOW:
                    cartId = pendingMinecartId.get(id);
                    cart = cartId != null ? bot.level().getEntity(cartId) : null;
                    if (cart == null) {
                        abortCartAttack(bot);
                        return;
                    }
                    bot.lookAt(EntityAnchorArgument.Anchor.EYES, cart.position().add(0, 0.5, 0));
                    
                    if (ticksInState >= 3) { // Ultra-quick draw (near instant tap)
                        botStates.put(id, CartState.FIRE_ARROW);
                        stateTicks.put(id, 0);
                    }
                    break;

                case FIRE_ARROW:
                    cartId = pendingMinecartId.get(id);
                    cart = cartId != null ? bot.level().getEntity(cartId) : null;
                    if (cart != null) {
                        bot.lookAt(EntityAnchorArgument.Anchor.EYES, cart.position().add(0, 0.5, 0));
                    }
                    bot.releaseUsingItem();
                    
                    // Finish Cart Attack
                    cartCooldowns.put(id, time + 30 + ArmyAI.random.nextInt(20)); // 1.5 - 2.5 seconds cooldown
                    abortCartAttack(bot); // Returns to sword and cleans up
                    break;
            }
        }
    }

    private void abortCartAttack(ServerPlayer bot) {
        UUID id = bot.getUUID();
        if (bot.isUsingItem() && bot.getMainHandItem().getItem() == Items.BOW) {
            bot.stopUsingItem();
        }
        ArmyAI.selectSwordOrWeapon(bot);
        botStates.put(id, CartState.NORMAL_SWORD);
        pendingRailPos.remove(id);
        pendingMinecartId.remove(id);
    }
}
