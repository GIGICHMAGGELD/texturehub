package dev.texturehub;

import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Mixer: Aus beliebigen installierten Packs einzelne Item-/Block-Texturen anklicken
 * und in das eigene Pack uebernehmen.
 */
public class MixerScreen extends Screen {
	private static final int CELL = 24;
	private static final int GRID_Y = 46;

	private final Screen parent;
	private List<PackSource> sources;
	private int srcIdx = 0;
	private boolean block = false;
	private String filter = "";
	private int page = 0;
	private List<String> allNames = List.of();
	private List<String> filtered = List.of();
	private final Set<String> mine = ConcurrentHashMap.newKeySet();
	private final Map<String, List<int[]>> thumbs = new ConcurrentHashMap<>();
	private final Set<String> pending = ConcurrentHashMap.newKeySet();
	private volatile String status = "";

	private Button srcBtn;
	private Button catBtn;
	private EditBox filterField;
	private int cols = 1;
	private int rows = 1;
	private int gx0 = 10;

	public MixerScreen(Screen parent) {
		super(Component.literal("Mixer"));
		this.parent = parent;
	}

	private String cat() {
		return block ? "block" : "item";
	}

	private PackSource src() {
		return sources.get(srcIdx);
	}

	private Component srcLabel() {
		return Component.literal(this.font.plainSubstrByWidth("Quelle: " + src().label, srcBtn == null ? 140 : srcBtn.getWidth() - 10));
	}

