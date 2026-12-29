package dev.flipside;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Prices of the item next to its bazaar menu, with buttons that copy a number. Pasting it into the sign is up to the player:
 * this never types and never clicks in the menu. Next to a search it lists your last ones, one click on them sends one /bz command.
 */
final class Panel {
	private static final int PAD = 7, NARROW = 106, WIDE = 150, GAP = 6, COPY = 37, ROW = 23, LINE = 11;
	private static final String AMOUNT = "How many do you want?", BUY = "How much do you want to pay?", SELL = "At what price are you selling?";
	private static final Set<String> STEPS = MenuLook.STEPS;

	private record Hit(int x, int y, int w, int h, Runnable action) {}

	private static final List<Hit> HITS = new ArrayList<>();
	static final Icons ICONS = new Icons();
	private static String item;     // the id of the item whose menus are open
	private static int idle;        // ticks without a menu
	private static boolean pressed; // a click on the panel hasn't been let go of yet
	private static String copied;   // what the last click copied, and when
	private static long copiedAt, drawnAt, searchedAt;
	private static float zoom = 1;  // units of the panel in Minecraft's units
	private static int px, py, pw, ph; // where it is, in its own units
	private static String plannedItem, plannedFor; // an ingredient from the terminal, and what it is for
	private static int planned;

