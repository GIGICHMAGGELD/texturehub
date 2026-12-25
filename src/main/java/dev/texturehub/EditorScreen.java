package dev.texturehub;

import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Optional;

/** Pixel-Editor: eigene Item-/Block-Texturen malen und direkt ins eigene Pack speichern. */
public class EditorScreen extends Screen {
	private enum Tool {
		PENCIL("Stift"), ERASER("Radierer"), FILL("Fuellen"), PICK("Pipette");

		final String label;

		Tool(String label) {
			this.label = label;
		}

		Tool next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}

	private record Snap(int n, int[] px) {
	}

	private static final int[] PALETTE = {
		0x000000, 0x404040, 0x808080, 0xC0C0C0, 0xFFFFFF, 0x8B5A2B, 0xD2B48C, 0xEDC9AF,
		0xE53935, 0xFB8C00, 0xFDD835, 0x7CB342, 0x2E7D32, 0x00ACC1, 0x29B6F6, 0x1E88E5,
		0x1A237E, 0x8E24AA, 0xD81B60, 0xF48FB1, 0x7F1D1D, 0x1B4D2B, 0x00796B, 0x5D4037
	};
	private static final int PAL_COLS = 8;
	private static final int PAL_CELL = 11;

	private final Screen parent;

	private int n = 16;
	private int[] px = new int[16 * 16];
	private final ArrayDeque<Snap> undo = new ArrayDeque<>();
	private int color = 0xFFE53935;
	private Tool tool = Tool.PENCIL;
	private String name = "";
	private boolean block = false;
	private String status = "";

	private EditBox nameField;
	private EditBox hexField;
	private Button sizeBtn;

	private int canvasArea;
	private int cell = 10;
	private int cx0 = 10;
	private int cy0 = 28;
	private int rx;
	private int rw;
	private int lastX = -1;
	private int lastY = -1;

	public EditorScreen(Screen parent) {
		super(Component.literal("Pixel-Editor"));
		this.parent = parent;
	}

	private void recalc() {
		cell = Math.max(1, canvasArea / n);
	}

	@Override
	protected void init() {
		canvasArea = Math.max(64, Math.min(this.height - 70, Math.min(176, this.width / 2 - 14)));
		recalc();
		rx = cx0 + canvasArea + 14;
		rw = this.width - rx - 10;
		int half = (rw - 4) / 2;

		// Hex-Farbfeld
		this.hexField = new EditBox(this.font, rx, 66, 64, 16, Component.literal("Hex"));
		this.hexField.setMaxLength(7);
		this.hexField.setValue(String.format("%06X", color & 0xFFFFFF));
		this.hexField.setResponder(s -> {
			if (s.matches("#?[0-9a-fA-F]{6}")) {
				color = 0xFF000000 | Integer.parseInt(s.replace("#", ""), 16);
			}
		});
		this.addRenderableWidget(this.hexField);

		// Werkzeug
		this.addRenderableWidget(Button.builder(Component.literal("Werkzeug: " + tool.label), b -> {
			tool = tool.next();
			b.setMessage(Component.literal("Werkzeug: " + tool.label));
		}).bounds(rx, 88, rw, 18).build());

		this.addRenderableWidget(Button.builder(Component.literal("Rueckgaengig"), b -> undo())
			.bounds(rx, 108, half, 18).build());
		this.addRenderableWidget(Button.builder(Component.literal("Leeren"), b -> {
			pushUndo();
			px = new int[n * n];
		}).bounds(rx + half + 4, 108, half, 18).build());

		// Name der Ziel-Textur
		this.nameField = new EditBox(this.font, rx, 128, rw, 18, Component.literal("Name"));
		this.nameField.setMaxLength(40);
		this.nameField.setHint(Component.literal("Name, z.B. diamond_sword"));
		this.nameField.setValue(name);
		this.nameField.setResponder(s -> name = s);
		this.addRenderableWidget(this.nameField);

		this.addRenderableWidget(Button.builder(Component.literal("Typ: " + (block ? "Block" : "Item")), b -> {
			block = !block;
			b.setMessage(Component.literal("Typ: " + (block ? "Block" : "Item")));
		}).bounds(rx, 148, half, 18).build());

		this.sizeBtn = this.addRenderableWidget(Button.builder(Component.literal("Groesse: " + n), b -> {
			int next = n == 16 ? 32 : (n == 32 ? 64 : 16);
			pushUndo();
			n = next;
			px = new int[n * n];
			recalc();
			b.setMessage(Component.literal("Groesse: " + n));
		}).bounds(rx + half + 4, 148, half, 18).build());

		this.addRenderableWidget(Button.builder(Component.literal("Laden"), b -> loadExisting())
			.bounds(rx, 168, half, 18).build());
		this.addRenderableWidget(Button.builder(Component.literal("Speichern"), b -> save())
			.bounds(rx + half + 4, 168, half, 18).build());

		this.addRenderableWidget(Button.builder(Component.literal("Pack neu laden"), b -> {
			if (!Files.exists(Hub.customPackDir())) {
				status = "Noch nichts gespeichert.";
				return;
			}
			status = Hub.applyPack(Hub.CUSTOM_PACK_ID, true) ? "Pack neu geladen." : "Pack nicht erkannt.";
		}).bounds(rx, 188, half, 18).build());
		this.addRenderableWidget(Button.builder(Component.literal("Zurueck"), b -> this.onClose())
			.bounds(rx + half + 4, 188, half, 18).build());
	}

