package dev.flipside;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/** The settings, in the place of the graph and the order book. Every setting goes through FlipsideClient.set. */
final class SettingsPage extends Part {
	private static final String[] PAGES = {"Flips", "Coins", "Orders", "Look", "Reset"};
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

	private String hint; // what the setting under the mouse does
	int hiddenScroll;
	private int settingsTab;
	private boolean off; // the setting being drawn has no effect right now, so it is grey and can't be clicked
	private String asking, done = ""; // the reset that waits for a yes, and what the last one did

	SettingsPage(Terminal terminal) {
		super(terminal);
	}

	/** Every change counts at once and goes to the config. */
	void draw(GuiGraphicsExtractor g) {
		int x = LEFT + 2 * PAD, right = terminal.vw - 2 * PAD, w = (right - x - 24) / 2, x2 = right - w, y = TOP + 8;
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
		chip(g, right - 36, y, 36, 13, "Done", false, () -> terminal.settings = false);
		y += 24;
		switch (settingsTab) {
			case 0 -> flipSettings(g, x, x2, y, w);
			case 1 -> coinSettings(g, x, x2, y, w);
			case 2 -> orderSettings(g, x, x2, y, w);
			case 3 -> lookSettings(g, x, x2, y, w);
			default -> resetSettings(g, x, x2, y, w);
		}
		off = false;
		text(g, fit(hint, right - x), x, terminal.vh - 13, DIM);
	}

	private void flipSettings(GuiGraphicsExtractor g, int x, int x2, int y, int w) {
		int row = heading(g, x, y, w, "Finding flips");
		row = steps(g, x, row, w, "Time per flip", "The ranking counts what you can buy and sell within this time", "maxHours", HOURS, v -> plain(v) + " h");
		row = steps(g, x, row, w, "Least trades per hour", "Items that trade less often than this are left out", "minHourly", TRADES, Draw::number);
		row = steps(g, x, row, w, "Caution", "Higher moves items with jumpy prices down the Flips list", "risk", CAUTION,
				v -> v == 0 ? "Off" : v == 0.5 ? "Low" : v == 1 ? "Normal" : v == 2 ? "High" : v == 3 ? "Very high" : plain(v));
		row = steps(g, x, row, w, "High prices", "Strict leaves out items that cost only a bit more than usual", "maxZ", SPIKES,
				v -> v == 2 ? "Strict" : v == 3 ? "Normal" : v == 5 ? "Loose" : v == 10 ? "Very loose" : plain(v));

		row = heading(g, x, row + 8, w, "Only show");
		row = steps(g, x, row, w, "Flips in the list", "Scroll to see them all. With " + plain(FlipsideClient.amount("top")) + " the first scan takes about " + FlipsideClient.scanTime() + " s", "top", LISTED, Draw::number);
		row = steps(g, x, row, w, "Profit from", "What a flip has to earn with all your coins, as in its plan", "minProfit", PROFITS, v -> v == 0 ? "Any" : compact(v));
		// the lowest price stays under the highest
		double from = FlipsideClient.amount("minPrice"), to = FlipsideClient.amount("maxPrice");
		row = steps(g, x, row, w, "Price from", "The least one item has to cost", "minPrice",
				java.util.Arrays.stream(FROM).filter(v -> to == 0 || v < to).toArray(), v -> v == 0 ? "Any" : compact(v));
		steps(g, x, row, w, "Price up to", "The most one item may cost", "maxPrice",
				java.util.Arrays.stream(UP_TO).filter(v -> v > from).toArray(), v -> v == ANY ? "Any" : compact(v));

		List<String> hidden = FlipsideClient.hidden();
		row = heading(g, x2, y, w, "Hidden items");
		if (hidden.isEmpty()) paragraph(g, "Hide an item with the button at the top right of its page. It shows up here, so you can bring it back.", x2, row + 5, w);
		int fit = Math.max(1, (terminal.vh - 18 - row) / 18);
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
		row = steps(g, x, row, w, "Fixed amount", purse ? "Only counts while the purse can't be read" : "The quantity is always for this many coins", "coins", COINS, Draw::compact);
		off = !purse;
		steps(g, x, row, w, "Keep back", purse ? "Coins in your purse that the quantity leaves alone" : "Only counts while you plan with your purse", "keep", KEEP,
				v -> v == 0 ? "Nothing" : compact(v));
		off = false;

		row = heading(g, x2, y, w, "Your bazaar");
		row = steps(g, x2, row, w, "Bazaar tax", "Without the mayor. Corrected by itself when your sell offers show another one", "tax", TAXES, v -> plain(v * 100) + "%");
		row = steps(g, x2, row, w, "Order slots", "Only changes how many slots the terminal shows, not the plans", "slots", SLOTS, Draw::number);

		row = heading(g, x2, row + 8, w, "Market data") + 5;
		Data.Snapshot live = Data.live();
		text(g, live == null ? "Prices loading" : "Prices are " + (System.currentTimeMillis() - live.at()) / 1000 + " s old", x2, row, DIM);
		text(g, "Price history from sky.coflnet.com", x2, row + 12, DIM);
		text(g, "Tax with the mayor " + plain(FlipsideClient.tax() * 100) + "%", x2, row + 24, DIM);
	}

