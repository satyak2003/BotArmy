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

import com.godeyearmy.ai.strategy.BotContext;
import com.godeyearmy.ai.strategy.CombatManager;
import com.godeyearmy.config.ArmyConfigManager;
import com.godeyearmy.config.ArmyConfig;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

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

    public static final Random random = new Random();

    public static void tick(ServerPlayer bot) {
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
        } else if (bot.getMainHandItem().isEmpty()) {
            // Only apply fallback if they naturally spawned with nothing and weren't in pendingGear
            equipBot(bot, "diamond", "diamond", "diamond", "diamond", "diamond", false, false, false);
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

    public static void handleAssemble(ServerPlayer bot) {
        Vec3 target = formationTargets.get(bot.getUUID());
        if (target != null) {
            double dist2D = bot.position().multiply(1, 0, 1).distanceTo(target.multiply(1, 0, 1));
            if (dist2D > 0.15) {
                Vec3 dir = target.subtract(bot.position()).normalize();
                double speed = bot.isSprinting() ? 0.35 : 0.25;
                if (dist2D > 10.0 && !bot.isSprinting()) bot.setSprinting(true);
                else if (dist2D <= 10.0 && bot.isSprinting()) bot.setSprinting(false);
                
                applySafeVelocity(bot, dir.x * speed, dir.z * speed);
                bot.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.add(0, 1.6, 0));
                if (bot.horizontalCollision && bot.onGround()) bot.jumpFromGround();
            } else {
                bot.setPos(target.x, target.y, target.z);
                applyVelocityRaw(bot, 0, 0);
                bot.setSprinting(false);
                bot.setYRot(assemblyYRot);
                bot.setXRot(0);
                bot.yHeadRot = assemblyYRot;
                bot.yBodyRot = assemblyYRot;
            }
        } else {
            handleIdle(bot);
        }
    }

    public static void handleIdle(ServerPlayer bot) {
        bot.setDeltaMovement(0, bot.getDeltaMovement().y, 0);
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
            if (bot.horizontalCollision && bot.onGround()) bot.jumpFromGround();
        } else {
            applyVelocityRaw(bot, 0, 0);
            if (timer % 40 == 0) {
                float scanAngle = (random.nextFloat() - 0.5f) * 120;
                bot.setYRot(bot.getYRot() + scanAngle);
            }
        }
    }

    // --- MOVEMENT UTILS ---
    public static void applyVelocityRaw(ServerPlayer bot, double x, double z) {
        Vec3 current = bot.getDeltaMovement();
        bot.setDeltaMovement(x, current.y, z);
    }

    private static void applySafeVelocity(ServerPlayer bot, double x, double z) {
        if (x == 0 && z == 0) { bot.setDeltaMovement(0, bot.getDeltaMovement().y, 0); return; }
        Vec3 currentPos = bot.position();
        Vec3 moveVec = new Vec3(x, 0, z).normalize().scale(1.0);
        BlockPos nextBlockPos = BlockPos.containing(currentPos.add(moveVec));
        BlockPos groundBelowNext = nextBlockPos.below();
        boolean isLedge = bot.level().getBlockState(groundBelowNext).isAir() && bot.onGround();
        if (isLedge) { bot.setDeltaMovement(0, bot.getDeltaMovement().y, 0); }
        else { bot.setDeltaMovement(x, bot.getDeltaMovement().y, z); }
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
    public static void equipBot(ServerPlayer bot, String helmetMat, String chestplateMat, String leggingsMat, String bootsMat, String swordMat, boolean maxEnchantArmor, boolean randomProt, boolean enchantSword) {
        if (!(bot.level() instanceof ServerLevel world)) return;
        
        bot.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        
        Registry<Enchantment> registry = world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);

        ArmyConfig.BotClass bClass = botClasses.getOrDefault(bot.getUUID(), ArmyConfig.BotClass.CLASSIC);
        boolean isShieldUser;
        if (bClass == ArmyConfig.BotClass.SWORD || bClass == ArmyConfig.BotClass.CRYSTAL || bClass == ArmyConfig.BotClass.GROUND_MACE || bClass == ArmyConfig.BotClass.ELYTRA_MACE) {
            isShieldUser = false;
        } else if (bClass == ArmyConfig.BotClass.AXE) {
            isShieldUser = true;
        } else {
            isShieldUser = (Math.abs(bot.getUUID().hashCode()) % 2) == 0;
        }

        if (isShieldUser) {
            bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        } else {
            bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        }

        // Armor
        ItemStack helmet = new ItemStack(getArmorItem(helmetMat, EquipmentSlot.HEAD));
        ItemStack chest = new ItemStack(getArmorItem(chestplateMat, EquipmentSlot.CHEST));
        ItemStack legs = new ItemStack(getArmorItem(leggingsMat, EquipmentSlot.LEGS));
        ItemStack boots = new ItemStack(getArmorItem(bootsMat, EquipmentSlot.FEET));

        if (maxEnchantArmor) {
            addEnchants(helmet, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3) });
            addEnchants(chest, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3) });
            addEnchants(legs, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3) });
            addEnchants(boots, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, 4), new EnchData(Enchantments.UNBREAKING, 3) });
        } else if (randomProt) {
            int protLevel = random.nextBoolean() ? 3 : 2;
            addEnchants(helmet, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, protLevel) });
            addEnchants(chest, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, protLevel) });
            addEnchants(legs, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, protLevel) });
            addEnchants(boots, registry, new EnchData[] { new EnchData(Enchantments.PROTECTION, protLevel) });
        }

        bot.setItemSlot(EquipmentSlot.HEAD, helmet);
        bot.setItemSlot(EquipmentSlot.CHEST, chest);
        bot.setItemSlot(EquipmentSlot.LEGS, legs);
        bot.setItemSlot(EquipmentSlot.FEET, boots);

        // --- HOTBAR ---
        // 0: Main Weapon
        net.minecraft.world.item.Item mainWeaponItem = getSwordItem(swordMat);
        EnchData[] weaponEnchants = new EnchData[] { new EnchData(Enchantments.SHARPNESS, 5) };


        ItemStack mainWeapon = new ItemStack(mainWeaponItem);
        if (bClass == ArmyConfig.BotClass.CRYSTAL) {
            // MUST HAVE KNOCKBACK I
            if (enchantSword) {
                weaponEnchants = new EnchData[] { new EnchData(Enchantments.SHARPNESS, 5), new EnchData(Enchantments.KNOCKBACK, 1) };
            } else {
                weaponEnchants = new EnchData[] { new EnchData(Enchantments.KNOCKBACK, 1) };
            }
            addEnchants(mainWeapon, registry, weaponEnchants);
        } else if (enchantSword || mainWeaponItem != getSwordItem(swordMat)) {
            addEnchants(mainWeapon, registry, weaponEnchants);
        }
        bot.getInventory().setItem(0, mainWeapon);

        // 1: Gapples
        bot.getInventory().setItem(1, new ItemStack(Items.GOLDEN_APPLE, 64));

        // 2: Wind Charges
        bot.getInventory().setItem(2, new ItemStack(Items.WIND_CHARGE, 64));

        // 3: Pickaxe
        ItemStack pick = new ItemStack(Items.DIAMOND_PICKAXE);
        addEnchants(pick, registry, new EnchData[] {
                new EnchData(Enchantments.UNBREAKING, 3), new EnchData(Enchantments.MENDING, 1),
                new EnchData(Enchantments.EFFICIENCY, 5), new EnchData(Enchantments.SILK_TOUCH, 1)
        });
        bot.getInventory().setItem(3, pick);

        // 4: Axe / Mace
        if (bClass == ArmyConfig.BotClass.GROUND_MACE || bClass == ArmyConfig.BotClass.ELYTRA_MACE) {
            ItemStack mace = new ItemStack(Items.MACE);
            addEnchants(mace, registry, new EnchData[] {
                    new EnchData(Enchantments.DENSITY, 3), new EnchData(Enchantments.UNBREAKING, 3)
            });
            bot.getInventory().setItem(4, mace);
        } else {
            ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
            addEnchants(axe, registry, new EnchData[] {
                    new EnchData(Enchantments.SHARPNESS, 5), new EnchData(Enchantments.UNBREAKING, 3),
                    new EnchData(Enchantments.MENDING, 1)
            });
            bot.getInventory().setItem(4, axe);
        }

        // 5: Ender Pearls (For Escape)
        bot.getInventory().setItem(5, new ItemStack(Items.ENDER_PEARL, 16));

        // 8: Obsidian (For Block Boost)
        bot.getInventory().setItem(8, new ItemStack(Items.OBSIDIAN, 64));

        // Inventory Extras
        bot.getInventory().setItem(13, new ItemStack(Items.TOTEM_OF_UNDYING, 64));
        bot.getInventory().setItem(14, new ItemStack(Items.WATER_BUCKET, 1));
        bot.getInventory().setItem(15, new ItemStack(Items.COBWEB, 64));

        if (bClass == ArmyConfig.BotClass.CRYSTAL) {
            bot.getInventory().setItem(7, new ItemStack(Items.END_CRYSTAL, 64));
        } else if (bClass == ArmyConfig.BotClass.SWORD) {
            bot.getInventory().setItem(6, createPotion(Potions.STRONG_SWIFTNESS, 64));
            bot.getInventory().setItem(7, createPotion(Potions.STRONG_STRENGTH, 64));
        } else if (bClass == ArmyConfig.BotClass.ELYTRA_MACE) {
            bot.getInventory().setItem(6, new ItemStack(Items.FIREWORK_ROCKET, 64));
            // Keep chestplate equipped normally. Put Elytra in inventory to be swapped dynamically.
            ItemStack elytra = new ItemStack(Items.ELYTRA);
            addEnchants(elytra, registry, new EnchData[] { new EnchData(Enchantments.UNBREAKING, 3), new EnchData(Enchantments.MENDING, 1) });
            bot.getInventory().setItem(9, elytra);
        } else if (bClass == ArmyConfig.BotClass.MINECART) {
            ItemStack flameBow = new ItemStack(Items.BOW);
            addEnchants(flameBow, registry, new EnchData[] { 
                new EnchData(Enchantments.FLAME, 1), 
                new EnchData(Enchantments.INFINITY, 1),
                new EnchData(Enchantments.POWER, 5)
            });
            bot.getInventory().setItem(6, flameBow);
            bot.getInventory().setItem(7, new ItemStack(Items.TNT_MINECART, 64)); // Hotbar stack
            bot.getInventory().setItem(8, new ItemStack(Items.RAIL, 64)); // Hotbar stack
            bot.getInventory().setItem(3, new ItemStack(Items.COBBLESTONE, 64)); // Blocks in hotbar
            bot.getInventory().setItem(16, new ItemStack(Items.ARROW, 1)); // Give arrow for infinity
            
            // Backup stacks in main inventory so they rarely run out
            bot.getInventory().setItem(9, new ItemStack(Items.TNT_MINECART, 64));
            bot.getInventory().setItem(10, new ItemStack(Items.TNT_MINECART, 64));
            bot.getInventory().setItem(11, new ItemStack(Items.TNT_MINECART, 64));
            bot.getInventory().setItem(12, new ItemStack(Items.RAIL, 64));
        }

        setSelectedSlot(bot, 0);
    }

    record EnchData(ResourceKey<Enchantment> key, int level) {}

    private static void addEnchants(ItemStack stack, Registry<Enchantment> registry, EnchData[] enchants) {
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
        Vec3 center = commander.position();
        
        assemblyYRot = commander.getYRot();
        double fX = -Math.sin(assemblyYRot * Math.PI / 180.0);
        double fZ = Math.cos(assemblyYRot * Math.PI / 180.0);
        Vec3 dir = new Vec3(fX, 0, fZ).normalize();
        Vec3 right = new Vec3(-dir.z, 0, dir.x).normalize();
        
        double spacing = 2.0;
        int n = bots.size();
        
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
            
            Vec3 target = center.add(right.scale(offsetX)).add(dir.scale(offsetZ));
            
            // Raycast/Find floor for target
            net.minecraft.server.level.ServerLevel level = (net.minecraft.server.level.ServerLevel) bot.level();
            int bestY = (int) center.y;
            for (int y = (int) center.y + 10; y >= (int) center.y - 10; y--) {
                net.minecraft.core.BlockPos bp = new net.minecraft.core.BlockPos((int)target.x, y, (int)target.z);
                if (level.getBlockState(bp).isAir() && !level.getBlockState(bp.below()).isAir()) {
                    bestY = y;
                    break;
                }
            }
            target = new Vec3(target.x, bestY, target.z);
            formationTargets.put(bot.getUUID(), target);
        }
        
        botStates.replaceAll((k, v) -> State.ASSEMBLE);
    }
}
