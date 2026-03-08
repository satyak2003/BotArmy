package com.godeyearmy.ai;

import net.minecraft.command.argument.EntityAnchorArgumentType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potions;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public class ArmyAI {

    public enum State {
        IDLE, PATROL, ATTACK
    }

    public static UUID targetUUID = null;
    public static Map<UUID, State> botStates = new HashMap<>();

    // --- STUCK DETECTION & COOLDOWNS ---
    private static final Map<UUID, Long> windChargeCooldowns = new HashMap<>();
    private static final Map<UUID, Long> blockPlaceCooldowns = new HashMap<>();
    private static final Map<UUID, Long> pearlCooldowns = new HashMap<>();

    // Tracks where the bot was 1 second ago to detect if it's stuck
    private static final Map<UUID, Vec3d> lastPositions = new HashMap<>();
    private static final Map<UUID, Integer> stuckTicks = new HashMap<>();

    private static final Random random = new Random();

    public static void tick(ServerPlayerEntity bot) {
        if (bot.getMainHandStack().isEmpty()) equipBot(bot);

        botStates.putIfAbsent(bot.getUuid(), State.IDLE);
        State currentState = botStates.get(bot.getUuid());

        LivingEntity target = null;
        if (targetUUID != null) {
            Entity entity = bot.getEntityWorld().getEntity(targetUUID);
            if (entity instanceof LivingEntity) target = (LivingEntity) entity;
        }

        if (currentState == State.ATTACK && target != null && target.isAlive() && target.getEntityWorld() == bot.getEntityWorld()) {
            handleCombat(bot, target);
        } else if (currentState == State.PATROL) {
            handlePatrol(bot);
        } else {
            handleIdle(bot);
        }
    }

    private static void handleIdle(ServerPlayerEntity bot) {
        bot.setVelocity(0, bot.getVelocity().y, 0);
        if (bot.age % 60 == 0 && random.nextInt(3) == 0) {
            float lookChange = (random.nextFloat() - 0.5f) * 60;
            bot.setYaw(bot.getYaw() + lookChange);
        }
    }

    private static void handleCombat(ServerPlayerEntity bot, LivingEntity target) {
        double dist = bot.distanceTo(target);
        boolean lowHealth = bot.getHealth() < 8.0f;
        long time = bot.getEntityWorld().getTime();

        // --- STUCK DETECTION LOGIC ---
        // Update position tracker every 20 ticks (1 second)
        if (bot.age % 20 == 0) {
            Vec3d lastPos = lastPositions.get(bot.getUuid());
            // If we haven't moved much (< 1.0 block) but we are trying to chase
            if (lastPos != null && lastPos.distanceTo(bot.getEntityPos()) < 1.0 && dist > 3.0) {
                stuckTicks.merge(bot.getUuid(), 1, Integer::sum);
            } else {
                stuckTicks.put(bot.getUuid(), 0); // Reset if moving fine
            }
            lastPositions.put(bot.getUuid(), bot.getEntityPos());
        }

        int stuckCount = stuckTicks.getOrDefault(bot.getUuid(), 0);
        boolean isStuckInWater = bot.isTouchingWater() && !target.isTouchingWater();
        boolean isStuckInHole = stuckCount >= 2; // Stuck for 2+ seconds

        // --- 0. ESCAPE LOGIC (Pearls / Wind Charge) ---

        // A. ENDER PEARL ESCAPE (If Stuck in Water or Hole)
        if ((isStuckInWater || isStuckInHole) && dist > 5.0) {
            long lastPearl = pearlCooldowns.getOrDefault(bot.getUuid(), 0L);
            if ((time - lastPearl) > 60) { // 3s Cooldown
                // Switch to Pearls (Slot 5)
                if (getSelectedSlot(bot) != 5) setSelectedSlot(bot, 5);

                // Look at target but aim UP (-45 degrees pitch) to throw out of hole
                bot.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, target.getEyePos());
                bot.setPitch(-45.0f);

                // Throw
                bot.getMainHandStack().use(bot.getEntityWorld(), bot, Hand.MAIN_HAND);
                bot.swingHand(Hand.MAIN_HAND);

                pearlCooldowns.put(bot.getUuid(), time);
                stuckTicks.put(bot.getUuid(), 0); // Reset stuck counter
                return; // Action taken, skip rest
            }
        }

        // B. WIND CHARGE JUMP (If blocked by wall & target is high)
        double yDiff = target.getY() - bot.getY();
        long lastCharge = windChargeCooldowns.getOrDefault(bot.getUuid(), 0L);
        boolean canUseCharge = (time - lastCharge) > 40;

        if (yDiff > 2.5 && dist < 5.0 && bot.horizontalCollision && canUseCharge) {
            if (getSelectedSlot(bot) != 2) setSelectedSlot(bot, 2);
            bot.setPitch(90.0f); // Look down
            bot.getMainHandStack().use(bot.getEntityWorld(), bot, Hand.MAIN_HAND);
            bot.swingHand(Hand.MAIN_HAND);
            windChargeCooldowns.put(bot.getUuid(), time);
            return;
        }

        // --- 1. HEALING ---
        if (lowHealth) {
            if (dist < 3.5) { // Cornered
                if (getSelectedSlot(bot) != 0) setSelectedSlot(bot, 0);
                bot.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, target.getEyePos());
                if (bot.getAttackCooldownProgress(0.0f) >= 0.8f) {
                    bot.swingHand(Hand.MAIN_HAND);
                    bot.attack(target);
                }
                return;
            }

            if (getSelectedSlot(bot) != 1) setSelectedSlot(bot, 1);
            if (!bot.isUsingItem()) bot.setCurrentHand(Hand.MAIN_HAND);

            Vec3d awayDir = bot.getEntityPos().subtract(target.getEntityPos()).normalize();
            Vec3d lookTarget = bot.getEntityPos().add(awayDir.multiply(5));
            bot.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, lookTarget);

            Vec3d sep = getSeparation(bot);
            applyVelocityRaw(bot, (awayDir.x + sep.x) * 0.45, (awayDir.z + sep.z) * 0.45);
            bot.setSprinting(true);

            if (bot.horizontalCollision && bot.isOnGround()) bot.jump();
            return;
        }

        // --- 2. ATTACK ---
        if (getSelectedSlot(bot) != 0) setSelectedSlot(bot, 0);

        boolean isAttackReady = bot.getAttackCooldownProgress(0.0f) >= 1.0f;
        boolean isShieldUser = (Math.abs(bot.getUuid().hashCode()) % 2) == 0;

        if (isShieldUser) {
            ItemStack offhand = bot.getOffHandStack();
            if (offhand.getItem() == Items.SHIELD) {
                if (!bot.isUsingItem() && !isAttackReady && random.nextFloat() < 0.3f) {
                    bot.setCurrentHand(Hand.OFF_HAND);
                } else if (isAttackReady && bot.isBlocking()) {
                    bot.clearActiveItem();
                }
            }
        }

        bot.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, target.getEyePos());
        Vec3d separation = getSeparation(bot);
        Vec3d jitter = getRandomJitter(bot);

        if (dist > 3.0) {
            Vec3d dir = target.getEntityPos().subtract(bot.getEntityPos()).normalize();
            double moveX = dir.x * 0.28 + separation.x * 0.3 + jitter.x;
            double moveZ = dir.z * 0.28 + separation.z * 0.3 + jitter.z;
            applyVelocityRaw(bot, moveX, moveZ);
            bot.setSprinting(true);
            if (bot.horizontalCollision && bot.isOnGround()) bot.jump();
        } else {
            applyVelocityRaw(bot, separation.x * 0.15 + jitter.x, separation.z * 0.15 + jitter.z);
            bot.setSprinting(false);
            if (isAttackReady) {
                if (bot.isBlocking()) bot.clearActiveItem();
                if (bot.isOnGround() && random.nextBoolean()) bot.jump();
                bot.swingHand(Hand.MAIN_HAND);
                bot.attack(target);
            }
        }

        // "Sweaty" Block Place Logic (Occasional)
        boolean isSweaty = (Math.abs(bot.getUuid().hashCode()) % 4) == 0;
        long lastBlock = blockPlaceCooldowns.getOrDefault(bot.getUuid(), 0L);
        if (isSweaty && dist > 6.0 && bot.isSprinting() && (time - lastBlock) > 20) {
            if (bot.isOnGround() && random.nextFloat() < 0.15f) {
                bot.jump();
                int prevSlot = getSelectedSlot(bot);
                setSelectedSlot(bot, 8); // Slot 8 = Obsidian
                BlockPos placePos = bot.getBlockPos().down();
                if (bot.getEntityWorld().getBlockState(placePos).isAir()) {
                    bot.interactionManager.interactBlock(bot, bot.getEntityWorld(), bot.getMainHandStack(), Hand.MAIN_HAND,
                            new BlockHitResult(Vec3d.ofCenter(placePos), Direction.UP, placePos, false));
                    bot.swingHand(Hand.MAIN_HAND);
                }
                setSelectedSlot(bot, prevSlot);
                blockPlaceCooldowns.put(bot.getUuid(), time);
            }
        }
    }

    private static void handlePatrol(ServerPlayerEntity bot) {
        long cycleLength = 200;
        long uniqueOffset = bot.getUuid().hashCode();
        long timer = (bot.getEntityWorld().getTime() + uniqueOffset) % cycleLength;

        if (timer < 60) {
            long currentCycleSeed = (bot.getEntityWorld().getTime() + uniqueOffset) / cycleLength;
            Random cycleRandom = new Random(currentCycleSeed);
            double angle = Math.toRadians(cycleRandom.nextInt(360));
            double speed = 0.12;
            Vec3d separation = getSeparation(bot);
            applySafeVelocity(bot, Math.cos(angle) * speed + separation.x, Math.sin(angle) * speed + separation.z);
            Vec3d lookPos = bot.getEntityPos().add(Math.cos(angle) * 5, 0, Math.sin(angle) * 5);
            bot.lookAt(EntityAnchorArgumentType.EntityAnchor.EYES, lookPos);
            if (bot.horizontalCollision && bot.isOnGround()) bot.jump();
        } else {
            applyVelocityRaw(bot, 0, 0);
            if (timer % 40 == 0) {
                float scanAngle = (random.nextFloat() - 0.5f) * 120;
                bot.setYaw(bot.getYaw() + scanAngle);
            }
        }
    }

    // --- MOVEMENT UTILS ---
    private static void applyVelocityRaw(ServerPlayerEntity bot, double x, double z) {
        Vec3d current = bot.getVelocity();
        bot.setVelocity(x, current.y, z);
    }

    private static void applySafeVelocity(ServerPlayerEntity bot, double x, double z) {
        if (x == 0 && z == 0) { bot.setVelocity(0, bot.getVelocity().y, 0); return; }
        Vec3d currentPos = bot.getEntityPos();
        Vec3d moveVec = new Vec3d(x, 0, z).normalize().multiply(1.0);
        BlockPos nextBlockPos = BlockPos.ofFloored(currentPos.add(moveVec));
        BlockPos groundBelowNext = nextBlockPos.down();
        boolean isLedge = bot.getEntityWorld().getBlockState(groundBelowNext).isAir() && bot.isOnGround();
        if (isLedge) { bot.setVelocity(0, bot.getVelocity().y, 0); }
        else { bot.setVelocity(x, bot.getVelocity().y, z); }
    }

    private static Vec3d getSeparation(ServerPlayerEntity bot) {
        Vec3d force = Vec3d.ZERO;
        List<ServerPlayerEntity> neighbors = bot.getEntityWorld().getEntitiesByClass(ServerPlayerEntity.class, bot.getBoundingBox().expand(2.5), e -> e != bot);
        for (ServerPlayerEntity neighbor : neighbors) {
            if (neighbor.getClass().getName().contains("Fake")) {
                Vec3d away = bot.getEntityPos().subtract(neighbor.getEntityPos());
                double dist = away.length();
                if (dist < 2.5) { force = force.add(away.normalize().multiply(1.0 - (dist / 2.5))); }
            }
        }
        return force.multiply(0.35);
    }

    private static Vec3d getRandomJitter(ServerPlayerEntity bot) {
        if (bot.age % 10 == 0) {
            double rx = (random.nextDouble() - 0.5) * 0.05;
            double rz = (random.nextDouble() - 0.5) * 0.05;
            return new Vec3d(rx, 0, rz);
        }
        return Vec3d.ZERO;
    }

    // --- GEAR LOGIC (Hotbar Updated) ---
    private static void equipBot(ServerPlayerEntity bot) {
        if (!(bot.getEntityWorld() instanceof ServerWorld world)) return;
        Registry<Enchantment> registry = world.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);

        boolean isShieldUser = (Math.abs(bot.getUuid().hashCode()) % 2) == 0;
        if (isShieldUser) {
            bot.equipStack(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        } else {
            bot.equipStack(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        }

        // Armor
        ItemStack helmet = new ItemStack(Items.DIAMOND_HELMET);
        addEnchants(helmet, registry, new EnchData[] {
                new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3),
                new EnchData(Enchantments.MENDING, 1), new EnchData(Enchantments.AQUA_AFFINITY, 1),
                new EnchData(Enchantments.RESPIRATION, 3)
        });
        bot.equipStack(EquipmentSlot.HEAD, helmet);

        ItemStack chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
        addEnchants(chest, registry, new EnchData[] {
                new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3),
                new EnchData(Enchantments.MENDING, 1)
        });
        bot.equipStack(EquipmentSlot.CHEST, chest);

        ItemStack legs = new ItemStack(Items.DIAMOND_LEGGINGS);
        addEnchants(legs, registry, new EnchData[] {
                new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3),
                new EnchData(Enchantments.MENDING, 1), new EnchData(Enchantments.SWIFT_SNEAK, 2)
        });
        bot.equipStack(EquipmentSlot.LEGS, legs);

        ItemStack boots = new ItemStack(Items.DIAMOND_BOOTS);
        addEnchants(boots, registry, new EnchData[] {
                new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3),
                new EnchData(Enchantments.MENDING, 1), new EnchData(Enchantments.FEATHER_FALLING, 4),
                new EnchData(Enchantments.SOUL_SPEED, 1), new EnchData(Enchantments.DEPTH_STRIDER, 3)
        });
        bot.equipStack(EquipmentSlot.FEET, boots);

        // --- HOTBAR ---
        // 0: Sword
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        addEnchants(sword, registry, new EnchData[] {
                new EnchData(Enchantments.SHARPNESS, 4), new EnchData(Enchantments.UNBREAKING, 3),
                new EnchData(Enchantments.MENDING, 1), new EnchData(Enchantments.LOOTING, 3),
                new EnchData(Enchantments.KNOCKBACK, 1)
        });
        bot.getInventory().setStack(0, sword);

        // 1: Gapples
        bot.getInventory().setStack(1, new ItemStack(Items.GOLDEN_APPLE, 64));

        // 2: Wind Charges
        bot.getInventory().setStack(2, new ItemStack(Items.WIND_CHARGE, 64));

        // 3: Pickaxe
        ItemStack pick = new ItemStack(Items.DIAMOND_PICKAXE);
        addEnchants(pick, registry, new EnchData[] {
                new EnchData(Enchantments.UNBREAKING, 3), new EnchData(Enchantments.MENDING, 1),
                new EnchData(Enchantments.EFFICIENCY, 5), new EnchData(Enchantments.SILK_TOUCH, 1)
        });
        bot.getInventory().setStack(3, pick);

        // 4: Axe
        ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        addEnchants(axe, registry, new EnchData[] {
                new EnchData(Enchantments.SHARPNESS, 5), new EnchData(Enchantments.UNBREAKING, 3),
                new EnchData(Enchantments.MENDING, 1)
        });
        bot.getInventory().setStack(4, axe);

        // 5: Ender Pearls (For Escape)
        bot.getInventory().setStack(5, new ItemStack(Items.ENDER_PEARL, 16));

        // 8: Obsidian (For Block Boost)
        bot.getInventory().setStack(8, new ItemStack(Items.OBSIDIAN, 64));

        // Inventory Extras
        bot.getInventory().setStack(9, createPotion(Potions.STRONG_SWIFTNESS, 3));
        bot.getInventory().setStack(10, createPotion(Potions.STRONG_STRENGTH, 3));
        bot.getInventory().setStack(13, new ItemStack(Items.TOTEM_OF_UNDYING, 1));
        bot.getInventory().setStack(14, new ItemStack(Items.WATER_BUCKET, 1));
        bot.getInventory().setStack(15, new ItemStack(Items.COBWEB, 64));
        bot.getInventory().setStack(16, new ItemStack(Items.END_CRYSTAL, 64));

        setSelectedSlot(bot, 0);
    }

    record EnchData(RegistryKey<Enchantment> key, int level) {}

    private static void addEnchants(ItemStack stack, Registry<Enchantment> registry, EnchData[] enchants) {
        ItemEnchantmentsComponent existing = stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        ItemEnchantmentsComponent.Builder builder = new ItemEnchantmentsComponent.Builder(existing);
        for (EnchData data : enchants) {
            RegistryEntry<Enchantment> entry = registry.getOrThrow(data.key);
            builder.add(entry, data.level);
        }
        stack.set(DataComponentTypes.ENCHANTMENTS, builder.build());
    }

    private static ItemStack createPotion(RegistryEntry<net.minecraft.potion.Potion> potionEntry, int count) {
        ItemStack potion = new ItemStack(Items.SPLASH_POTION, count);
        potion.set(DataComponentTypes.POTION_CONTENTS, new PotionContentsComponent(potionEntry));
        return potion;
    }

    private static void setSelectedSlot(ServerPlayerEntity bot, int slot) {
        bot.getInventory().setSelectedSlot(slot);
        bot.currentScreenHandler.sendContentUpdates();
    }

    private static int getSelectedSlot(ServerPlayerEntity bot) {
        return bot.getInventory().getSelectedSlot();
    }
}