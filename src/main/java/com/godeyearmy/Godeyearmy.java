package com.godeyearmy;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Godeyearmy implements ModInitializer {
	public static final String MOD_ID = "godeyearmy";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Initializing Army Mod...");
		com.godeyearmy.config.ArmyConfigManager.load(); // Load config
		ArmyCommands.register(); // Register our commands
	}
}