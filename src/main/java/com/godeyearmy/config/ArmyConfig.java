package com.godeyearmy.config;

import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.HashMap;
import java.util.Map;

public class ArmyConfig {
    public Difficulty currentDifficulty = Difficulty.MEDIUM;
    public CustomDifficulty customSettings = new CustomDifficulty();

    public enum Difficulty {
        NOOB, EASY, MEDIUM, HARD, ANUBIS, CUSTOM
    }

    public enum AssemblyPattern {
        LINE, SQUARE, FILLED_SQUARE, TRIANGLE, FILLED_TRIANGLE
    }

    public AssemblyPattern defaultAssemblyPattern = AssemblyPattern.SQUARE;

    public static class CustomDifficulty {
        // Materials (e.g. "diamond", "netherite")
        public String helmetMaterial = "diamond";
        public String chestplateMaterial = "diamond";
        public String leggingsMaterial = "diamond";
        public String bootsMaterial = "diamond";
        public String swordMaterial = "diamond";

        // Enchantment toggles
        public boolean prot4 = true;
        public boolean unbreaking3 = true;
        public boolean sharp5 = true;
        public boolean randomProt = false; // like EASY
    }

    public ClassSettings classSettings = new ClassSettings();

    public enum BotClass {
        CLASSIC, SWORD, AXE, GROUND_MACE, ELYTRA_MACE, CRYSTAL, MINECART
    }

    public static class ClassSettings {
        public boolean enableCustomClasses = false;
        
        // Single Class Mode
        public boolean enableSingleClassMode = false;
        public BotClass singleClassType = BotClass.SWORD;

        // Individual counts requested by user
        public int swordCount = 0;
        public int axeCount = 0;
        public int groundMaceCount = 0;
        public int elytraMaceCount = 0;
        public int crystalCount = 0;
        public int minecartCount = 0;
        public int classicCount = 0;

        // Per-class total totem supply (0-64, default 4)
        public int classicTotems = 4;
        public int swordTotems = 4;
        public int axeTotems = 4;
        public int groundMaceTotems = 4;
        public int elytraMaceTotems = 4;
        public int crystalTotems = 4;
        public int minecartTotems = 4;

        /** Returns the clamped (0-64) total totem count configured for the given bot class. */
        public int getTotemCount(BotClass botClass) {
            if (botClass == null) {
                return 4;
            }
            int raw = switch (botClass) {
                case CLASSIC -> classicTotems;
                case SWORD -> swordTotems;
                case AXE -> axeTotems;
                case GROUND_MACE -> groundMaceTotems;
                case ELYTRA_MACE -> elytraMaceTotems;
                case CRYSTAL -> crystalTotems;
                case MINECART -> minecartTotems;
            };
            return Math.max(0, Math.min(64, raw));
        }
    }

    /** Returns the clamped (0-64) total totem count configured for the given bot class. */
    public int getTotemCount(BotClass botClass) {
        if (classSettings == null) {
            return 4;
        }
        return classSettings.getTotemCount(botClass);
    }
}
