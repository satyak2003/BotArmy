package com.godeyearmy.config;

import com.godeyearmy.Godeyearmy;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Thread-safe persistent manager for user-defined bot usernames stored in
 * {@code config/godeyearmy/usernames.txt}, with built-in fallback names and
 * case-insensitive collision-free batch allocation.
 */
public class UsernameManager {
    public static final Pattern VALID_USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

    public static final List<String> BACKUP_NAMES = List.of(
            "Huahwi", "StimpyPvP", "Tayber", "Refraction", "IntelEdits",
            "Tylarzz", "Nestorio", "Calvin", "Xenogenesis", "SuchSpeed",
            "Zyph", "tryterror", "Day_Jade4", "Nuisance", "Parrot",
            "GUAED1", "Lidibug2014", "zyzui", "Viper", "Echo",
            "Techus_", "TheRealDragon_", "hrfi", "OnlyJelly_", "PyramidKing",
            "nahfy", "CherriFire", "LK_Dwight", "squors", "Streng",
            "Samsam101", "Lafyn", "micr0bio", "Caaju", "uncrust",
            "Oliwwwcia", "Agussw", "herran15", "Sataney"
    );

    private static final String DEFAULT_FILE_TEMPLATE = String.join(System.lineSeparator(),
            "# BotArmy custom bot usernames",
            "# Add one Minecraft username per line (3-16 characters: A-Z, a-z, 0-9, _).",
            "# Lines starting with # and blank lines are ignored.",
            "# Examples:",
            "# Steve",
            "# Alex",
            ""
    );

    private static class DefaultHolder {
        private static final UsernameManager INSTANCE = new UsernameManager(
                FabricLoader.getInstance().getConfigDir().resolve("godeyearmy").resolve("usernames.txt")
        );
    }

    public record LoadResult(int validCount, int invalidCount, int duplicateCount) {}

    public enum AddStatus {
        ADDED, INVALID, DUPLICATE, IO_ERROR
    }

    public record AddResult(AddStatus status, String existingName) {}

    public enum RemoveStatus {
        REMOVED, NOT_FOUND, IO_ERROR
    }

    public record RemoveResult(RemoveStatus status, String removedName) {}

    private final Path filePath;
    private final Object lock = new Object();
    private volatile List<String> customNames = List.of();
    private volatile boolean loaded = false;

    public UsernameManager(Path filePath) {
        this.filePath = filePath;
    }

    public static UsernameManager getInstance() {
        return DefaultHolder.INSTANCE;
    }

    public static boolean isValidUsername(String candidate) {
        return candidate != null && VALID_USERNAME_PATTERN.matcher(candidate).matches();
    }

    public List<String> getCustomNames() {
        ensureLoaded();
        return customNames;
    }

    public void ensureLoaded() {
        if (!loaded) {
            load();
        }
    }

    public LoadResult load() {
        synchronized (lock) {
            return loadInternal();
        }
    }

    public LoadResult reload() {
        synchronized (lock) {
            return loadInternal();
        }
    }

    private LoadResult loadInternal() {
        loaded = true;
        if (!Files.exists(filePath)) {
            createDefaultFile();
            customNames = List.of();
            return new LoadResult(0, 0, 0);
        }

        List<String> parsed = new ArrayList<>();
        Set<String> seenLower = new HashSet<>();
        int invalidCount = 0;
        int duplicateCount = 0;

        try {
            List<String> lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String trimmed = lines.get(i).trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                if (!isValidUsername(trimmed)) {
                    invalidCount++;
                    Godeyearmy.LOGGER.warn("Skipping invalid bot username '{}' at {}:{} (must be 3-16 chars: A-Z, a-z, 0-9, _).",
                            trimmed, filePath.getFileName(), i + 1);
                    continue;
                }
                String lower = trimmed.toLowerCase(Locale.ROOT);
                if (!seenLower.add(lower)) {
                    duplicateCount++;
                    Godeyearmy.LOGGER.warn("Skipping duplicate bot username '{}' at {}:{} (case-insensitive match already loaded).",
                            trimmed, filePath.getFileName(), i + 1);
                    continue;
                }
                parsed.add(trimmed);
            }
        } catch (IOException e) {
            Godeyearmy.LOGGER.error("Failed to read custom usernames from {}", filePath, e);
        }

