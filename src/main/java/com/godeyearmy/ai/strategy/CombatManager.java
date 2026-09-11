package com.godeyearmy.ai.strategy;

import com.godeyearmy.config.ArmyConfig.BotClass;
import java.util.EnumMap;
import java.util.Map;

public class CombatManager {
    private static final Map<BotClass, CombatStrategy> STRATEGIES = new EnumMap<>(BotClass.class);

    static {
        STRATEGIES.put(BotClass.CLASSIC, new ClassicCombatStrategy());
        STRATEGIES.put(BotClass.SWORD, new SwordCombatStrategy());
        STRATEGIES.put(BotClass.AXE, new AxeCombatStrategy());
        STRATEGIES.put(BotClass.GROUND_MACE, new GroundMaceCombatStrategy());
        STRATEGIES.put(BotClass.ELYTRA_MACE, new ElytraMaceCombatStrategy());
        STRATEGIES.put(BotClass.CRYSTAL, new CrystalCombatStrategy());
        STRATEGIES.put(BotClass.MINECART, new MinecartCombatStrategy());
    }

    public static CombatStrategy getStrategy(BotClass botClass) {
        return STRATEGIES.getOrDefault(botClass, STRATEGIES.get(BotClass.CLASSIC));
    }
}