	// ------------------------------------------------------------------ Logik
	private void pushUndo() {
		undo.push(new Snap(n, px.clone()));
		while (undo.size() > 64) {
			undo.removeLast();
		}
	}

	private void undo() {
		if (undo.isEmpty()) {
			status = "Nichts rueckgaengig zu machen.";
			return;
		}
		Snap s = undo.pop();
		n = s.n();
		px = s.px();
		recalc();
		updateSizeLabel();
	}

	private void updateSizeLabel() {
		if (sizeBtn != null) {
			sizeBtn.setMessage(Component.literal("Groesse: " + n));
		}
	}

	private void setColor(int rgb) {
		color = 0xFF000000 | (rgb & 0xFFFFFF);
		hexField.setValue(String.format("%06X", rgb & 0xFFFFFF));
	}

	private void plot(int x, int y) {
		if (x < 0 || y < 0 || x >= n || y >= n) {
			return;
		}
		px[y * n + x] = tool == Tool.ERASER ? 0 : color;
	}

	private void line(int x0, int y0, int x1, int y1) {
		int dx = Math.abs(x1 - x0);
		int dy = -Math.abs(y1 - y0);
		int sx = x0 < x1 ? 1 : -1;
		int sy = y0 < y1 ? 1 : -1;
		int err = dx + dy;
		while (true) {
			plot(x0, y0);
			if (x0 == x1 && y0 == y1) {
				break;
			}
			int e2 = 2 * err;
			if (e2 >= dy) {
				err += dy;
				x0 += sx;
			}
			if (e2 <= dx) {
				err += dx;
				y0 += sy;
			}
		}
	}

	private void floodFill(int x, int y) {
		int target = px[y * n + x];
		if (target == color) {
			return;
		}
		ArrayDeque<Integer> stack = new ArrayDeque<>();
		stack.push(y * n + x);
		while (!stack.isEmpty()) {
			int i = stack.pop();
			if (px[i] != target) {
				continue;
			}
			px[i] = color;
			int cx = i % n;
			int cy = i / n;
			if (cx > 0) {
				stack.push(i - 1);
			}
			if (cx < n - 1) {
				stack.push(i + 1);
			}
			if (cy > 0) {
				stack.push(i - n);
			}
			if (cy < n - 1) {
				stack.push(i + n);
			}
		}
	}

	private void pick(int x, int y) {
		int c = px[y * n + x];
		if ((c >>> 24) != 0) {
			setColor(c);
		}
	}