        customNames = List.copyOf(parsed);
        return new LoadResult(parsed.size(), invalidCount, duplicateCount);
    }

    public AddResult addName(String rawInput) {
        if (rawInput == null) {
            return new AddResult(AddStatus.INVALID, null);
        }
        String trimmed = rawInput.trim();
        if (!isValidUsername(trimmed)) {
            return new AddResult(AddStatus.INVALID, null);
        }

        synchronized (lock) {
            if (!loaded) {
                loadInternal();
            }
            String lower = trimmed.toLowerCase(Locale.ROOT);
            for (String existing : customNames) {
                if (existing.toLowerCase(Locale.ROOT).equals(lower)) {
                    return new AddResult(AddStatus.DUPLICATE, existing);
                }
            }

            List<String> updated = new ArrayList<>(customNames);
            updated.add(trimmed);
            if (!saveInternal(updated)) {
                return new AddResult(AddStatus.IO_ERROR, null);
            }
            customNames = List.copyOf(updated);
            return new AddResult(AddStatus.ADDED, trimmed);
        }
    }

    public RemoveResult removeName(String rawInput) {
        if (rawInput == null) {
            return new RemoveResult(RemoveStatus.NOT_FOUND, null);
        }
        String trimmed = rawInput.trim();
        if (trimmed.isEmpty()) {
            return new RemoveResult(RemoveStatus.NOT_FOUND, null);
        }

        synchronized (lock) {
            if (!loaded) {
                loadInternal();
            }
            String lower = trimmed.toLowerCase(Locale.ROOT);
            List<String> updated = new ArrayList<>(customNames.size());
            String removed = null;
            for (String existing : customNames) {
                if (removed == null && existing.toLowerCase(Locale.ROOT).equals(lower)) {
                    removed = existing;
                } else {
                    updated.add(existing);
                }
            }
            if (removed == null) {
                return new RemoveResult(RemoveStatus.NOT_FOUND, null);
            }
            if (!saveInternal(updated)) {
                return new RemoveResult(RemoveStatus.IO_ERROR, null);
            }
            customNames = List.copyOf(updated);
            return new RemoveResult(RemoveStatus.REMOVED, removed);
        }
    }

    /**
     * Creates a batch allocator that selects unused custom usernames first,
     * then built-in backup names, and finally collision-checked numeric-suffixed names.
     */
    public BatchAllocator createBatchAllocator(Set<String> initialReservedLower, Random random) {
        ensureLoaded();
        return new BatchAllocator(customNames, BACKUP_NAMES, initialReservedLower, random);
    }

    private void createDefaultFile() {
        try {
            Path parent = filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            writeAtomically(DEFAULT_FILE_TEMPLATE);
        } catch (IOException e) {
            Godeyearmy.LOGGER.error("Failed to create default usernames file at {}", filePath, e);
        }
    }

    private boolean saveInternal(List<String> names) {
        List<String> commentLines = new ArrayList<>();
        if (Files.exists(filePath)) {
            try {
                for (String line : Files.readAllLines(filePath, StandardCharsets.UTF_8)) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("#")) {
                        commentLines.add(line);
                    }
                }
            } catch (IOException e) {
                Godeyearmy.LOGGER.warn("Could not read existing comments from {}, rewriting with default header.", filePath, e);
            }
        }

        StringBuilder content = new StringBuilder();
        if (commentLines.isEmpty()) {
            content.append(DEFAULT_FILE_TEMPLATE);
        } else {
            for (String comment : commentLines) {
                content.append(comment).append(System.lineSeparator());
            }
        }
        for (String name : names) {
            content.append(name).append(System.lineSeparator());
        }

        try {
            Path parent = filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            writeAtomically(content.toString());
            return true;
        } catch (IOException e) {
            Godeyearmy.LOGGER.error("Failed to save custom usernames to {}", filePath, e);
            return false;
        }
    }

    private void writeAtomically(String text) throws IOException {
        Path tempPath = filePath.resolveSibling(filePath.getFileName() + ".tmp");
        Files.writeString(tempPath, text, StandardCharsets.UTF_8);
        try {
            Files.move(tempPath, filePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tempPath, filePath, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Stateful per-batch allocator ensuring Priority (custom -> backup -> suffixed)
     * and case-insensitive uniqueness against online players, existing bots, and the current batch.
     */
    public static class BatchAllocator {
        private static final int MAX_SUFFIX_ATTEMPTS = 1000;

        private final List<String> customPool;
        private final List<String> backupPool;
        private final List<String> suffixBases;
        private final Set<String> reservedLower;
        private final Random random;
        private int customIdx = 0;
        private int backupIdx = 0;
        private int sequentialCounter = 1;

        public BatchAllocator(List<String> customNames, List<String> backupNames, Set<String> initialReservedLower, Random random) {
            this.customPool = new ArrayList<>(customNames);
            this.backupPool = new ArrayList<>(backupNames);
            this.random = random != null ? random : new Random();
            Collections.shuffle(this.customPool, this.random);
            Collections.shuffle(this.backupPool, this.random);

            List<String> bases = new ArrayList<>(this.customPool);
            bases.addAll(this.backupPool);
            if (bases.isEmpty()) {
                bases.add("BotArmy");
            }
            this.suffixBases = bases;

            this.reservedLower = new HashSet<>();
            if (initialReservedLower != null) {
                for (String name : initialReservedLower) {
                    if (name != null) {
                        this.reservedLower.add(name.trim().toLowerCase(Locale.ROOT));
                    }
                }
            }
        }

        public String allocateNext() {
            // 1. Custom pool first (never pick a built-in name while unused valid custom names remain)
            while (customIdx < customPool.size()) {
                String candidate = customPool.get(customIdx++).trim();
                if (tryReserve(candidate)) {
                    return candidate;
                }
            }

            // 2. Built-in backup pool second
            while (backupIdx < backupPool.size()) {
                String candidate = backupPool.get(backupIdx++).trim();
                if (tryReserve(candidate)) {
                    return candidate;
                }
            }

            // 3. Suffix-based fallback (validated and checked against reserved set, bounded retries)
            for (int attempt = 0; attempt < MAX_SUFFIX_ATTEMPTS; attempt++) {
                String base = suffixBases.get(attempt < 200
                        ? random.nextInt(suffixBases.size())
                        : (attempt % suffixBases.size()));
                String suffix = attempt < 200
                        ? "_" + (1 + random.nextInt(999))
                        : "_" + (sequentialCounter++);

                if (suffix.length() >= 16) {
                    continue;
                }
                int maxBaseLen = Math.min(base.length(), 16 - suffix.length());
                if (maxBaseLen < 1) {
                    continue;
                }
                String candidate = base.substring(0, maxBaseLen) + suffix;
                if (tryReserve(candidate)) {
                    return candidate;
                }
            }

            return null;
        }

        private boolean tryReserve(String candidate) {
            if (!isValidUsername(candidate)) {
                return false;
            }
            String lower = candidate.toLowerCase(Locale.ROOT);
            return reservedLower.add(lower);
        }
    }
}
