package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/**
 * The trading terminal. It draws in its own coordinate space so it looks the same at any GUI scale.
 * The only thing it ever sends to the server is one /bz command per click on an "open" button.
 */
public class Terminal extends Screen {
	private static final int TOP = Part.TOP, BOTTOM = Part.BOTTOM, LEFT = Part.LEFT, RIGHT = Part.RIGHT, ROWS = 12, SECOND = 10, PAD = Part.PAD;

	final List<Part.Hit> hits = new ArrayList<>(); // what can be clicked in this frame
	FlipsideClient.Kind kind;
	String selected; // the id of the open item
	private int scroll;
	private EditBox search; // has the keyboard only after a click on it, else the inventory key closes the terminal
	private List<String> found = List.of(); // ids that match the search, worked out again for new text or prices
	private String foundFor = "";
	private Data.Snapshot foundIn;
	int mx, my; // the mouse, in the terminal's own units
	final Icons icons = new Icons();
	private final Graph graph = new Graph(this);
	private final SettingsPage settingsPage = new SettingsPage(this);
	final MoneyPages money = new MoneyPages(this);
	final Frame frame = new Frame(this);
	final PlanCard plan = new PlanCard(this);
	private float scale = 1;
	float half; // the half of a unit, in whole real pixels
	private double mouseScaleX = 1, mouseScaleY = 1; // the mouse comes in Minecraft's rounded units
	int vw, vh; // the size, in the terminal's own units
	private int left, top; // and the place

	private String asked; // what to do by hand if the last command fails
	private static Terminal opened; // the terminal that sent the last /bz, to come back to if that fails
	private static long openedAt;
	static boolean favorites; // the list shows your favorites
	/** What is open in the middle. */
	enum Page { GRAPH, PROFIT, STOCK }

	Page page;
	boolean settings; // the settings are open in place of the graph and the order book

	public Terminal(FlipsideClient.Kind kind) {
		this(kind, Page.GRAPH);
	}

	/** Opens with this item. */
	Terminal(String id) {
		this(FlipsideClient.Kind.FLIP, Page.GRAPH);
		selected = id;
	}

	Terminal(FlipsideClient.Kind kind, Page page) {
		super(Component.literal("Flipside"));
		this.kind = kind;
		this.page = page;
	}

	@Override
	protected void init() {
		if (search == null) {
			search = new EditBox(this.font, 0, 0, LEFT - 1 - 2 * PAD - 55, 9, Component.literal("Search items"));
			search.setBordered(false);
			search.setMaxLength(40);
			search.setTextColor(TEXT);
			search.setTextShadow(false);
			search.setResponder(text -> scroll = 0);
		}
		addWidget(search);
		FlipsideClient.scanIfStale(kind);
	}

	/** Minecraft would give the search the keyboard when the terminal was opened with a key. */
	@Override
	protected void setInitialFocus() {}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		g.fill(0, 0, this.width, this.height, 0x99000000); // dim the game around the terminal
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		// whole real pixels per unit, as large as still fits 720x405 units in its part of the window
		int pixels = this.minecraft.getWindow().getWidth();
		int pixelsHigh = this.minecraft.getWindow().getHeight();
		// a small window needs a larger part, or not everything fits
		double size = Math.min(1, Math.max(FlipsideClient.windowSize(), Math.max(720.0 / pixels, 405.0 / pixelsHigh)));
		int zoom = Math.max(1, (int) (Math.min(pixels * size / 720, pixelsHigh * size / 405) + 1e-6));
		// not from this.width, which is rounded up: every unit has to be exactly zoom pixels, or letters and lines get uneven
		scale = (float) zoom / this.minecraft.getWindow().getGuiScale();
		mouseScaleX = (double) zoom * this.width / pixels;
		mouseScaleY = (double) zoom * this.height / pixelsHigh;
		half = zoom / 2 / (float) zoom;
		vw = (int) Math.round((double) pixels / zoom * size);
		vh = (int) Math.round((double) pixelsHigh / zoom * size);
		left = Math.round(((float) pixels / zoom - vw) / 2);
		top = Math.round(((float) pixelsHigh / zoom - vh) / 2);
		mx = (int) Math.floor(mouseX / mouseScaleX) - left;
		my = (int) Math.floor(mouseY / mouseScaleY) - top;

