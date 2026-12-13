package com.godeyearmy.ai;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import com.godeyearmy.Godeyearmy;
import com.godeyearmy.ai.strategy.BotContext;
import com.godeyearmy.ai.strategy.CombatManager;
import com.godeyearmy.config.ArmyConfigManager;
import com.godeyearmy.config.ArmyConfig;
import com.godeyearmy.inventory.BotInventoryManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

public class ArmyAI {

    public enum State {
        IDLE, PATROL, ATTACK, ASSEMBLE
    }

    public static Map<UUID, UUID> botTargets = new HashMap<>();
    public static Map<UUID, State> botStates = new HashMap<>();
    public static Map<UUID, ArmyConfig.BotClass> botClasses = new HashMap<>();
    public static final Map<String, ArmyConfig.BotClass> pendingBotClasses = new HashMap<>();
    public static final Map<UUID, Vec3> formationTargets = new HashMap<>();
    
    public record BotGearConfig(String helmet, String chestplate, String leggings, String boots, String sword, boolean maxEnchantArmor, boolean randomProt, boolean enchantSword) {}
    public static final Map<String, BotGearConfig> pendingGear = new HashMap<>();

    // --- STUCK DETECTION & COOLDOWNS ---
    public static final Map<UUID, Long> windChargeCooldowns = new HashMap<>();
    public static final Map<UUID, Long> blockPlaceCooldowns = new HashMap<>();
    public static final Map<UUID, Long> pearlCooldowns = new HashMap<>();
    public static final Map<UUID, Long> potionCooldowns = new HashMap<>();

    // Tracks where the bot was 1 second ago to detect if it's stuck
    public static final Map<UUID, Vec3> lastPositions = new HashMap<>();
    public static final Map<UUID, Integer> stuckTicks = new HashMap<>();

    // Knockback tracking so externally applied knockback velocity is preserved through physics ticks
    private static final Map<UUID, Integer> knockbackGraceTicks = new HashMap<>();
    private static final Set<UUID> equippedBots = new HashSet<>();

    public static final Random random = new Random();

    public static void tick(ServerPlayer bot) {
        if (!bot.isAlive() || bot.isRemoved()) {
            knockbackGraceTicks.remove(bot.getUUID());
            return;
        }

        updateKnockbackState(bot);

        String name = bot.getName().getString();

        if (pendingBotClasses.containsKey(name)) {
            botClasses.put(bot.getUUID(), pendingBotClasses.remove(name));
        }

        if (pendingGear.containsKey(name)) {
            BotGearConfig gear = pendingGear.remove(name);
            bot.getInventory().clearContent(); // Clear old gear from previous sessions
            if (gear != null) {
                equipBot(bot, gear.helmet(), gear.chestplate(), gear.leggings(), gear.boots(), gear.sword(), gear.maxEnchantArmor(), gear.randomProt(), gear.enchantSword());
            }
            equippedBots.add(bot.getUUID());
        } else if (!equippedBots.contains(bot.getUUID()) && bot.getMainHandItem().isEmpty()) {
            // Only apply fallback once if they spawned without pendingGear
            equipBot(bot, "diamond", "diamond", "diamond", "diamond", "diamond", false, false, false);
            equippedBots.add(bot.getUUID());
        } else {
            equippedBots.add(bot.getUUID());
        }

        botStates.putIfAbsent(bot.getUUID(), State.IDLE);
        State currentState = botStates.get(bot.getUUID());

        LivingEntity target = null;
        UUID targetId = botTargets.get(bot.getUUID());
        if (targetId != null) {
            Entity entity = bot.level().getEntity(targetId);
            if (entity instanceof LivingEntity le) target = le;
        }

        if (currentState == State.ATTACK && target != null && target.isAlive() && target.level() == bot.level()) {
            ArmyConfig.BotClass bClass = botClasses.getOrDefault(bot.getUUID(), ArmyConfig.BotClass.CLASSIC);
            BotContext ctx = new BotContext(bot, target, ArmyConfigManager.getConfig().currentDifficulty, bClass);
            CombatManager.getStrategy(bClass).tick(ctx);
        } else if (currentState == State.PATROL) {
            handlePatrol(bot);
        } else if (currentState == State.ASSEMBLE) {
            handleAssemble(bot);
        } else {
            handleIdle(bot);
        }
    }

    public static final Map<UUID, Vec3> forcedLookTargets = new HashMap<>();
    public static float assemblyYRot = 0;

    private static final int MAX_SAFE_DROP = 2;
    private static final int VERTICAL_SEARCH_RANGE = 10;
    private static final int FALLBACK_RADIUS = 5;
    private static final Map<UUID, Integer> assembleTurnPreference = new HashMap<>();
    private static final Map<UUID, Integer> assembleBlockedTicks = new HashMap<>();