	@Override
	protected void init() {
		if (sources == null) {
			sources = PackSource.discover();
			reloadNames();
		}
		int w = this.width;
		int srcW = Math.min(200, w - 170);
		this.srcBtn = this.addRenderableWidget(Button.builder(Component.empty(), b -> {
			srcIdx = (srcIdx + 1) % sources.size();
			page = 0;
			reloadNames();
			b.setMessage(srcLabel());
		}).bounds(10, 20, srcW, 18).build());
		this.srcBtn.setMessage(srcLabel());

		int catX = 10 + srcW + 4;
		this.catBtn = this.addRenderableWidget(Button.builder(Component.literal("Typ: " + (block ? "Block" : "Item")), b -> {
			block = !block;
			page = 0;
			reloadNames();
			b.setMessage(Component.literal("Typ: " + (block ? "Block" : "Item")));
		}).bounds(catX, 20, 70, 18).build());

		int fx = catX + 74;
		this.filterField = new EditBox(this.font, fx, 20, Math.max(40, w - 10 - fx), 18, Component.literal("Filter"));
		this.filterField.setMaxLength(32);
		this.filterField.setHint(Component.literal("Filter..."));
		this.filterField.setValue(filter);
		this.filterField.setResponder(s -> {
			filter = s;
			page = 0;
			applyFilter();
		});
		this.addRenderableWidget(this.filterField);

		cols = Math.max(1, Math.min(16, (w - 20) / CELL));
		rows = Math.max(1, Math.min(8, (this.height - GRID_Y - 66) / CELL));
		gx0 = (w - cols * CELL) / 2;

		this.addRenderableWidget(Button.builder(Component.literal("<"), b -> {
			if (page > 0) {
				page--;
			}
		}).bounds(10, this.height - 50, 30, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal(">"), b -> {
			if (page + 1 < pageCount()) {
				page++;
			}
		}).bounds(44, this.height - 50, 30, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Alle gefilterten uebernehmen"), b -> copyAll())
			.bounds(80, this.height - 50, Math.min(180, w - 90), 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Mix anwenden (neu laden)"), b -> applyMix())
			.bounds(10, this.height - 26, 150, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Zurueck"), b -> this.onClose())
			.bounds(w - 74, this.height - 26, 64, 20).build());
	}

	private int pageSize() {
		return cols * rows;
	}

	private int pageCount() {
		return Math.max(1, (filtered.size() + pageSize() - 1) / pageSize());
	}

	private void reloadNames() {
		try {
			allNames = src().names(cat());
		} catch (RuntimeException e) {
			allNames = List.of();
			status = "Fehler beim Lesen: " + Hub.msg(e);
		}
		loadMine();
		applyFilter();
		if (allNames.isEmpty() && status.isEmpty()) {
			status = "Diese Quelle hat keine " + (block ? "Block" : "Item") + "-Texturen.";
		}
	}

	private void applyFilter() {
		String f = filter.trim().toLowerCase(Locale.ROOT);
		List<String> out = new ArrayList<>();
		for (String n : allNames) {
			if (f.isEmpty() || n.contains(f)) {
				out.add(n);
			}
		}
		filtered = out;
		if (page >= pageCount()) {
			page = Math.max(0, pageCount() - 1);
		}
	}

	private void loadMine() {
		mine.clear();
		Path d = Hub.customTextureDir(cat());
		if (Files.isDirectory(d)) {
			try (Stream<Path> s = Files.list(d)) {
				s.forEach(p -> {
					String n = p.getFileName().toString();
					if (n.endsWith(".png")) {
						mine.add(n.substring(0, n.length() - 4));
					}
				});
			} catch (IOException ignored) {
			}
		}
	}

	private static void copyFile(PackSource s, String cat, String name) throws IOException {
		byte[] data = s.read(cat, name);
		byte[] meta = s.readMeta(cat, name);
		Hub.ensureCustomPack();
		Path out = Hub.customTexture(cat, name);
		Files.createDirectories(out.getParent());
		Files.write(out, data);
		Path metaOut = out.resolveSibling(name + ".png.mcmeta");
		if (meta != null) {
			Files.write(metaOut, meta);
		} else {
			Files.deleteIfExists(metaOut);
		}
	}

	private void copyOne(String name) {
		try {
			copyFile(src(), cat(), name);
			mine.add(name);
			status = "Uebernommen: " + cat() + "/" + name + "  (zum Sehen: 'Mix anwenden')";
		} catch (IOException e) {
			status = "Fehler: " + Hub.msg(e);
		}
	}

	private void removeOne(String name) {
		try {
			Path out = Hub.customTexture(cat(), name);
			Files.deleteIfExists(out);
			Files.deleteIfExists(out.resolveSibling(name + ".png.mcmeta"));
			mine.remove(name);
			status = "Entfernt: " + cat() + "/" + name + "  (zum Sehen: 'Mix anwenden')";
		} catch (IOException e) {
			status = "Fehler: " + Hub.msg(e);
		}
	}

	private void copyAll() {
		final List<String> list = new ArrayList<>(filtered);
		final PackSource s = src();
		final String c = cat();
		if (list.isEmpty()) {
			status = "Nichts zum Uebernehmen.";
			return;
		}
		status = "Kopiere " + list.size() + " Texturen ...";
		Hub.IO.submit(() -> {
			int ok = 0;
			for (String nm : list) {
				try {
					copyFile(s, c, nm);
					if (c.equals(cat())) {
						mine.add(nm);
					}
					ok++;
				} catch (IOException ignored) {
				}
				if (ok % 20 == 0) {
					status = "Kopiere ... " + ok + "/" + list.size();
				}
			}
			status = ok + " von " + list.size() + " Texturen uebernommen. Jetzt 'Mix anwenden' klicken.";
		});
	}

	private void applyMix() {
		try {
			Hub.ensureCustomPack();
			status = Hub.applyPack(Hub.CUSTOM_PACK_ID, true) ? "Dein Mix wurde geladen!" : "Pack nicht erkannt.";
		} catch (IOException e) {
			status = "Fehler: " + Hub.msg(e);
		}
	}

	private void requestThumb(String key, PackSource s, String c, String nm) {
		if (!pending.add(key)) {
			return;
		}
		Hub.IO.submit(() -> {
			try {
				thumbs.put(key, Img.thumbRuns(Img.decode(s.read(c, nm)), 16));
			} catch (Exception e) {
				thumbs.put(key, List.of());
			}
		});
	}

	private int cellIndexAt(double mx, double my) {
		int c = (int) Math.floor((mx - gx0) / CELL);
		int r = (int) Math.floor((my - GRID_Y) / CELL);
		if (mx < gx0 || my < GRID_Y || c < 0 || c >= cols || r < 0 || r >= rows) {
			return -1;
		}
		int idx = page * pageSize() + r * cols + c;
		return idx < filtered.size() ? idx : -1;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) {
			return true;
		}
		int idx = cellIndexAt(click.x(), click.y());
		if (idx >= 0) {
			String name = filtered.get(idx);
			if (click.button() == 0) {
				copyOne(name);
			} else if (click.button() == 1) {
				removeOne(name);
			}
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)) {
			return true;
		}
		if (verticalAmount < 0 && page + 1 < pageCount()) {
			page++;
		} else if (verticalAmount > 0 && page > 0) {
			page--;
		}
		return true;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor context) {
		super.extractRenderState(context);
		int mouseX = context.mouseX();
		int mouseY = context.mouseY();
		Hub.centered(context, this.font, "Mixer: Linksklick = uebernehmen | Rechtsklick = entfernen (gruen = in deinem Pack)",
			this.width / 2, 7, 0xFFFFFFFF);

		int hoverIdx = cellIndexAt(mouseX, mouseY);
		int start = page * pageSize();
		int end = Math.min(filtered.size(), start + pageSize());
		for (int i = start; i < end; i++) {
			int rel = i - start;
			int x = gx0 + (rel % cols) * CELL;
			int y = GRID_Y + (rel / cols) * CELL;
			String nm = filtered.get(i);
			int bg = mine.contains(nm) ? 0xFF2E7D32 : (i == hoverIdx ? 0xFF666666 : 0xFF2B2B2B);
			context.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, bg);
			String key = srcIdx + "|" + cat() + "|" + nm;
			List<int[]> runs = thumbs.get(key);
			if (runs == null) {
				requestThumb(key, src(), cat(), nm);
			} else {
				for (int[] r : runs) {
					context.fill(x + 4 + r[0], y + 4 + r[1], x + 4 + r[0] + r[2], y + 5 + r[1], r[3]);
				}
			}
		}

		Hub.text(context, this.font, "Seite " + (page + 1) + "/" + pageCount()
			+ "  (" + filtered.size() + " Texturen)", 270 > this.width - 120 ? 10 : 270, this.height - 44, 0xFFFFFFFF);

		String line;
		int color;
		if (hoverIdx >= 0) {
			line = cat() + "/" + filtered.get(hoverIdx);
			color = 0xFFFFFFFF;
		} else {
			line = status;
			color = 0xFFFFFF55;
		}
		if (!line.isEmpty()) {
			Hub.text(context, this.font, this.font.plainSubstrByWidth(line, this.width - 20),
				10, this.height - 62, color);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.setScreenAndShow(this.parent);
	}
}
