package com.godeyearmy;

import com.godeyearmy.inventory.BotInventoryMenu;
import com.godeyearmy.inventory.BotInventoryScreen;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.gui.screens.MenuScreens;

public class GodeyearmyClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		MenuScreens.register(BotInventoryMenu.MENU_TYPE, BotInventoryScreen::new);
	}
}