    public static void handleAssemble(ServerPlayer bot) {
        if (!(bot.level() instanceof ServerLevel level)) {
            handleIdle(bot);
            return;
        }

        UUID id = bot.getUUID();
        Vec3 target = formationTargets.get(id);
        if (target == null) {
            handleIdle(bot);
            return;
        }

        // Re-validate destination in case terrain changed or hazards appeared mid-assembly
        if (!isSafeStandingPosition(level, bot, target.x, target.y, target.z)) {
            Vec3 replacement = findSafeFormationTarget(level, bot, target.x, target.y, target.z, null);
            if (replacement != null) {
                target = replacement;
                formationTargets.put(id, target);
            } else {
                Godeyearmy.LOGGER.warn("Formation destination became unsafe for bot {} with no safe fallback; halting assembly.", bot.getName().getString());
                formationTargets.remove(id);
                assembleBlockedTicks.remove(id);
                botStates.put(id, State.IDLE);
                applyVelocityRaw(bot, 0, 0);
                bot.setSprinting(false);
                return;
            }
        }

        double dx = target.x - bot.getX();
        double dz = target.z - bot.getZ();
        double dist2D = Math.sqrt(dx * dx + dz * dz);
        double dy = Math.abs(bot.getY() - target.y);

        if (dist2D <= 0.25) {
            if (isInKnockback(bot)) {
                return;
            }
            // Reached horizontal slot: never snap vertically or while airborne
            applyVelocityRaw(bot, 0, 0);
            bot.setSprinting(false);

            if (bot.onGround() && dy <= 0.5) {
                if (dy <= 0.15 && (dist2D > 0.05 || dy > 0.05)) {
                    AABB targetBox = bot.getDimensions(Pose.STANDING).makeBoundingBox(target.x, target.y, target.z);
                    if (level.noCollision(targetBox) && isSafeStandingPosition(level, bot, target.x, target.y, target.z)) {
                        bot.setPos(target.x, target.y, target.z);
                    }
                }
                assembleBlockedTicks.remove(id);
                bot.setYRot(assemblyYRot);
                bot.setXRot(0);
                bot.yHeadRot = assemblyYRot;
                bot.yBodyRot = assemblyYRot;
                return;
            }

            if (!bot.onGround()) {
                // Let normal gravity finish landing on the validated spot
                return;
            }

            // Grounded at target XZ but on a different floor (e.g. under/above a platform)
            int blocked = assembleBlockedTicks.merge(id, 1, Integer::sum);
            if (blocked > 40) {
                Godeyearmy.LOGGER.warn("Bot {} reached formation XZ ({}, {}) at unreachable elevation (botY={}, targetY={}); stopping safely.",
                        bot.getName().getString(), target.x, target.z, bot.getY(), target.y);
                formationTargets.remove(id);
                assembleBlockedTicks.remove(id);
                botStates.put(id, State.IDLE);
            }
            return;
        }

        if (isInKnockback(bot)) {
            return;
        }

        Vec3 dir2D = new Vec3(dx / dist2D, 0, dz / dist2D);
        double speed = dist2D > 10.0 ? 0.35 : 0.25;
        bot.setSprinting(dist2D > 10.0);

        boolean moved = moveSafelyWithSteering(bot, level, dir2D.x, dir2D.z, speed, dist2D);
        if (moved) {
            assembleBlockedTicks.put(id, 0);
            bot.lookAt(EntityAnchorArgument.Anchor.EYES, target.add(0, 1.6, 0));
            if (bot.horizontalCollision && bot.onGround() && canSafelyStepUp(bot, level, dir2D.x, dir2D.z)) {
                tryJump(bot);
            }
        } else {
            bot.setSprinting(false);
            int blocked = assembleBlockedTicks.merge(id, 1, Integer::sum);
            if (blocked > 40) {
                Godeyearmy.LOGGER.warn("Bot {} could not find a safe route to formation target {}; stopping safely.",
                        bot.getName().getString(), target);
                formationTargets.remove(id);
                assembleBlockedTicks.remove(id);
                botStates.put(id, State.IDLE);
            }
        }
    }