	private void orderSettings(GuiGraphicsExtractor g, int x, int x2, int y, int w) {
		int row = heading(g, x, y, w, "Outbid alerts");
		row = steps(g, x, row, w, "Only from", "No alert while fewer items than this are at better prices", "alertFrom", AHEAD, v -> number(v) + " ahead");
		row = sound(g, x, row, w, "Also for price alerts. The chat line comes either way", "alert", FlipsideClient::alertSound);
		row = heading(g, x, row + 8, w, "Filled orders");
		row = sound(g, x, row, w, "When one of your orders has traded completely", "filled", FlipsideClient::filledSound);
		row = heading(g, x, row + 8, w, "Both sounds");
		boolean alerts = !FlipsideClient.setting("alertSound").equalsIgnoreCase("false"), filled = !FlipsideClient.setting("filledSound").equalsIgnoreCase("false");
		off = !alerts && !filled;
		steps(g, x, row, w, "Volume", off ? "Both sounds are off" : "On top of Minecraft's own volume", "alertVolume", VOLUME, v -> plain(v) + "%", alerts ? FlipsideClient::alertSound : FlipsideClient::filledSound);
		off = false;

		row = heading(g, x2, y, w, "While you play");
		boolean list = FlipsideClient.hudShown(), lines = !FlipsideClient.setting("chat").equalsIgnoreCase("false");
		row = option(g, x2, row, w, "Short chat lines", "Off shows the bazaar messages as Hypixel sends them", lines ? "On" : "Off", lines,
				() -> FlipsideClient.set("chat", String.valueOf(!lines)));
		row = option(g, x2, row, w, "Order list on screen", "Your open orders in a corner of the game", list ? "On" : "Off", list, FlipsideClient::toggleHud);
		off = !list;
		row = option(g, x2, row, w, "Place of the list", list ? "Drag it where you want it" : "The list is off", "Move", false, () -> Minecraft.getInstance().gui.setScreen(new HudMove(terminal)));
		off = false;
		boolean panel = !FlipsideClient.setting("panel").equalsIgnoreCase("false");
		row = option(g, x2, row, w, "Panel in the bazaar", "Prices to copy next to an item or an order, your last searches or what a craft needs next to a search", panel ? "On" : "Off", panel,
				() -> FlipsideClient.set("panel", String.valueOf(!panel)));
		boolean shelf = !FlipsideClient.setting("favoritesPanel").equalsIgnoreCase("false");
		option(g, x2, row, w, "Favorites in the bazaar", "Your favorite items right of the menu, one click searches for them", shelf ? "On" : "Off", shelf,
				() -> FlipsideClient.set("favoritesPanel", String.valueOf(!shelf)));
	}

	/** The switch and the tone of one sound. A change plays it. */
	private int sound(GuiGraphicsExtractor g, int x, int row, int w, String about, String key, Runnable play) {
		boolean on = !FlipsideClient.setting(key + "Sound").equalsIgnoreCase("false");
		row = option(g, x, row, w, "Sound", about, on ? "On" : "Off", on, () -> {
			FlipsideClient.set(key + "Sound", String.valueOf(!on));
			play.run();
		});
		off = !on;
		int tone = Math.max(0, FlipsideClient.SOUNDS.indexOf(FlipsideClient.setting(key + "Tone").toLowerCase(Locale.ROOT)));
		row = option(g, x, row, w, "Tone", on ? "Click to hear the next one" : "The sound is off", capital(FlipsideClient.SOUNDS.get(tone)), false, () -> {
			FlipsideClient.set(key + "Tone", FlipsideClient.SOUNDS.get((tone + 1) % FlipsideClient.SOUNDS.size()));
			play.run();
		});
		off = false;
		return row;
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
		row = paragraph(g, "Starts the profit of this SkyBlock profile at zero and empties its list of flips. Items you haven't sold yet and your fill speeds stay. "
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
}
