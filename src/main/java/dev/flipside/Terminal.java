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

/**
 * The trading terminal. It draws in its own coordinate space so it looks the same at any GUI scale.
 * The only thing it ever sends to the server is one /bz command per click on an "open" button.
 */
public class Terminal extends Screen {
	// neutral surfaces. The accent (FlipsideClient.accent) is the main button and the selection, mint is rising prices, gold is coins and warnings, violet is the forecast and mayors
	static final int BG = 0xFF121315, BAR = 0xFF0D0E0F, CARD = 0xFF191A1D, RAISED = 0xFF25272B, LINE = 0xFF26282C;
	static final int TEXT = 0xFFE9EAEC, DIM = 0xFF9DA0A6, QUIET = 0xFF34373C;
	private static final int OFF = 0xFF5C6066; // settings without an effect
	static final int UP = 0xFF5EE6C1, DOWN = 0xFFFF7A85, GOLD = 0xFFFFCC66, VIOLET = 0xFFA996FF, BLUE = 0xFF62B5FF;
	private static final int TOP = 32, BOTTOM = 20, LEFT = 212, RIGHT = 184, ROWS = 12, SECOND = 10, PAD = 8, OUTBID = 45;
	private static final int[] BRACKETS = {2, 5, 11}; // the forecast steps for 6, 12 and 24 h, or 15, 30 and 60 min

	/** One of your prices, drawn as a line in the graph. */
	private record Own(String label, double price) {}

	/** The candles of the graph, kept until the prices change. */
	private record Drawn(List<Data.Point> points, int max, List<Data.Candle> candles) {}

	private Drawn drawnCandles;

	private record Hit(int x, int y, int w, int h, Runnable action) {}

	private final List<Hit> hits = new ArrayList<>();
	private FlipsideClient.Kind kind;
	private String selected;
	private Data.Range range = Data.Range.DAY;
	private int scroll;
	private EditBox search; // has the keyboard only after a click on it, else the inventory key closes the terminal
	private List<String> found = List.of(); // ids that match the search, worked out again for new text or prices
	private String foundFor = "";
	private Data.Snapshot foundIn;
	private int mx, my; // the mouse, in the terminal's own units
	private final Icons icons = new Icons();
	private List<String> notes = List.of(); // mayor notes, worked out once in a while
	private String notesFor;
	private long notesAt;
	private float scale = 1, half; // half is the half of a unit, in whole real pixels
	private double mouseScaleX = 1, mouseScaleY = 1; // the mouse comes in Minecraft's rounded units
	private int vw, vh, left, top; // size and position, in the terminal's own units

	private static Terminal opened; // the terminal that sent the last /bz, to come back to if that fails
	private static long openedAt;
	static boolean favorites; // the list shows your favorites
	private static final String[] STAR = {"...#...", "...#...", "#######", ".#####.", "..###..", ".##.##.", ".#...#."};
	private String asked, cookieNote; // what to do by hand if the last command fails, set once it failed for lack of a Booster Cookie
	/** What is open in the middle. */
	enum Page { GRAPH, PROFIT, STOCK }

