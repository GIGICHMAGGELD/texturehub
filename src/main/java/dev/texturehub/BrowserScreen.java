package dev.texturehub;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Beliebte Resource Packs von Modrinth durchsuchen, herunterladen und direkt aktivieren. */
public class BrowserScreen extends Screen {
	private static final int ROWS = 6;

	private final Screen parent;
	private EditBox searchField;
	private Button filterBtn;
	private final Button[] rowButtons = new Button[ROWS];

	private String query = "";
	private int page = 0;
	private boolean onlyCurrent = true;
	private boolean loadedOnce = false;

	private volatile List<Modrinth.Hit> hits = List.of();
	private volatile int total = 0;
	private volatile boolean busy = false;
	private volatile String status = "";
	private volatile int requestId = 0;

	public BrowserScreen(Screen parent) {
		super(Component.literal("Texturepacks"));
		this.parent = parent;
	}

	private Component filterLabel() {
		return Component.literal("Nur " + Hub.CURRENT_MC + ": " + (onlyCurrent ? "AN" : "AUS"));
	}

	@Override
	protected void init() {
		int w = this.width;
		int filterW = 116;
		int searchBtnW = 56;
		int filterX = w - 10 - filterW;
		int searchBtnX = filterX - 4 - searchBtnW;

		this.searchField = new EditBox(this.font, 10, 20, searchBtnX - 4 - 10, 18, Component.literal("Suche"));
		this.searchField.setMaxLength(64);
		this.searchField.setHint(Component.literal("Texturepack suchen..."));
		this.searchField.setValue(query);
		this.searchField.setResponder(s -> query = s);
		this.addRenderableWidget(this.searchField);

		this.addRenderableWidget(Button.builder(Component.literal("Suchen"), b -> {
			if (busy) {
				return;
			}
			page = 0;
			load();
		}).bounds(searchBtnX, 20, searchBtnW, 18).build());

		this.filterBtn = this.addRenderableWidget(Button.builder(filterLabel(), b -> {
			if (busy) {
				return;
			}
			onlyCurrent = !onlyCurrent;
			b.setMessage(filterLabel());
			page = 0;
			load();
		}).bounds(filterX, 20, filterW, 18).build());

		for (int i = 0; i < ROWS; i++) {
			final int idx = i;
			Button b = Button.builder(Component.empty(), btn -> onRow(idx))
				.bounds(10, 44 + i * 24, w - 20, 20).build();
			b.active = false;
			this.rowButtons[i] = this.addRenderableWidget(b);
		}

		this.addRenderableWidget(Button.builder(Component.literal("<"), b -> {
			if (page > 0 && !busy) {
				page--;
				load();
			}
		}).bounds(10, this.height - 26, 30, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal(">"), b -> {
			if (!busy && page + 1 < pageCount()) {
				page++;
				load();
			}
		}).bounds(44, this.height - 26, 30, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Zurueck"), b -> this.onClose())
			.bounds(w - 74, this.height - 26, 64, 20).build());

		if (!loadedOnce) {
			loadedOnce = true;
			load();
		} else {
			refreshRows();
		}
	}

	private int pageCount() {
		return Math.max(1, (total + ROWS - 1) / ROWS);
	}

	private static String fmt(long n) {
		if (n >= 1_000_000) {
			return String.format(Locale.ROOT, "%.1fM", n / 1_000_000.0);
		}
		if (n >= 1000) {
			return (n / 1000) + "k";
		}
		return Long.toString(n);
	}

	private void refreshRows() {
		List<Modrinth.Hit> hs = hits;
		for (int i = 0; i < ROWS; i++) {
			Button b = rowButtons[i];
			if (b == null) {
				continue;
			}
			if (i < hs.size()) {
				Modrinth.Hit h = hs.get(i);
				String label = (Installed.isInstalled(h.id()) ? "[installiert] " : "")
					+ h.title() + " - " + h.author() + " | " + fmt(h.downloads()) + " Downloads";
				b.setMessage(Component.literal(this.font.plainSubstrByWidth(label, this.width - 40)));
				b.active = !busy;
			} else {
				b.setMessage(Component.empty());
				b.active = false;
			}
		}
	}

	private void uiRefresh() {
		Minecraft.getInstance().execute(this::refreshRows);
	}

	private void load() {
		final int myReq = ++requestId;
		busy = true;
		status = "Lade Liste von Modrinth ...";
		refreshRows();
		final String q = query.trim();
		final int p = page;
		final boolean cur = onlyCurrent;
		Hub.IO.submit(() -> {
			try {
				Modrinth.Page res = Modrinth.search(q, p, ROWS, cur);
				if (myReq != requestId) {
					return;
				}
				hits = res.hits();
				total = res.total();
				status = res.hits().isEmpty() ? "Nichts gefunden." : "";
			} catch (Exception e) {
				if (myReq == requestId) {
					hits = List.of();
					total = 0;
					status = "Fehler: " + Hub.msg(e);
				}
			} finally {
				if (myReq == requestId) {
					busy = false;
				}
				uiRefresh();
			}
		});
	}

	private void onRow(int i) {
		List<Modrinth.Hit> hs = hits;
		if (busy || i < 0 || i >= hs.size()) {
			return;
		}
		final Modrinth.Hit hit = hs.get(i);
		final boolean cur = onlyCurrent;
		busy = true;
		refreshRows();
		Hub.IO.submit(() -> {
			try {
				Path file = Modrinth.install(hit, cur, s -> status = s);
				final String id = "file/" + file.getFileName();
				status = "Aktiviere ...";
				Minecraft.getInstance().execute(() -> {
					boolean ok = Hub.applyPack(id, false);
					status = ok
						? "Fertig! \"" + hit.title() + "\" ist jetzt aktiv."
						: "Heruntergeladen, aber Minecraft erkennt das Pack nicht: " + id;
					refreshRows();
				});
			} catch (Exception e) {
				status = "Fehler: " + Hub.msg(e);
			} finally {
				busy = false;
				uiRefresh();
			}
		});
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor context) {
		super.extractRenderState(context);
		int mouseX = context.mouseX();
		int mouseY = context.mouseY();
		Hub.text(context, this.font, "Beliebte Texturepacks (Modrinth, nach Downloads sortiert) - Klick = laden & aktivieren",
			10, 8, 0xFFFFFFFF);
		Hub.text(context, this.font, "Seite " + (page + 1) + "/" + pageCount(),
			80, this.height - 20, 0xFFFFFFFF);
		String s = status;
		if (!s.isEmpty()) {
			Hub.text(context, this.font, this.font.plainSubstrByWidth(s, this.width - 20),
				10, this.height - 44, 0xFFFFFF55);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.setScreenAndShow(this.parent);
	}
}
