package com.godeyearmy;

import com.godeyearmy.ai.ArmyAI;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.text.Text;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.minecraft.server.command.CommandManager.*;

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
                                            // If player is online OR we already queued this name...
                                            if (server.getPlayerManager().getPlayer(name) != null || usedInBatch.contains(name)) {
                                                // If we are struggling to find names (many attempts), force a number suffix
                                                if (attempts > targetCount * 2) {
                                                    name = name + "_" + rand.nextInt(1000);
                                                } else {
                                                    continue; // Try again for a clean name
                                                }
                                            }

                                            // 3. Execute
                                            usedInBatch.add(name);
                                            String cmd = String.format("player %s spawn at ~ ~ ~", name);
                                            server.getCommandManager().parseAndExecute(ctx.getSource(), cmd);
                                            spawned++;
                                        }

                                        int finalSpawned = spawned;
                                        ctx.getSource().sendFeedback(() -> Text.literal("Spawned " + finalSpawned + " Bots."), true);
                                        return 1;
                                    })
                            )
                    )
                    // ... (Keep existing State/Attack/Stop commands same as before) ...
                    .then(literal("state")
                            .then(literal("idle")
                                    .executes(ctx -> {
                                        ArmyAI.botStates.replaceAll((k, v) -> ArmyAI.State.IDLE);
                                        ctx.getSource().sendFeedback(() -> Text.literal("Army state: IDLE"), true);
                                        return 1;
                                    })
                            )
                            .then(literal("patrol")
                                    .executes(ctx -> {
                                        ArmyAI.botStates.replaceAll((k, v) -> ArmyAI.State.PATROL);
                                        ctx.getSource().sendFeedback(() -> Text.literal("Army state: PATROL"), true);
                                        return 1;
                                    })
                            )
                    )
                    .then(literal("attack")
                            .then(argument("target", EntityArgumentType.player())
                                    .executes(ctx -> {
                                        Entity target = EntityArgumentType.getEntity(ctx, "target");
                                        if (target == null) return 0;
                                        ArmyAI.targetUUID = target.getUuid();
                                        ArmyAI.botStates.replaceAll((k, v) -> ArmyAI.State.ATTACK);
                                        ctx.getSource().sendFeedback(() -> Text.literal("Army engaging: " + target.getName().getString()), true);
                                        return 1;
                                    })
                            )
                    )
                    .then(literal("stop")
                            .executes(ctx -> {
                                ArmyAI.targetUUID = null;
                                ArmyAI.botStates.replaceAll((k, v) -> ArmyAI.State.IDLE);
                                ctx.getSource().sendFeedback(() -> Text.literal("Army Stopped."), true);
                                return 1;
                            })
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
}