package dev.texturehub;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.server.packs.repository.PackRepository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Gemeinsame Hilfsfunktionen. */
public final class Hub {
	public static final String MOD_VERSION = "1.1.0";
	public static final String CURRENT_MC = "26.4.1";
	public static final String CURRENT_MC_LINE = "26.4";
	public static final String CUSTOM_PACK = "TextureHub_MeinPack";
	public static final String CUSTOM_PACK_ID = "file/" + CUSTOM_PACK;
	public static final String USER_AGENT = "TextureHub-FabricMod/" + MOD_VERSION + " (Minecraft " + CURRENT_MC + ")";

	public static final ExecutorService IO = Executors.newFixedThreadPool(3, r -> {
		Thread t = new Thread(r, "TextureHub-IO");
		t.setDaemon(true);
		return t;
	});

	private Hub() {
	}

	public static Path packsDir() {
		Path p = FabricLoader.getInstance().getGameDir().resolve("resourcepacks");
		try {
			Files.createDirectories(p);
		} catch (IOException ignored) {
		}
		return p;
	}

	public static Path customPackDir() {
		return packsDir().resolve(CUSTOM_PACK);
	}

	public static Path customTextureDir(String category) {
		return customPackDir().resolve("assets").resolve("minecraft").resolve("textures").resolve(category);
	}

	public static Path customTexture(String category, String name) {
		return customTextureDir(category).resolve(name + ".png");
	}

	/** Legt das eigene Pack (Ordner + pack.mcmeta fuer 26.4 = Format 104) an, falls es fehlt. */
	public static void ensureCustomPack() throws IOException {
		Path dir = customPackDir();
		Files.createDirectories(dir);
		Path meta = dir.resolve("pack.mcmeta");
		if (!Files.exists(meta)) {
			String json = "{\n  \"pack\": {\n    \"description\": \"Texture Hub - Mein eigenes Pack\",\n"
				+ "    \"min_format\": 104,\n    \"max_format\": 104\n  }\n}\n";
			Files.writeString(meta, json, StandardCharsets.UTF_8);
		}
	}

	/** Erlaubt nur gueltige Textur-Namen (a-z, 0-9, _). Gibt null zurueck, wenn ungueltig. */
	public static String cleanName(String s) {
		if (s == null) {
			return null;
		}
		s = s.trim().toLowerCase(Locale.ROOT);
		if (s.endsWith(".png")) {
			s = s.substring(0, s.length() - 4);
		}
		return s.matches("[a-z0-9_]{1,64}") ? s : null;
	}

	public static String msg(Throwable e) {
		String m = e.getMessage();
		return (m == null || m.isBlank()) ? e.getClass().getSimpleName() : m;
	}

	public static boolean isEnabled(String packId) {
		return Minecraft.getInstance().getResourcePackRepository().getSelectedIds().contains(packId);
	}

	/**
	 * Aktiviert ein Pack (ganz oben = hoechste Prioritaet) und laedt die Ressourcen neu.
	 * Muss im Client-Thread aufgerufen werden. Gibt false zurueck, wenn Minecraft das Pack nicht kennt.
	 */
	public static boolean applyPack(String packId, boolean forceReload) {
		Minecraft mc = Minecraft.getInstance();
		PackRepository repo = mc.getResourcePackRepository();
		repo.reload();
		if (!repo.getAvailableIds().contains(packId)) {
			return false;
		}
		boolean changed = false;
		if (!repo.getSelectedIds().contains(packId)) {
			changed = repo.addPack(packId);
		}
		if (changed) {
			mc.options.updateResourcePacks(repo); // speichert Optionen und laedt bei Aenderung neu
		} else if (forceReload) {
			mc.reloadResourcePacks();
		}
		return true;
	}

	/** Schaltet das eigene Pack an/aus. Gibt den neuen Zustand zurueck (true = an). */
	public static boolean toggleCustomPack() throws IOException {
		ensureCustomPack();
		Minecraft mc = Minecraft.getInstance();
		PackRepository repo = mc.getResourcePackRepository();
		repo.reload();
		if (!repo.getAvailableIds().contains(CUSTOM_PACK_ID)) {
			return false;
		}
		boolean enabled = repo.getSelectedIds().contains(CUSTOM_PACK_ID);
		if (enabled) {
			repo.removePack(CUSTOM_PACK_ID);
		} else {
			repo.addPack(CUSTOM_PACK_ID);
		}
		mc.options.updateResourcePacks(repo);
		return !enabled;
	}

	/** Text mit Schatten (ARGB-Farbe mit Alpha 0xFF!). */
	public static void text(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color) {
		g.text(font, s, x, y, color, true);
	}

	public static void centered(GuiGraphicsExtractor g, Font font, String s, int centerX, int y, int color) {
		g.text(font, s, centerX - font.width(s) / 2, y, color, true);
	}
}
