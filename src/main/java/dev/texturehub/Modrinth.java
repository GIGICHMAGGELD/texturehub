package dev.texturehub;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** Zugriff auf die offizielle Modrinth-API (https://docs.modrinth.com). */
final class Modrinth {
	static final String API = "https://api.modrinth.com/v2";

	record Hit(String id, String title, String author, String description, long downloads) {
	}

	record Page(List<Hit> hits, int total) {
	}

	private Modrinth() {
	}

	private static String enc(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8);
	}

	private static String str(JsonObject o, String key) {
		JsonElement e = o.get(key);
		return (e == null || e.isJsonNull()) ? "" : e.getAsString();
	}

	private static HttpURLConnection open(String url) throws IOException {
		HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
		c.setRequestProperty("User-Agent", Hub.USER_AGENT);
		c.setRequestProperty("Accept", "application/json, */*");
		c.setConnectTimeout(15000);
		c.setReadTimeout(30000);
		c.setInstanceFollowRedirects(true);
		int code = c.getResponseCode();
		if (code >= 400) {
			c.disconnect();
			throw new IOException("Modrinth antwortet mit HTTP " + code);
		}
		return c;
	}

	private static String getString(String url) throws IOException {
		HttpURLConnection c = open(url);
		try (InputStream in = c.getInputStream()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} finally {
			c.disconnect();
		}
	}

	/** Sucht Resource Packs. Ohne Suchbegriff: die meistgeladenen Packs. */
	static Page search(String query, int page, int pageSize, boolean onlyCurrent) throws IOException {
		String facets = onlyCurrent
			? "[[\"project_type:resourcepack\"],[\"versions:" + Hub.CURRENT_MC + "\",\"versions:" + Hub.CURRENT_MC_LINE + "\"]]"
			: "[[\"project_type:resourcepack\"]]";
		String index = query.isBlank() ? "downloads" : "relevance";
		String url = API + "/search?query=" + enc(query) + "&facets=" + enc(facets)
			+ "&index=" + index + "&limit=" + pageSize + "&offset=" + (page * pageSize);
		JsonObject root = JsonParser.parseString(getString(url)).getAsJsonObject();
		List<Hit> hits = new ArrayList<>();
		for (JsonElement e : root.getAsJsonArray("hits")) {
			JsonObject h = e.getAsJsonObject();
			long dl = h.has("downloads") && !h.get("downloads").isJsonNull() ? h.get("downloads").getAsLong() : 0L;
			hits.add(new Hit(str(h, "project_id"), str(h, "title"), str(h, "author"), str(h, "description"), dl));
		}
		int total = root.has("total_hits") ? root.get("total_hits").getAsInt() : hits.size();
		return new Page(hits, total);
	}

	private static String safeFile(String name) {
		String s = name.replaceAll("[^A-Za-z0-9._ \\-()\\[\\]]", "_");
		if (s.startsWith(".")) {
			s = "_" + s;
		}
		if (!s.toLowerCase(Locale.ROOT).endsWith(".zip")) {
			s = s + ".zip";
		}
		return s;
	}

	/** Laedt die neueste passende Version eines Packs in den resourcepacks-Ordner. */
	static Path install(Hit hit, boolean onlyCurrent, Consumer<String> status) throws IOException {
		status.accept("Suche Version fuer \"" + hit.title() + "\" ...");
		String vurl = API + "/project/" + hit.id() + "/version"
			+ (onlyCurrent ? "?game_versions=" + enc("[\"" + Hub.CURRENT_MC + "\",\"" + Hub.CURRENT_MC_LINE + "\"]") : "");
		JsonArray versions = JsonParser.parseString(getString(vurl)).getAsJsonArray();

		JsonObject file = null;
		for (JsonElement ve : versions) {
			JsonArray files = ve.getAsJsonObject().getAsJsonArray("files");
			if (files == null || files.size() == 0) {
				continue;
			}
			JsonObject pick = files.get(0).getAsJsonObject();
			for (JsonElement fe : files) {
				JsonObject f = fe.getAsJsonObject();
				if (f.has("primary") && !f.get("primary").isJsonNull() && f.get("primary").getAsBoolean()) {
					pick = f;
				}
			}
			if (str(pick, "filename").toLowerCase(Locale.ROOT).endsWith(".zip")) {
				file = pick;
				break; // Modrinth liefert die neueste Version zuerst
			}
		}
		if (file == null) {
			throw new IOException(onlyCurrent
				? "Keine Version fuer " + Hub.CURRENT_MC + " gefunden (Filter ausschalten?)"
				: "Keine passende ZIP-Datei gefunden");
		}

		String filename = safeFile(str(file, "filename"));
		Path target = Hub.packsDir().resolve(filename);
		if (Files.exists(target)) {
			status.accept("Bereits installiert, aktiviere ...");
		} else {
			download(str(file, "url"), target, hit.title(), status);
		}
		Installed.put(hit.id(), filename);
		return target;
	}

	private static void download(String url, Path target, String title, Consumer<String> status) throws IOException {
		Path part = target.resolveSibling(target.getFileName() + ".part");
		HttpURLConnection c = open(url);
		try {
			long len = c.getContentLengthLong();
			long done = 0;
			long lastUi = 0;
			try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(part)) {
				byte[] buf = new byte[65536];
				int n;
				while ((n = in.read(buf)) != -1) {
					out.write(buf, 0, n);
					done += n;
					long now = System.currentTimeMillis();
					if (now - lastUi > 200) {
						lastUi = now;
						String p = len > 0 ? (done * 100 / len) + "%" : mb(done);
						status.accept("Lade \"" + title + "\" ... " + p + (len > 0 ? " von " + mb(len) : ""));
					}
				}
			}
			// pruefen, ob es wirklich ein Resource Pack ist
			try (ZipFile z = new ZipFile(part.toFile())) {
				boolean ok = z.stream().anyMatch(e -> e.getName().endsWith("pack.mcmeta"));
				if (!ok) {
					throw new IOException("Die Datei enthaelt keine pack.mcmeta");
				}
			} catch (ZipException e) {
				throw new IOException("Die heruntergeladene Datei ist kein gueltiges ZIP");
			}
			Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			try {
				Files.deleteIfExists(part);
			} catch (IOException ignored) {
			}
			throw e;
		} finally {
			c.disconnect();
		}
	}

	private static String mb(long bytes) {
		return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
	}
}