	private boolean inCanvas(double mx, double my) {
		return mx >= cx0 && my >= cy0 && mx < cx0 + n * cell && my < cy0 + n * cell;
	}

	private int gridX(double mx) {
		return Math.max(0, Math.min(n - 1, (int) Math.floor((mx - cx0) / cell)));
	}

	private int gridY(double my) {
		return Math.max(0, Math.min(n - 1, (int) Math.floor((my - cy0) / cell)));
	}

	private void loadExisting() {
		String nm = Hub.cleanName(name);
		if (nm == null) {
			status = "Ungueltiger Name (nur a-z, 0-9 und _).";
			return;
		}
		String cat = block ? "block" : "item";
		try {
			Identifier id = Identifier.fromNamespaceAndPath("minecraft", "textures/" + cat + "/" + nm + ".png");
			Optional<Resource> r = this.minecraft.getResourceManager().getResource(id);
			if (r.isEmpty()) {
				status = "Textur nicht gefunden: " + cat + "/" + nm;
				return;
			}
			byte[] data;
			try (InputStream in = r.get().open()) {
				data = in.readAllBytes();
			}
			BufferedImage img = Img.decode(data);
			int w = img.getWidth();
			if (w > 64) {
				status = "Textur zu gross (max. 64 px).";
				return;
			}
			pushUndo();
			n = w;
			px = new int[n * n];
			int h = Math.min(img.getHeight(), w); // animierte Texturen: erstes Frame
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					px[y * n + x] = img.getRGB(x, y);
				}
			}
			recalc();
			updateSizeLabel();
			status = "Geladen: " + cat + "/" + nm + " (" + n + "x" + n + ")";
		} catch (IOException e) {
			status = "Fehler: " + Hub.msg(e);
		}
	}

	private void save() {
		String nm = Hub.cleanName(name);
		if (nm == null) {
			status = "Ungueltiger Name (nur a-z, 0-9 und _).";
			return;
		}
		String cat = block ? "block" : "item";
		try {
			Hub.ensureCustomPack();
			Path out = Hub.customTexture(cat, nm);
			Files.createDirectories(out.getParent());
			BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
			img.setRGB(0, 0, n, n, px, 0, n);
			if (!ImageIO.write(img, "png", out.toFile())) {
				status = "PNG konnte nicht geschrieben werden.";
				return;
			}
			Files.deleteIfExists(out.resolveSibling(nm + ".png.mcmeta")); // evtl. alte Animation entfernen
			boolean ok = Hub.applyPack(Hub.CUSTOM_PACK_ID, true);
			status = ok ? "Gespeichert & geladen: " + cat + "/" + nm : "Gespeichert, aber Pack nicht erkannt.";
		} catch (IOException e) {
			status = "Fehler: " + Hub.msg(e);
		}
	}

	// ------------------------------------------------------------------ Eingabe
	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) {
			return true;
		}
		double mx = click.x();
		double my = click.y();
		int b = click.button();

		if (inCanvas(mx, my)) {
			int gx = gridX(mx);
			int gy = gridY(my);
			if (b == 1) {
				pick(gx, gy);
			} else if (b == 0) {
				if (tool == Tool.PICK) {
					pick(gx, gy);
				} else {
					pushUndo();
					if (tool == Tool.FILL) {
						floodFill(gx, gy);
					} else {
						plot(gx, gy);
						lastX = gx;
						lastY = gy;
					}
				}
			}
			return true;
		}

		if (b == 0 && mx >= rx && my >= 28 && mx < rx + PAL_COLS * PAL_CELL && my < 28 + 3 * PAL_CELL) {
			int i = ((int) (my - 28)) / PAL_CELL * PAL_COLS + ((int) (mx - rx)) / PAL_CELL;
			if (i >= 0 && i < PALETTE.length) {
				setColor(PALETTE[i]);
			}
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
		if (super.mouseDragged(click, offsetX, offsetY)) {
			return true;
		}
		if (click.button() == 0 && (tool == Tool.PENCIL || tool == Tool.ERASER) && inCanvas(click.x(), click.y())) {
			int gx = gridX(click.x());
			int gy = gridY(click.y());
			if (lastX >= 0) {
				line(lastX, lastY, gx, gy);
			} else {
				plot(gx, gy);
			}
			lastX = gx;
			lastY = gy;
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		lastX = -1;
		lastY = -1;
		return super.mouseReleased(click);
	}

	// ------------------------------------------------------------------ Zeichnen
	@Override
	public void extractRenderState(GuiGraphicsExtractor context) {
		super.extractRenderState(context);
		int mouseX = context.mouseX();
		int mouseY = context.mouseY();

		Hub.text(context, this.font, "Pixel-Editor - eigene Texturen malen", 10, 8, 0xFFFFFFFF);

		// Rahmen + Leinwand
		int cw = n * cell;
		context.fill(cx0 - 1, cy0 - 1, cx0 + cw + 1, cy0 + cw + 1, 0xFFFFFFFF);
		for (int y = 0; y < n; y++) {
			for (int x = 0; x < n; x++) {
				int sx = cx0 + x * cell;
				int sy = cy0 + y * cell;
				int chk = ((x + y) & 1) == 0 ? 0xFF8A8A8A : 0xFF6E6E6E;
				context.fill(sx, sy, sx + cell, sy + cell, chk);
				int c = px[y * n + x];
				if ((c >>> 24) != 0) {
					context.fill(sx, sy, sx + cell, sy + cell, c);
				}
			}
		}
		// Hover-Markierung
		if (inCanvas(mouseX, mouseY)) {
			int hx = cx0 + gridX(mouseX) * cell;
			int hy = cy0 + gridY(mouseY) * cell;
			context.fill(hx, hy, hx + cell, hy + 1, 0xFFFFFFFF);
			context.fill(hx, hy + cell - 1, hx + cell, hy + cell, 0xFFFFFFFF);
			context.fill(hx, hy, hx + 1, hy + cell, 0xFFFFFFFF);
			context.fill(hx + cell - 1, hy, hx + cell, hy + cell, 0xFFFFFFFF);
		}

		// Palette
		for (int i = 0; i < PALETTE.length; i++) {
			int x = rx + (i % PAL_COLS) * PAL_CELL;
			int y = 28 + (i / PAL_COLS) * PAL_CELL;
			int c = 0xFF000000 | PALETTE[i];
			boolean sel = c == color;
			context.fill(x, y, x + PAL_CELL, y + PAL_CELL, sel ? 0xFFFFFFFF : 0xFF000000);
			context.fill(x + 1, y + 1, x + PAL_CELL - 1, y + PAL_CELL - 1, c);
		}

		// Farbfeld
		context.fill(rx + 68, 66, rx + 86, 84, 0xFFFFFFFF);
		context.fill(rx + 69, 67, rx + 85, 83, color);

		// Vorschau in Originalgroesse (vergroessert)
		int pv = Math.max(1, 32 / n);
		int pxs = rx + 96;
		context.fill(pxs - 1, 27, pxs + n * pv + 1, 28 + n * pv + 1, 0xFFFFFFFF);
		context.fill(pxs, 28, pxs + n * pv, 28 + n * pv, 0xFF3A3A3A);
		for (int y = 0; y < n; y++) {
			for (int x = 0; x < n; x++) {
				int c = px[y * n + x];
				if ((c >>> 24) != 0) {
					context.fill(pxs + x * pv, 28 + y * pv, pxs + (x + 1) * pv, 28 + (y + 1) * pv, c);
				}
			}
		}

		Hub.text(context, this.font, "Links: malen | Rechts: Pipette",
			cx0, cy0 + cw + 5, 0xFFAAAAAA);
		if (!status.isEmpty()) {
			Hub.text(context, this.font, this.font.plainSubstrByWidth(status, this.width - 20),
				10, this.height - 12, 0xFFFFFF55);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.setScreenAndShow(this.parent);
	}
}
