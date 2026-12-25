package dev.texturehub;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Merkt sich, welches Modrinth-Projekt unter welchem Dateinamen installiert wurde. */
final class Installed {
	private Installed() {
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("texturehub_installed.json");
	}

	private static synchronized Map<String, String> load() {
		Map<String, String> map = new HashMap<>();
		try {
			if (Files.exists(file())) {
				JsonObject o = JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8)).getAsJsonObject();
				for (Map.Entry<String, com.google.gson.JsonElement> e : o.entrySet()) {
					map.put(e.getKey(), e.getValue().getAsString());
				}
			}
		} catch (Exception ignored) {
		}
		return map;
	}

	static synchronized void put(String projectId, String filename) {
		Map<String, String> map = load();
		map.put(projectId, filename);
		JsonObject o = new JsonObject();
		map.forEach(o::addProperty);
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), o.toString(), StandardCharsets.UTF_8);
		} catch (IOException ignored) {
		}
	}

	static boolean isInstalled(String projectId) {
		String f = load().get(projectId);
		return f != null && Files.exists(Hub.packsDir().resolve(f));
	}
}