	static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof ContainerScreen)) return;
			// Minecraft also acts on letting go outside of the menu, so both stop here
			ScreenMouseEvents.allowMouseClick(screen).register((same, click) -> !press(client, click.x(), click.y(), click.button()));
			ScreenMouseEvents.allowMouseRelease(screen).register((same, click) -> {
				boolean ours = pressed;
				pressed = false;
				return !ours;
			});
		});
	}

	/** Forgets the item once its menus are closed. Between two of them there can be a sign, or nothing for a moment. */
	static void tick(Minecraft client) {
		Screen screen = client.gui.screen();
		idle = screen == null ? idle + 1 : 0;
		if (idle > 20 || screen != null && !(screen instanceof ContainerScreen) && !(screen instanceof AbstractSignEditScreen)) item = null;
	}

	/** How many of an ingredient a craft from the terminal needs, so that the amount isn't for all your coins. */
	static void plan(String id, int amount, String what) {
		plannedItem = id;
		planned = amount;
		plannedFor = what;
	}

	/** True if the panel is on screen and touches this place, in Minecraft's units. */
	static boolean covers(int x, int y, int w, int h) {
		return System.currentTimeMillis() - drawnAt < 200 && x < (px + pw) * zoom && x + w > px * zoom && y < (py + ph) * zoom && y + h > py * zoom;
	}

	private static boolean press(Minecraft client, double mouseX, double mouseY, int button) {
		pressed = false;
		if (System.currentTimeMillis() - drawnAt > 200) return false;
		double x = mouseX / zoom, y = mouseY / zoom;
		if (x < px || x >= px + pw || y < py || y >= py + ph) return false;
		pressed = true;
		for (Hit hit : HITS) {
			if (button != 0 || x < hit.x || x >= hit.x + hit.w || y < hit.y || y >= hit.y + hit.h) continue;
			hit.action.run();
			break;
		}
		return true;
	}

	private static void copy(String number) {
		Minecraft.getInstance().keyboardHandler.setClipboard(number);
		copied = number;
		copiedAt = System.currentTimeMillis();
	}

	/** The id of the item whose menu is open, null if there is none. */
	static String item() {
		return item;
	}

	/** Searches the bazaar with one command and frames the item with this name in the results. A double click counts once. */
	static void search(String search, String name) {
		var player = Minecraft.getInstance().player;
		if (player == null || System.currentTimeMillis() - searchedAt < 1000) return;
		searchedAt = System.currentTimeMillis();
		Data.Snapshot live = Data.live();
		if (live != null && live.idByName().containsKey(name)) Pointer.pointAt(name);
		FlipsideClient.SEARCHES.sent(search);
		player.connection.sendCommand("bz " + search);
	}

	/** Works out which item the menu is about. False if there is nothing to show with it. */
	private static boolean about(Container menu, String title, Data.Snapshot live) {
		if (STEPS.contains(title)) return item != null;
		if (menu.getContainerSize() < 36) {
			item = null;
			return false;
		}
		if (name(menu, 10).equals("Buy Instantly")) {
			item = live == null ? null : shown(menu.getItem(13), live);
			return item != null;
		}
		if (title.contains("➜ Inst") || title.contains("➜ Graph")) return item != null;
		if (!menu.getItem(menu.getContainerSize() - 1).isEmpty()) item = null; // another menu. An empty last slot means it is still loading
		return false;
	}

	/** The id of a menu's item by its name, else the one it carries. Books and shards don't carry their own. Null if the bazaar doesn't have it. */
	static String shown(ItemStack stack, Data.Snapshot live) {
		String id = live.idByName().get(Data.bare(stack.getHoverName().getString()));
		if (id != null) return id;
		var data = stack.get(DataComponents.CUSTOM_DATA);
		String own = data == null ? "" : data.copyTag().getStringOr("id", "");
		return live.prices().containsKey(own) ? own : null;
	}

	private static String name(Container menu, int slot) {
		return menu.getItem(slot).isEmpty() ? "" : Data.bare(menu.getItem(slot).getHoverName().getString());
	}

	/** Skin calls this with the menu's background, so the tooltips of the menu stay on top. */
	static void draw(Minecraft client, ContainerScreen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
		if (FlipsideClient.setting("panel").equalsIgnoreCase("false")) return;
		String title = screen.getTitle().getString().replaceAll("§.", "").strip();
		if (!STEPS.contains(title) && !title.contains("➜") && title.length() < 30) return; // a long name can push the arrow out of the title
		Container menu = screen.getMenu().getContainer();
		Data.Snapshot live = Data.live();
		boolean known = about(menu, title, live);
		if (!known && title.startsWith("Bazaar ➜ ")) {
			List<String> last = FlipsideClient.searches(title);
			if (last.isEmpty() || !place(client, screen, 2 * PAD + 10 + last.size() * 17)) return;
			g.pose().pushMatrix();
			g.pose().scale(zoom, zoom);
			searches(g, client.font, last, (int) Math.floor(mouseX / zoom), (int) Math.floor(mouseY / zoom));
			g.pose().popMatrix();
			return;
		}
		if (!known || live == null || !live.prices().containsKey(item)) return;
		String name = Flips.shownName(item);
		double paid = FlipsideClient.orders().ledger.paid(name);
		Inflation.Check check = Terminal.check(live, item);
		boolean marked = check != null && check.level() != Inflation.Level.NORMAL;
		if (!place(client, screen, 164 + LINE + (paid > 0 ? LINE : 0) + (marked ? LINE : 0))) return;
		g.pose().pushMatrix();
		g.pose().scale(zoom, zoom);
		content(g, client.font, live, name, paid, marked ? check : null, check, title, (int) Math.floor(mouseX / zoom), (int) Math.floor(mouseY / zoom));
		g.pose().popMatrix();
	}

	/** Finds the place left of the menu: as large as the menu, or in smaller whole pixels if there is not enough room. False if it doesn't fit at all. */
	private static boolean place(Minecraft client, ContainerScreen screen, int height) {
		int menuLeft = (screen.width - 176) / 2, menuTop = (screen.height - 114 - screen.getMenu().getRowCount() * 18) / 2;
		ph = height;
		int guiScale = client.getWindow().getGuiScale(), pixels = guiScale;
		while (pixels > 1 && ((menuLeft - 2 * GAP) * guiScale / pixels < NARROW || ph + 8 > screen.height * guiScale / pixels)) pixels--;
		zoom = (float) pixels / guiScale;
		pw = Math.min(WIDE, (int) ((menuLeft - 2 * GAP) / zoom));
		if (pw < NARROW) return false;
		px = (int) ((menuLeft - GAP) / zoom) - pw;
		py = Math.max(4, Math.min((int) (menuTop / zoom), (int) (screen.height / zoom) - ph - 4));
		drawnAt = System.currentTimeMillis();
		HITS.clear();
		return true;
	}

	private static void searches(GuiGraphicsExtractor g, Font font, List<String> last, int mx, int my) {
		Terminal.box(g, px, py, pw, ph, Terminal.BG, Terminal.QUIET);
		int x = px + PAD, w = pw - 2 * PAD, y = py + PAD, h = 15;
		g.text(font, "Last searches", x, y, Terminal.DIM, false);
		y += 12;
		for (String search : last) {
			boolean over = mx >= x && mx < x + w && my >= y && my < y + h;
			Terminal.box(g, x, y, w, h, over ? Terminal.RAISED : Terminal.CARD, Terminal.QUIET);
			g.text(font, fit(font, search, w - 10), x + 5, y + 4, Terminal.TEXT, false);
			HITS.add(new Hit(x, y, w, h, () -> search(search, search)));
			y += h + 2;
		}
	}

	private static void content(GuiGraphicsExtractor g, Font font, Data.Snapshot live, String name, double paid, Inflation.Check mark, Inflation.Check check, String title, int mx, int my) {
		Market.Price p = live.prices().get(item);
		Flips.Settings now = FlipsideClient.planning();
		Orders.Quote quote = FlipsideClient.orders().quote(name, live.deep().get(item));
		List<Data.Point> day = Data.current(item, Data.Range.DAY, true);

		Terminal.box(g, px, py, pw, ph, Terminal.BG, Terminal.QUIET);
		int x = px + PAD, right = px + pw - PAD, y = py + PAD;
		Terminal.slot(g, x, y, 18, ICONS.of(item), 0);
		g.text(font, fit(font, name, right - x - 35), x + 23, y + 1, Terminal.TEXT, false);
		String id = item;
		boolean onStar = mx >= right - 9 && mx < right + 2 && my >= y - 1 && my < y + 10;
		Terminal.star(g, right - 7, y + 1, FlipsideClient.favorite(id) ? Terminal.GOLD : onStar ? Terminal.TEXT : Terminal.QUIET);
		HITS.add(new Hit(right - 9, y - 1, 11, 11, () -> FlipsideClient.toggleFavorite(id)));
		if (day != null && !day.isEmpty()) {
			double change = Data.change(day);
			String shown = String.format(java.util.Locale.US, "%+.1f%% 1D", change * 100);
			g.text(font, shown, x + 23, y + 11, change >= 0 ? Terminal.UP : Terminal.DOWN, false);
			if (right - x - 27 - font.width(shown) >= 24) Terminal.spark(g, day, x + 27 + font.width(shown), y + 9, Math.min(40, right - x - 27 - font.width(shown)), 10);
		} else {
			g.text(font, day == null ? "Loading" : "No history", x + 23, y + 11, Terminal.DIM, false);
		}
		y += 24;
		int room = right - x - COPY - 3;
		row(g, font, x, y, right, quote.ownBuy() ? "Your buy order" : "Buy order", price(font, quote.buy(), room), Flips.plain(quote.buy()), title.equals(BUY), mx, my);
		row(g, font, x, y + ROW, right, quote.ownSell() ? "Your sell offer" : "Sell offer", price(font, quote.sell(), room), Flips.plain(quote.sell()), title.equals(SELL), mx, my);
		boolean ingredient = item.equals(plannedItem);
		int amount = ingredient ? planned : Math.min(Flips.MAX_ORDER, now.affordable(quote.buy()));
		row(g, font, x, y + 2 * ROW, right, ingredient ? "For " + plannedFor : FlipsideClient.usesPurse() ? "Amount" : "Amount for " + Terminal.compact(now.coins()),
				amount < 1 ? "Too few coins" : Terminal.number(amount) + "x", amount < 1 ? null : String.valueOf(amount), title.equals(AMOUNT), mx, my);
		y += 3 * ROW + 1;
		g.fill(x, y, right, y + 1, Terminal.LINE);
		y += 6;
		double each = quote.sell() * (1 - FlipsideClient.tax()) - quote.buy();
		String profit = (each >= 0 ? "+" : "") + Terminal.compactPrice(each);
		y = pair(g, font, x, y, right, font.width("Profit each" + profit) + 4 <= right - x ? "Profit each" : "Profit", profit, each >= 0 ? Terminal.UP : Terminal.DOWN);
		y = pair(g, font, x, y, right, "Margin", Terminal.percent(each / quote.buy()), Terminal.TEXT);
		if (paid > 0) y = pair(g, font, x, y, right, "You paid", Terminal.compactPrice(paid), Terminal.TEXT);
		// the middle of the last 3 days
		y = pair(g, font, x, y, right, "Usual price", check == null ? "-" : Terminal.compactPrice(check.normal()), Terminal.TEXT);
		if (mark != null) y = pair(g, font, x, y, right, mark.level() == Inflation.Level.INFLATED ? "Possibly inflated" : "Wide gap", "", Terminal.GOLD);
		y = pair(g, font, x, y, right, "Trades/h", Terminal.compact(Math.min(p.sellsPerHour(), p.buysPerHour())), Terminal.TEXT);
		Rivals.Level rivals = Data.RIVALS.rating(item, p, true, true).level();
		y = pair(g, font, x, y, right, "Competition", rivals.label, rivals == Rivals.Level.HIGH ? Terminal.GOLD : Terminal.TEXT);
		g.text(font, "Prices " + (System.currentTimeMillis() - live.at()) / 1000 + " s old", x, y, Terminal.DIM, false);
	}

	/** A number with a button that copies it. wanted: it is what this step of the menu asks for. */
	private static void row(GuiGraphicsExtractor g, Font font, int x, int y, int right, String label, String value, String copies, boolean wanted, int mx, int my) {
		int width = right - x - COPY - 3, bx = right - COPY, by = y + 2, h = 15;
		g.text(font, fit(font, label, width), x, y, Terminal.DIM, false);
		g.text(font, value, x, y + 10, Terminal.TEXT, false);
		if (copies == null) return;
		boolean over = mx >= bx && mx < right && my >= by && my < by + h, done = copies.equals(copied) && System.currentTimeMillis() - copiedAt < 1500;
		int accent = FlipsideClient.accent();
		if (wanted) Terminal.round(g, bx, by, COPY, h, over ? Terminal.lighter(accent) : accent);
		else Terminal.box(g, bx, by, COPY, h, over ? Terminal.RAISED : Terminal.CARD, Terminal.QUIET);
		String text = done ? "Copied" : "Copy";
		// each letter ends with an empty column
		float space = (COPY - font.width(text) + 1) / 2f;
		g.pose().pushMatrix();
		g.pose().translate(whole(space), 0);
		g.text(font, text, bx, by + 4, wanted ? 0xFF06110E : over || done ? Terminal.TEXT : Terminal.DIM, false);
		g.pose().popMatrix();
		HITS.add(new Hit(bx, by, COPY, h, () -> copy(copies)));
	}

	/** The whole price, or a short one if the button is in the way. The button copies the whole one either way. */
	private static String price(Font font, double price, int width) {
		String whole = Terminal.price(price);
		return font.width(whole) <= width ? whole : Terminal.compactPrice(price);
	}

	/** Half units only if they are whole real pixels. */
	private static float whole(float units) {
		float pixels = Minecraft.getInstance().getWindow().getGuiScale() * zoom;
		return (float) Math.floor(units * pixels + 1e-3) / pixels;
	}

	private static int pair(GuiGraphicsExtractor g, Font font, int x, int y, int right, String label, String value, int color) {
		g.text(font, label, x, y, color == Terminal.GOLD ? color : Terminal.DIM, false);
		g.text(font, value, right - font.width(value), y, color, false);
		return y + LINE;
	}

	private static String fit(Font font, String s, int width) {
		return font.width(s) <= width ? s : font.plainSubstrByWidth(s, Math.max(0, width - font.width("..."))) + "...";
	}

	private Panel() {}
}
