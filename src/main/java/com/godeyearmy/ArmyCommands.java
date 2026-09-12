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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.minecraft.commands.Commands.*;

public class ArmyCommands {

    private static final List<String> FETCHED_NAMES = new ArrayList<>();

    // MASSIVE BACKUP LIST (Your names + Extras)
    private static final String[] BACKUP_NAMES = {
            // Your List
            "Huahwi", "StimpyPvP", "Tayber", "Refraction", "IntelEdits",
            "Tylarzz", "Nestorio", "Calvin", "Xenogenesis", "SuchSpeed",
            "Zyph", "tryterror", "Day_Jade4", "Nuisance", "Parrot",
            "GUAED1", "Lidibug2014", "zyzui", "Viper", "Echo",
            "Techus_", "TheRealDragon_", "hrfi", "OnlyJelly_", "PyramidKing",
            "nahfy", "CherriFire", "LK_Dwight", "squors", "Streng",
            "Samsam101", "Lafyn", "micr0bio", "Caaju", "uncrust",
            "Oliwwwcia", "Agussw", "herran15", "Sataney"
    };

    public static void register() {
        // We still try to fetch, but the backup list is now so big it doesn't matter if it fails
        fetchRealNames();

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

                                        int spawned = 0;
                                        int attempts = 0;

                                        // Track names used IN THIS BATCH to prevent asking for the same name twice
                                        Set<String> usedInBatch = new HashSet<>();

                                        while (spawned < targetCount && attempts < targetCount * 5) {
                                            attempts++;

                                            String name = getRandomName(rand);

                                            // 1. Sanitize
                                            name = name.trim();

                                            // 2. Check Uniqueness
                                            if (server.getPlayerList().getPlayerByName(name) != null || usedInBatch.contains(name)) {
                                                if (attempts > targetCount * 2) {
                                                    String suffix = "_" + rand.nextInt(100);
                                                    if (name.length() + suffix.length() > 16) {
                                                        name = name.substring(0, 16 - suffix.length());
                                                    }
                                                    name = name + suffix;
                                                } else {
                                                    continue;
                                                }
                                            }

                                            // 3. Execute
                                            usedInBatch.add(name);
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
                            .then(argument("target", EntityArgument.player())
                                    .executes(ctx -> {
                                        Entity target = EntityArgument.getEntity(ctx, "target");
                                        if (target == null) return 0;
                                        java.util.List<ServerPlayer> bots = getArmyBots(ctx.getSource().getServer());
                                        for (ServerPlayer b : bots) {
                                            ArmyAI.botTargets.put(b.getUUID(), target.getUUID());
                                        }
                                        ArmyAI.botStates.replaceAll((k, v) -> ArmyAI.State.ATTACK);
                                        ctx.getSource().sendSuccess(() -> Component.literal("Army engaging: " + target.getName().getString()), true);
                                        return 1;
                                    })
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

    private static String getRandomName(Random rand) {
        // Use fetched list if available
        if (!FETCHED_NAMES.isEmpty()) {
            return FETCHED_NAMES.get(rand.nextInt(FETCHED_NAMES.size()));
        }
        // Fallback to large static list
        return BACKUP_NAMES[rand.nextInt(BACKUP_NAMES.length)];
    }

    // --- ENHANCED FETCHING LOGIC ---
    private static void fetchRealNames() {
        CompletableFuture.runAsync(() -> {
            try {
                // Using minecraft-statistic as it's the most reliable plain HTML list
                String url = "https://minecraft-statistic.net/en/top-players/";

                HttpClient client = HttpClient.newHttpClient();
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        // Updated User-Agent to look exactly like Chrome on Windows
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.124 Safari/537.36")
                        .GET()
                        .build();

                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

                if (response.statusCode() == 200) {
                    String html = response.body();
                    // Regex matching /en/player/NAME
                    Pattern pattern = Pattern.compile("href=\"/en/player/([a-zA-Z0-9_]{3,16})\"");
                    Matcher matcher = pattern.matcher(html);

                    List<String> found = new ArrayList<>();
                    while (matcher.find()) {
                        String name = matcher.group(1);
                        if (!found.contains(name)) {
                            found.add(name);
                        }
                    }

                    if (!found.isEmpty()) {
                        synchronized (FETCHED_NAMES) {
                            FETCHED_NAMES.clear();
                            FETCHED_NAMES.addAll(found);
                        }
                        System.out.println("[ArmyMod] Fetched " + found.size() + " names dynamically.");
                    }
                }
            } catch (Exception e) {
                // Silently fail - we have the massive backup list now
            }
        });
    }

    private static java.util.List<ServerPlayer> getArmyBots(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .filter(p -> ArmyAI.botStates.containsKey(p.getUUID()))
                .collect(Collectors.toList());
    }
}