	private Page page;
	private int stockScroll;
	private String removing; // the item on the stock page that waits for a yes
	private boolean settings; // the settings are open in place of the graph and the order book
	private Orders.Order pointed; // the outbid order under the mouse, its card comes last
	private int pointedY; // where that order is drawn, the card goes above it
	private String hint; // what the setting under the mouse does
	private int hiddenScroll, settingsTab;
	private boolean off; // the setting being drawn has no effect right now, so it is grey and can't be clicked
	private String asking, done = ""; // the reset that waits for a yes, and what the last one did
	private static final String[] PAGES = {"Flips", "Coins", "Orders", "Look", "Reset"};
	// odd sizes like the buttons and the letters (7 high), so that they can sit in the middle
	private static final String[] GEAR = {"....###....", ".##.###.##.", ".#########.", "..#######..", "####...####", "####...####", "####...####",
			"..#######..", ".#########.", ".##.###.##.", "....###...."};
	private static final String[] CROSS = {"#...#", ".#.#.", "..#..", ".#.#.", "#...#"}, DOTS = {"#..#..#"};
	private static final double[] HOURS = {0.5, 1, 2, 3, 4, 6, 8, 12, 24}, TRADES = {10, 25, 50, 100, 200, 500, 1000, 2000, 5000};
	private static final double[] CAUTION = {0, 0.5, 1, 2, 3}, SPIKES = {2, 3, 5, 10}, TAXES = {0.01, 0.01125, 0.0125};
	private static final double[] COINS = {1e5, 5e5, 1e6, 2e6, 5e6, 1e7, 2.5e7, 5e7, 1e8, 2.5e8, 5e8, 1e9, 2.5e9, 5e9, 1e10};
	private static final double[] KEEP = {0, 1e5, 5e5, 1e6, 2e6, 5e6, 1e7, 2.5e7, 5e7, 1e8, 2.5e8, 5e8, 1e9};
	private static final double[] AHEAD = {1, 10, 50, 100, 500, 1000, 5000, 10000}, VOLUME = {10, 20, 30, 40, 50, 60, 70, 80, 90, 100};
	private static final double ANY = 1e12; // no highest price, 0 in the config
	private static final double[] PROFITS = {0, 1e4, 5e4, 1e5, 2.5e5, 5e5, 1e6, 2.5e6, 5e6, 1e7, 2.5e7, 5e7};
	private static final double[] FROM = {0, 100, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8}, UP_TO = {1e3, 1e4, 1e5, 1e6, 1e7, 1e8, ANY};
	private static final double[] WINDOW = {70, 75, 80, 85, 90, 95, 100};
	private static final double[] LISTED = {6, 8, 10, 12, 15, 20, 25, 30}, SLOTS = {14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28};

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
		pointed = null;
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
		topBar(g);
		scanner(g, entries, live);
		if (settings) {
			settingsPage(g);
		} else {
			switch (page) {
				case PROFIT -> profitPage(g, live);
				case STOCK -> stockPage(g, live);
				case GRAPH -> center(g, live);
			}
			side(g, entries, live);
		}
		bottomBar(g, live);
		if (pointed != null) adviceCard(g, pointed);
		toast(g);
		g.pose().popMatrix();
	}

	private void topBar(GuiGraphicsExtractor g) {
		g.fill(0, 0, vw, TOP, BAR);
		g.fill(0, TOP - 1, vw, TOP, LINE);
		logo(g, PAD, 7);
		text(g, "Flipside", PAD + 23, 12, TEXT);
		int gearX = vw - PAD - 17;
		icon(g, gearX, 7, 17, 17, GEAR, settings ? TEXT : 0, settings, () -> {
			settings = !settings;
			page = Page.GRAPH;
			if (settings) FlipsideClient.settingsOpened();
		});
		// everything on one line with the buttons, from the right
		int right = gearX - 6 - 48, y = 12;
		pageButton(g, right, "Profit", Page.PROFIT);
		right -= 51;
		pageButton(g, right, "Stock", Page.STOCK);
		right -= 16;
		String limit = String.format(Locale.US, "%.1fB of 15B", FlipsideClient.orders().used() / 1e9);
		textRight(g, limit, right, y, TEXT);
		right -= this.font.width(limit) + 6;
		textRight(g, "Daily limit", right, y, DIM);
		right -= this.font.width("Daily limit") + 16;
		textRight(g, FlipsideClient.purse(), right, y, GOLD);
		textRight(g, "Purse", right - this.font.width(FlipsideClient.purse()) - 6, y, DIM);
	}

	/** Opens a page, or goes back to the graph if it is open. */
	private void pageButton(GuiGraphicsExtractor g, int x, String label, Page to) {
		chip(g, x, 7, 48, 17, label, page == to, () -> {
			page = page == to ? Page.GRAPH : to;
			removing = null;
			settings = false;
		});
	}

	private void select(String id) {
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
		Orders.Order beaten = beaten(); // the list makes room for the popup
		int visible = Math.max(1, (cardTop - (beaten == null ? 0 : OUTBID + 4) - first) / row);
		if (beaten != null) outbid(g, beaten, PAD, cardTop - 4 - OUTBID, LEFT - 1 - 2 * PAD);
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
			if (price != null && after + 8 <= right - 75) bars(g, rivals(f.id(), price, e.kind()).level(), after, y + pad + SECOND);
			spark(g, day, right - 72, y + pad + SECOND - 2, 28, 10);
			if (day != null && !day.isEmpty()) {
				double change = Data.change(day);
				textRight(g, String.format(Locale.US, "%+.1f%%", change * 100), right, y + pad + SECOND, change >= 0 ? UP : DOWN);
			}
			hits.add(new Hit(0, y, LEFT, row, () -> select(f.id())));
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

	/** An NPC flip has no sell offer, and what you craft is only sold. */
	private static Rivals.Rating rivals(String id, Market.Price p, FlipsideClient.Kind kind) {
		return Data.RIVALS.rating(id, p, kind != FlipsideClient.Kind.CRAFT, kind != FlipsideClient.Kind.NPC);
	}

	/** Competition as one to three bars, 8x7. */
	private static void bars(GuiGraphicsExtractor g, Rivals.Level level, int x, int y) {
		for (int i = 0; i < 3; i++) g.fill(x + i * 3, y + 4 - i * 2, x + i * 3 + 2, y + 7, i > level.ordinal() ? QUIET : level == Rivals.Level.HIGH ? GOLD : DIM);
	}

	/** True if the list shows items to look up, not the results of a scan. */
	private boolean listing() {
		return searching() || favorites;
	}

	static void star(GuiGraphicsExtractor g, int x, int y, int color) {
		glyph(g, STAR, x, y, color);
	}

	private static void glyph(GuiGraphicsExtractor g, String[] rows, int x, int y, int color) {
		for (int r = 0; r < rows.length; r++) {
			for (int c = 0; c < rows[r].length(); c++) if (rows[r].charAt(c) == '#') g.fill(x + c, y + r, x + c + 1, y + r + 1, color);
		}
	}

	/** Makes an item a favorite or not. Must be added after the row it is in, so that it gets the click. */
	private void starButton(GuiGraphicsExtractor g, String id, int x, int y) {
		boolean on = FlipsideClient.favorite(id), over = over(x - 2, y - 2, 11, 11);
		star(g, x, y, on ? GOLD : over ? TEXT : QUIET);
		hits.add(new Hit(x - 2, y - 2, 11, 11, () -> FlipsideClient.toggleFavorite(id)));
	}

	private boolean searching() {
		return !search.getValue().isBlank();
	}

	private void searchBar(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		box(g, x, y, w, h, over(x, y, w, h) ? RAISED : CARD, search.isFocused() ? DIM : QUIET);
		hits.add(new Hit(x, y, w, h, () -> setFocused(search)));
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
			text(g, percent(flipProfit(p) / buyAt) + " after tax", textX, y + pad + SECOND, DIM);
			textRight(g, compact(Math.min(p.sellsPerHour(), p.buysPerHour())), right, y + pad + SECOND, DIM);
			hits.add(new Hit(0, y, LEFT, row, () -> select(id)));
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

	/** Coins per item for a buy order and a sell offer at the live prices, after tax. */
	private static double flipProfit(Market.Price p) {
		return Flips.profit(p.ask(), p.bid(), FlipsideClient.tax());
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

	/** What your finished flips earned: totals, a bar per day and a line per item. */
	/** Every change counts at once and goes to the config. */
	private void settingsPage(GuiGraphicsExtractor g) {
		int x = LEFT + 2 * PAD, right = vw - 2 * PAD, w = (right - x - 24) / 2, x2 = right - w, y = TOP + 8;
		hint = "Changes are saved at once";
		text(g, "Settings", x, y + 3, TEXT);
		for (int i = 0; i < PAGES.length; i++) {
			int page = i;
			chip(g, x + 60 + i * 49, y, 46, 13, PAGES[i], i == settingsTab, () -> {
				settingsTab = page;
				asking = null;
				done = "";
			});
		}
		chip(g, right - 36, y, 36, 13, "Done", false, () -> settings = false);
		y += 24;
		switch (settingsTab) {
			case 0 -> flipSettings(g, x, x2, y, w);
			case 1 -> coinSettings(g, x, x2, y, w);
			case 2 -> orderSettings(g, x, x2, y, w);
			case 3 -> lookSettings(g, x, x2, y, w);
			default -> resetSettings(g, x, x2, y, w);
		}
		off = false;
		text(g, fit(hint, right - x), x, vh - BOTTOM - 13, DIM);
	}

	private void flipSettings(GuiGraphicsExtractor g, int x, int x2, int y, int w) {
		int row = heading(g, x, y, w, "Finding flips");
		row = steps(g, x, row, w, "Time per flip", "The ranking counts what you can buy and sell within this time", "maxHours", HOURS, v -> plain(v) + " h");
		row = steps(g, x, row, w, "Least trades per hour", "Items that trade less often than this are left out", "minHourly", TRADES, Terminal::number);
		row = steps(g, x, row, w, "Caution", "Higher moves items with jumpy prices down the Flips list", "risk", CAUTION,
				v -> v == 0 ? "Off" : v == 0.5 ? "Low" : v == 1 ? "Normal" : v == 2 ? "High" : v == 3 ? "Very high" : plain(v));
		row = steps(g, x, row, w, "High prices", "Strict leaves out items that cost only a bit more than usual", "maxZ", SPIKES,
				v -> v == 2 ? "Strict" : v == 3 ? "Normal" : v == 5 ? "Loose" : v == 10 ? "Very loose" : plain(v));

		row = heading(g, x, row + 8, w, "Only show");
		row = steps(g, x, row, w, "Flips in the list", "Scroll to see them all. With " + plain(FlipsideClient.amount("top")) + " the first scan takes about " + FlipsideClient.scanTime() + " s", "top", LISTED, Terminal::number);
		row = steps(g, x, row, w, "Profit from", "What a flip has to earn with all your coins, as in its plan", "minProfit", PROFITS, v -> v == 0 ? "Any" : compact(v));
		// the lowest price stays under the highest
		double from = FlipsideClient.amount("minPrice"), to = FlipsideClient.amount("maxPrice");
		row = steps(g, x, row, w, "Price from", "The least one item has to cost", "minPrice",
				java.util.Arrays.stream(FROM).filter(v -> to == 0 || v < to).toArray(), v -> v == 0 ? "Any" : compact(v));
		steps(g, x, row, w, "Price up to", "The most one item may cost", "maxPrice",
				java.util.Arrays.stream(UP_TO).filter(v -> v > from).toArray(), v -> v == ANY ? "Any" : compact(v));

		List<String> hidden = FlipsideClient.hidden();
		row = heading(g, x2, y, w, "Hidden items");
		if (hidden.isEmpty()) paragraph(g, "Hide an item with the button above its plan. It shows up here, so you can bring it back.", x2, row + 5, w);
		int fit = Math.max(1, (vh - BOTTOM - 18 - row) / 18);
		hiddenScroll = Math.max(0, Math.min(hiddenScroll, hidden.size() - fit));
		for (int i = 0; i < fit && i + hiddenScroll < hidden.size(); i++, row += 18) {
			String id = hidden.get(i + hiddenScroll);
			slot(g, x2, row, 17, icons.of(id), 0);
			text(g, fit(Flips.shownName(id), w - 60), x2 + 22, row + 5, TEXT);
			chip(g, x2 + w - 34, row + 2, 34, 13, "Show", false, () -> FlipsideClient.toggleHidden(id));
		}
	}

	private void coinSettings(GuiGraphicsExtractor g, int x, int x2, int y, int w) {
		int row = heading(g, x, y, w, "Your coins");
		boolean purse = FlipsideClient.setting("budget").equalsIgnoreCase("purse");
		row = option(g, x, row, w, "Plan with", "Where the quantity comes from: your purse, or always the fixed amount", purse ? "Purse" : "Fixed amount", false,
				() -> FlipsideClient.set("budget", purse ? "coins" : "purse"));
		off = purse;
		row = steps(g, x, row, w, "Fixed amount", purse ? "Only counts while the purse can't be read" : "The quantity is always for this many coins", "coins", COINS, Terminal::compact);
		off = !purse;
		steps(g, x, row, w, "Keep back", purse ? "Coins in your purse that the quantity leaves alone" : "Only counts while you plan with your purse", "keep", KEEP,
				v -> v == 0 ? "Nothing" : compact(v));
		off = false;

		row = heading(g, x2, y, w, "Your bazaar");
		row = steps(g, x2, row, w, "Bazaar tax", "Without the mayor. Corrected by itself when your sell offers show another one", "tax", TAXES, v -> plain(v * 100) + "%");
		steps(g, x2, row, w, "Order slots", "Only changes how many slots the terminal shows, not the plans", "slots", SLOTS, Terminal::number);
	}

	private void orderSettings(GuiGraphicsExtractor g, int x, int x2, int y, int w) {
		int row = heading(g, x, y, w, "Outbid alerts");
		row = steps(g, x, row, w, "Only from", "No alert while fewer items than this are at better prices", "alertFrom", AHEAD, v -> number(v) + " ahead");
		boolean sound = !FlipsideClient.setting("alertSound").equalsIgnoreCase("false");
		row = option(g, x, row, w, "Sound", "The chat line and the popup come either way", sound ? "On" : "Off", sound, () -> {
			FlipsideClient.set("alertSound", String.valueOf(!sound));
			FlipsideClient.alertSound();
		});
		off = !sound;
		int tone = Math.max(0, FlipsideClient.SOUNDS.indexOf(FlipsideClient.setting("alertTone").toLowerCase(Locale.ROOT)));
		row = option(g, x, row, w, "Tone", sound ? "Click to hear the next one" : "The sound is off", capital(FlipsideClient.SOUNDS.get(tone)), false, () -> {
			FlipsideClient.set("alertTone", FlipsideClient.SOUNDS.get((tone + 1) % FlipsideClient.SOUNDS.size()));
			FlipsideClient.alertSound();
		});
		steps(g, x, row, w, "Volume", sound ? "On top of Minecraft's own volume" : "The sound is off", "alertVolume", VOLUME, v -> plain(v) + "%", FlipsideClient::alertSound);
		off = false;

		row = heading(g, x2, y, w, "While you play");
		boolean list = FlipsideClient.hudShown(), lines = !FlipsideClient.setting("chat").equalsIgnoreCase("false");
		row = option(g, x2, row, w, "Short chat lines", "Off shows the bazaar messages as Hypixel sends them", lines ? "On" : "Off", lines,
				() -> FlipsideClient.set("chat", String.valueOf(!lines)));
		row = option(g, x2, row, w, "Order list on screen", "Your open orders in a corner of the game", list ? "On" : "Off", list, FlipsideClient::toggleHud);
		off = !list;
		row = option(g, x2, row, w, "Place of the list", list ? "Drag it where you want it" : "The list is off", "Move", false, () -> this.minecraft.gui.setScreen(new HudMove(this)));
		off = false;
		boolean panel = !FlipsideClient.setting("panel").equalsIgnoreCase("false");
		row = option(g, x2, row, w, "Panel in the bazaar", "Prices to copy next to an item, your last searches next to a search", panel ? "On" : "Off", panel,
				() -> FlipsideClient.set("panel", String.valueOf(!panel)));
		boolean shelf = !FlipsideClient.setting("favoritesPanel").equalsIgnoreCase("false");
		option(g, x2, row, w, "Favorites in the bazaar", "Your favorite items right of the menu, one click searches for them", shelf ? "On" : "Off", shelf,
				() -> FlipsideClient.set("favoritesPanel", String.valueOf(!shelf)));
	}

	private void lookSettings(GuiGraphicsExtractor g, int x, int x2, int y, int w) {
		int row = heading(g, x, y, w, "Terminal");
		String tab = FlipsideClient.setting("firstTab").toLowerCase(Locale.ROOT);
		int first = Math.max(0, FlipsideClient.TABS.indexOf(tab));
		row = option(g, x, row, w, "Opens with", "The list you see when you open the terminal", first == 1 ? "NPC" : capital(FlipsideClient.TABS.get(first)), false,
				() -> FlipsideClient.set("firstTab", FlipsideClient.TABS.get((first + 1) % FlipsideClient.TABS.size())));
		row = steps(g, x, row, w, "Window size", "How much of the game it covers. The text can get smaller with it", "windowSize", WINDOW, v -> plain(v) + "%");
		named(g, x, row, w, "Accent colour", "For the main button, the selection and the logo. Rising prices stay green");
		int at = x + w - 91;
		for (var accent : FlipsideClient.ACCENTS.entrySet()) {
			boolean on = accent.getValue() == FlipsideClient.accent();
			box(g, at, row + 3, 11, 11, accent.getValue(), accent.getValue());
			if (on || over(at - 2, row + 1, 15, 15)) {
				int frame = on ? TEXT : DIM;
				g.fill(at - 1, row + 1, at + 12, row + 2, frame);
				g.fill(at - 1, row + 15, at + 12, row + 16, frame);
				g.fill(at - 2, row + 2, at - 1, row + 15, frame);
				g.fill(at + 12, row + 2, at + 13, row + 15, frame);
			}
			hits.add(new Hit(at - 2, row + 1, 15, 15, () -> FlipsideClient.set("accent", accent.getKey())));
			at += 16;
		}

		row = heading(g, x2, y, w, "Graph");
		boolean shown = FlipsideClient.forecastShown();
		Forecast.Span span = FlipsideClient.forecastSpan();
		Forecast.Style style = FlipsideClient.forecastStyle();
		row = option(g, x2, row, w, "Price range", "Where the price will probably be, for the next hour or day", !shown ? "Off" : span == Forecast.Span.HOUR ? "1 hour" : "24 hours", false,
				() -> FlipsideClient.setForecast(!shown || span == Forecast.Span.HOUR, !shown ? Forecast.Span.HOUR : Forecast.Span.DAY, style));
		off = !shown;
		row = option(g, x2, row, w, "Look of the range", shown ? "How that range is drawn" : "The price range is off", style.label, false, () -> FlipsideClient.setForecast(true, span, style.next()));
		off = false;
		row = heading(g, x2, row + 10, w, "Bazaar menu");
		MenuLook menu = MenuLook.of(FlipsideClient.setting("bazaarLook"));
		option(g, x2, row, w, "Look of the menu", menu.about + ". The buttons stay where they are", menu.label, false, () -> FlipsideClient.set("bazaarLook", menu.next().key()));
	}

	private void resetSettings(GuiGraphicsExtractor g, int x, int x2, int y, int w) {
		hint = done;
		int row = heading(g, x, y, w, "Settings");
		row = paragraph(g, "Sets everything in these tabs back to how it was at the start. Your favorites, hidden items and bazaar tax stay.", x, row + 5, w);
		confirm(g, x, row + 5, "Reset settings", "Yes, reset", () -> {
			FlipsideClient.resetSettings();
			done = "All settings are back to how they were at the start";
		});
		int below = row + 34;
		row = heading(g, x2, y, w, "Profit history");
		row = paragraph(g, "Starts your profit at zero and empties the list of flips. Items you haven't sold yet and your fill speeds stay. "
				+ "The old history is kept as a copy in the config folder.", x2, row + 5, w);
		confirm(g, x2, row + 5, "Reset profit", "Yes, reset", () -> done = FlipsideClient.resetProfit() ? "Your profit starts at zero again" : "Could not make a copy, so nothing was reset");
		row = heading(g, x, below, w, String.format(Locale.US, "Saved market data, %.1f MB", Cache.size() / 1e6));
		row = paragraph(g, "Price history and the item list, so the terminal loads faster. Old files are deleted automatically.", x, row + 5, w);
		confirm(g, x, row + 5, "Delete cache", "Yes, delete", () -> FlipsideClient.clearCache(all ->
				done = all ? "The saved market data is deleted. The next scan takes about " + FlipsideClient.scanTime() + " s" : "Some files could not be deleted"));
	}

	/** Asks before it does anything. The first click never lands on the button that does it. */
	private void confirm(GuiGraphicsExtractor g, int x, int y, String label, String yes, Runnable action) {
		boolean open = label.equals(asking);
		chip(g, x, y, 92, 15, open ? "Cancel" : label, false, () -> {
			asking = open ? null : label;
			done = "";
		});
		if (!open) return;
		box(g, x + 98, y, 70, 15, over(x + 98, y, 70, 15) ? 0xFF4A2A2E : CARD, DOWN);
		label(g, yes, x + 98, y, 70, 15, DOWN);
		hits.add(new Hit(x + 98, y, 70, 15, () -> {
			asking = null;
			action.run();
		}));
	}

	/** Text over as many lines as it needs. Returns where the next thing can go. */
	private int paragraph(GuiGraphicsExtractor g, String s, int x, int y, int w) {
		String line = "";
		for (String word : s.split(" ")) {
			String longer = line.isEmpty() ? word : line + " " + word;
			if (this.font.width(longer) > w) {
				text(g, line, x, y, DIM);
				y += 11;
				longer = word;
			}
			line = longer;
		}
		text(g, line, x, y, DIM);
		return y + 11;
	}

	private static String capital(String s) {
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private int heading(GuiGraphicsExtractor g, int x, int y, int w, String title) {
		text(g, title, x, y, DIM);
		g.fill(x, y + 11, x + w, y + 12, LINE);
		return y + 14;
	}

	/** The name of a setting. Pointing at its row explains it. */
	private void named(GuiGraphicsExtractor g, int x, int y, int w, String label, String about) {
		if (over(x, y, w, 18)) hint = about;
		text(g, label, x, y + 5, off ? OFF : TEXT);
	}

	/** A setting with one button that goes to the next choice. */
	private int option(GuiGraphicsExtractor g, int x, int y, int w, String label, String about, String value, boolean on, Runnable next) {
		named(g, x, y, w, label, about);
		if (off) flat(g, x + w - 92, y + 2, 92, value);
		else chip(g, x + w - 92, y + 2, 92, 13, value, on, next);
		return y + 18;
	}

	/** A button that can't be clicked. */
	private void flat(GuiGraphicsExtractor g, int x, int y, int w, String label) {
		box(g, x, y, w, 13, BG, LINE);
		label(g, label, x, y, w, 13, OFF);
	}

	private int steps(GuiGraphicsExtractor g, int x, int y, int w, String label, String about, String key, double[] choices,
			java.util.function.DoubleFunction<String> show) {
		return steps(g, x, y, w, label, about, key, choices, show, () -> {});
	}

	/** A number with a button to go down and one to go up. */
	private int steps(GuiGraphicsExtractor g, int x, int y, int w, String label, String about, String key, double[] choices,
			java.util.function.DoubleFunction<String> show, Runnable then) {
		named(g, x, y, w, label, about);
		double saved = FlipsideClient.amount(key), now = saved == 0 && choices.length > 0 && choices[choices.length - 1] == ANY ? ANY : saved;
		String value = show.apply(now);
		label(g, value, x + w - 76, y + 2, 60, 13, off ? OFF : TEXT);
		for (int by = -1; by <= 1; by += 2) {
			double to = Flips.Settings.step(choices, now, by);
			int bx = by < 0 ? x + w - 92 : x + w - 16;
			if (off || to == now) {
				flat(g, bx, y + 2, 16, by < 0 ? "-" : "+");
			} else {
				chip(g, bx, y + 2, 16, 13, by < 0 ? "-" : "+", false, () -> {
					FlipsideClient.set(key, to == ANY ? "0" : plain(to));
					then.run();
				});
			}
		}
		return y + 18;
	}

	/** Without zeros at the end, as it is written to the config. */
	private static String plain(double v) {
		return java.math.BigDecimal.valueOf(v).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	private void profitPage(GuiGraphicsExtractor g, Data.Snapshot live) {
		Ledger ledger = FlipsideClient.orders().ledger;
		int x = LEFT + PAD, w = vw - LEFT - RIGHT - 2 * PAD, y = TOP + 8;
		double[] days = ledger.days(14, System.currentTimeMillis(), java.time.ZoneId.systemDefault());
		double week = 0;
		for (int i = 7; i < 14; i++) week += days[i];
		large(g, "Profit today", signed(days[13]), x, y, days[13] == 0 ? TEXT : days[13] > 0 ? UP : DOWN);
		large(g, "Last 7 days", signed(week), x + w / 3, y, TEXT);
		large(g, "All time", signed(ledger.total()), x + 2 * w / 3, y, TEXT);
		y += 40;

		int h = 100, plot = y + 20, plotH = h - 34;
		box(g, x, y, w, h, CARD, LINE);
		double high = 0, low = 0;
		for (double d : days) {
			high = Math.max(high, d);
			low = Math.min(low, d);
		}
		double span = Math.max(1, high - low);
		int zero = plot + (int) (high / span * plotH), step = (w - 12) / 14;
		String title = "Profit per day";
		java.time.LocalDate today = java.time.LocalDate.now();
		for (int i = 0; i < 14; i++) {
			int bx = x + (w - 14 * step) / 2 + i * step, end = plot + (int) ((high - days[i]) / span * plotH);
			java.time.LocalDate day = today.minusDays(13 - i);
			boolean over = over(bx, y, step, h);
			if (over) title = day + "  " + signed(days[i]);
			g.fill(bx + 3, Math.min(zero, end), bx + step - 3, Math.max(zero, end), days[i] >= 0 ? UP : DOWN);
			String label = String.valueOf(day.getDayOfMonth());
			label(g, label, bx, y + h - 11, step, 7, over || i == 13 ? TEXT : DIM);
		}
		g.fill(x + 6, zero, x + w - 6, zero + 1, QUIET);
		text(g, title, x + 6, y + 6, DIM);
		y += h + 10;

		// notes at the bottom, the list gets the rest
		List<String> notes = new ArrayList<>();
		if (ledger.unsold() > 0) notes.add("Bought on the bazaar and not sold there yet: " + compact(ledger.unsold()));
		if (ledger.unpriced() > 0) notes.add("Not counted, sold without a known buy price: " + compact(ledger.unpriced()));
		if (ledger.measuredHours() > 0) {
			Ledger.Speeds speeds = ledger.speeds(FlipsideClient.share());
			notes.add(String.format(Locale.US, "Your share of trades: %.0f%% buying, %.0f%% selling", speeds.buy() * 100, speeds.sell() * 100));
		}
		int bottom = vh - BOTTOM - PAD - notes.size() * 11;
		for (int i = 0; i < notes.size(); i++) text(g, fit(notes.get(i), w), x, bottom + 2 + i * 11, DIM);

		List<Ledger.Item> items = ledger.items();
		if (items.isEmpty()) {
			text(g, fit("Flips show up here once you claim the coins of a sell offer", w), x, y, DIM);
			return;
		}
		text(g, "Item", x, y, DIM);
		textRight(g, "Flips", x + w - 130, y, DIM);
		textRight(g, "Usual time", x + w - 62, y, DIM);
		textRight(g, "Profit", x + w, y, DIM);
		y += 12;
		for (int i = 0; i < items.size() && y + 18 <= bottom; i++, y += 18) {
			Ledger.Item item = items.get(i);
			String id = live == null ? null : live.idByName().get(item.name());
			if (id != null && over(x, y, w, 18)) g.fill(x, y, x + w, y + 17, CARD);
			slot(g, x, y, 17, id == null ? ItemStack.EMPTY : icons.of(id), 0);
			text(g, fit(item.name(), w - 186), x + 22, y + 5, TEXT);
			textRight(g, String.valueOf(item.flips()), x + w - 130, y + 5, TEXT);
			textRight(g, String.format(Locale.US, "%.1f h", item.hours()), x + w - 62, y + 5, TEXT);
			textRight(g, signed(item.profit()), x + w, y + 5, item.profit() >= 0 ? UP : DOWN);
			if (id != null) hits.add(new Hit(x, y, w, 18, () -> select(id)));
		}
	}

	/** A number twice as large, with its name above. */
	private void large(GuiGraphicsExtractor g, String name, String value, int x, int y, int color) {
		text(g, name, x, y + 2, DIM);
		g.pose().pushMatrix();
		g.pose().translate(x, y + 14);
		g.pose().scale(2, 2);
		text(g, value, 0, 0, color);
		g.pose().popMatrix();
	}

	/** What you bought and still have: what it cost, what it would bring now, and whether it is on sale. */
	private void stockPage(GuiGraphicsExtractor g, Data.Snapshot live) {
		int x = LEFT + PAD, w = vw - LEFT - RIGHT - 2 * PAD, y = TOP + 8, row = 26;
		Orders orders = FlipsideClient.orders();
		if (live != null) orders.follow(live);
		List<Orders.Stock> stock = orders.stock(name -> {
			String id = live == null ? null : live.idByName().get(name);
			return id == null ? null : live.deep().get(id);
		}, FlipsideClient.tax());
		double paid = 0, worth = 0, profit = 0, idle = 0;
		for (Orders.Stock s : stock) {
			paid += s.paid();
			idle += s.idle();
			if (Double.isNaN(s.value())) continue;
			worth += s.value();
			profit += s.profit();
		}
		large(g, "You paid", compact(paid), x, y, TEXT);
		large(g, "Worth now", compact(worth), x + w / 3, y, TEXT);
		large(g, "Profit if sold", signed(profit), x + 2 * w / 3, y, Math.round(profit) == 0 ? TEXT : profit > 0 ? UP : DOWN);
		y += 44;
		if (stock.isEmpty()) {
			text(g, fit("Items you buy on the bazaar show up here until sold", w), x, y, DIM);
			return;
		}

		List<String> notes = new ArrayList<>();
		if (idle > 0) notes.add("Not on sale: " + compact(idle) + ". Remove items you used with the X");
		notes.add("Worth is what new sell offers bring after tax");
		int bottom = vh - BOTTOM - PAD - notes.size() * 11;
		for (int i = 0; i < notes.size(); i++) text(g, fit(notes.get(i), w), x, bottom + 2 + i * 11, DIM);

		int visible = Math.max(1, (bottom - 2 - y - 12) / row), prices = x + w - 58;
		stockScroll = Math.max(0, Math.min(stockScroll, stock.size() - visible));
		text(g, stock.size() <= visible ? "Item" : "Item " + (stockScroll + 1) + " to " + (stockScroll + visible) + " of " + stock.size(), x + 13, y, DIM);
		textRight(g, "Price paid, now", prices, y, DIM);
		textRight(g, "Profit", x + w, y, DIM);
		y += 12;
		for (int i = 0; i < visible && i + stockScroll < stock.size(); i++, y += row) {
			Orders.Stock s = stock.get(i + stockScroll);
			String id = live == null ? null : live.idByName().get(s.name());
			g.fill(x, y, x + w, y + 1, LINE);
			boolean asks = s.name().equals(removing);
			if (asks || id != null && over(x, y, w, row)) g.fill(x, y + 1, x + w, y + row, CARD);
			slot(g, x + 13, y + 3, 21, id == null ? ItemStack.EMPTY : icons.of(id), 0);
			int textX = x + 40, one = y + 5, two = y + 15;
			if (asks) {
				// the yes is not where the first click was
				int keepX = x + w - 38, yesX = keepX - 51;
				text(g, fit("Remove " + s.name() + "?", yesX - 6 - textX), textX, one, TEXT);
				text(g, fit("Selling it won't count as profit", yesX - 6 - textX), textX, two, DIM);
				chip(g, yesX, y + 6, 48, 15, "Remove", false, () -> {
					FlipsideClient.removeStock(s.name());
					removing = null;
				});
				chip(g, keepX, y + 6, 34, 15, "Keep", false, () -> removing = null);
				continue;
			}
			text(g, fit(s.name(), prices - 62 - textX), textX, one, TEXT);
			int out = s.listed() + s.sold();
			String amount = number(s.qty()) + ", " + age(s.from()) + ", ";
			String state = s.sold() >= s.qty() ? "sold, claim it" : out <= 0 ? "not on sale" : out >= s.qty() ? "on sale" : number(out) + " on sale";
			text(g, amount, textX, two, DIM);
			text(g, state, textX + this.font.width(amount), two, s.sold() >= s.qty() ? TEXT : out <= 0 ? GOLD : DIM);
			textRight(g, price(s.paid() / s.qty()), prices, one, DIM);
			textRight(g, Double.isNaN(s.each()) ? "no price" : price(s.each()), prices, two, Double.isNaN(s.each()) ? DIM : TEXT);
			if (!Double.isNaN(s.value())) {
				int color = s.profit() >= 0 ? UP : DOWN;
				textRight(g, signed(s.profit()), x + w, one, color);
				textRight(g, String.format(Locale.US, "%+.1f%%", s.profit() / s.paid() * 100), x + w, two, color);
			}
			if (id != null) hits.add(new Hit(x, y, w, row, () -> select(id)));
			// after the row, so that it gets the click
			glyph(g, CROSS, x + 3, y + 11, over(x, y + 1, 12, row - 1) ? TEXT : 0xFF6B6F76);
			hits.add(new Hit(x, y + 1, 12, row - 1, () -> removing = s.name()));
		}
	}

	/** The ranges that are shown, kept until a price or the history changes. */
	private record Ranges(List<Data.Point> past, Forecast.Span span, double tax, Market.Price price, Forecast.Range forecast, Forecast.Range margin) {}

	private Ranges ranges;

	private void center(GuiGraphicsExtractor g, Data.Snapshot live) {
		int x = LEFT + PAD, w = vw - LEFT - RIGHT - 2 * PAD, top = TOP, nameX = x + 44;
		if (selected == null) {
			text(g, "Pick an item on the left", x, top + 12, DIM);
		}
		Market.Price price = live == null || selected == null ? null : live.prices().get(selected);
		List<Data.Point> points = selected == null ? null : Data.current(selected, range, true);
		List<Data.Point> week = selected == null ? null : Data.week(selected);
		Inflation.Check check = price == null ? null : Inflation.check(price.ask(), price.bid(), week);
		boolean marked = check != null && check.level() != Inflation.Level.NORMAL;
		if (selected != null) {
			slot(g, x, top + 8, 36, icons.of(selected), 0);
			starButton(g, selected, nameX, top + 12);
			text(g, fit(Flips.shownName(selected), w - 44 - 138), nameX + 10, top + 12, TEXT);
			if (price != null) {
				String ask = price(price.ask());
				g.pose().pushMatrix();
				g.pose().translate(nameX, top + 26);
				g.pose().scale(2, 2);
				text(g, ask, 0, 0, TEXT);
				g.pose().popMatrix();
				double change = Data.change(points);
				String moved = String.format(Locale.US, "%+.1f%% %s", change * 100, range.label);
				int after = nameX + this.font.width(ask) * 2 + 8;
				text(g, moved, after, top + 33, change >= 0 ? UP : DOWN);
				if (marked) {
					String badge = check.level() == Inflation.Level.INFLATED ? "Possibly inflated" : "Unusually wide gap";
					after += this.font.width(moved) + 8;
					text(g, badge, after, top + 33, GOLD);
				}
			}
		}
		int chipX = x + w - 4 * 30 + 3;
		for (Data.Range r : Data.Range.values()) {
			chip(g, chipX, top + 8, 27, 15, r.label, r == range, () -> range = r);
			chipX += 30;
		}

		Forecast.Span span = FlipsideClient.forecastSpan();
		Forecast.Range forecast = null, margin = null;
		if (price != null) {
			// the day is also needed for 24 h, it has the last hours that the week is missing
			List<Data.Point> day = Data.history(selected, Data.Range.DAY, false), past = span == Forecast.Span.HOUR ? day : week;
			Ranges known = ranges;
			if (known == null || known.past() != past || known.span() != span || known.tax() != FlipsideClient.tax() || !price.equals(known.price())) {
				known = ranges = new Ranges(past, span, FlipsideClient.tax(), price,
						span == Forecast.Span.HOUR ? Forecast.hour(price.ask(), price.bid(), past) : Forecast.range(price.ask(), price.bid(), past),
						Forecast.margin(span, price.ask(), price.bid(), FlipsideClient.tax(), past));
			}
			forecast = known.forecast();
			margin = known.margin();
		}
		boolean shown = FlipsideClient.forecastShown();
		Forecast.Style style = FlipsideClient.forecastStyle();
		int lineY = top + 54;
		boolean driftHidden = false;
		if (price != null) {
			// the first line shares its row with the forecast buttons
			int room = w - 8, styleW = this.font.width(style.label) + 8;
			for (Forecast.Span s : new Forecast.Span[] {Forecast.Span.DAY, Forecast.Span.HOUR}) {
				int chipW = this.font.width(s.button) + 7;
				boolean on = shown && s == span;
				chip(g, x + room + 8 - chipW, top + 51, chipW, 13, s.button, on, () -> FlipsideClient.setForecast(!on, s, style));
				room -= chipW + 3;
			}
			if (shown) {
				chip(g, x + room + 8 - styleW, top + 51, styleW, 13, style.label, false, () -> FlipsideClient.setForecast(true, span, style.next()));
				room -= styleW;
				if (forecast == null) {
					text(g, fit(span == Forecast.Span.HOUR ? "No 1 h range without a day of history" : "No 24 h range without a week of history", room), x, lineY, DIM);
				} else if (style == Forecast.Style.BAR) {
					driftHidden = !rangeBar(g, forecast, price.ask(), x, lineY, room);
				} else {
					int last = Forecast.STEPS - 1;
					String prices = compactPrice(forecast.low()[last]) + " - " + compactPrice(forecast.high()[last]), to = compactPrice(forecast.middle()[last]);
					// the longest text that fits
					String[] texts = forecast.drifts() ? new String[] {span.label + ": " + prices + " (80%), may drift to " + to, prices + ", drift to " + to}
							: new String[] {span.label + ": " + prices + " (80%), no clear direction", span.label + ": " + prices + " (80%)"};
					text(g, this.font.width(texts[0]) <= room ? texts[0] : fit(texts[1], room), x, lineY, DIM);
				}
				lineY += 13;
			}
			if (points != null) {
				for (String note : mayorNotes(price.ask())) {
					boolean first = lineY == top + 54;
					text(g, fit(note, first ? room : w), x, lineY, VIOLET);
					lineY += first ? 13 : 11;
				}
			}
			lineY = Math.max(lineY, top + 67);
		}

		if (marked) {
			String event = Data.nextEvent(System.currentTimeMillis() / 1000);
			List<String> reasons = Inflation.reasons(check, price.ask(), Data.history(selected, Data.Range.MONTH, false), live.books().get(selected),
					price.buysPerHour(), event.endsWith(" now") ? event.substring(0, event.length() - 4) : null);
			if (driftHidden) {
				reasons = new ArrayList<>(reasons);
				reasons.addFirst("May drift to " + compactPrice(forecast.middle()[Forecast.STEPS - 1]));
			}
			// next to each other while they fit
			int at = x;
			for (String reason : reasons) {
				if (at > x && at + this.font.width(reason) > x + w) {
					at = x;
					lineY += 11;
				}
				text(g, fit(reason, w), at, lineY, DIM);
				at += this.font.width(reason) + 14;
			}
			lineY += 13;
		}

		int ordersHeight = 84;
		int chartY = lineY + 1, chartH = vh - BOTTOM - ordersHeight - chartY;
		// a day ahead would squash the graph of one hour
		boolean drawn = shown && style != Forecast.Style.BAR && (range != Data.Range.HOUR || span == Forecast.Span.HOUR);
		chart(g, points, check, drawn ? forecast : null, shown ? margin : null, style, price, ownPrices(live), x, chartY, w, chartH);
		orderList(g, live, x, chartY + chartH + 8, w, ordersHeight - 12);
	}

	private List<String> mayorNotes(double ask) {
		long now = System.currentTimeMillis();
		if (!selected.equals(notesFor) || now - notesAt > 3000) {
			notes = Forecast.mayorNotes(Market.election(), Data.terms(), Data.years(selected), now / 1000, ask);
			notesFor = selected;
			notesAt = now;
		}
		return notes;
	}

	/** Your open orders for the selected item, and what you paid for the ones you still have. */
	private List<Own> ownPrices(Data.Snapshot live) {
		List<Own> out = new ArrayList<>();
		if (live == null || selected == null) return out;
		String name = null;
		for (Orders.Order o : FlipsideClient.orders().open) {
			if (!selected.equals(live.idByName().get(o.name))) continue;
			name = o.name;
			Own own = new Own(o.buy ? "You buy" : "You sell", o.price);
			if (!out.contains(own)) out.add(own);
		}
		double paid = FlipsideClient.orders().ledger.paid(name == null ? Flips.shownName(selected) : name);
		// a buy order that is partly claimed already has its line
		if (paid > 0 && out.stream().noneMatch(o -> Math.abs(o.price() / paid - 1) < 0.0005)) out.add(new Own("Paid", paid));
		out.sort(java.util.Comparator.comparingDouble(Own::price).reversed());
		return out;
	}

	private void chart(GuiGraphicsExtractor g, List<Data.Point> points, Inflation.Check check, Forecast.Range forecast,
			Forecast.Range margin, Forecast.Style style, Market.Price price, List<Own> own, int x, int y, int w, int h) {
		int whole = h, strip = h >= 140 && price != null && points != null && !points.isEmpty() ? 48 : 0;
		if (strip > 0) h -= strip + 4;
		box(g, x, y, w, h, CARD, LINE);
		if (points == null || points.isEmpty()) {
			text(g, selected == null ? "" : points == null ? "Loading history" : "No history for this item", x + 8, y + 8, DIM);
			return;
		}
		// the forecast gets its own part on the right, always as wide
		int ahead = forecast == null ? 0 : style == Forecast.Style.BRACKETS ? 24 * BRACKETS.length
				: style == Forecast.Style.LINES ? Math.max(50, (w - 60) * 14 / 100) : (w - 60) * 28 / 100;
		int past = w - 60 - ahead;
		Drawn known = drawnCandles;
		if (known == null || known.points() != points || known.max() != past / 6) known = drawnCandles = new Drawn(points, past / 6, Data.candles(points, past / 6, range.hole));
		List<Data.Candle> candles = known.candles();
		double low = Double.MAX_VALUE, high = 0, most = 1;
		for (Data.Candle c : candles) {
			if (c.missing()) continue;
			low = Math.min(low, c.low());
			high = Math.max(high, c.high());
			most = Math.max(most, c.volume());
		}
		// the buy orders share the scale, except for moments when there were next to none left
		double floor = low / 2;
		for (Data.Candle c : candles) {
			if (c.bid() < floor) continue;
			low = Math.min(low, c.bid());
			high = Math.max(high, c.bid());
		}
		double pad = Math.max((high - low) * 0.08, high * 0.002);
		low = Math.max(0, low - pad);
		high += pad;
		// make room for the range, but never so much that the candles become unreadable
		double room = (high - low) * 1.5;
		if (price != null) {
			for (Own o : own) {
				// one that is too far away gets an arrow at the edge instead
				if (o.price() < low && o.price() > low - room) low = o.price() - pad;
				if (o.price() > high && o.price() < high + room) high = o.price() + pad;
			}
		}
		if (forecast != null) {
			double lowest = price.ask(), highest = price.ask();
			for (int i = 0; i < Forecast.STEPS; i++) {
				lowest = Math.min(lowest, forecast.low()[i]);
				highest = Math.max(highest, forecast.high()[i]);
			}
			// the price now always fits, even right after a jump
			low = Math.min(Math.min(low, price.ask() * 0.995), Math.max(lowest, low - room));
			high = Math.max(Math.max(high, price.ask() * 1.005), Math.min(highest, high + room));
		}
		// a line of text above the candles, so nothing has to be written over them
		int volumeH = h / 5, plot = y + 20, priceH = h - volumeH - 28;
		int[] tags = new int[own.size()]; // where the texts for your prices go, without touching each other
		for (int i = 0; i < tags.length; i++) {
			double at = own.get(i).price();
			tags[i] = Math.max(plot + clamp((high - at) / (high - low), priceH) - 4, i == 0 ? 0 : tags[i - 1] + 11);
			// under the candles, so a price that stands still can be seen on it
			if (at >= low && at <= high) g.fill(x + 1, tagLine(at, low, high, plot, priceH), x + w - 52, tagLine(at, low, high, plot, priceH) + 1, 0xC0E9EAEC);
		}
		for (int i = 0; i <= 4; i++) {
			int gy = plot + priceH * i / 4;
			g.fill(x + 1, gy, x + w - 52, gy + 1, LINE);
			if (java.util.Arrays.stream(tags).allMatch(t -> Math.abs(t - (gy - 3)) > 9)) textRight(g, compactPrice(high - (high - low) * i / 4), x + w - 4, gy - 3, DIM);
		}
		if (check != null) {
			// shade prices that count as inflated, and dash the normal price
			if (check.level() == Inflation.Level.INFLATED && check.cutoff() < high) {
				int from = plot + (int) (Math.min(1, (high - check.cutoff()) / (high - low)) * priceH);
				g.fill(x + 1, plot, x + w - 52, from, 0x24FFCC66);
			}
			if (check.normal() > low && check.normal() < high) {
				int at = plot + (int) ((high - check.normal()) / (high - low) * priceH);
				for (int dash = x + 4; dash < x + w - 56; dash += 7) g.fill(dash, at, dash + 4, at + 1, check.level() == Inflation.Level.NORMAL ? 0xFF5C6066 : 0xB0FFCC66);
			}
		}
		int split = x + 4 + past;
		if (forecast != null) {
			g.fill(split, plot, split + 1, plot + priceH, 0x60A996FF);
			if (style == Forecast.Style.BRACKETS) brackets(g, forecast, split, plot, priceH, y + h - 10, low, high);
			else fan(g, forecast, price.ask(), split, ahead, plot, priceH, low, high, style == Forecast.Style.SHADED);
		}
		double step = (double) past / candles.size();
		buyLine(g, candles, step, x + 4, plot, priceH, low, high);
		int body = Math.max(1, (int) step - 2);
		for (int i = 0; i < candles.size(); i++) {
			Data.Candle c = candles.get(i);
			if (c.missing()) continue;
			int cx = x + 4 + (int) (i * step);
			int color = c.close() >= c.open() ? UP : DOWN;
			int yHigh = plot + (int) ((high - c.high()) / (high - low) * priceH);
			int yLow = plot + (int) ((high - c.low()) / (high - low) * priceH);
			int yOpen = plot + (int) ((high - c.open()) / (high - low) * priceH);
			int yClose = plot + (int) ((high - c.close()) / (high - low) * priceH);
			g.fill(cx + body / 2, yHigh, cx + body / 2 + 1, yLow + 1, color);
			g.fill(cx, Math.min(yOpen, yClose), cx + body, Math.max(yOpen, yClose) + 1, color);
			int bar = (int) (c.volume() / most * (volumeH - 4));
			g.fill(cx, y + h - 3 - bar, cx + body, y + h - 3, QUIET);
		}
		ownTags(g, own, tags, x, w, low, high);
		textRight(g, "Supply", x + w - 4, y + h - 11, DIM);
		int index = (int) ((mx - x - 4) / step);
		boolean inside = my >= y && my < y + whole, over = inside;
		String title = "Sell offers", more = "";
		if (inside && forecast != null && mx >= split && mx < split + ahead) {
			int i = style == Forecast.Style.BRACKETS ? BRACKETS[(mx - split) / 24] : (mx - split) * Forecast.STEPS / ahead;
			title = "In " + forecast.span().ahead(i);
			more = forecast.nearLow() == null ? "80% range " + price(forecast.low()[i]) + " - " + price(forecast.high()[i])
					: "80%: " + compactPrice(forecast.low()[i]) + " - " + compactPrice(forecast.high()[i])
							+ ", 50%: " + compactPrice(forecast.nearLow()[i]) + " - " + compactPrice(forecast.nearHigh()[i]);
		} else if (inside && mx >= x + 4 && index >= 0 && index < candles.size()) {
			Data.Candle c = candles.get(index);
			String when = c.time().replace('T', ' ');
			// the prices you would place orders at, as in the plan card
			title = c.missing() ? "No prices from this time" : (when.length() >= 16 ? when.substring(5, 16) + " UTC" : when) + "  Sell offer " + price(c.close() - 0.1);
			more = c.bid() > 0 ? "Buy order " + price(c.bid() + 0.1) : "";
		} else {
			inside = false;
		}
		if (inside) g.fill(mx, plot, mx + 1, y + h - 1, 0x55FFFFFF);
		if (inside) {
			text(g, title, x + 6, y + 6, TEXT);
			int moreX = x + 6 + this.font.width(title) + 10;
			text(g, fit(more, x + w - 6 - moreX), moreX, y + 6, more.startsWith("Buy") ? BLUE : DIM);
		} else {
			// a small candle and a piece of the line, to tell the two prices apart
			g.fill(x + 8, y + 5, x + 9, y + 14, UP);
			g.fill(x + 7, y + 7, x + 10, y + 12, UP);
			text(g, title, x + 14, y + 6, DIM);
			int buyX = x + 14 + this.font.width(title) + 12;
			g.fill(buyX, y + 9, buyX + 8, y + 10, BLUE);
			text(g, "Buy orders", buyX + 12, y + 6, DIM);
		}
		if (forecast != null && !inside) text(g, style == Forecast.Style.SHADED ? "Next " + forecast.span().label : forecast.span().label, split, y + 6, VIOLET);
		if (strip > 0) marginStrip(g, candles, margin, forecast != null, style, price, x, y + h + 4, w, strip, step, split, ahead, over);
	}

	/** The best buy order at each moment. Drawn as a line, so it can't be mixed up with the candles of the sell offers. */
	private static void buyLine(GuiGraphicsExtractor g, List<Data.Candle> candles, double step, int x, int y, int h, double low, double high) {
		int lastY = 0;
		double last = 0;
		for (int i = 0; i < candles.size(); i++) {
			double bid = candles.get(i).bid();
			if (bid <= 0) continue;
			int px = x + (int) (i * step), end = x + (int) ((i + 1) * step), py = y + clamp((high - bid) / (high - low), h);
			// nothing while it stays below the graph
			if (last > 0 && (last >= low || bid >= low)) g.fill(px, Math.min(lastY, py), px + 1, Math.max(lastY, py) + 1, BLUE);
			if (bid >= low) g.fill(px, py, end, py + 1, BLUE);
			last = bid;
			lastY = py;
		}
	}

	private static int tagLine(double price, double low, double high, int plot, int priceH) {
		return plot + clamp((high - price) / (high - low), priceH);
	}

	/** Names your prices on the left and puts them on the scale. An arrow means the price is off the graph. */
	private void ownTags(GuiGraphicsExtractor g, List<Own> own, int[] tags, int x, int w, double low, double high) {
		int right = x + w - 52;
		for (int i = 0; i < tags.length; i++) {
			Own o = own.get(i);
			boolean above = o.price() > high, below = o.price() < low;
			int tag = tags[i], labelW = this.font.width(o.label());
			g.fill(x + 1, tag - 1, x + 7 + labelW, tag + 8, CARD);
			text(g, o.label(), x + 4, tag, TEXT);
			if (above || below) {
				for (int k = 0; k < 3; k++) g.fill(x + 10 + labelW + k, tag + (below ? 2 + k : 4 - k), x + 15 + labelW - k, tag + (below ? 3 + k : 5 - k), TEXT);
			}
			g.fill(right, tag - 1, x + w - 1, tag + 8, TEXT);
			textRight(g, compactPrice(o.price()), x + w - 4, tag, BG);
		}
	}

	/** What one item earned after tax at the prices of each moment, under the same times as the graph. */
	private void marginStrip(GuiGraphicsExtractor g, List<Data.Candle> candles, Forecast.Range margin, boolean drawn, Forecast.Style style,
			Market.Price price, int x, int y, int w, int h, double step, int split, int ahead, boolean over) {
		box(g, x, y, w, h, CARD, LINE);
		double tax = FlipsideClient.tax(), now = Flips.profit(price.ask(), price.bid(), tax), low = now, high = now;
		double[] past = candles.stream().mapToDouble(c -> c.bid() > 0 ? Flips.profit(c.close(), c.bid(), tax) : Double.NaN).toArray();
		double[] known = java.util.Arrays.stream(past).filter(v -> !Double.isNaN(v)).toArray();
		for (double v : known) {
			low = Math.min(low, v);
			high = Math.max(high, v);
		}
		drawn &= margin != null;
		if (drawn) {
			double room = Math.max(high - low, Math.abs(now) * 0.02) * 1.5;
			low = Math.min(low, Math.max(java.util.Arrays.stream(margin.low()).min().orElse(low), low - room));
			high = Math.max(high, Math.min(java.util.Arrays.stream(margin.high()).max().orElse(high), high + room));
		}
		double pad = Math.max((high - low) * 0.05, 0.05);
		low -= pad;
		high += pad;
		int plot = y + 16, plotH = h - 21;
		textRight(g, coins(high), x + w - 4, plot - 3, DIM);
		textRight(g, coins(low), x + w - 4, plot + plotH - 5, DIM);
		if (low < 0 && high > 0) {
			int zero = plot + clamp(high / (high - low), plotH);
			g.fill(x + 1, zero, x + w - 52, zero + 1, 0x80FF7A85);
		}
		double usual = known.length == 0 ? Double.NaN : Flips.median(known);
		if (known.length > 0) {
			int at = plot + clamp((high - usual) / (high - low), plotH);
			for (int dash = x + 4; dash < split; dash += 7) g.fill(dash, at, Math.min(split, dash + 4), at + 1, 0xFF5C6066);
		}
		int lastX = -1, lastY = 0;
		for (int i = 0; i < past.length; i++) {
			if (Double.isNaN(past[i])) continue;
			int px = x + 4 + (int) (i * step + step / 2), py = plot + clamp((high - past[i]) / (high - low), plotH);
			if (lastX >= 0 && candles.get(i - 1).missing()) {
				// nothing across a time without data
				int start = x + 4 + (int) (i * step);
				g.fill(start, Math.min(lastY, py), start + 1, Math.max(lastY, py) + 1, past[i] < 0 ? DOWN : GOLD);
				g.fill(start, py, px + 1, py + 1, past[i] < 0 ? DOWN : GOLD);
			} else if (lastX >= 0) {
				// across, then up or down
				g.fill(lastX, lastY, px, lastY + 1, past[i] < 0 ? DOWN : GOLD);
				g.fill(px, Math.min(lastY, py), px + 1, Math.max(lastY, py) + 1, past[i] < 0 ? DOWN : GOLD);
			}
			lastX = px;
			lastY = py;
		}
		if (drawn) {
			g.fill(split, plot, split + 1, plot + plotH, 0x60A996FF);
			if (style == Forecast.Style.BRACKETS) brackets(g, margin, split, plot, plotH, -1, low, high);
			else fan(g, margin, now, split, ahead, plot, plotH, low, high, style == Forecast.Style.SHADED);
		}
		int index = (int) ((mx - x - 4) / step);
		String title = "Margin", value = coins(now), more = known.length == 0 ? "" : "usually " + coins(usual);
		if (margin != null) {
			int last = Forecast.STEPS - 1;
			more = margin.span().label + ": " + coins(margin.low()[last]) + " to " + coins(margin.high()[last]) + " (80%)";
			String drift = margin.drifts() ? ", may drift to " + coins(margin.middle()[last]) : "";
			if (this.font.width(title + value + more + drift) + 21 <= w - 52) more += drift;
		}
		if (over && drawn && mx >= split && mx < split + ahead) {
			int i = style == Forecast.Style.BRACKETS ? BRACKETS[(mx - split) / 24] : (mx - split) * Forecast.STEPS / ahead;
			title = "Margin in " + margin.span().ahead(i);
			value = coins(margin.low()[i]) + " to " + coins(margin.high()[i]);
			more = "80% range";
		} else if (over && mx >= x + 4 && index >= 0 && index < past.length) {
			title = "Margin then";
			value = Double.isNaN(past[index]) ? "-" : coins(past[index]);
			more = known.length == 0 ? "" : "usually " + coins(usual);
		} else {
			over = false;
		}
		if (over) g.fill(mx, plot - 2, mx + 1, y + h - 1, 0x55FFFFFF);
		text(g, title, x + 6, y + 4, DIM);
		int at = x + 6 + this.font.width(title) + 5;
		text(g, value, at, y + 4, TEXT);
		at += this.font.width(value) + 10;
		text(g, fit(more, x + w - 52 - at), at, y + 4, DIM);
	}

	/**
	 * The range on one line: its ends are the 80% range, the thick part is where half of the prices end, the white mark is the price now, the gold arrow where an
	 * inflated price may drift. Pointing along the line goes through the hours. Returns false if that price didn't fit.
	 */
	private boolean rangeBar(GuiGraphicsExtractor g, Forecast.Range f, double ask, int x, int y, int w) {
		// the texts keep their space while the hours change, so the line doesn't jump
		int before = 0, after = 0;
		double from = ask, to = ask;
		for (int i = 0; i < Forecast.STEPS; i++) {
			before = Math.max(before, this.font.width(compactPrice(f.low()[i])));
			after = Math.max(after, this.font.width(compactPrice(f.high()[i])));
			from = Math.min(from, f.low()[i]);
			to = Math.max(to, f.high()[i]);
		}
		int start = x + this.font.width("60 min (80%)") + 8 + before + 5, length = x + w - after - 5 - start;
		int driftW = this.font.width("may drift to 00,000.0") + 8;
		boolean driftFits = f.drifts() && length - driftW >= 60;
		if (driftFits) length -= driftW;
		boolean over = my >= y - 2 && my < y + 10 && mx >= start && mx < start + length;
		int i = over ? (mx - start) * Forecast.STEPS / length : Forecast.STEPS - 1;

		double unit = (length - 1) / (to - from);
		int a = start + (int) ((f.low()[i] - from) * unit), b = start + (int) ((f.high()[i] - from) * unit);
		int now = start + (int) ((ask - from) * unit), middle = start + (int) ((f.middle()[i] - from) * unit);
		text(g, f.span().ahead(i) + " (80%)", x, y, over ? TEXT : DIM);
		textRight(g, compactPrice(f.low()[i]), start - 5, y, TEXT);
		text(g, compactPrice(f.high()[i]), start + length + 5, y, TEXT);
		if (driftFits) text(g, "may drift to " + compactPrice(f.middle()[i]), start + length + 5 + after + 8, y, GOLD);
		g.fill(start, y + 3, start + length, y + 4, LINE);
		g.fill(a, y + 2, b + 1, y + 5, 0x70A996FF);
		if (f.nearLow() != null) g.fill(start + (int) ((f.nearLow()[i] - from) * unit), y + 1, start + (int) ((f.nearHigh()[i] - from) * unit) + 1, y + 6, 0xB0A996FF);
		g.fill(a, y, a + 1, y + 7, VIOLET);
		g.fill(b, y, b + 1, y + 7, VIOLET);
		if (now - middle > 3) {
			g.fill(middle, y + 3, now, y + 4, GOLD);
			for (int k = 0; k < 3; k++) g.fill(middle + k, y + 3 - k, middle + k + 1, y + 4 + k, GOLD);
		}
		g.fill(now - 1, y, now + 2, y + 7, TEXT);
		return driftFits || !f.drifts();
	}

	/** One bracket each for 6, 12 and 24 h, or 15, 30 and 60 min. An end that doesn't fit the scale is left open. No labels if labelY is negative. */
	private void brackets(GuiGraphicsExtractor g, Forecast.Range f, int x, int y, int h, int labelY, double low, double high) {
		for (int k = 0; k < BRACKETS.length; k++) {
			int i = BRACKETS[k], cx = x + 12 + k * 24;
			int top = y + clamp((high - f.high()[i]) / (high - low), h), bottom = y + clamp((high - f.low()[i]) / (high - low), h);
			int middle = y + clamp((high - f.middle()[i]) / (high - low), h);
			g.fill(cx, top, cx + 1, bottom + 1, 0xB0A996FF);
			if (f.nearLow() != null) g.fill(cx - 1, y + clamp((high - f.nearHigh()[i]) / (high - low), h), cx + 2, y + clamp((high - f.nearLow()[i]) / (high - low), h) + 1, 0xB0A996FF);
			if (f.high()[i] <= high) g.fill(cx - 4, top, cx + 5, top + 1, VIOLET);
			if (f.low()[i] >= low) g.fill(cx - 4, bottom, cx + 5, bottom + 1, VIOLET);
			g.fill(cx - 1, middle - 1, cx + 2, middle + 2, f.drifts() ? GOLD : TEXT);
			String label = f.span().ahead(i).replace(" h", "h").replace(" min", "m");
			if (labelY >= 0) text(g, label, cx - this.font.width(label) / 2 + 1, labelY, DIM);
		}
	}

	/** The range widening from the current price: two lines with a dashed middle, or filled in without the lines. Where half of the prices end is darker. */
	private static void fan(GuiGraphicsExtractor g, Forecast.Range f, double ask, int x, int w, int y, int h, double low, double high,
			boolean filled) {
		int lastTop = y + clamp((high - ask) / (high - low), h), lastBottom = lastTop;
		for (int i = 1; i < w; i++) {
			double at = (double) i / w * Forecast.STEPS, up = between(ask, f.high(), at), down = between(ask, f.low(), at);
			int top = y + clamp((high - up) / (high - low), h), bottom = y + clamp((high - down) / (high - low), h);
			if (filled) {
				g.fill(x + i, top, x + i + 1, bottom + 1, 0x30A996FF);
			} else {
				// joined to the column before. Nothing is drawn past the price scale
				if (up <= high) g.fill(x + i, Math.min(top, lastTop), x + i + 1, Math.max(top, lastTop) + 1, 0xB0A996FF);
				if (down >= low) g.fill(x + i, Math.min(bottom, lastBottom), x + i + 1, Math.max(bottom, lastBottom) + 1, 0xB0A996FF);
			}
			lastTop = top;
			lastBottom = bottom;
			if (f.nearLow() != null) g.fill(x + i, y + clamp((high - between(ask, f.nearHigh(), at)) / (high - low), h), x + i + 1,
					y + clamp((high - between(ask, f.nearLow(), at)) / (high - low), h) + 1, 0x50A996FF);
			int middle = y + clamp((high - between(ask, f.middle(), at)) / (high - low), h);
			if (i % 7 < 4) g.fill(x + i, middle, x + i + 1, middle + 1, VIOLET);
		}
	}

	private static int clamp(double share, int h) {
		return (int) (Math.max(0, Math.min(1, share)) * h);
	}

	/** Value at a point between the steps. The price now is step 0. */
	private static double between(double now, double[] steps, double at) {
		int i = Math.min(steps.length - 1, (int) at);
		double from = i == 0 ? now : steps[i - 1];
		return from + (steps[i] - from) * (at - i);
	}

	private void orderList(GuiGraphicsExtractor g, Data.Snapshot live, int x, int y, int w, int h) {
		List<Orders.Order> open = FlipsideClient.orders().open;
		if (live != null) FlipsideClient.orders().follow(live);
		text(g, "Open orders", x, y, DIM);
		chip(g, x + this.font.width("Open orders") + 8, y - 2, 57, 11, "On screen", FlipsideClient.hudShown(), FlipsideClient::toggleHud);
		textRight(g, open.size() + " of " + FlipsideClient.slots() + " slots", x + w, y, DIM);
		int rows = Math.max(1, (h - 12) / 13);
		List<Orders.Order> sorted = FlipsideClient.orders().sorted();
		for (int i = 0; i < Math.min(rows, sorted.size()); i++) {
			Orders.Order o = sorted.get(i);
			int ry = y + 12 + i * 13;
			g.fill(x, ry, x + w, ry + 1, LINE);
			text(g, o.buy ? "Buy" : "Sell", x, ry + 3 + half, DIM);
			text(g, fit(o.name + " x" + number(o.qty), w - 204), x + 28, ry + 3 + half, TEXT);
			textRight(g, price(o.price), x + w - 106, ry + 3 + half, TEXT);
			// how much has traded. Its age while nobody knows
			if (o.filled || o.live || o.traded > 0) fillBar(g, o, x + w - 98, ry + 2);
			else textRight(g, o.found ? "" : age(o.placedAt), x + w - 50, ry + 3 + half, DIM);
			String status = o.status();
			boolean beaten = o.outbid && !o.filled;
			if (beaten && over(x, ry, w, 13)) {
				pointed = o;
				pointedY = ry;
			}
			int statusX = x + w - this.font.width(status) - 4;
			textRight(g, status, x + w, ry + 3 + half, o.expired ? GOLD : o.filled || beaten && over(statusX, ry, x + w - statusX, 13) ? TEXT : beaten ? GOLD : DIM);
			String id = live == null ? null : live.idByName().get(o.name);
			if (id != null) hits.add(new Hit(x, ry, w, 13, () -> select(id)));
			if (beaten) hits.add(new Hit(statusX, ry, x + w - statusX, 13, this::openOrders));
		}
		if (open.isEmpty()) text(g, "Orders you place show up here", x, y + 15, DIM);
	}

	private void fillBar(GuiGraphicsExtractor g, Orders.Order o, int x, int y) {
		int w = 48, h = 9, done = o.filled ? o.qty : o.traded;
		g.pose().pushMatrix();
		g.pose().translate(0, half); // on one line with the row's text
		g.fill(x, y, x + w, y + h, RAISED);
		// a third of the accent colour, so that the text on it is easy to read
		if (done > 0) g.fill(x, y, x + Math.max(1, (int) ((long) w * done / o.qty)), y + h, mix(RAISED, FlipsideClient.accent()));
		label(g, o.filled ? "100%" : done <= 0 ? "0%" : o.progress(), x, y, w, h, TEXT);
		g.pose().popMatrix();
	}

	private void side(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Data.Snapshot live) {
		int left = vw - RIGHT, x = left + 1 + PAD, w = RIGHT - 1 - 2 * PAD, top = TOP;
		g.fill(left, top, left + 1, vh - BOTTOM, LINE);
		text(g, "Order book", x, top + 8, DIM);
		textRight(g, "Amount", x + w, top + 8, DIM);
		if (selected == null || live == null || !live.books().containsKey(selected)) {
			text(g, live == null ? "Loading" : "-", x, top + 20, DIM);
			return;
		}
		Data.Book book = live.books().get(selected);
		long most = 1;
		for (Data.Level l : book.asks()) most = Math.max(most, l.amount());
		for (Data.Level l : book.bids()) most = Math.max(most, l.amount());
		int y = top + 20;
		for (int i = 4; i >= 0; i--, y += 11) {
			if (i < book.asks().size()) level(g, book.asks().get(i), most, x, y, w, 0xFF3A2226);
		}
		Market.Price p = live.prices().get(selected);
		text(g, "Spread", x, y + 4, DIM);
		textRight(g, price(p.ask() - p.bid()), x + w, y + 4, DIM);
		y += 17;
		for (int i = 0; i < 5; i++, y += 11) {
			if (i < book.bids().size()) level(g, book.bids().get(i), most, x, y, w, 0xFF1C332D);
		}
		plan(g, entries, live, x, y + 3, w);
	}

	private void level(GuiGraphicsExtractor g, Data.Level level, long most, int x, int y, int w, int depth) {
		g.fill(x + w - (int) (w * 0.6 * level.amount() / most), y, x + w, y + 9, depth);
		text(g, price(level.price()), x, y + 1, TEXT);
		textRight(g, number(level.amount()), x + w, y + 1, TEXT);
	}

	private void plan(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Data.Snapshot live, int x, int y, int w) {
		FlipsideClient.Entry entry = entries.stream().filter(e -> e.flip().id().equals(selected)).findFirst().orElse(null);
		int bottom = vh - BOTTOM - PAD;
		List<String> extra = entry == null ? List.of() : steps(entry);
		int ingredients = entry == null ? 0 : Math.min(3, entry.ingredients().size());
		// an item from the search or the favorites is worked out here, with live prices
		Flips.Settings now = FlipsideClient.planning();
		Market.Price p = live.prices().get(selected);
		Flips.Flip f = entry != null ? entry.flip() : Flips.plan(selected, p, now.anyTime());
		FlipsideClient.Kind kind = entry == null ? FlipsideClient.Kind.FLIP : entry.kind();
		double buyAt = kind == FlipsideClient.Kind.CRAFT ? f.buyAt() : p.bid() + 0.1;
		int qty = f == null ? 0 : quantity(entry, f, buyAt);
		double kept = FlipsideClient.keptBack();
		String few = kept > 0 ? "Too few, " + compact(kept) + " is kept back" : "Not enough coins for one";
		String note = f == null ? "" : qty < 1 ? few
				: qty + batch(entry) > f.most() ? kind == FlipsideClient.Kind.NPC ? "Most the NPC buys in a day" : "Most that fits in one order"
				: FlipsideClient.usesPurse() ? kept > 0 ? compact(kept) + " is kept back" : "" : "For " + compact(now.coins()) + " coins, not your purse";
		int height = Math.min(bottom - y, 115 + (note.isEmpty() ? 0 : 11) + (ingredients + extra.size()) * 11);
		y = bottom - height;
		box(g, x, y, w, height, CARD, LINE);
		boolean hidden = FlipsideClient.hidden(selected);
		String hide = hidden ? "Show in flips" : "Hide from flips", id = selected;
		int hideW = this.font.width(hide) + 9;
		chip(g, x + w - hideW, y - 17, hideW, 13, hide, false, () -> FlipsideClient.toggleHidden(id));
		if (f == null) {
			double each = flipProfit(p);
			int row = pair(g, x, y + 8, w, "Buy order", price(p.bid() + 0.1), TEXT);
			row = pair(g, x, row, w, "Sell offer", price(p.ask() - 0.1), TEXT);
			row = pair(g, x, row, w, "Profit each", (each >= 0 ? "+" : "") + compactPrice(each), each >= 0 ? UP : DOWN);
			row = competition(g, x, row, w, p, kind);
			text(g, each <= 0 ? "No profit right now" : now.affordable(buyAt) < 1 ? few : "No trades this week", x + 8, row, DIM);
			openButton(g, x + 4, bottom - 21, w - 8, () -> open(Flips.shownName(selected), null));
			return;
		}
		double sellAt = kind == FlipsideClient.Kind.NPC ? f.sellAt() : p.ask() - 0.1;
		double each = kind == FlipsideClient.Kind.NPC ? sellAt - buyAt : sellAt * (1 - FlipsideClient.tax()) - buyAt;
		int row = y + 8;
		row = pair(g, x, row, w, kind == FlipsideClient.Kind.CRAFT ? "Inputs, each" : "Buy order", price(buyAt), TEXT);
		row = pair(g, x, row, w, kind == FlipsideClient.Kind.NPC ? "Sell to NPC" : "Sell offer", price(sellAt), TEXT);
		row = pair(g, x, row, w, "Quantity", number(qty), TEXT);
		row = pair(g, x, row, w, "Est. fill time", hours(f.hours() / f.qty() * qty), TEXT);
		row = pair(g, x, row, w, "Est. profit", (each >= 0 ? "+" : "") + compact(each * qty), each >= 0 ? UP : DOWN);
		row = competition(g, x, row, w, p, kind);
		if (!note.isEmpty()) {
			text(g, fit(note, w - 16), x + 8, row - 1, DIM);
			row += 11;
		}
		for (int i = 0; i < ingredients; i++) {
			Market.Need need = entry.ingredients().get(i);
			String name = Flips.shownName(need.id());
			int amount = (int) Math.min(Flips.MAX_ORDER, Math.round((double) need.qty() / f.qty() * qty));
			text(g, fit(number((double) need.qty() / f.qty() * qty) + "x " + name + " >", w - 16), x + 8, row, over(x, row - 1, w, 11) ? TEXT : DIM);
			hits.add(new Hit(x, row - 1, w, 11, () -> {
				if (amount > 0) Panel.plan(need.id(), amount, entry.name());
				open(name, entry);
			}));
			row += 11;
		}
		for (String step : extra) {
			text(g, fit(step, w - 16), x + 8, row, DIM);
			row += 11;
		}
		openButton(g, x + 4, bottom - 21, w - 8, () -> open(entry == null ? Flips.shownName(selected) : entry.name(), entry));
	}

	/** How often the best price gets beaten. */
	private int competition(GuiGraphicsExtractor g, int x, int y, int w, Market.Price p, FlipsideClient.Kind kind) {
		Rivals.Rating rating = rivals(selected, p, kind);
		bars(g, rating.level(), x + 8 + this.font.width("Outbid ") + 2, y);
		return pair(g, x, y, w, "Outbid", rating.level().label + ", " + rating.every(), rating.level() == Rivals.Level.HIGH ? GOLD : TEXT);
	}

	/** What there is to do besides one craft, and that there are more ingredients than fit. */
	private static List<String> steps(FlipsideClient.Entry entry) {
		List<String> out = new ArrayList<>();
		int more = entry.ingredients().size() - 3;
		if (more > 0) out.add("and " + more + " more " + (more == 1 ? "ingredient" : "ingredients"));
		if (!entry.between().isEmpty()) out.add("Craft first: " + entry.between().stream().map(n -> Flips.shownName(n.id())).collect(java.util.stream.Collectors.joining(", ")));
		if (entry.flip().id().startsWith("ENCHANTMENT_") && entry.ingredients().size() == 1) {
			out.add("Combine " + entry.ingredients().getFirst().qty() / entry.flip().qty() + " into 1 in an anvil");
		}
		return out;
	}

	/** How many all your coins can buy right now, in whole crafts. */
	private static int quantity(FlipsideClient.Entry entry, Flips.Flip f, double buyAt) {
		return Math.min(f.most(), FlipsideClient.planning().affordable(buyAt)) / batch(entry) * batch(entry);
	}

	private static int batch(FlipsideClient.Entry entry) {
		return entry == null ? 1 : entry.batch();
	}

	private static String hours(double h) {
		return h < 48 ? String.format(Locale.US, "%.1f h", h) : String.format(Locale.US, "%,.1f days", h / 24);
	}

	private int pair(GuiGraphicsExtractor g, int x, int y, int w, String label, String value, int color) {
		text(g, label, x + 8, y, DIM);
		textRight(g, value, x + w - 8, y, color);
		return y + 13;
	}

	/** A third of the way to white. */
	static int lighter(int color) {
		return mix(color, 0xFFFFFFFF);
	}

	/** A third of the way from one colour to another. */
	static int mix(int from, int to) {
		int out = 0xFF;
		for (int shift = 16; shift >= 0; shift -= 8) {
			int part = from >> shift & 0xFF;
			out = out << 8 | part + ((to >> shift & 0xFF) - part) / 3;
		}
		return out;
	}

	private void openButton(GuiGraphicsExtractor g, int x, int y, int w, Runnable action) {
		round(g, x, y, w, 17, over(x, y, w, 17) ? lighter(FlipsideClient.accent()) : FlipsideClient.accent());
		label(g, "Open in bazaar", x, y, w, 17, 0xFF06110E);
		hits.add(new Hit(x, y, w, 17, action));
	}

	/** Closes the terminal and sends one /bz command. */
	private void open(String name, FlipsideClient.Entry entry) {
		this.minecraft.gui.setScreen(null);
		if (this.minecraft.player == null) return;
		if (entry != null) {
			Flips.Flip f = entry.flip();
			FlipsideClient.say(String.format(Locale.US, "%s: quantity %,d, buy about %,.1f, sell about %,.1f. Check the live prices.",
					entry.name(), quantity(entry, f, f.buyAt()), f.buyAt(), f.sellAt()));
		}
		String search = name.replaceFirst(" [IVX]+$", "");
		Pointer.pointAt(name);
		FlipsideClient.SEARCHES.sent(search);
		send("bz " + search, "search " + search);
	}

	/** Closes the terminal and opens your bazaar orders with one command. */
	private void openOrders() {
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
		t.cookieNote = t.asked;
		client.gui.setScreen(t);
	}

	private void bottomBar(GuiGraphicsExtractor g, Data.Snapshot live) {
		int y = vh - BOTTOM;
		g.fill(0, y, vw, vh, BAR);
		g.fill(0, y, vw, y + 1, LINE);
		if (FlipsideClient.scanning()) icon(g, vw - PAD - 50, y + 3, 50, 15, DOTS, 0, false, () -> FlipsideClient.scan(kind));
		else chip(g, vw - PAD - 50, y + 3, 50, 15, "Rescan", false, () -> FlipsideClient.scan(kind));
		int right = vw - PAD - 60;
		String[] info = {"History: sky.coflnet.com", live == null ? "Prices loading" : "Prices " + (System.currentTimeMillis() - live.at()) / 1000 + " s old",
				"Tax " + plain(FlipsideClient.tax() * 100) + "%"};
		for (String part : info) {
			textRight(g, part, right, y + 7, DIM);
			right -= this.font.width(part) + 12;
		}
		// your order slots, as inventory slots with the item in them
		text(g, "Slots", PAD, y + 7, DIM);
		int x = PAD + this.font.width("Slots") + 6, slots = FlipsideClient.slots(), step = Math.max(5, Math.min(16, (right - x) / slots));
		List<Orders.Order> open = FlipsideClient.orders().open;
		for (int i = 0; i < slots; i++) {
			Orders.Order o = i < open.size() ? open.get(i) : null;
			String id = o == null || live == null ? null : live.idByName().get(o.name);
			int sx = x + i * step, size = step - 1, sy = y + 1 + (BOTTOM - 1 - size) / 2;
			slot(g, sx, sy, size, id == null ? ItemStack.EMPTY : icons.of(id), o == null ? 0 : o.outbid && !o.filled ? GOLD : o.filled ? TEXT : 0xFF6B6F76);
			if (id != null) hits.add(new Hit(sx, sy, size, size, () -> select(id)));
		}
	}

	private void toast(GuiGraphicsExtractor g) {
		if (cookieNote != null) {
			int x = LEFT + 16, y = vh - BOTTOM - 40, w = 270;
			box(g, x, y, w, 33, RAISED, GOLD);
			text(g, "This needs an active Booster Cookie", x + 8, y + 6, GOLD);
			text(g, fit("At the Hub's Bazaar, " + cookieNote, w - 38), x + 8, y + 20, TEXT);
			icon(g, x + w - 25, y + 8, 17, 17, CROSS, 0, false, () -> cookieNote = null);
			return;
		}
	}

	/** The order the outbid popup is about, or null. */
	private static Orders.Order beaten() {
		for (Orders.Order o : FlipsideClient.orders().open) if (o.outbid && o.alerted && !o.filled && !o.dismissed) return o;
		return null;
	}

	private void outbid(GuiGraphicsExtractor g, Orders.Order o, int x, int y, int w) {
		box(g, x, y, w, OUTBID, RAISED, GOLD);
		text(g, fit("Outbid: " + o.name, w - 30), x + 8, y + 6, GOLD);
		if (over(x, y, w, OUTBID)) {
			pointed = o;
			pointedY = y;
		}
		Advice advice = FlipsideClient.advice(o);
		text(g, fit(advice != null ? advice.first() : o.ahead > 0 ? o.queue() : (o.buy ? "Buy order at " : "Sell offer at ") + price(o.price), w - 16), x + 8, y + 19, TEXT);
		if (advice != null) text(g, fit(advice.second(), w - 62), x + 8, y + 32, DIM);
		icon(g, x + w - 16, y + 3, 13, 13, CROSS, 0, false, () -> o.dismissed = true);
		chip(g, x + w - 47, y + 29, 44, 13, "Orders", false, () -> {
			o.dismissed = true;
			openOrders();
		});
	}

	/** The numbers behind "wait or move", above the order. */
	private void adviceCard(GuiGraphicsExtractor g, Orders.Order o) {
		Advice advice = FlipsideClient.advice(o);
		if (advice == null) return;
		List<Advice.Row> rows = new ArrayList<>(List.of(new Advice.Row(o.buy ? "Your buy order" : "Your sell offer", price(o.price), false),
				new Advice.Row("Items ahead", number(o.ahead), false)));
		rows.addAll(advice.rows());
		int inner = this.font.width(advice.first());
		for (Advice.Row r : rows) inner = Math.max(inner, this.font.width(r.label()) + 12 + this.font.width(r.value()));
		int w = inner + 14, h = 25 + rows.size() * 11, x = Math.max(4, Math.min(mx + 8, vw - w - 4)), y = Math.max(TOP + 4, pointedY - h - 3);
		box(g, x, y, w, h, BG, 0xFF5C6066);
		text(g, advice.first(), x + 7, y + 7, GOLD);
		for (int i = 0; i < rows.size(); i++) {
			Advice.Row r = rows.get(i);
			text(g, r.label(), x + 7, y + 20 + i * 11, DIM);
			textRight(g, r.value(), x + w - 7, y + 20 + i * 11, r.loss() ? DOWN : TEXT);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		double x = click.x() / mouseScaleX - left, y = click.y() / mouseScaleY - top;
		boolean onSearch = search.mouseClicked(new MouseButtonEvent(x, y, click.buttonInfo()), doubled);
		setFocused(onSearch ? search : null);
		if (onSearch) return true;
		// last drawn is on top
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit h = hits.get(i);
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
		if (page == Page.STOCK && mx >= LEFT) stockScroll -= (int) Math.signum(scrollY);
		else if (settings && mx >= LEFT) hiddenScroll -= (int) Math.signum(scrollY);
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

	/** A rectangle with its corners cut off. */
	static void round(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
		g.fill(x + 2, y, x + w - 2, y + 1, color);
		g.fill(x + 1, y + 1, x + w - 1, y + 2, color);
		g.fill(x, y + 2, x + w, y + h - 2, color);
		g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, color);
		g.fill(x + 2, y + h - 1, x + w - 2, y + h, color);
	}

	static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int border) {
		round(g, x, y, w, h, border);
		round(g, x + 1, y + 1, w - 2, h - 2, fill);
	}

	private void chip(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean on, Runnable action) {
		boolean over = over(x, y, w, h);
		box(g, x, y, w, h, on ? 0xFF33363C : over ? RAISED : CARD, on ? 0xFF5C6066 : QUIET);
		label(g, label, x, y, w, h, on || over ? TEXT : DIM);
		hits.add(new Hit(x, y, w, h, action));
	}

	/** The mod's icon, 17x17: the two i's of "flipside", one dot low to buy and one high to sell. Odd sizes, so it sits in the middle. */
	private static void logo(GuiGraphicsExtractor g, int x, int y) {
		box(g, x, y, 17, 17, 0xFF0F1012, QUIET);
		g.fill(x + 4, y + 4, x + 7, y + 11, TEXT);
		g.fill(x + 4, y + 12, x + 7, y + 15, FlipsideClient.accent());
		g.fill(x + 10, y + 2, x + 13, y + 5, GOLD);
		g.fill(x + 10, y + 6, x + 13, y + 13, TEXT);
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

	/** An inventory slot: dark on the top left, light on the bottom right. frame replaces that edge unless it is 0. */
	static void slot(GuiGraphicsExtractor g, int x, int y, int size, ItemStack item, int frame) {
		g.fill(x, y, x + size, y + size, frame != 0 ? frame : 0xFF070808);
		if (frame == 0) {
			g.fill(x + 1, y + size - 1, x + size, y + size, 0xFF3D4046);
			g.fill(x + size - 1, y + 1, x + size, y + size, 0xFF3D4046);
		}
		g.fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xFF1E2023);
		if (item.isEmpty()) return;
		float zoom = (size - 2) / 16f;
		g.pose().pushMatrix();
		g.pose().translate(x + 1, y + 1);
		g.pose().scale(zoom, zoom);
		g.fakeItem(item, 0, 0);
		g.pose().popMatrix();
	}

	private static void line(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
		int steps = Math.max(1, Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)));
		for (int i = 0; i <= steps; i++) {
			int x = x1 + (x2 - x1) * i / steps, y = y1 + (y2 - y1) * i / steps;
			g.fill(x, y, x + 1, y + 2, color);
		}
	}

	static void spark(GuiGraphicsExtractor g, List<Data.Point> points, int x, int y, int w, int h) {
		if (points == null || points.size() < 2) return;
		double low = Double.MAX_VALUE, high = 0;
		for (Data.Point p : points) {
			low = Math.min(low, p.price());
			high = Math.max(high, p.price());
		}
		double span = Math.max(high - low, high * 0.005);
		int color = Data.change(points) >= 0 ? UP : DOWN;
		int lastX = 0, lastY = 0;
		int n = Math.min(points.size(), w / 3);
		for (int i = 0; i < n; i++) {
			Data.Point p = points.get(i * (points.size() - 1) / Math.max(1, n - 1));
			int px = x + i * w / Math.max(1, n - 1), py = y + h - 2 - (int) ((p.price() - low) / span * (h - 3));
			if (i > 0) line(g, lastX, lastY, px, py, color);
			lastX = px;
			lastY = py;
		}
	}

	static String number(double v) {
		return Flips.number(v);
	}

	/** Always one decimal, so that prices line up. */
	/** Margins far over 100% would run into the next column. */
	static String percent(double v) {
		return v >= 10 ? ">999%" : String.format(Locale.US, "%.1f%%", v * 100);
	}

	static String price(double v) {
		return Flips.price(v);
	}

	static String compact(double v) {
		return Flips.compact(v);
	}

	static String signed(double v) {
		return Flips.signed(v);
	}

	/** Like compactPrice, without decimals that don't matter. */
	private static String coins(double v) {
		return compactPrice(Math.abs(v) >= 1000 ? Math.round(v) : v);
	}

	static String compactPrice(double v) {
		return Math.abs(v) >= 1e5 ? compact(v) : number(Math.round(v * 10) / 10.0);
	}

	private static String age(long placedAt) {
		if (placedAt <= 0) return "";
		long minutes = Math.max(0, (System.currentTimeMillis() - placedAt) / 60_000);
		return minutes < 60 ? minutes + "m" : minutes < 1440 ? minutes / 60 + "h" : minutes / 1440 + "d";
	}
}