    public static void handleIdle(ServerPlayer bot) {
        applyVelocityRaw(bot, 0, 0);
        if (forcedLookTargets.containsKey(bot.getUUID())) {
            bot.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, forcedLookTargets.get(bot.getUUID()));
            return;
        }
        if (bot.tickCount % 60 == 0 && random.nextInt(3) == 0) {
            float lookChange = (random.nextFloat() - 0.5f) * 60;
            bot.setYRot(bot.getYRot() + lookChange);
        }
    }

    private static void handlePatrol(ServerPlayer bot) {
        long cycleLength = 200;
        long uniqueOffset = bot.getUUID().hashCode();
        long timer = (bot.level().getGameTime() + uniqueOffset) % cycleLength;

        if (timer < 60) {
            long currentCycleSeed = (bot.level().getGameTime() + uniqueOffset) / cycleLength;
            Random cycleRandom = new Random(currentCycleSeed);
            double angle = Math.toRadians(cycleRandom.nextInt(360));
            double speed = 0.12;
            Vec3 separation = getSeparation(bot);
            applySafeVelocity(bot, Math.cos(angle) * speed + separation.x, Math.sin(angle) * speed + separation.z);
            Vec3 lookPos = bot.position().add(Math.cos(angle) * 5, 0, Math.sin(angle) * 5);
            bot.lookAt(EntityAnchorArgument.Anchor.EYES, lookPos);
            if (bot.horizontalCollision && bot.onGround()) tryJump(bot);
        } else {
            applyVelocityRaw(bot, 0, 0);
            if (timer % 40 == 0) {
                float scanAngle = (random.nextFloat() - 0.5f) * 120;
                bot.setYRot(bot.getYRot() + scanAngle);
            }
        }
    }

    // --- KNOCKBACK & MOVEMENT UTILS ---
    public static void onBotKnockback(ServerPlayer bot) {
        knockbackGraceTicks.put(bot.getUUID(), 14);
    }

    private static void updateKnockbackState(ServerPlayer bot) {
        UUID id = bot.getUUID();
        Integer remaining = knockbackGraceTicks.get(id);
        if (remaining == null) {
            return;
        }
        if (!bot.isAlive() || bot.isRemoved() || remaining <= 1) {
            knockbackGraceTicks.remove(id);
            return;
        }
        // Preserve initial impulse through the first physics ticks before checking landing/decay
        if (remaining <= 11) {
            boolean landed = bot.onGround();
            boolean hurtEnded = bot.hurtTime <= 3;
            boolean slowed = bot.getDeltaMovement().horizontalDistanceSqr() <= 0.025;
            if (landed && (hurtEnded || slowed)) {
                knockbackGraceTicks.remove(id);
                return;
            }
        }
        knockbackGraceTicks.put(id, remaining - 1);
    }

    public static boolean isInKnockback(ServerPlayer bot) {
        return bot.syncVelocity || knockbackGraceTicks.containsKey(bot.getUUID());
    }

    public static void swingHand(ServerPlayer bot, InteractionHand hand) {
        SwingAnimation anim = bot.getItemInHand(hand).getAttackAnimation();
        bot.swing(hand, anim != null ? anim : SwingAnimation.DEFAULT, true);
    }

    public static void tryJump(ServerPlayer bot) {
        if (!isInKnockback(bot) && bot.onGround()) {
            bot.jumpFromGround();
        }
    }

    public static void cleanupBot(UUID botId) {
        if (botId == null) {
            return;
        }
        knockbackGraceTicks.remove(botId);
        equippedBots.remove(botId);
        botTargets.remove(botId);
        botStates.remove(botId);
        botClasses.remove(botId);
        formationTargets.remove(botId);
        forcedLookTargets.remove(botId);
        assembleTurnPreference.remove(botId);
        assembleBlockedTicks.remove(botId);
        windChargeCooldowns.remove(botId);
        blockPlaceCooldowns.remove(botId);
        pearlCooldowns.remove(botId);
        potionCooldowns.remove(botId);
        lastPositions.remove(botId);
        stuckTicks.remove(botId);
    }

    public static void applyVelocityRaw(ServerPlayer bot, double x, double z) {
        if (isInKnockback(bot)) {
            return;
        }
        Vec3 current = bot.getDeltaMovement();
        bot.setDeltaMovement(x, current.y, z);
    }

    private static void applySafeVelocity(ServerPlayer bot, double x, double z) {
        if (isInKnockback(bot)) {
            return;
        }
        if (x == 0 && z == 0) {
            bot.setDeltaMovement(0, bot.getDeltaMovement().y, 0);
            return;
        }
        if (!(bot.level() instanceof ServerLevel level)) {
            bot.setDeltaMovement(x, bot.getDeltaMovement().y, z);
            return;
        }
        if (isHorizontalMoveSafe(bot, level, x, z, 0.95)) {
            bot.setDeltaMovement(x, bot.getDeltaMovement().y, z);
        } else {
            bot.setDeltaMovement(0, bot.getDeltaMovement().y, 0);
        }
    }

    private static boolean moveSafelyWithSteering(ServerPlayer bot, ServerLevel level, double dirX, double dirZ, double speed, double distToTarget) {
        double maxLookahead = Math.min(0.95, Math.max(0.25, distToTarget));
        if (isHorizontalMoveSafe(bot, level, dirX * speed, dirZ * speed, maxLookahead)) {
            applyVelocityRaw(bot, dirX * speed, dirZ * speed);
            return true;
        }

        UUID id = bot.getUUID();
        int prefSign = assembleTurnPreference.getOrDefault(id, 1);
        double[] angleDegrees = {25, 50, 75, 100};

        for (double deg : angleDegrees) {
            for (int i = 0; i < 2; i++) {
                int sign = (i == 0) ? prefSign : -prefSign;
                double rad = Math.toRadians(deg * sign);
                double cos = Math.cos(rad);
                double sin = Math.sin(rad);
                double sx = dirX * cos - dirZ * sin;
                double sz = dirX * sin + dirZ * cos;
                if (isHorizontalMoveSafe(bot, level, sx * speed, sz * speed, 0.95)) {
                    assembleTurnPreference.put(id, sign);
                    applyVelocityRaw(bot, sx * speed, sz * speed);
                    return true;
                }
            }
        }

        applyVelocityRaw(bot, 0, 0);
        return false;
    }

    private static boolean isHorizontalMoveSafe(ServerPlayer bot, ServerLevel level, double velX, double velZ, double maxLookahead) {
        double horizSq = velX * velX + velZ * velZ;
        if (horizSq < 1.0E-8) {
            return true;
        }

        double len = Math.sqrt(horizSq);
        double nx = velX / len;
        double nz = velZ / len;
        boolean allowWaterEntry = level.containsAnyLiquid(bot.getBoundingBox());
        int effectiveMaxDrop = (!bot.onGround() && bot.fallDistance > 0.5f) ? 0 : MAX_SAFE_DROP;

        double firstLookahead = Math.min(0.45, maxLookahead);
        double[] lookaheads = (maxLookahead > firstLookahead + 0.05)
                ? new double[]{firstLookahead, maxLookahead}
                : new double[]{maxLookahead};
        for (double dist : lookaheads) {
            double checkX = bot.getX() + nx * dist;
            double checkZ = bot.getZ() + nz * dist;
            if (!isFootprintTraversable(level, bot, checkX, bot.getY(), checkZ, effectiveMaxDrop, allowWaterEntry)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isFootprintTraversable(ServerLevel level, ServerPlayer bot, double x, double currentY, double z, int maxDrop, boolean allowWaterEntry) {
        double centerStandY = findTraversableSurfaceY(level, x, currentY, z, maxDrop, allowWaterEntry);
        if (Double.isNaN(centerStandY)) {
            return false;
        }

        AABB box = bot.getDimensions(Pose.STANDING).makeBoundingBox(x, centerStandY, z);
        if (!level.noCollision(box)) {
            return false;
        }
        if (hasHazardInBox(level, box.inflate(0.05, 0.0, 0.05), allowWaterEntry)) {
            return false;
        }

        double r = 0.25;
        double[][] corners = {
                {x - r, z - r},
                {x + r, z - r},
                {x - r, z + r},
                {x + r, z + r}
        };
        for (double[] corner : corners) {
            double cornerY = findTraversableSurfaceY(level, corner[0], centerStandY, corner[1], maxDrop, allowWaterEntry);
            if (Double.isNaN(cornerY)) {
                return false;
            }
            if (hasHazardAtColumn(level, corner[0], centerStandY, corner[1], allowWaterEntry)) {
                return false;
            }
        }
        return true;
    }

    private static double findTraversableSurfaceY(ServerLevel level, double x, double refY, double z, int maxDrop, boolean allowWaterEntry) {
        int baseSupportY = Mth.floor(refY - 0.05);
        for (int dy = 1; dy >= -maxDrop; dy--) {
            int supportY = baseSupportY + dy;
            BlockPos supportPos = BlockPos.containing(x, supportY, z);
            BlockState supportState = level.getBlockState(supportPos);
            if (isDamagingBlock(supportState)) {
                continue;
            }
            if (!allowWaterEntry && !supportState.getFluidState().isEmpty()) {
                continue;
            }
            VoxelShape shape = supportState.getCollisionShape(level, supportPos);
            if (shape.isEmpty()) {
                continue;
            }
            double topOffset = shape.max(Direction.Axis.Y);
            if (topOffset <= 0.0 || topOffset > 1.0) {
                continue;
            }
            double standY = supportY + topOffset;
            if (!hasHazardAtColumn(level, x, standY, z, allowWaterEntry)) {
                return standY;
            }
        }
        return Double.NaN;
    }

    private static boolean canSafelyStepUp(ServerPlayer bot, ServerLevel level, double dirX, double dirZ) {
        double aheadX = bot.getX() + dirX * 0.75;
        double aheadZ = bot.getZ() + dirZ * 0.75;
        int nextSupportY = Mth.floor(bot.getY() - 0.05) + 1;
        double stepY = findValidFloorTopY(level, aheadX, nextSupportY, aheadZ);
        if (Double.isNaN(stepY)) {
            return false;
        }
        if (stepY - bot.getY() > 1.05 || stepY - bot.getY() < 0.25) {
            return false;
        }
        return isSafeStandingPosition(level, bot, aheadX, stepY, aheadZ);
    }

    public static boolean isHazardousBlock(BlockState state) {
        if (!state.getFluidState().isEmpty()) {
            return true;
        }
        return isDamagingBlock(state);
    }

    private static boolean isDamagingBlock(BlockState state) {
        if (state.getFluidState().is(FluidTags.LAVA)) {
            return true;
        }
        return state.is(BlockTags.FIRE)
                || state.is(BlockTags.CAMPFIRES)
                || state.is(Blocks.LAVA)
                || state.is(Blocks.LAVA_CAULDRON)
                || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.CACTUS)
                || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.POWDER_SNOW_CAULDRON)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.POINTED_DRIPSTONE)
                || state.is(Blocks.COBWEB);
    }

    private static boolean hasHazardInBox(ServerLevel level, AABB box, boolean allowWater) {
        if (!allowWater && level.containsAnyLiquid(box)) {
            return true;
        }
        int minX = Mth.floor(box.minX);
        int maxX = Mth.floor(box.maxX);
        int minY = Mth.floor(box.minY);
        int maxY = Mth.floor(box.maxY - 1.0E-4);
        int minZ = Mth.floor(box.minZ);
        int maxZ = Mth.floor(box.maxZ);

        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    BlockState state = level.getBlockState(new BlockPos(bx, by, bz));
                    if (allowWater ? isDamagingBlock(state) : isHazardousBlock(state)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasHazardAtColumn(ServerLevel level, double x, double standY, double z, boolean allowWater) {
        BlockPos feetPos = BlockPos.containing(x, standY + 0.05, z);
        BlockPos headPos = BlockPos.containing(x, standY + 1.05, z);
        BlockState feetState = level.getBlockState(feetPos);
        BlockState headState = level.getBlockState(headPos);
        if (allowWater) {
            return isDamagingBlock(feetState) || isDamagingBlock(headState);
        }
        return isHazardousBlock(feetState) || isHazardousBlock(headState);
    }

    private static double findValidFloorTopY(ServerLevel level, double x, int supportY, double z) {
        BlockPos supportPos = BlockPos.containing(x, supportY, z);
        BlockState supportState = level.getBlockState(supportPos);
        if (isHazardousBlock(supportState)) {
            return Double.NaN;
        }
        VoxelShape shape = supportState.getCollisionShape(level, supportPos);
        if (shape.isEmpty()) {
            return Double.NaN;
        }
        double topOffset = shape.max(Direction.Axis.Y);
        if (topOffset <= 0.0 || topOffset > 1.0) {
            return Double.NaN;
        }
        return supportY + topOffset;
    }

    public static boolean isSafeStandingPosition(ServerLevel level, ServerPlayer bot, double x, double y, double z) {
        AABB box = bot.getDimensions(Pose.STANDING).makeBoundingBox(x, y, z);
        if (!level.noCollision(box)) {
            return false;
        }
        if (hasHazardInBox(level, box.inflate(0.05, 0.0, 0.05), false)) {
            return false;
        }

        int centerSupportY = Mth.floor(y - 0.05);
        double centerTopY = findValidFloorTopY(level, x, centerSupportY, z);
        if (Double.isNaN(centerTopY) || Math.abs(centerTopY - y) > 0.15) {
            return false;
        }

        double r = 0.25;
        double[][] corners = {
                {x - r, z - r},
                {x + r, z - r},
                {x - r, z + r},
                {x + r, z + r}
        };
        for (double[] corner : corners) {
            double cornerY = findTraversableSurfaceY(level, corner[0], y, corner[1], MAX_SAFE_DROP, false);
            if (Double.isNaN(cornerY)) {
                return false;
            }
        }
        return true;
    }

    private static double findSafeColumnElevation(ServerLevel level, ServerPlayer bot, double x, double z, double refY, int verticalRange) {
        int baseSupportY = Mth.floor(refY - 0.05);
        for (int offset = 0; offset <= verticalRange; offset++) {
            int[] deltas = (offset == 0) ? new int[]{0} : new int[]{-offset, offset};
            for (int dy : deltas) {
                double standY = findValidFloorTopY(level, x, baseSupportY + dy, z);
                if (!Double.isNaN(standY) && isSafeStandingPosition(level, bot, x, standY, z)) {
                    return standY;
                }
            }
        }
        return Double.NaN;
    }

    private static Vec3 findSafeFormationTarget(ServerLevel level, ServerPlayer bot, double idealX, double refY, double idealZ, Set<BlockPos> claimedBlocks) {
        double exactY = findSafeColumnElevation(level, bot, idealX, idealZ, refY, VERTICAL_SEARCH_RANGE);
        if (!Double.isNaN(exactY)) {
            BlockPos claimedKey = BlockPos.containing(idealX, exactY, idealZ);
            if (claimedBlocks == null || claimedBlocks.add(claimedKey)) {
                return new Vec3(idealX, exactY, idealZ);
            }
        }

        BlockPos idealBlock = BlockPos.containing(idealX, refY, idealZ);
        double centerX = idealBlock.getX() + 0.5;
        double centerZ = idealBlock.getZ() + 0.5;
        double centeredY = findSafeColumnElevation(level, bot, centerX, centerZ, refY, VERTICAL_SEARCH_RANGE);
        if (!Double.isNaN(centeredY)) {
            BlockPos claimedKey = BlockPos.containing(centerX, centeredY, centerZ);
            if (claimedBlocks == null || claimedBlocks.add(claimedKey)) {
                return new Vec3(centerX, centeredY, centerZ);
            }
        }

        for (int radius = 1; radius <= FALLBACK_RADIUS; radius++) {
            List<int[]> ringOffsets = new ArrayList<>();
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == radius) {
                        ringOffsets.add(new int[]{dx, dz});
                    }
                }
            }
            ringOffsets.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));

            Vec3 bestInRing = null;
            double bestElevDiff = Double.MAX_VALUE;
            BlockPos bestKey = null;

            for (int[] offset : ringOffsets) {
                double cx = idealBlock.getX() + offset[0] + 0.5;
                double cz = idealBlock.getZ() + offset[1] + 0.5;
                double cy = findSafeColumnElevation(level, bot, cx, cz, refY, VERTICAL_SEARCH_RANGE);
                if (Double.isNaN(cy)) {
                    continue;
                }
                BlockPos key = BlockPos.containing(cx, cy, cz);
                if (claimedBlocks != null && claimedBlocks.contains(key)) {
                    continue;
                }
                double elevDiff = Math.abs(cy - refY);
                if (elevDiff < bestElevDiff) {
                    bestElevDiff = elevDiff;
                    bestInRing = new Vec3(cx, cy, cz);
                    bestKey = key;
                    if (elevDiff <= 1.0) {
                        break;
                    }
                }
            }

            if (bestInRing != null) {
                if (claimedBlocks != null && bestKey != null) {
                    claimedBlocks.add(bestKey);
                }
                return bestInRing;
            }
        }

        // Last-resort pass allowing shared safe blocks if army size exceeds unique nearby safe blocks
        if (claimedBlocks != null) {
            return findSafeFormationTarget(level, bot, idealX, refY, idealZ, null);
        }
        return null;
    }

    public static Vec3 getSeparation(ServerPlayer bot) {
        Vec3 force = Vec3.ZERO;
        ArmyConfig.BotClass myClass = botClasses.getOrDefault(bot.getUUID(), ArmyConfig.BotClass.CLASSIC);
        
        double myRadius = 2.5;
        double myWeight = 1.0;
        if (myClass == ArmyConfig.BotClass.MINECART) { myRadius = 5.5; myWeight = 2.5; }
        else if (myClass == ArmyConfig.BotClass.GROUND_MACE) { myRadius = 4.5; myWeight = 2.0; }
        else if (myClass == ArmyConfig.BotClass.ELYTRA_MACE) { myRadius = 4.0; myWeight = 1.5; }

        List<ServerPlayer> neighbors = bot.level().getEntitiesOfClass(ServerPlayer.class, bot.getBoundingBox().inflate(5.5), e -> e != bot);
        for (ServerPlayer neighbor : neighbors) {
            if (neighbor.getClass().getName().contains("Fake")) {
                ArmyConfig.BotClass nClass = botClasses.getOrDefault(neighbor.getUUID(), ArmyConfig.BotClass.CLASSIC);
                
                double nRadius = 2.5;
                double nWeight = 1.0;
                if (nClass == ArmyConfig.BotClass.MINECART) { nRadius = 5.5; nWeight = 2.5; }
                else if (nClass == ArmyConfig.BotClass.GROUND_MACE) { nRadius = 4.5; nWeight = 2.0; }
                else if (nClass == ArmyConfig.BotClass.ELYTRA_MACE) { nRadius = 4.0; nWeight = 1.5; }

                double effectiveRadius = Math.max(myRadius, nRadius);
                double combinedWeight = Math.max(myWeight, nWeight);
                
                Vec3 away = bot.position().subtract(neighbor.position());
                double dist = away.length();
                if (dist > 0 && dist < effectiveRadius) {
                    double strength = (1.0 - (dist / effectiveRadius)) * combinedWeight;
                    force = force.add(away.normalize().scale(strength));
                }
            }
        }
        // Increased scale to ensure bots forcefully push each other away and fan out into an arc
        return force.scale(0.85); 
    }

    public static Vec3 getRandomJitter(ServerPlayer bot) {
        if (bot.tickCount % 5 == 0) {
            double rx = (random.nextDouble() - 0.5) * 0.25;
            double rz = (random.nextDouble() - 0.5) * 0.25;
            return new Vec3(rx, 0, rz);
        }
        return Vec3.ZERO;
    }

    // --- GEAR LOGIC (Hotbar Updated) ---
    public static BotGearConfig getRepresentativeGearConfig(ArmyConfig config) {
        if (config == null) {
            return new BotGearConfig("diamond", "diamond", "diamond", "diamond", "diamond", true, false, true);
        }
        return switch (config.currentDifficulty) {
            case NOOB -> new BotGearConfig("diamond", "diamond", "diamond", "diamond", "diamond", false, false, false);
            case EASY -> new BotGearConfig("diamond", "diamond", "diamond", "diamond", "diamond", false, true, false);
            case MEDIUM, HARD -> new BotGearConfig("diamond", "diamond", "diamond", "diamond", "diamond", true, false, true);
            case ANUBIS -> new BotGearConfig("netherite", "netherite", "netherite", "netherite", "netherite", true, false, true);
            case CUSTOM -> new BotGearConfig(
                    config.customSettings.helmetMaterial,
                    config.customSettings.chestplateMaterial,
                    config.customSettings.leggingsMaterial,
                    config.customSettings.bootsMaterial,
                    config.customSettings.swordMaterial,
                    config.customSettings.prot4,
                    config.customSettings.randomProt,
                    config.customSettings.sharp5
            );
        };
    }

    public static ItemStack[] createDefaultLoadoutForEditor(HolderLookup.Provider registries, ArmyConfig.BotClass bClass, ArmyConfig config) {
        boolean isShieldUser = (bClass == ArmyConfig.BotClass.AXE || bClass == ArmyConfig.BotClass.CLASSIC);
        return generateDefaultLoadout(registries, bClass, getRepresentativeGearConfig(config), isShieldUser, true);
    }

    public static ItemStack[] generateDefaultLoadout(HolderLookup.Provider registries, ArmyConfig.BotClass bClass, BotGearConfig gear, boolean isShieldUser, boolean deterministic) {
        ItemStack[] layout = BotInventoryManager.createEmptyLayout();
        HolderLookup<Enchantment> registry = registries.lookupOrThrow(Registries.ENCHANTMENT);

        int totalTotems = ArmyConfigManager.getConfig().getTotemCount(bClass);
        int reserveTotems;
        if (isShieldUser) {
            layout[BotInventoryManager.OFFHAND_SLOT] = new ItemStack(Items.SHIELD);
            reserveTotems = totalTotems;
        } else if (totalTotems > 0) {
            layout[BotInventoryManager.OFFHAND_SLOT] = new ItemStack(Items.TOTEM_OF_UNDYING);
            reserveTotems = totalTotems - 1;
        } else {
            layout[BotInventoryManager.OFFHAND_SLOT] = ItemStack.EMPTY;
            reserveTotems = 0;
        }

        // Armor
        ItemStack helmet = new ItemStack(getArmorItem(gear.helmet(), EquipmentSlot.HEAD));
        ItemStack chest = new ItemStack(getArmorItem(gear.chestplate(), EquipmentSlot.CHEST));
        ItemStack legs = new ItemStack(getArmorItem(gear.leggings(), EquipmentSlot.LEGS));
        ItemStack boots = new ItemStack(getArmorItem(gear.boots(), EquipmentSlot.FEET));

        if (gear.maxEnchantArmor()) {
            addEnchants(helmet, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3) });
            addEnchants(chest, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3) });
            addEnchants(legs, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3) });
            addEnchants(boots, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3) });
        } else if (gear.randomProt()) {
            int protLevel = deterministic ? 3 : (random.nextBoolean() ? 3 : 2);
            addEnchants(helmet, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, protLevel) });
            addEnchants(chest, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, protLevel) });
            addEnchants(legs, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, protLevel) });
            addEnchants(boots, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, protLevel) });
        }

        layout[BotInventoryManager.HELMET_SLOT] = helmet;
        layout[BotInventoryManager.CHEST_SLOT] = chest;
        layout[BotInventoryManager.LEGS_SLOT] = legs;
        layout[BotInventoryManager.BOOTS_SLOT] = boots;

        // 0: Main Weapon
        Item mainWeaponItem = getSwordItem(gear.sword());
        EnchData[] weaponEnchants = new EnchData[] { new EnchData(Enchantments.SHARPNESS, 5) };

        ItemStack mainWeapon = new ItemStack(mainWeaponItem);
        if (bClass == ArmyConfig.BotClass.CRYSTAL) {
            if (gear.enchantSword()) {
                weaponEnchants = new EnchData[] { new EnchData(Enchantments.SHARPNESS, 5), new EnchData(Enchantments.KNOCKBACK, 1) };
            } else {
                weaponEnchants = new EnchData[] { new EnchData(Enchantments.KNOCKBACK, 1) };
            }
            addEnchants(mainWeapon, registry, weaponEnchants);
        } else if (gear.enchantSword()) {
            addEnchants(mainWeapon, registry, weaponEnchants);
        }
        layout[0] = mainWeapon;

        // 1: Gapples
        layout[1] = new ItemStack(Items.GOLDEN_APPLE, 64);

        // 2: Wind Charges
        layout[2] = new ItemStack(Items.WIND_CHARGE, 64);

        // 3: Pickaxe
        ItemStack pick = new ItemStack(Items.DIAMOND_PICKAXE);
        addEnchants(pick, registry, new EnchData[] {
                new EnchData(Enchantments.UNBREAKING, 3), new EnchData(Enchantments.MENDING, 1),
                new EnchData(Enchantments.EFFICIENCY, 5), new EnchData(Enchantments.SILK_TOUCH, 1)
        });
        layout[3] = pick;

        // 4: Axe / Mace
        if (bClass == ArmyConfig.BotClass.GROUND_MACE || bClass == ArmyConfig.BotClass.ELYTRA_MACE) {
            ItemStack mace = new ItemStack(Items.MACE);
            addEnchants(mace, registry, new EnchData[] {
                    new EnchData(Enchantments.DENSITY, 3), new EnchData(Enchantments.UNBREAKING, 3)
            });
            layout[4] = mace;
        } else {
            ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
            addEnchants(axe, registry, new EnchData[] {
                    new EnchData(Enchantments.SHARPNESS, 5), new EnchData(Enchantments.UNBREAKING, 3),
                    new EnchData(Enchantments.MENDING, 1)
            });
            layout[4] = axe;
        }

        // 5: Ender Pearls (For Escape)
        layout[5] = new ItemStack(Items.ENDER_PEARL, 16);

        // 8: Obsidian (For Block Boost)
        layout[8] = new ItemStack(Items.OBSIDIAN, 64);

        // Inventory Extras
        layout[13] = reserveTotems > 0 ? new ItemStack(Items.TOTEM_OF_UNDYING, reserveTotems) : ItemStack.EMPTY;
        layout[14] = new ItemStack(Items.WATER_BUCKET, 1);
        layout[15] = new ItemStack(Items.COBWEB, 64);

        if (bClass == ArmyConfig.BotClass.CRYSTAL) {
            layout[7] = new ItemStack(Items.END_CRYSTAL, 64);
        } else if (bClass == ArmyConfig.BotClass.SWORD) {
            layout[6] = createPotion(Potions.STRONG_SWIFTNESS, 64);
            layout[7] = createPotion(Potions.STRONG_STRENGTH, 64);
        } else if (bClass == ArmyConfig.BotClass.ELYTRA_MACE) {
            layout[6] = new ItemStack(Items.FIREWORK_ROCKET, 64);
            ItemStack elytra = new ItemStack(Items.ELYTRA);
            addEnchants(elytra, registry, new EnchData[] { new EnchData(Enchantments.UNBREAKING, 3), new EnchData(Enchantments.MENDING, 1) });
            layout[9] = elytra;
        } else if (bClass == ArmyConfig.BotClass.MINECART) {
            ItemStack flameBow = new ItemStack(Items.BOW);
            addEnchants(flameBow, registry, new EnchData[] {
                new EnchData(Enchantments.FLAME, 1),
                new EnchData(Enchantments.INFINITY, 1),
                new EnchData(Enchantments.POWER, 5)
            });
            layout[6] = flameBow;
            layout[7] = new ItemStack(Items.TNT_MINECART, 64);
            layout[8] = new ItemStack(Items.RAIL, 64);
            layout[3] = new ItemStack(Items.COBBLESTONE, 64);
            layout[16] = new ItemStack(Items.ARROW, 1);

            layout[9] = new ItemStack(Items.TNT_MINECART, 64);
            layout[10] = new ItemStack(Items.TNT_MINECART, 64);
            layout[11] = new ItemStack(Items.TNT_MINECART, 64);
            layout[12] = new ItemStack(Items.RAIL, 64);
        }

        return layout;
    }

    public static void equipBot(ServerPlayer bot, String helmetMat, String chestplateMat, String leggingsMat, String bootsMat, String swordMat, boolean maxEnchantArmor, boolean randomProt, boolean enchantSword) {
        if (!(bot.level() instanceof ServerLevel world)) return;

        bot.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);

        ArmyConfig.BotClass bClass = botClasses.getOrDefault(bot.getUUID(), ArmyConfig.BotClass.CLASSIC);
        ItemStack[] customLayout = BotInventoryManager.getCustomLayout(world.registryAccess(), bClass);

        ItemStack[] layoutToApply;
        if (customLayout != null) {
            layoutToApply = customLayout;
        } else {
            boolean isShieldUser;
            if (bClass == ArmyConfig.BotClass.SWORD || bClass == ArmyConfig.BotClass.CRYSTAL || bClass == ArmyConfig.BotClass.GROUND_MACE || bClass == ArmyConfig.BotClass.ELYTRA_MACE) {
                isShieldUser = false;
            } else if (bClass == ArmyConfig.BotClass.AXE) {
                isShieldUser = true;
            } else {
                isShieldUser = (Math.abs(bot.getUUID().hashCode()) % 2) == 0;
            }
            BotGearConfig gear = new BotGearConfig(helmetMat, chestplateMat, leggingsMat, bootsMat, swordMat, maxEnchantArmor, randomProt, enchantSword);
            layoutToApply = generateDefaultLoadout(world.registryAccess(), bClass, gear, isShieldUser, false);
        }

        for (int i = 0; i < BotInventoryManager.MAIN_SLOTS; i++) {
            bot.getInventory().setItem(i, layoutToApply[i] == null ? ItemStack.EMPTY : layoutToApply[i].copy());
        }
        bot.setItemSlot(EquipmentSlot.HEAD, layoutToApply[BotInventoryManager.HELMET_SLOT] == null ? ItemStack.EMPTY : layoutToApply[BotInventoryManager.HELMET_SLOT].copy());
        bot.setItemSlot(EquipmentSlot.CHEST, layoutToApply[BotInventoryManager.CHEST_SLOT] == null ? ItemStack.EMPTY : layoutToApply[BotInventoryManager.CHEST_SLOT].copy());
        bot.setItemSlot(EquipmentSlot.LEGS, layoutToApply[BotInventoryManager.LEGS_SLOT] == null ? ItemStack.EMPTY : layoutToApply[BotInventoryManager.LEGS_SLOT].copy());
        bot.setItemSlot(EquipmentSlot.FEET, layoutToApply[BotInventoryManager.BOOTS_SLOT] == null ? ItemStack.EMPTY : layoutToApply[BotInventoryManager.BOOTS_SLOT].copy());
        bot.setItemSlot(EquipmentSlot.OFFHAND, layoutToApply[BotInventoryManager.OFFHAND_SLOT] == null ? ItemStack.EMPTY : layoutToApply[BotInventoryManager.OFFHAND_SLOT].copy());

        if (!selectSwordOrWeapon(bot)) {
            setSelectedSlot(bot, 0);
        }
    }

    // --- INVENTORY LOOKUP HELPERS (Position-Independent) ---

    public static int findItemSlot(ServerPlayer bot, Item item) {
        return findItemSlot(bot, stack -> stack.is(item));
    }

    public static int findItemSlot(ServerPlayer bot, Predicate<ItemStack> predicate) {
        Inventory inv = bot.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && predicate.test(stack)) {
                return i;
            }
        }
        return -1;
    }

    public static int findHotbarSlot(ServerPlayer bot, Predicate<ItemStack> predicate) {
        Inventory inv = bot.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && predicate.test(stack)) {
                return i;
            }
        }
        return -1;
    }

    public static boolean hasItem(ServerPlayer bot, Predicate<ItemStack> predicate) {
        return findItemSlot(bot, predicate) >= 0;
    }

    public static boolean selectItem(ServerPlayer bot, Item item) {
        return selectItem(bot, stack -> stack.is(item));
    }

    /**
     * Selects a hotbar slot containing a matching stack. If the stack is in the main inventory (9-35)
     * and an empty hotbar slot (0-8) exists, moves it there without overwriting any existing hotbar slot.
     */
    public static boolean selectItem(ServerPlayer bot, Predicate<ItemStack> predicate) {
        ItemStack current = bot.getMainHandItem();
        if (!current.isEmpty() && predicate.test(current)) {
            return true;
        }

        int hotbarSlot = findHotbarSlot(bot, predicate);
        if (hotbarSlot >= 0) {
            setSelectedSlot(bot, hotbarSlot);
            return true;
        }

        Inventory inv = bot.getInventory();
        for (int i = 9; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && predicate.test(stack)) {
                for (int h = 0; h < 9; h++) {
                    if (inv.getItem(h).isEmpty()) {
                        inv.setItem(h, stack.copy());
                        inv.setItem(i, ItemStack.EMPTY);
                        setSelectedSlot(bot, h);
                        return true;
                    }
                }
                return false;
            }
        }
        return false;
    }

    public static boolean selectSwordOrWeapon(ServerPlayer bot) {
        if (selectItem(bot, stack -> stack.is(ItemTags.SWORDS))) {
            return true;
        }
        if (selectItem(bot, stack -> stack.is(ItemTags.AXES))) {
            return true;
        }
        return selectItem(bot, stack -> stack.is(Items.MACE));
    }

    public static boolean selectAxe(ServerPlayer bot) {
        return selectItem(bot, stack -> stack.is(ItemTags.AXES));
    }

    public static boolean selectMace(ServerPlayer bot) {
        return selectItem(bot, Items.MACE);
    }

    public static boolean selectBow(ServerPlayer bot) {
        return selectItem(bot, Items.BOW);
    }

    public static boolean selectFood(ServerPlayer bot) {
        if (selectItem(bot, Items.GOLDEN_APPLE)) {
            return true;
        }
        return selectItem(bot, Items.ENCHANTED_GOLDEN_APPLE);
    }

    public static boolean selectBlock(ServerPlayer bot) {
        if (selectItem(bot, Items.OBSIDIAN)) {
            return true;
        }
        if (selectItem(bot, Items.COBBLESTONE)) {
            return true;
        }
        return selectItem(bot, stack -> stack.getItem() instanceof BlockItem bi
                && !stack.is(ItemTags.RAILS)
                && !isHazardousBlock(bi.getBlock().defaultBlockState()));
    }

    public static boolean selectRail(ServerPlayer bot) {
        return selectItem(bot, stack -> stack.is(ItemTags.RAILS));
    }

    public static boolean hasArrows(ServerPlayer bot) {
        return hasItem(bot, stack -> stack.is(ItemTags.ARROWS));
    }

    public static boolean selectSplashPotion(ServerPlayer bot, Holder<MobEffect> effect) {
        return selectItem(bot, stack -> isSplashPotionWithEffect(stack, effect));
    }

    public static boolean isSplashPotionWithEffect(ItemStack stack, Holder<MobEffect> effect) {
        if (stack.isEmpty() || !stack.is(Items.SPLASH_POTION)) {
            return false;
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) {
            return false;
        }
        for (MobEffectInstance inst : contents.getAllEffects()) {
            if (inst.getEffect().equals(effect)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Moves one Totem of Undying from any inventory slot (0-35) to the bot's offhand when the offhand is empty.
     * Never replaces an existing offhand item (including a shield or active totem) or fabricates totems.
     */
    public static void refillTotem(ServerPlayer bot) {
        ItemStack offhand = bot.getOffhandItem();
        if (!offhand.isEmpty()) {
            return;
        }

        int slot = findItemSlot(bot, Items.TOTEM_OF_UNDYING);
        if (slot < 0) {
            return;
        }

        ItemStack reserve = bot.getInventory().getItem(slot);
        if (reserve.isEmpty() || !reserve.is(Items.TOTEM_OF_UNDYING)) {
            return;
        }

        ItemStack transferred = reserve.split(1);
        if (reserve.isEmpty()) {
            bot.getInventory().setItem(slot, ItemStack.EMPTY);
        }
        bot.setItemSlot(EquipmentSlot.OFFHAND, transferred);
    }

    record EnchData(ResourceKey<Enchantment> key, int level) {}

    private static void addEnchants(ItemStack stack, HolderLookup<Enchantment> registry, EnchData[] enchants) {
        ItemEnchantments existing = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        ItemEnchantments.Mutable builder = new ItemEnchantments.Mutable(existing);
        for (EnchData data : enchants) {
            Holder<Enchantment> entry = registry.getOrThrow(data.key);
            builder.set(entry, data.level);
        }
        stack.set(DataComponents.ENCHANTMENTS, builder.toImmutable());
    }

    private static ItemStack createPotion(Holder<net.minecraft.world.item.alchemy.Potion> potionEntry, int count) {
        ItemStack potion = new ItemStack(Items.SPLASH_POTION, count);
        potion.set(DataComponents.POTION_CONTENTS, new PotionContents(potionEntry));
        return potion;
    }

    public static void setSelectedSlot(ServerPlayer bot, int slot) {
        bot.getInventory().setSelectedSlot(slot);
    }

    public static int getSelectedSlot(ServerPlayer bot) {
        return bot.getInventory().getSelectedSlot();
    }

    private static Item getArmorItem(String material, EquipmentSlot slot) {
        if (material == null) material = "diamond";
        material = material.toLowerCase();
        switch (slot) {
            case HEAD:
                return switch(material) {
                    case "netherite" -> Items.NETHERITE_HELMET;
                    case "iron" -> Items.IRON_HELMET;
                    case "gold" -> Items.GOLDEN_HELMET;
                    case "leather" -> Items.LEATHER_HELMET;
                    case "chainmail" -> Items.CHAINMAIL_HELMET;
                    default -> Items.DIAMOND_HELMET;
                };
            case CHEST:
                return switch(material) {
                    case "netherite" -> Items.NETHERITE_CHESTPLATE;
                    case "iron" -> Items.IRON_CHESTPLATE;
                    case "gold" -> Items.GOLDEN_CHESTPLATE;
                    case "leather" -> Items.LEATHER_CHESTPLATE;
                    case "chainmail" -> Items.CHAINMAIL_CHESTPLATE;
                    default -> Items.DIAMOND_CHESTPLATE;
                };
            case LEGS:
                return switch(material) {
                    case "netherite" -> Items.NETHERITE_LEGGINGS;
                    case "iron" -> Items.IRON_LEGGINGS;
                    case "gold" -> Items.GOLDEN_LEGGINGS;
                    case "leather" -> Items.LEATHER_LEGGINGS;
                    case "chainmail" -> Items.CHAINMAIL_LEGGINGS;
                    default -> Items.DIAMOND_LEGGINGS;
                };
            case FEET:
                return switch(material) {
                    case "netherite" -> Items.NETHERITE_BOOTS;
                    case "iron" -> Items.IRON_BOOTS;
                    case "gold" -> Items.GOLDEN_BOOTS;
                    case "leather" -> Items.LEATHER_BOOTS;
                    case "chainmail" -> Items.CHAINMAIL_BOOTS;
                    default -> Items.DIAMOND_BOOTS;
                };
            default: return Items.DIAMOND_HELMET;
        }
    }

    private static Item getSwordItem(String material) {
        if (material == null) material = "diamond";
        return switch(material.toLowerCase()) {
            case "netherite" -> Items.NETHERITE_SWORD;
            case "iron" -> Items.IRON_SWORD;
            case "gold" -> Items.GOLDEN_SWORD;
            case "stone" -> Items.STONE_SWORD;
            case "wooden" -> Items.WOODEN_SWORD;
            default -> Items.DIAMOND_SWORD;
        };
    }

    public static void arrangeFormation(net.minecraft.server.level.ServerPlayer commander, java.util.List<net.minecraft.server.level.ServerPlayer> bots, ArmyConfig.AssemblyPattern pattern) {
        if (bots.isEmpty()) return;
        formationTargets.clear();
        assembleBlockedTicks.clear();
        assembleTurnPreference.clear();
        Vec3 center = commander.position();
        
        assemblyYRot = commander.getYRot();
        double fX = -Math.sin(assemblyYRot * Math.PI / 180.0);
        double fZ = Math.cos(assemblyYRot * Math.PI / 180.0);
        Vec3 dir = new Vec3(fX, 0, fZ).normalize();
        Vec3 right = new Vec3(-dir.z, 0, dir.x).normalize();
        
        double spacing = 2.0;
        int n = bots.size();
        Set<BlockPos> claimedBlocks = new HashSet<>();
        
        for (int i = 0; i < n; i++) {
            net.minecraft.server.level.ServerPlayer bot = bots.get(i);
            double offsetX = 0;
            double offsetZ = 0;
            
            switch (pattern) {
                case LINE:
                    offsetX = (i - (n - 1) / 2.0) * spacing;
                    offsetZ = 4.0;
                    break;
                case SQUARE:
                    int perimeter = n;
                    int side = (int) Math.ceil(perimeter / 4.0) + 1;
                    if (side < 2) side = 2;
                    double sideLen = (side - 1) * spacing;
                    
                    int edge = i / (side - 1);
                    int pos = i % (side - 1);
                    if (edge == 0) { offsetX = pos * spacing; offsetZ = 0; }
                    else if (edge == 1) { offsetX = sideLen; offsetZ = pos * spacing; }
                    else if (edge == 2) { offsetX = sideLen - pos * spacing; offsetZ = sideLen; }
                    else { offsetX = 0; offsetZ = sideLen - pos * spacing; }
                    
                    offsetX -= sideLen / 2.0;
                    offsetZ += 4.0;
                    break;
                case FILLED_SQUARE:
                    int cols = (int) Math.ceil(Math.sqrt(n));
                    int r = i / cols;
                    int c = i % cols;
                    offsetX = (c - (cols - 1) / 2.0) * spacing;
                    offsetZ = r * spacing + 4.0;
                    break;
                case TRIANGLE:
                    if (i == 0) { offsetX = 0; offsetZ = 4.0; }
                    else {
                        int row = (i + 1) / 2;
                        offsetX = ((i % 2 == 1) ? -1 : 1) * row * spacing;
                        offsetZ = row * spacing + 4.0;
                    }
                    break;
                case FILLED_TRIANGLE:
                    // Enforce upper limit internally or just use the math (the math naturally scales, but user asked for limit)
                    if (n > 40) {
                        // Fallback to FILLED_SQUARE for massive armies if they choose filled triangle
                        int fCols = (int) Math.ceil(Math.sqrt(n));
                        int fR = i / fCols;
                        int fC = i % fCols;
                        offsetX = (fC - (fCols - 1) / 2.0) * spacing;
                        offsetZ = fR * spacing + 4.0;
                    } else {
                        // Quadratic formula to find row
                        int tr = (int) (Math.sqrt(8 * i + 1) - 1) / 2;
                        int tc = i - (tr * (tr + 1)) / 2;
                        offsetX = (tc - tr / 2.0) * spacing;
                        offsetZ = tr * spacing + 4.0;
                    }
                    break;
            }
            
            Vec3 idealPos = center.add(right.scale(offsetX)).add(dir.scale(offsetZ));
            ServerLevel level = (ServerLevel) bot.level();
            Vec3 safeTarget = findSafeFormationTarget(level, bot, idealPos.x, center.y, idealPos.z, claimedBlocks);

            if (safeTarget != null) {
                formationTargets.put(bot.getUUID(), safeTarget);
                botStates.put(bot.getUUID(), State.ASSEMBLE);
            } else {
                Godeyearmy.LOGGER.warn("No safe formation destination found near ({}, {}, {}) for bot {}; keeping bot idle.",
                        idealPos.x, center.y, idealPos.z, bot.getName().getString());
                botStates.put(bot.getUUID(), State.IDLE);
                applyVelocityRaw(bot, 0, 0);
                bot.setSprinting(false);
            }
        }
    }
}