		hits.clear();
		frame.pointed = null;
		g.pose().pushMatrix();
		g.pose().scale(scale, scale);
		g.pose().translate(left, top);
		g.fill(-1, -1, vw + 1, vh + 1, LINE);
		g.fill(0, 0, vw, vh, BG);
		List<FlipsideClient.Entry> entries = FlipsideClient.entries(kind);
		Data.Snapshot live = Data.live();
		FlipsideClient.scanIfMissing(kind);
		if (!settings) FlipsideClient.scanIfChanged(kind);
		if (selected == null && !entries.isEmpty()) selected = entries.getFirst().flip().id();
		frame.topBar(g);
		scanner(g, entries, live);
		if (settings) {
			settingsPage.draw(g);
		} else {
			switch (page) {
				case PROFIT -> money.profitPage(g, live);
				case STOCK -> money.stockPage(g, live);
				case GRAPH -> graph.draw(g, live);
			}
			plan.side(g, entries, live);
		}
		frame.bottomBar(g, live);
		if (frame.pointed != null) frame.adviceCard(g, frame.pointed);
		frame.toast(g);
		g.pose().popMatrix();
	}

	void select(String id) {
		selected = id;
		page = Page.GRAPH;
		settings = false;
	}

	private void scanner(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Data.Snapshot live) {
		boolean tight = vh < 420; // small windows: less air, so that all rows still fit
		int electionH = Market.election().candidates().isEmpty() ? 43 : tight ? 66 : 72, cardTop = vh - BOTTOM - PAD - electionH;
		g.fill(LEFT - 1, TOP, LEFT, vh - BOTTOM, LINE);
		int tabX = PAD;
		for (FlipsideClient.Kind k : FlipsideClient.Kind.values()) {
			String label = k == FlipsideClient.Kind.FLIP ? "Flips" : k == FlipsideClient.Kind.NPC ? "NPC" : "Craft";
			chip(g, tabX, TOP + (tight ? 4 : 6), 35, tight ? 13 : 15, label, k == kind && !listing(), () -> {
				kind = k;
				favorites = false;
				search.setValue("");
				select(null);
				scroll = 0;
				FlipsideClient.scanIfStale(k);
			});
			tabX += 37;
		}
		textRight(g, listing() ? "Price, trades/h" : "Coins/h, 1 day", LEFT - 1 - PAD, TOP + (tight ? 7 : 10), DIM);
		int barY = TOP + (tight ? 21 : 27), barH = 15;
		boolean starOn = favorites && !searching();
		icon(g, PAD, barY, barH, barH, STAR, starOn ? GOLD : DIM, starOn, () -> {
			favorites = !starOn;
			search.setValue("");
			scroll = 0;
		});
		searchBar(g, PAD + 18, barY, LEFT - 1 - 2 * PAD - 18, barH);
		// a line, then the 17 of the picture with the same space above and below. Lower on small windows
		int first = TOP + (tight ? 39 : 48), row = Math.max(24, Math.min(28, (cardTop - 4 - first) / ROWS / 2 * 2)), pad = row / 2 - 8;
		Orders.Order beaten = Frame.beaten(); // the list makes room for the popup
		int visible = Math.max(1, (cardTop - (beaten == null ? 0 : Frame.OUTBID + 4) - first) / row);
		if (beaten != null) frame.outbid(g, beaten, PAD, cardTop - 4 - Frame.OUTBID, LEFT - 1 - 2 * PAD);
		election(g, PAD, cardTop, LEFT - 1 - 2 * PAD, electionH);
		if (listing()) {
			results(g, live, first, row, visible);
			return;
		}
		scroll = Math.max(0, Math.min(scroll, entries.size() - visible));
		int right = LEFT - 1 - PAD, textX = PAD + 24;
		for (int i = 0; i < visible && i + scroll < entries.size(); i++) {
			FlipsideClient.Entry e = entries.get(i + scroll);
			Flips.Flip f = e.flip();
			int y = first + i * row;
			boolean on = f.id().equals(selected);
			if (i > 0) g.fill(PAD, y, LEFT - 1 - PAD, y + 1, LINE);
			if (on || over(0, y, LEFT - 1, row)) g.fill(0, y + 1, LEFT - 1, y + row, on ? RAISED : CARD);
			if (on) g.fill(0, y + 1, 2, y + row, FlipsideClient.accent());
			slot(g, PAD, y + pad, 17, icons.of(f.id()), 0);

			List<Data.Point> day = Data.current(f.id(), Data.Range.DAY, false);
			String score = compact(f.score());
			textRight(g, score, right, y + pad, TEXT);
			text(g, fit(e.name(), right - this.font.width(score) - 6 - textX - 10), textX + 10, y + pad, TEXT);
			String margin = percent(f.profit() / f.buyAt()) + " ";
			// NPC prices are fixed, so the sell offers don't matter there
			Inflation.Check check = e.kind() == FlipsideClient.Kind.NPC ? null : check(live, f.id());
			boolean marked = check != null && check.level() != Inflation.Level.NORMAL;
			text(g, margin, textX, y + pad + SECOND, DIM);
			text(g, marked ? label(check) : Data.risk(day), textX + this.font.width(margin), y + pad + SECOND, marked ? GOLD : DIM);
			int after = textX + this.font.width(margin) + this.font.width(marked ? label(check) : Data.risk(day)) + 4;
			Market.Price price = live == null ? null : live.prices().get(f.id());
			if (price != null && after + 8 <= right - 75) bars(g, PlanCard.rivals(f.id(), price, e.kind()).level(), after, y + pad + SECOND);
			spark(g, day, right - 72, y + pad + SECOND - 2, 28, 10);
			if (day != null && !day.isEmpty()) {
				double change = Data.change(day);
				textRight(g, String.format(Locale.US, "%+.1f%%", change * 100), right, y + pad + SECOND, change >= 0 ? UP : DOWN);
			}
			hits.add(new Part.Hit(0, y, LEFT, row, () -> select(f.id())));
			starButton(g, f.id(), textX, y + pad);
		}
		scrollBar(g, first, visible * row, visible, entries.size());
		if (entries.isEmpty()) {
			String status = FlipsideClient.scanning() ? "Scanning, up to " + FlipsideClient.scanTime() + " s"
					: FlipsideClient.scanError() != null ? "Scan failed" : FlipsideClient.filtered() ? "Nothing fits your filters" : "Nothing good for " + compact(FlipsideClient.planning().coins()) + " coins";
			text(g, status, PAD, first + 8, DIM);
			if (FlipsideClient.scanError() != null) text(g, fit(FlipsideClient.scanError(), LEFT - 17), PAD, first + 20, DOWN);
		}
	}

	/** True if the list shows items to look up, not the results of a scan. */
	private boolean listing() {
		return searching() || favorites;
	}

	/** Makes an item a favorite or not. Must be added after the row it is in, so that it gets the click. */
	private void starButton(GuiGraphicsExtractor g, String id, int x, int y) {
		boolean on = FlipsideClient.favorite(id), over = over(x - 2, y - 2, 11, 11);
		star(g, x, y, on ? GOLD : over ? TEXT : QUIET);
		hits.add(new Part.Hit(x - 2, y - 2, 11, 11, () -> FlipsideClient.toggleFavorite(id)));
	}

	private boolean searching() {
		return !search.getValue().isBlank();
	}

	private void searchBar(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		box(g, x, y, w, h, over(x, y, w, h) ? RAISED : CARD, search.isFocused() ? DIM : QUIET);
		hits.add(new Part.Hit(x, y, w, h, () -> setFocused(search)));
		// a magnifying glass
		int glass = y + (h - 9) / 2;
		round(g, x + 6, glass, 7, 7, DIM);
		g.fill(x + 8, glass + 2, x + 11, glass + 5, over(x, y, w, h) ? RAISED : CARD);
		g.fill(x + 12, glass + 6, x + 13, glass + 7, DIM);
		g.fill(x + 13, glass + 7, x + 15, glass + 9, DIM);
		search.setX(x + 19);
		search.setY(y + (h - 7) / 2);
		if (search.getValue().isEmpty()) text(g, "Search all items", x + 21, y + (h - 7) / 2, DIM);
		else icon(g, x + w - h, y, h, h, CROSS, 0, false, () -> search.setValue(""));
		search.extractRenderState(g, mx, my, 0);
	}

	/** Every bazaar item that matches the search, or your favorites, with live prices only: loading a history for each would take too long. */
	private void results(GuiGraphicsExtractor g, Data.Snapshot live, int first, int row, int visible) {
		if (live == null) {
			text(g, "Prices loading", PAD, first + 8, DIM);
			return;
		}
		if (live != foundIn || !search.getValue().equals(foundFor)) {
			foundIn = live;
			foundFor = search.getValue();
			found = Data.search(live.idByName(), foundFor);
		}
		List<String> found = searching() ? this.found : FlipsideClient.favorites().stream().filter(live.prices()::containsKey)
				.sorted(java.util.Comparator.comparing(Flips::shownName)).toList();
		if (found.isEmpty()) text(g, searching() ? "No bazaar item with that name" : "Click the star next to an item", PAD, first + 8, DIM);
		scroll = Math.max(0, Math.min(scroll, found.size() - visible));
		int pad = row / 2 - 8, right = LEFT - 1 - PAD, textX = PAD + 24;
		for (int i = 0; i < visible && i + scroll < found.size(); i++) {
			String id = found.get(i + scroll);
			Market.Price p = live.prices().get(id);
			int y = first + i * row;
			boolean on = id.equals(selected);
			if (i > 0) g.fill(PAD, y, LEFT - 1 - PAD, y + 1, LINE);
			if (on || over(0, y, LEFT - 1, row)) g.fill(0, y + 1, LEFT - 1, y + row, on ? RAISED : CARD);
			if (on) g.fill(0, y + 1, 2, y + row, FlipsideClient.accent());
			slot(g, PAD, y + pad, 17, icons.of(id), 0);
			String ask = compactPrice(p.ask());
			textRight(g, ask, right, y + pad, TEXT);
			text(g, fit(Flips.shownName(id), right - this.font.width(ask) - 6 - textX - 10), textX + 10, y + pad, TEXT);
			double buyAt = p.bid() + 0.1;
			text(g, percent(PlanCard.flipProfit(p) / buyAt) + " after tax", textX, y + pad + SECOND, DIM);
			textRight(g, compact(Math.min(p.sellsPerHour(), p.buysPerHour())), right, y + pad + SECOND, DIM);
			hits.add(new Part.Hit(0, y, LEFT, row, () -> select(id)));
			starButton(g, id, textX, y + pad);
		}
		scrollBar(g, first, visible * row, visible, found.size());
	}

	/** Shows that the list goes on. */
	private void scrollBar(GuiGraphicsExtractor g, int y, int h, int visible, int all) {
		if (all <= visible) return;
		int size = Math.max(8, h * visible / all), at = y + (h - size) * scroll / (all - visible);
		g.fill(LEFT - 4, at, LEFT - 2, at + size, QUIET);
	}

	static Inflation.Check check(Data.Snapshot live, String id) {
		Market.Price p = live == null ? null : live.prices().get(id);
		return p == null ? null : Inflation.check(p.ask(), p.bid(), Data.history(id, Data.Range.WEEK, false));
	}

	static String label(Inflation.Check check) {
		return check.level() == Inflation.Level.INFLATED ? "inflated?" : "wide gap";
	}

	private void election(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		Market.Election e = Market.election();
		String event = Data.nextEvent(System.currentTimeMillis() / 1000);
		box(g, x, y, w, h, CARD, LINE);
		if (e.candidates().isEmpty()) {
			text(g, "In office", x + 8, y + 6, DIM);
			textRight(g, "Next event", x + w - 8, y + 6, DIM);
			textRight(g, event, x + w - 8, y + 18, TEXT);
			if (e.taxMultiplier() > 1) textRight(g, "4x tax", x + w - 8, y + 30, DOWN);
			text(g, fit(e.mayor() == null ? "Loading" : "Mayor " + e.mayor(), w - 22 - this.font.width(event)), x + 8, y + 18, TEXT);
			if (e.minister() != null) text(g, "Minister " + e.minister(), x + 8, y + 30, DIM);
			return;
		}
		text(g, "Election votes", x + 8, y + 6, DIM);
		textRight(g, event, x + w - 8, y + 6, TEXT);
		for (int i = 0; i < Math.min(3, e.candidates().size()); i++) {
			Market.Candidate c = e.candidates().get(i);
			int cy = y + 20 + i * ((h - 38) / 2);
			text(g, c.name(), x + 8, cy, TEXT);
			textRight(g, Math.round(c.share() * 100) + "%", x + w - 8, cy, TEXT);
			g.fill(x + 8, cy + 10, x + w - 8, cy + 12, QUIET);
			g.fill(x + 8, cy + 10, x + 8 + (int) ((w - 16) * c.share()), cy + 12, i == 0 ? VIOLET : DIM);
		}
	}

	/** Closes the terminal and sends one /bz command. */
	void open(String name, FlipsideClient.Entry entry) {
		this.minecraft.gui.setScreen(null);
		if (this.minecraft.player == null) return;
		if (entry != null) {
			Flips.Flip f = entry.flip();
			FlipsideClient.say(String.format(Locale.US, "%s: quantity %,d, buy about %,.1f, sell about %,.1f. Check the live prices.",
					entry.name(), PlanCard.quantity(entry, f, f.buyAt()), f.buyAt(), f.sellAt()));
		}
		String search = name.replaceFirst(" [IVX]+$", "");
		Pointer.pointAt(name);
		FlipsideClient.SEARCHES.sent(search);
		send("bz " + search, "search " + search);
	}

	/** Closes the terminal and opens your bazaar orders with one command. */
	void openOrders() {
		this.minecraft.gui.setScreen(null);
		if (this.minecraft.player != null) send("managebazaarorders", "open Manage Orders");
	}

	private void send(String command, String byHand) {
		opened = this;
		openedAt = System.currentTimeMillis();
		asked = byHand;
		this.minecraft.player.connection.sendCommand(command);
	}

	/** Hypixel refused the command. Goes back to the terminal it came from and says why. */
	static void noCookie() {
		Terminal t = opened;
		opened = null;
		var client = net.minecraft.client.Minecraft.getInstance();
		if (t == null || System.currentTimeMillis() - openedAt > 5000 || client.gui.screen() != null) return;
		t.frame.cookieNote = t.asked;
		client.gui.setScreen(t);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		double x = click.x() / mouseScaleX - left, y = click.y() / mouseScaleY - top;
		boolean onSearch = search.mouseClicked(new MouseButtonEvent(x, y, click.buttonInfo()), doubled);
		setFocused(onSearch ? search : null);
		if (onSearch) return true;
		// last drawn is on top
		for (int i = hits.size() - 1; i >= 0; i--) {
			Part.Hit h = hits.get(i);
			if (x >= h.x() && x < h.x() + h.w() && y >= h.y() && y < h.y() + h.h()) {
				h.action().run();
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent key) {
		if (key.isEscape() && !search.getValue().isEmpty()) {
			search.setValue("");
			return true;
		}
		if (key.isConfirmation() && searching()) {
			if (!found.isEmpty()) select(found.getFirst());
			setFocused(null);
			return true;
		}
		if (!search.isFocused() && this.minecraft.options.keyInventory.matches(key)) {
			onClose();
			return true;
		}
		return super.keyPressed(key);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (page == Page.STOCK && mx >= LEFT) money.stockScroll -= (int) Math.signum(scrollY);
		else if (settings && mx >= LEFT) settingsPage.hiddenScroll -= (int) Math.signum(scrollY);
		else scroll -= (int) Math.signum(scrollY);
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// drawing helpers

	private void text(GuiGraphicsExtractor g, String s, float x, float y, int color) {
		int wholeX = (int) Math.floor(x), wholeY = (int) Math.floor(y);
		if (x == wholeX && y == wholeY) {
			g.text(this.font, s, wholeX, wholeY, color, false);
			return;
		}
		g.pose().pushMatrix();
		g.pose().translate(x - wholeX, y - wholeY);
		g.text(this.font, s, wholeX, wholeY, color, false);
		g.pose().popMatrix();
	}

	private void textRight(GuiGraphicsExtractor g, String s, int right, float y, int color) {
		text(g, s, right - this.font.width(s), y, color);
	}

	private String fit(String s, int width) {
		if (this.font.width(s) <= width) return s;
		return this.font.plainSubstrByWidth(s, Math.max(0, width - this.font.width("..."))) + "...";
	}

	private void chip(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean on, Runnable action) {
		boolean over = over(x, y, w, h);
		box(g, x, y, w, h, on ? 0xFF33363C : over ? RAISED : CARD, on ? 0xFF5C6066 : QUIET);
		label(g, label, x, y, w, h, on || over ? TEXT : DIM);
		hits.add(new Part.Hit(x, y, w, h, action));
	}

	/** A button with a picture. color 0 is the one that button texts have. */
	private void icon(GuiGraphicsExtractor g, int x, int y, int w, int h, String[] rows, int color, boolean on, Runnable action) {
		chip(g, x, y, w, h, "", on, action);
		float atX = middle(w - rows[0].length()), atY = middle(h - rows.length);
		g.pose().pushMatrix();
		g.pose().translate(atX, atY);
		glyph(g, rows, x, y, color != 0 ? color : on || over(x, y, w, h) ? TEXT : DIM);
		g.pose().popMatrix();
	}

	/** Text in the middle of a box. Capital letters are 7 high, and each letter ends with an empty column. */
	private void label(GuiGraphicsExtractor g, String s, int x, int y, int w, int h, int color) {
		text(g, s, x + middle(w - this.font.width(s) + 1), y + middle(h - 7), color);
	}

	/** Half of the space that is left, so that both sides get the same. */
	private float middle(int space) {
		return Math.floorDiv(space, 2) + (Math.floorMod(space, 2) == 1 ? half : 0);
	}

	private boolean over(int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}
}
