package dev.texturehub;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

public class TextureHubClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// Button oben links im Hauptmenue und im Pausemenue
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof TitleScreen || screen instanceof PauseScreen) {
				Screens.getWidgets(screen).add(
					Button.builder(Component.literal("Texture Hub"), b -> client.setScreenAndShow(new MenuScreen(screen)))
						.bounds(6, 6, 80, 20)
						.build()
				);
			}
		});
	}
}
