package com.godeyearmy;

import com.godeyearmy.config.UsernameManager;
import com.godeyearmy.inventory.BotInventoryMenu;
import com.godeyearmy.inventory.BotInventorySessionManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Godeyearmy implements ModInitializer {
	public static final String MOD_ID = "godeyearmy";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Initializing Army Mod...");
		com.godeyearmy.config.ArmyConfigManager.load(); // Load config
		ServerLifecycleEvents.SERVER_STARTING.register(server -> UsernameManager.getInstance().load());
		BotInventoryMenu.register();
		BotInventorySessionManager.registerEvents();
		ArmyCommands.register(); // Register our commands
	}
}