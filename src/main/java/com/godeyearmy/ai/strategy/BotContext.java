package com.godeyearmy.ai.strategy;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import com.godeyearmy.config.ArmyConfig;

public class BotContext {
    public final ServerPlayer bot;
    public LivingEntity target;
    public ArmyConfig.Difficulty difficulty;
    public ArmyConfig.BotClass botClass;

    public BotContext(ServerPlayer bot, LivingEntity target, ArmyConfig.Difficulty difficulty, ArmyConfig.BotClass botClass) {
        this.bot = bot;
        this.target = target;
        this.difficulty = difficulty;
        this.botClass = botClass;
    }
}
