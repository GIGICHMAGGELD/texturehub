package dev.texturehub;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.io.IOException;

public class MenuScreen extends Screen {
	private final Screen parent;
	private Button toggleBtn;
	private String status = "";

	public MenuScreen(Screen parent) {
		super(Component.literal("Texture Hub"));
		this.parent = parent;
	}

	private Component toggleLabel() {
		return Component.literal("Mein Pack: " + (Hub.isEnabled(Hub.CUSTOM_PACK_ID) ? "AN" : "AUS") + " (klicken zum Umschalten)");
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int y = Math.max(34, this.height / 4 - 10);
		int w = 240;

		this.addRenderableWidget(Button.builder(Component.literal("Texturepacks entdecken & laden"),
			b -> this.minecraft.setScreenAndShow(new BrowserScreen(this))).bounds(cx - w / 2, y, w, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Pixel-Editor: eigene Textur malen"),
			b -> this.minecraft.setScreenAndShow(new EditorScreen(this))).bounds(cx - w / 2, y + 24, w, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Mixer: Texturen aus Packs auswaehlen"),
			b -> this.minecraft.setScreenAndShow(new MixerScreen(this))).bounds(cx - w / 2, y + 48, w, 20).build());

		this.toggleBtn = this.addRenderableWidget(Button.builder(toggleLabel(), b -> {
			try {
				boolean on = Hub.toggleCustomPack();
				status = on ? "Mein Pack ist jetzt aktiv." : "Mein Pack ist jetzt aus.";
			} catch (IOException e) {
				status = "Fehler: " + Hub.msg(e);
			}
			b.setMessage(toggleLabel());
		}).bounds(cx - w / 2, y + 80, w, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Zurueck"), b -> this.onClose())
			.bounds(cx - 50, y + 108, 100, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor context) {
		super.extractRenderState(context);
		int mouseX = context.mouseX();
		int mouseY = context.mouseY();
		Hub.centered(context, this.font, "Texture Hub", this.width / 2, 12, 0xFFFFFFFF);
		int y = Math.max(34, this.height / 4 - 10) + 134;
		if (!status.isEmpty()) {
			Hub.centered(context, this.font, status, this.width / 2, y, 0xFFFFFF55);
		}
		Hub.centered(context, this.font, "Packs: .minecraft/resourcepacks  |  Eigenes Pack: " + Hub.CUSTOM_PACK,
			this.width / 2, this.height - 14, 0xFFAAAAAA);
	}

	@Override
	public void onClose() {
		this.minecraft.setScreenAndShow(this.parent);
	}
}
