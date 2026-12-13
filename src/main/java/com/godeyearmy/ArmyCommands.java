package com.godeyearmy;

import com.godeyearmy.ai.ArmyAI;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;

import carpet.patches.EntityPlayerMPFake;
import com.godeyearmy.config.UsernameManager;
import com.godeyearmy.inventory.BotInventorySessionManager;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.godeyearmy.config.ArmyConfigManager;
import com.godeyearmy.config.ArmyConfig;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static net.minecraft.commands.Commands.*;

public class ArmyCommands {

    private static final int NAMES_PAGE_SIZE = 15;

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(literal("army")
                    .then(literal("spawn")
                            .then(argument("count", IntegerArgumentType.integer(1, 100))
                                    .executes(ctx -> {
                                        int targetCount = IntegerArgumentType.getInteger(ctx, "count");
                                        MinecraftServer server = ctx.getSource().getServer();
                                        Random rand = new Random();

                                        ArmyConfig config = ArmyConfigManager.getConfig();
                                        ArmyConfig.Difficulty diff = config.currentDifficulty;

                                        // --- CUSTOM CLASS SELECTION LOGIC ---
                                        java.util.List<ArmyConfig.BotClass> selectedClasses = new java.util.ArrayList<>();
                                        
                                        if (config.currentDifficulty == ArmyConfig.Difficulty.CUSTOM) {
                                            if (config.classSettings.enableSingleClassMode || config.classSettings.enableCustomClasses) {
                                                ctx.getSource().sendSuccess(() -> Component.literal("§e[Reminder] Using Custom Classes! Bots will equip your Custom Difficulty armor/weapons. Be sure to configure them!"), false);
                                            }
                                            if (config.classSettings.enableSingleClassMode) {
                                                ArmyConfig.BotClass sc = config.classSettings.singleClassType;
                                                for (int i = 0; i < targetCount; i++) {
                                                    selectedClasses.add(sc);
                                                }
                                            } else if (config.classSettings.enableCustomClasses) {
                                                if (config.classSettings.crystalCount > 0) {
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Crystal bots cannot be mixed. Forcing all to Crystal!"), false);
                                                    for (int i = 0; i < targetCount; i++) selectedClasses.add(ArmyConfig.BotClass.CRYSTAL);
                                                } else {
                                                    int reqMace = config.classSettings.groundMaceCount + config.classSettings.elytraMaceCount;
                                                    int reqMinecart = config.classSettings.minecartCount;
                                                    
                                                    if (reqMace > 0 || reqMinecart > 0) {
                                                        if (targetCount < 5) {
                                                            targetCount = 5;
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Forced army size to 5 to accommodate advanced classes."), false);
                                                        }
                                                    }
                                                    
                                                    for (int i=0; i<config.classSettings.classicCount; i++) selectedClasses.add(ArmyConfig.BotClass.CLASSIC);
                                                    for (int i=0; i<config.classSettings.swordCount; i++) selectedClasses.add(ArmyConfig.BotClass.SWORD);
                                                    for (int i=0; i<config.classSettings.axeCount; i++) selectedClasses.add(ArmyConfig.BotClass.AXE);
                                                    if (config.classSettings.groundMaceCount > 0) selectedClasses.add(ArmyConfig.BotClass.GROUND_MACE);
                                                    if (config.classSettings.elytraMaceCount > 0) selectedClasses.add(ArmyConfig.BotClass.ELYTRA_MACE);
                                                    if (config.classSettings.minecartCount > 0) selectedClasses.add(ArmyConfig.BotClass.MINECART);

                                                    targetCount = Math.max(targetCount, selectedClasses.size());
                                                    java.util.Collections.shuffle(selectedClasses, rand);

                                                    ArmyConfig.BotClass[] unrestricted = {ArmyConfig.BotClass.CLASSIC, ArmyConfig.BotClass.SWORD, ArmyConfig.BotClass.AXE};
                                                    while (selectedClasses.size() < targetCount) {
                                                        selectedClasses.add(unrestricted[rand.nextInt(unrestricted.length)]);
                                                    }
                                                }
                                            } else {
                                                while (selectedClasses.size() < targetCount) {
                                                    selectedClasses.add(ArmyConfig.BotClass.CLASSIC);
                                                }
                                            }
                                        } else {
                                            switch (config.currentDifficulty) {
                                                case NOOB:
                                                    for (int i=0; i<targetCount; i++) selectedClasses.add(ArmyConfig.BotClass.CLASSIC);
                                                    break;
                                                case EASY:
                                                    for (int i=0; i<targetCount; i++) {
                                                        selectedClasses.add(i % 2 == 0 ? ArmyConfig.BotClass.CLASSIC : ArmyConfig.BotClass.SWORD);
                                                    }
                                                    break;
                                                case MEDIUM:
                                                    if (targetCount < 5) {
                                                        targetCount = 5;
                                                        ctx.getSource().sendSuccess(() -> Component.literal("Medium difficulty requires at least 5 bots! Forcing size to 5."), false);
                                                    }
                                                    ArmyConfig.BotClass[] medClasses = {ArmyConfig.BotClass.CLASSIC, ArmyConfig.BotClass.SWORD, ArmyConfig.BotClass.AXE};
                                                    for (int i=0; i<targetCount; i++) selectedClasses.add(medClasses[i % medClasses.length]);
                                                    break;
                                                case HARD:
                                                    int hardSpecialCount = targetCount / 10;
                                                    for (int i=0; i<hardSpecialCount; i++) selectedClasses.add(ArmyConfig.BotClass.GROUND_MACE);
                                                    for (int i=0; i<hardSpecialCount; i++) selectedClasses.add(ArmyConfig.BotClass.MINECART);
                                                    
                                                    ArmyConfig.BotClass[] hardFiller = {ArmyConfig.BotClass.SWORD, ArmyConfig.BotClass.AXE};
                                                    while (selectedClasses.size() < targetCount) {
                                                        selectedClasses.add(hardFiller[rand.nextInt(hardFiller.length)]);
                                                    }
                                                    java.util.Collections.shuffle(selectedClasses, rand);
                                                    break;
                                                case ANUBIS:
                                                    if (targetCount < 5) {
                                                        targetCount = 5;
                                                        ctx.getSource().sendSuccess(() -> Component.literal("Anubis difficulty requires at least 5 bots! Forcing size to 5."), false);
                                                    }
                                                    int anubisSpecialCount = (targetCount + 5) / 10;
                                                    
                                                    for (int i=0; i<anubisSpecialCount; i++) selectedClasses.add(ArmyConfig.BotClass.GROUND_MACE);
                                                    for (int i=0; i<anubisSpecialCount; i++) selectedClasses.add(ArmyConfig.BotClass.MINECART);
                                                    for (int i=0; i<anubisSpecialCount; i++) selectedClasses.add(ArmyConfig.BotClass.ELYTRA_MACE);
                                                    
                                                    ArmyConfig.BotClass[] anubisFiller = {ArmyConfig.BotClass.SWORD, ArmyConfig.BotClass.AXE};
                                                    while (selectedClasses.size() < targetCount) {
                                                        selectedClasses.add(anubisFiller[rand.nextInt(anubisFiller.length)]);
                                                    }
                                                    java.util.Collections.shuffle(selectedClasses, rand);
                                                    break;
                                                case CUSTOM:
                                                    for (int i=0; i<targetCount; i++) selectedClasses.add(ArmyConfig.BotClass.CLASSIC);
                                                    break;
                                            }
                                        }

                                        int hardNetheriteCount = 1 + rand.nextInt(3);

                                        Set<String> reservedLower = new HashSet<>();
                                        for (ServerPlayer connected : server.getPlayerList().getPlayers()) {
                                            reservedLower.add(connected.getName().getString().toLowerCase(Locale.ROOT));
                                        }
                                        for (String pending : ArmyAI.pendingBotClasses.keySet()) {
                                            reservedLower.add(pending.toLowerCase(Locale.ROOT));
                                        }
                                        for (String pending : ArmyAI.pendingGear.keySet()) {
                                            reservedLower.add(pending.toLowerCase(Locale.ROOT));
                                        }

                                        UsernameManager.BatchAllocator nameAllocator =
                                                UsernameManager.getInstance().createBatchAllocator(reservedLower, rand);

                                        int spawned = 0;

                                        while (spawned < targetCount) {
                                            String name = nameAllocator.allocateNext();
                                            if (name == null) {
                                                int partial = spawned;
                                                int requested = targetCount;
                                                ctx.getSource().sendFailure(Component.literal(
                                                        "Failed to allocate a unique bot username after bounded retries. Spawned "
                                                                + partial + " of " + requested + " bots."));
                                                return partial > 0 ? 1 : 0;
                                            }

                                            // Execute spawn with reserved unique name
                                            ArmyConfig.BotClass assignedClass = selectedClasses.get(spawned);
                                            ArmyAI.pendingBotClasses.put(name, assignedClass);

                                            String helmetMat = "diamond";
                                            String chestplateMat = "diamond";
                                            String leggingsMat = "diamond";
                                            String bootsMat = "diamond";
                                            String swordMat = "diamond";
                                            boolean maxEnchantArmor = false;
                                            boolean randomProt = false;
                                            boolean enchantSword = false;

                                            switch (diff) {
                                                case NOOB:
                                                    break;
                                                case EASY:
                                                    randomProt = true;
                                                    break;
                                                case MEDIUM:
                                                    if (spawned == 0) {
                                                        helmetMat = chestplateMat = leggingsMat = bootsMat = "netherite";
                                                    }
                                                    maxEnchantArmor = true;
                                                    enchantSword = true;
                                                    break;
                                                case HARD:
                                                    if (spawned < hardNetheriteCount) {
                                                        helmetMat = chestplateMat = leggingsMat = bootsMat = "netherite";
                                                    }
                                                    maxEnchantArmor = true;
                                                    enchantSword = true;
                                                    break;
                                                case ANUBIS:
                                                    helmetMat = chestplateMat = leggingsMat = bootsMat = swordMat = "netherite";
                                                    maxEnchantArmor = true;
                                                    enchantSword = true;
                                                    break;
                                                case CUSTOM:
                                                    helmetMat = config.customSettings.helmetMaterial;
                                                    chestplateMat = config.customSettings.chestplateMaterial;
                                                    leggingsMat = config.customSettings.leggingsMaterial;
                                                    bootsMat = config.customSettings.bootsMaterial;
                                                    swordMat = config.customSettings.swordMaterial;
                                                    maxEnchantArmor = config.customSettings.prot4;
                                                    randomProt = config.customSettings.randomProt;
                                                    enchantSword = config.customSettings.sharp5;
                                                    break;
                                            }

                                            ArmyAI.pendingGear.put(name, new ArmyAI.BotGearConfig(helmetMat, chestplateMat, leggingsMat, bootsMat, swordMat, maxEnchantArmor, randomProt, enchantSword));
                                            
                                            String cmd = String.format("player %s spawn at ~ ~ ~", name);
                                            if (targetCount > 20) {
                                                double radius = Math.min(30.0, targetCount / 3.0);
                                                double angle = rand.nextDouble() * 2 * Math.PI;
                                                double distance = 2.0 + rand.nextDouble() * (radius - 2.0);
                                                
                                                net.minecraft.world.phys.Vec3 center = ctx.getSource().getPosition();
                                                double spawnX = center.x + distance * Math.cos(angle);
                                                double spawnZ = center.z + distance * Math.sin(angle);
                                                
                                                net.minecraft.server.level.ServerLevel level = ctx.getSource().getLevel();
                                                int bestY = -1;
                                                int startY = (int) center.y;
                                                
                                                // Scan up to 10 blocks above and below player Y for 3 blocks of clear headroom
                                                for (int y = startY + 10; y >= startY - 10; y--) {
                                                    boolean safe = true;
                                                    for (int dy = 0; dy < 3; dy++) {
                                                        net.minecraft.core.BlockPos bp = new net.minecraft.core.BlockPos((int)spawnX, y + dy, (int)spawnZ);
                                                        if (!level.getBlockState(bp).getCollisionShape(level, bp).isEmpty()) {
                                                            safe = false; break;
                                                        }
                                                    }
                                                    net.minecraft.core.BlockPos floor = new net.minecraft.core.BlockPos((int)spawnX, y - 1, (int)spawnZ);
                                                    if (safe && !level.getBlockState(floor).getCollisionShape(level, floor).isEmpty()) {
                                                        bestY = y;
                                                        break;
                                                    }
                                                }
                                                
                                                // If no local cave/ground found, check the absolute surface
                                                if (bestY == -1) {
                                                    bestY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) spawnX, (int) spawnZ);
                                                    while (bestY < 319) {
                                                        boolean hasSpace = true;
                                                        for (int dy = 0; dy < 3; dy++) {
                                                            net.minecraft.core.BlockPos bp = new net.minecraft.core.BlockPos((int)spawnX, bestY + dy, (int)spawnZ);
                                                            if (!level.getBlockState(bp).getCollisionShape(level, bp).isEmpty()) {
                                                                hasSpace = false; break;
                                                            }
                                                        }
                                                        if (hasSpace) break;
                                                        bestY++;
                                                    }
                                                }
                                                
                                                // Extreme outlier safeguard (e.g. they are in the End or floating in the void)
                                                if (Math.abs(bestY - center.y) > 60) {
                                                    bestY = (int) center.y; // Better to spread them locally in the air/wall than teleport them 100 blocks away
                                                }
                                                
                                                cmd = String.format(java.util.Locale.US, "player %s spawn at %.2f %d %.2f", name, spawnX, bestY, spawnZ);
                                            }
                                            
                                            server.getCommands().performPrefixedCommand(ctx.getSource(), cmd);

                                            spawned++;
                                        }

                                        int finalSpawned = spawned;
                                        ctx.getSource().sendSuccess(() -> Component.literal("Spawned " + finalSpawned + " Bots. Difficulty: " + diff), true);
                                        return 1;
                                    })
                            )
                    )
                    // ... (Keep existing State/Attack/Stop commands same as before) ...
                    .then(literal("state")
                            .then(literal("idle")
                                    .executes(ctx -> {
                                        ArmyAI.botStates.replaceAll((k, v) -> ArmyAI.State.IDLE);
                                        ctx.getSource().sendSuccess(() -> Component.literal("Army state: IDLE"), true);
                                        return 1;
                                    })
                            )
                            .then(literal("patrol")
                                    .executes(ctx -> {
                                        ArmyAI.botStates.replaceAll((k, v) -> ArmyAI.State.PATROL);
                                        ctx.getSource().sendSuccess(() -> Component.literal("Army state: PATROL"), true);
                                        return 1;
                                    })
                            )
                    )
                    .then(literal("attack")
                            .then(argument("target1", EntityArgument.player())
                                    .executes(ctx -> executeAttack(ctx, 1))
                                    .then(argument("target2", EntityArgument.player())
                                            .executes(ctx -> executeAttack(ctx, 2))
                                            .then(argument("target3", EntityArgument.player())
                                                    .executes(ctx -> executeAttack(ctx, 3))
                                                    .then(argument("target4", EntityArgument.player())
                                                            .executes(ctx -> executeAttack(ctx, 4))
                                                            .then(argument("target5", EntityArgument.player())
                                                                    .executes(ctx -> executeAttack(ctx, 5))
                                                            )
                                                    )
                                            )
                                    )
                            )
                    )
                    .then(literal("stop")
                            .executes(ctx -> {
                                ArmyAI.botTargets.clear();
                                ArmyAI.botStates.replaceAll((k, v) -> ArmyAI.State.IDLE);
                                ArmyAI.forcedLookTargets.clear();
                                ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("Army Stopped."), true);
                                return 1;
                            })
                    )
                    .then(literal("assemble")
                            .executes(ctx -> {
                                java.util.List<net.minecraft.server.level.ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                ArmyConfig.AssemblyPattern pattern = com.godeyearmy.config.ArmyConfigManager.getConfig().defaultAssemblyPattern;
                                ArmyAI.arrangeFormation(ctx.getSource().getPlayerOrException(), bots, pattern);
                                ArmyAI.forcedLookTargets.clear();
                                ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("Army assembling into " + pattern + " formation."), true);
                                return 1;
                            })
                            .then(argument("pattern", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .executes(ctx -> {
                                    String patStr = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "pattern").toUpperCase();
                                    ArmyConfig.AssemblyPattern pattern;
                                    try {
                                        pattern = ArmyConfig.AssemblyPattern.valueOf(patStr);
                                    } catch (Exception e) {
                                        ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("Invalid pattern! Valid options: LINE, SQUARE, FILLED_SQUARE, TRIANGLE, FILLED_TRIANGLE"));
                                        return 0;
                                    }
                                    java.util.List<net.minecraft.server.level.ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                    ArmyAI.arrangeFormation(ctx.getSource().getPlayerOrException(), bots, pattern);
                                    ArmyAI.forcedLookTargets.clear();
                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("Army assembling into " + pattern + " formation."), true);
                                    return 1;
                                })
                            )
                    )
                    .then(literal("look")
                            .then(literal("clear")
                                .executes(ctx -> {
                                    ArmyAI.forcedLookTargets.clear();
                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("Cleared all forced looks."), true);
                                    return 1;
                                })
                            )
                            .then(literal("all")
                                .then(argument("pos", Vec3Argument.vec3())
                                    .executes(ctx -> {
                                        Vec3 pos = Vec3Argument.getVec3(ctx, "pos");
                                        java.util.List<net.minecraft.server.level.ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                        for (net.minecraft.server.level.ServerPlayer bot : bots) {
                                            ArmyAI.forcedLookTargets.put(bot.getUUID(), pos);
                                            ArmyAI.botStates.put(bot.getUUID(), ArmyAI.State.IDLE);
                                        }
                                        ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("All bots looking at " + pos.toString()), true);
                                        return 1;
                                    })
                                )
                            )
                            .then(literal("diamond")
                                .then(argument("pos", Vec3Argument.vec3())
                                    .executes(ctx -> {
                                        Vec3 pos = Vec3Argument.getVec3(ctx, "pos");
                                        java.util.List<net.minecraft.server.level.ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                        int c = 0;
                                        for (net.minecraft.server.level.ServerPlayer bot : bots) {
                                            if (bot.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE)) {
                                                ArmyAI.forcedLookTargets.put(bot.getUUID(), pos);
                                                ArmyAI.botStates.put(bot.getUUID(), ArmyAI.State.IDLE);
                                                c++;
                                            }
                                        }
                                        int fc = c;
                                        ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(fc + " diamond bots looking at " + pos.toString()), true);
                                        return 1;
                                    })
                                )
                            )
                            .then(literal("netherite")
                                .then(argument("pos", Vec3Argument.vec3())
                                    .executes(ctx -> {
                                        Vec3 pos = Vec3Argument.getVec3(ctx, "pos");
                                        java.util.List<net.minecraft.server.level.ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                        int c = 0;
                                        for (net.minecraft.server.level.ServerPlayer bot : bots) {
                                            if (bot.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.NETHERITE_CHESTPLATE)) {
                                                ArmyAI.forcedLookTargets.put(bot.getUUID(), pos);
                                                ArmyAI.botStates.put(bot.getUUID(), ArmyAI.State.IDLE);
                                                c++;
                                            }
                                        }
                                        int fc = c;
                                        ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(fc + " netherite bots looking at " + pos.toString()), true);
                                        return 1;
                                    })
                                )
                            )
                            .then(literal("count")
                                .then(argument("amount", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                    .then(argument("pos", Vec3Argument.vec3())
                                        .executes(ctx -> {
                                            int amount = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "amount");
                                            Vec3 pos = Vec3Argument.getVec3(ctx, "pos");
                                            java.util.List<net.minecraft.server.level.ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                            int c = 0;
                                            for (int i = 0; i < Math.min(amount, bots.size()); i++) {
                                                ArmyAI.forcedLookTargets.put(bots.get(i).getUUID(), pos);
                                                ArmyAI.botStates.put(bots.get(i).getUUID(), ArmyAI.State.IDLE);
                                                c++;
                                            }
                                            int fc = c;
                                            ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(fc + " bots looking at " + pos.toString()), true);
                                            return 1;
                                        })
                                    )
                                )
                            )
                            .then(literal("class")
                                .then(argument("className", com.mojang.brigadier.arguments.StringArgumentType.word())
                                    .then(argument("pos", Vec3Argument.vec3())
                                        .executes(ctx -> {
                                            String clsStr = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "className");
                                            Vec3 pos = Vec3Argument.getVec3(ctx, "pos");
                                            java.util.List<net.minecraft.server.level.ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                            int c = 0;
                                            for (net.minecraft.server.level.ServerPlayer bot : bots) {
                                                ArmyConfig.BotClass bc = ArmyAI.botClasses.get(bot.getUUID());
                                                if (bc != null && bc.name().equalsIgnoreCase(clsStr)) {
                                                    ArmyAI.forcedLookTargets.put(bot.getUUID(), pos);
                                                    ArmyAI.botStates.put(bot.getUUID(), ArmyAI.State.IDLE);
                                                    c++;
                                                }
                                            }
                                            int fc = c;
                                            ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(fc + " " + clsStr + " bots looking at " + pos.toString()), true);
                                            return 1;
                                        })
                                    )
                                )
                            )
                    )
                    .then(literal("gui")
                            .executes(ctx -> {
                                ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("To open the GUI, please press ESC -> click 'Mods' -> configure BotArmy."));
                                return 1;
                            })
                    )
                    .then(literal("help")
                            .executes(ctx -> {
                                net.minecraft.commands.CommandSourceStack source = ctx.getSource();
                                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§e--- BotArmy Commands ---"), false);
                                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§f/army spawn <count> §7- Spawn bots"), false);
                                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§f/army stop §7- Despawn all bots"), false);
                                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§f/army state <idle|patrol|attack> §7- Change bot state"), false);
                                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§f/army assemble [pattern] §7- Form up the army"), false);
                                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§f/army look <selector> at <x> <y> <z> §7- Direct bot vision"), false);
                                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§f/army gui §7- Open ModMenu Config"), false);
                                source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§bWiki: https://github.com/satyak2003/BotArmy/wiki"), false);
                                return 1;
                            })
                    )
                    .then(literal("tp")
                            .then(literal("all")
                                    .then(argument("pos", Vec3Argument.vec3())
                                            .executes(ctx -> {
                                                Vec3 pos = Vec3Argument.getVec3(ctx, "pos");
                                                java.util.List<ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                                for (ServerPlayer bot : bots) {
                                                    String cmd = String.format("tp %s %f %f %f", bot.getName().getString(), pos.x, pos.y, pos.z);
                                                    ctx.getSource().getServer().getCommands().performPrefixedCommand(ctx.getSource(), cmd);
                                                }
                                                ctx.getSource().sendSuccess(() -> Component.literal("Teleported all bots."), true);
                                                return 1;
                                            })
                                    )
                            )
                            .then(literal("count")
                                    .then(argument("amount", IntegerArgumentType.integer(1))
                                            .then(argument("pos", Vec3Argument.vec3())
                                                    .executes(ctx -> {
                                                        int amount = IntegerArgumentType.getInteger(ctx, "amount");
                                                        Vec3 pos = Vec3Argument.getVec3(ctx, "pos");
                                                        java.util.List<ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                                        int teleported = 0;
                                                        for (int i = 0; i < Math.min(amount, bots.size()); i++) {
                                                            ServerPlayer bot = bots.get(i);
                                                            String cmd = String.format("tp %s %f %f %f", bot.getName().getString(), pos.x, pos.y, pos.z);
                                                            ctx.getSource().getServer().getCommands().performPrefixedCommand(ctx.getSource(), cmd);
                                                            teleported++;
                                                        }
                                                        int finalTeleported = teleported;
                                                        ctx.getSource().sendSuccess(() -> Component.literal("Teleported " + finalTeleported + " bots."), true);
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                            .then(literal("bot")
                                    .then(argument("name", StringArgumentType.word())
                                            .then(argument("pos", Vec3Argument.vec3())
                                                    .executes(ctx -> {
                                                        String name = StringArgumentType.getString(ctx, "name");
                                                        Vec3 pos = Vec3Argument.getVec3(ctx, "pos");
                                                        ServerPlayer bot = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
                                                        if (bot != null && ArmyAI.botStates.containsKey(bot.getUUID())) {
                                                            String cmd = String.format("tp %s %f %f %f", bot.getName().getString(), pos.x, pos.y, pos.z);
                                                            ctx.getSource().getServer().getCommands().performPrefixedCommand(ctx.getSource(), cmd);
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Teleported " + name + "."), true);
                                                        } else {
                                                            ctx.getSource().sendFailure(Component.literal("Bot not found or is not part of the army."));
                                                        }
                                                        return 1;
                                                    })
                                            )
                                    )
                            )
                    )
                    .then(literal("kill")
                            .then(literal("all")
                                    .executes(ctx -> {
                                        java.util.List<ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                        for (ServerPlayer bot : bots) {
                                            String cmd = String.format("player %s kill", bot.getName().getString());
                                            ctx.getSource().getServer().getCommands().performPrefixedCommand(ctx.getSource(), cmd);
                                        }
                                        ctx.getSource().sendSuccess(() -> Component.literal("Killed all bots."), true);
                                        return 1;
                                    })
                            )
                            .then(literal("count")
                                    .then(argument("amount", IntegerArgumentType.integer(1))
                                            .executes(ctx -> {
                                                int amount = IntegerArgumentType.getInteger(ctx, "amount");
                                                java.util.List<ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                                int killed = 0;
                                                for (int i = 0; i < Math.min(amount, bots.size()); i++) {
                                                    ServerPlayer bot = bots.get(i);
                                                    String cmd = String.format("player %s kill", bot.getName().getString());
                                                    ctx.getSource().getServer().getCommands().performPrefixedCommand(ctx.getSource(), cmd);
                                                    killed++;
                                                }
                                                int finalKilled = killed;
                                                ctx.getSource().sendSuccess(() -> Component.literal("Killed " + finalKilled + " bots."), true);
                                                return 1;
                                            })
                                    )
                            )
                            .then(literal("diamond")
                                    .executes(ctx -> {
                                        java.util.List<ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                        int killed = 0;
                                        for (ServerPlayer bot : bots) {
                                            if (bot.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE)) {
                                                String cmd = String.format("player %s kill", bot.getName().getString());
                                                ctx.getSource().getServer().getCommands().performPrefixedCommand(ctx.getSource(), cmd);
                                                killed++;
                                            }
                                        }
                                        int finalKilled = killed;
                                        ctx.getSource().sendSuccess(() -> Component.literal("Killed " + finalKilled + " diamond bots."), true);
                                        return 1;
                                    })
                            )
                            .then(literal("netherite")
                                    .executes(ctx -> {
                                        java.util.List<ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                        int killed = 0;
                                        for (ServerPlayer bot : bots) {
                                            if (bot.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.NETHERITE_CHESTPLATE)) {
                                                String cmd = String.format("player %s kill", bot.getName().getString());
                                                ctx.getSource().getServer().getCommands().performPrefixedCommand(ctx.getSource(), cmd);
                                                killed++;
                                            }
                                        }
                                        int finalKilled = killed;
                                        ctx.getSource().sendSuccess(() -> Component.literal("Killed " + finalKilled + " netherite bots."), true);
                                        return 1;
                                    })
                            )
                    )
                    .then(literal("names")
                            .then(literal("add")
                                    .then(argument("username", StringArgumentType.string())
                                            .executes(ctx -> {
                                                String raw = StringArgumentType.getString(ctx, "username");
                                                UsernameManager.AddResult res = UsernameManager.getInstance().addName(raw);
                                                return switch (res.status()) {
                                                    case ADDED -> {
                                                        ctx.getSource().sendSuccess(() -> Component.literal("Added custom bot username: " + res.existingName()), true);
                                                        yield 1;
                                                    }
                                                    case INVALID -> {
                                                        ctx.getSource().sendFailure(Component.literal("Invalid username! Must be 3-16 characters using only English letters, digits, and underscores."));
                                                        yield 0;
                                                    }
                                                    case DUPLICATE -> {
                                                        ctx.getSource().sendFailure(Component.literal("Username already exists in the custom list as '" + res.existingName() + "'."));
                                                        yield 0;
                                                    }
                                                    case IO_ERROR -> {
                                                        ctx.getSource().sendFailure(Component.literal("Failed to save usernames.txt. Check server logs."));
                                                        yield 0;
                                                    }
                                                };
                                            })
                                    )
                            )
                            .then(literal("remove")
                                    .then(argument("username", StringArgumentType.string())
                                            .suggests((ctx, builder) -> {
                                                for (String n : UsernameManager.getInstance().getCustomNames()) {
                                                    builder.suggest(n);
                                                }
                                                return builder.buildFuture();
                                            })
                                            .executes(ctx -> {
                                                String raw = StringArgumentType.getString(ctx, "username");
                                                UsernameManager.RemoveResult res = UsernameManager.getInstance().removeName(raw);
                                                return switch (res.status()) {
                                                    case REMOVED -> {
                                                        ctx.getSource().sendSuccess(() -> Component.literal("Removed custom bot username: " + res.removedName()), true);
                                                        yield 1;
                                                    }
                                                    case NOT_FOUND -> {
                                                        ctx.getSource().sendFailure(Component.literal("Username '" + raw.trim() + "' was not found in the custom list."));
                                                        yield 0;
                                                    }
                                                    case IO_ERROR -> {
                                                        ctx.getSource().sendFailure(Component.literal("Failed to update usernames.txt. Check server logs."));
                                                        yield 0;
                                                    }
                                                };
                                            })
                                    )
                            )
                            .then(literal("list")
                                    .executes(ctx -> executeListNames(ctx, 1))
                                    .then(argument("page", IntegerArgumentType.integer(1))
                                            .executes(ctx -> executeListNames(ctx, IntegerArgumentType.getInteger(ctx, "page")))
                                    )
                            )
                            .then(literal("reload")
                                    .executes(ctx -> {
                                        UsernameManager.LoadResult result = UsernameManager.getInstance().reload();
                                        ctx.getSource().sendSuccess(() -> Component.literal(
                                                "Reloaded usernames.txt: " + result.validCount() + " valid name(s) loaded, "
                                                        + result.invalidCount() + " invalid skipped, "
                                                        + result.duplicateCount() + " duplicate(s) skipped."), true);
                                        return 1;
                                    })
                            )
                    )
                    .then(literal("config")
                            .then(literal("difficulty")
                                    .then(argument("level", StringArgumentType.word())
                                            .executes(ctx -> {
                                                String level = StringArgumentType.getString(ctx, "level").toUpperCase();
                                                try {
                                                    ArmyConfig.Difficulty diff = ArmyConfig.Difficulty.valueOf(level);
                                                    if (diff != ArmyConfig.Difficulty.CUSTOM && (ArmyConfigManager.getConfig().classSettings.enableSingleClassMode || ArmyConfigManager.getConfig().classSettings.enableCustomClasses)) {
                                                        ctx.getSource().sendFailure(Component.literal("Cannot change difficulty! Disable Custom Classes / Single Class Mode in the config first."));
                                                        return 0;
                                                    }
                                                    ArmyConfigManager.getConfig().currentDifficulty = diff;
                                                    ArmyConfigManager.save();
                                                    ctx.getSource().sendSuccess(() -> Component.literal("Difficulty set to " + diff), true);
                                                } catch (IllegalArgumentException e) {
                                                    ctx.getSource().sendFailure(Component.literal("Invalid difficulty! Choose NOOB, EASY, MEDIUM, HARD, ANUBIS, CUSTOM"));
                                                }
                                                return 1;
                                            })
                                    )
                            )
                            .then(literal("inventory")
                                    .then(argument("botClass", StringArgumentType.word())
                                            .suggests((ctx, builder) -> {
                                                for (ArmyConfig.BotClass bc : ArmyConfig.BotClass.values()) {
                                                    builder.suggest(bc.name());
                                                }
                                                return builder.buildFuture();
                                            })
                                            .executes(ctx -> {
                                                Entity executor = ctx.getSource().getEntity();
                                                if (!(executor instanceof ServerPlayer player) || executor instanceof EntityPlayerMPFake) {
                                                    ctx.getSource().sendFailure(Component.literal("Only real players can open the bot inventory editor."));
                                                    return 0;
                                                }

                                                String classInput = StringArgumentType.getString(ctx, "botClass").trim().toUpperCase();
                                                ArmyConfig.BotClass botClass;
                                                try {
                                                    botClass = ArmyConfig.BotClass.valueOf(classInput);
                                                } catch (IllegalArgumentException e) {
                                                    ctx.getSource().sendFailure(Component.literal("Invalid bot class! Valid classes: CLASSIC, SWORD, AXE, GROUND_MACE, ELYTRA_MACE, CRYSTAL, MINECART"));
                                                    return 0;
                                                }

                                                return BotInventorySessionManager.openEditor(player, botClass) ? 1 : 0;
                                            })
                                    )
                            )
                            .then(literal("custom")

                                    .then(literal("helmetMaterial").then(argument("mat", StringArgumentType.word()).executes(ctx -> {
                                        ArmyConfigManager.getConfig().customSettings.helmetMaterial = StringArgumentType.getString(ctx, "mat");
                                        ArmyConfigManager.save();
                                        ctx.getSource().sendSuccess(() -> Component.literal("Custom helmet material set."), true);
                                        return 1;
                                    })))
                                    .then(literal("chestplateMaterial").then(argument("mat", StringArgumentType.word()).executes(ctx -> {
                                        ArmyConfigManager.getConfig().customSettings.chestplateMaterial = StringArgumentType.getString(ctx, "mat");
                                        ArmyConfigManager.save();
                                        ctx.getSource().sendSuccess(() -> Component.literal("Custom chestplate material set."), true);
                                        return 1;
                                    })))
                                    .then(literal("leggingsMaterial").then(argument("mat", StringArgumentType.word()).executes(ctx -> {
                                        ArmyConfigManager.getConfig().customSettings.leggingsMaterial = StringArgumentType.getString(ctx, "mat");
                                        ArmyConfigManager.save();
                                        ctx.getSource().sendSuccess(() -> Component.literal("Custom leggings material set."), true);
                                        return 1;
                                    })))
                                    .then(literal("bootsMaterial").then(argument("mat", StringArgumentType.word()).executes(ctx -> {
                                        ArmyConfigManager.getConfig().customSettings.bootsMaterial = StringArgumentType.getString(ctx, "mat");
                                        ArmyConfigManager.save();
                                        ctx.getSource().sendSuccess(() -> Component.literal("Custom boots material set."), true);
                                        return 1;
                                    })))
                                    .then(literal("swordMaterial").then(argument("mat", StringArgumentType.word()).executes(ctx -> {
                                        ArmyConfigManager.getConfig().customSettings.swordMaterial = StringArgumentType.getString(ctx, "mat");
                                        ArmyConfigManager.save();
                                        ctx.getSource().sendSuccess(() -> Component.literal("Custom sword material set."), true);
                                        return 1;
                                    })))
                                    .then(literal("prot4").then(argument("val", BoolArgumentType.bool()).executes(ctx -> {
                                        ArmyConfigManager.getConfig().customSettings.prot4 = BoolArgumentType.getBool(ctx, "val");
                                        ArmyConfigManager.save();
                                        ctx.getSource().sendSuccess(() -> Component.literal("Custom prot4 set."), true);
                                        return 1;
                                    })))
                                    .then(literal("randomProt").then(argument("val", BoolArgumentType.bool()).executes(ctx -> {
                                        ArmyConfigManager.getConfig().customSettings.randomProt = BoolArgumentType.getBool(ctx, "val");
                                        ArmyConfigManager.save();
                                        ctx.getSource().sendSuccess(() -> Component.literal("Custom randomProt set."), true);
                                        return 1;
                                    })))
                                    .then(literal("sharp5").then(argument("val", BoolArgumentType.bool()).executes(ctx -> {
                                        ArmyConfigManager.getConfig().customSettings.sharp5 = BoolArgumentType.getBool(ctx, "val");
                                        ArmyConfigManager.save();
                                        ctx.getSource().sendSuccess(() -> Component.literal("Custom sharp5 set."), true);
                                        return 1;
                                    })))
                            )
                    )
            );
        });
    }

    private static int executeListNames(CommandContext<CommandSourceStack> ctx, int requestedPage) {
        List<String> names = UsernameManager.getInstance().getCustomNames();
        if (names.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "No custom usernames configured in usernames.txt. Built-in backup names are used."), false);
            return 1;
        }

        int total = names.size();
        int totalPages = Math.max(1, (total + NAMES_PAGE_SIZE - 1) / NAMES_PAGE_SIZE);
        int page = Math.min(requestedPage, totalPages);
        int fromIndex = (page - 1) * NAMES_PAGE_SIZE;
        int toIndex = Math.min(total, fromIndex + NAMES_PAGE_SIZE);

        String joined = String.join(", ", names.subList(fromIndex, toIndex));
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Custom usernames (" + total + ", page " + page + "/" + totalPages + "): " + joined), false);
        return 1;
    }

    private static int executeAttack(CommandContext<CommandSourceStack> ctx, int targetCount) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        List<ServerPlayer> targets = new ArrayList<>(targetCount);
        Set<UUID> seenTargets = new HashSet<>();

        for (int i = 1; i <= targetCount; i++) {
            ServerPlayer target = EntityArgument.getPlayer(ctx, "target" + i);
            if (!seenTargets.add(target.getUUID())) {
                source.sendFailure(Component.literal("Each target must be a different player."));
                return 0;
            }
            targets.add(target);
        }

        List<ServerPlayer> bots = getArmyBots(source.getServer());
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("No army bots are currently available. Spawn bots first."));
            return 0;
        }

        if (targets.size() > bots.size()) {
            source.sendFailure(Component.literal("There are not enough bots to target multiple players at the same time. Spawn more bots and try again."));
            return 0;
        }

        for (ServerPlayer target : targets) {
            boolean incompatibleDimension = bots.stream().anyMatch(bot -> bot.level() != target.level());
            if (incompatibleDimension) {
                source.sendFailure(Component.literal("Cannot engage " + target.getName().getString()
                        + ": target is in dimension " + target.level().dimension().identifier()
                        + ", which does not match all army bots."));
                return 0;
            }
        }

        // Build balanced deterministic assignment before mutating any global state
        int totalBots = bots.size();
        int numTargets = targets.size();
        int baseGroupSize = totalBots / numTargets;
        int remainder = totalBots % numTargets;

        Map<UUID, UUID> newAssignments = new LinkedHashMap<>(totalBots);
        int[] assignedCounts = new int[numTargets];
        int botIndex = 0;

        for (int t = 0; t < numTargets; t++) {
            UUID targetUuid = targets.get(t).getUUID();
            int groupSize = baseGroupSize + (t < remainder ? 1 : 0);
            assignedCounts[t] = groupSize;
            for (int k = 0; k < groupSize; k++) {
                newAssignments.put(bots.get(botIndex++).getUUID(), targetUuid);
            }
        }

        // Apply assignments atomically and prune disconnected/removed bots
        Set<UUID> liveBotIds = bots.stream().map(ServerPlayer::getUUID).collect(Collectors.toSet());
        ArmyAI.botTargets.keySet().retainAll(liveBotIds);
        ArmyAI.botStates.keySet().retainAll(liveBotIds);

        for (Map.Entry<UUID, UUID> entry : newAssignments.entrySet()) {
            ArmyAI.botTargets.put(entry.getKey(), entry.getValue());
            ArmyAI.botStates.put(entry.getKey(), ArmyAI.State.ATTACK);
        }

        if (numTargets == 1) {
            String targetName = targets.get(0).getName().getString();
            source.sendSuccess(() -> Component.literal("Army engaging " + targetName + " with all available bots."), true);
        } else {
            StringBuilder summary = new StringBuilder();
            summary.append("Army engaging ").append(numTargets).append(" targets with ").append(totalBots).append(" bots. Assignments: ");
            for (int t = 0; t < numTargets; t++) {
                if (t > 0) summary.append(", ");
                summary.append(targets.get(t).getName().getString()).append(" (").append(assignedCounts[t]).append(")");
            }
            summary.append(".");
            String message = summary.toString();
            source.sendSuccess(() -> Component.literal(message), true);
        }
        return 1;
    }

    private static java.util.List<ServerPlayer> getArmyBots(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .filter(p -> ArmyAI.botStates.containsKey(p.getUUID()) && p.isAlive() && !p.isRemoved())
                .collect(Collectors.toList());
    }
}