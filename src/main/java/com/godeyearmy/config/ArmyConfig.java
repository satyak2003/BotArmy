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
    }
}
