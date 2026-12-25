package dev.texturehub;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Eine Quelle fuer Texturen: ein installiertes Pack (ZIP/Ordner) oder die aktuell aktiven Ressourcen. */
abstract class PackSource {
	final String label;

	PackSource(String label) {
		this.label = label;
	}

	/** Namen (ohne .png) aller Texturen der Kategorie "item" oder "block". */
	abstract List<String> names(String category);

	abstract byte[] read(String category, String name) throws IOException;

	/** Animations-Metadaten (name.png.mcmeta) oder null. */
	abstract byte[] readMeta(String category, String name) throws IOException;

	static boolean valid(String rest) {
		return rest.matches("[a-z0-9_.-]+");
	}

	static List<PackSource> discover() {
		List<PackSource> list = new ArrayList<>();
		list.add(new ActiveSource());
		List<Path> paths = new ArrayList<>();
		try (DirectoryStream<Path> ds = Files.newDirectoryStream(Hub.packsDir())) {
			for (Path p : ds) {
				paths.add(p);
			}
		} catch (IOException ignored) {
		}
		paths.sort(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()));
		for (Path p : paths) {
			String n = p.getFileName().toString();
			if (n.equals(Hub.CUSTOM_PACK)) {
				continue;
			}
			if (Files.isDirectory(p)) {
				list.add(new DirSource(p));
			} else if (n.toLowerCase().endsWith(".zip")) {
				list.add(new ZipSource(p));
			}
		}
		return list;
	}

	// ------------------------------------------------------------------ ZIP
	static final class ZipSource extends PackSource {
		private final Path path;
		private String root;

		ZipSource(Path path) {
			super(path.getFileName().toString().replaceFirst("(?i)\\.zip$", ""));
			this.path = path;
		}

		private synchronized String root(ZipFile z) {
			if (root != null) {
				return root;
			}
			String found = null;
			Enumeration<? extends ZipEntry> en = z.entries();
			while (en.hasMoreElements()) {
				String n = en.nextElement().getName();
				if (n.equals("pack.mcmeta")) {
					found = "";
					break;
				}
				if (found == null && n.endsWith("/pack.mcmeta") && n.indexOf('/') == n.lastIndexOf('/')) {
					found = n.substring(0, n.length() - "pack.mcmeta".length());
				}
			}
			root = found == null ? "" : found;
			return root;
		}

		@Override
		List<String> names(String category) {
			List<String> out = new ArrayList<>();
			try (ZipFile z = new ZipFile(path.toFile())) {
				String pre = root(z) + "assets/minecraft/textures/" + category + "/";
				Enumeration<? extends ZipEntry> en = z.entries();
				while (en.hasMoreElements()) {
					ZipEntry e = en.nextElement();
					String n = e.getName();
					if (e.isDirectory() || !n.startsWith(pre) || !n.endsWith(".png")) {
						continue;
					}
					String rest = n.substring(pre.length(), n.length() - 4);
					if (!rest.contains("/") && valid(rest)) {
						out.add(rest);
					}
				}
			} catch (IOException ignored) {
			}
			Collections.sort(out);
			return out;
		}

		private byte[] entry(String category, String file) throws IOException {
			try (ZipFile z = new ZipFile(path.toFile())) {
				ZipEntry e = z.getEntry(root(z) + "assets/minecraft/textures/" + category + "/" + file);
				if (e == null) {
					return null;
				}
				try (InputStream in = z.getInputStream(e)) {
					return in.readAllBytes();
				}
			}
		}

		@Override
		byte[] read(String category, String name) throws IOException {
			byte[] b = entry(category, name + ".png");
			if (b == null) {
				throw new FileNotFoundException(category + "/" + name);
			}
			return b;
		}

		@Override
		byte[] readMeta(String category, String name) throws IOException {
			return entry(category, name + ".png.mcmeta");
		}
	}

	// ---------------------------------------------------------------- Ordner
	static final class DirSource extends PackSource {
		private final Path root;

		DirSource(Path dir) {
			super(dir.getFileName().toString());
			Path r = dir;
			if (!Files.isDirectory(dir.resolve("assets"))) {
				try (Stream<Path> s = Files.list(dir)) {
					Optional<Path> sub = s.filter(p -> Files.isDirectory(p.resolve("assets"))).findFirst();
					if (sub.isPresent()) {
						r = sub.get();
					}
				} catch (IOException ignored) {
				}
			}
			this.root = r;
		}

		private Path dir(String category) {
			return root.resolve("assets").resolve("minecraft").resolve("textures").resolve(category);
		}

		@Override
		List<String> names(String category) {
			List<String> out = new ArrayList<>();
			Path d = dir(category);
			if (Files.isDirectory(d)) {
				try (Stream<Path> s = Files.list(d)) {
					s.filter(Files::isRegularFile).forEach(p -> {
						String n = p.getFileName().toString();
						if (n.endsWith(".png")) {
							String rest = n.substring(0, n.length() - 4);
							if (valid(rest)) {
								out.add(rest);
							}
						}
					});
				} catch (IOException ignored) {
				}
			}
			Collections.sort(out);
			return out;
		}

		@Override
		byte[] read(String category, String name) throws IOException {
			return Files.readAllBytes(dir(category).resolve(name + ".png"));
		}

		@Override
		byte[] readMeta(String category, String name) throws IOException {
			Path p = dir(category).resolve(name + ".png.mcmeta");
			return Files.exists(p) ? Files.readAllBytes(p) : null;
		}
	}

	// ------------------------------------------------ aktive Ressourcen (inkl. Vanilla)
	static final class ActiveSource extends PackSource {
		ActiveSource() {
			super("Aktive Ressourcen (Standard-Minecraft)");
		}

		private ResourceManager rm() {
			return Minecraft.getInstance().getResourceManager();
		}

		@Override
		List<String> names(String category) {
			List<String> out = new ArrayList<>();
			String prefix = "textures/" + category + "/";
			Map<Identifier, Resource> map = rm().listResources("textures/" + category,
				id -> id.getNamespace().equals("minecraft") && id.getPath().endsWith(".png"));
			for (Identifier id : map.keySet()) {
				String p = id.getPath();
				if (!p.startsWith(prefix)) {
					continue;
				}
				String rest = p.substring(prefix.length(), p.length() - 4);
				if (!rest.contains("/") && valid(rest)) {
					out.add(rest);
				}
			}
			Collections.sort(out);
			return out;
		}

		@Override
		byte[] read(String category, String name) throws IOException {
			Identifier id = Identifier.fromNamespaceAndPath("minecraft", "textures/" + category + "/" + name + ".png");
			Optional<Resource> r = rm().getResource(id);
			if (r.isEmpty()) {
				throw new FileNotFoundException(category + "/" + name);
			}
			try (InputStream in = r.get().open()) {
				return in.readAllBytes();
			}
		}

		@Override
		byte[] readMeta(String category, String name) throws IOException {
			Identifier id = Identifier.fromNamespaceAndPath("minecraft", "textures/" + category + "/" + name + ".png.mcmeta");
			Optional<Resource> r = rm().getResource(id);
			if (r.isEmpty()) {
				return null;
			}
			try (InputStream in = r.get().open()) {
				return in.readAllBytes();
			}
		}
	}
}
