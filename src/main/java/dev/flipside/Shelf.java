package dev.flipside;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Your favorite items right of the bazaar's menus. A click on one searches for it with one /bz command, it never clicks in the menu. */
final class Shelf {
	private static final int GAP = 6, PAD = 5, SLOT = 18, STEP = 20;

	private static List<String> shown = List.of(); // ids, top to bottom, then the next column
	private static int px, py, pw, ph, rows, cardY;
	private static long drawnAt;
	private static boolean pressed; // a click hasn't been let go of yet

	static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof ContainerScreen chest)) return;
			ScreenEvents.afterExtract(screen).register((same, g, mouseX, mouseY, delta) -> overlay(client, chest, g, mouseX, mouseY));
			// Minecraft also acts on letting go outside of the menu, so both stop here
			ScreenMouseEvents.allowMouseClick(screen).register((same, click) -> !press(click.x(), click.y(), click.button()));
			ScreenMouseEvents.allowMouseRelease(screen).register((same, click) -> {
				boolean ours = pressed;
				pressed = false;
				return !ours;
			});
		});
	}

	/** True if the favorites are on screen and touch this place. */
	static boolean covers(int x, int y, int w, int h) {
		return visible() && x < px + pw && x + w > px && y < py + ph && y + h > py;
	}

	private static boolean visible() {
		return System.currentTimeMillis() - drawnAt < 200;
	}

	private static boolean press(double x, double y, int button) {
		pressed = visible() && x >= px && x < px + pw && y >= py && y < py + ph;
		String id = pressed && button == 0 ? at(x, y) : null;
		if (id != null) {
			String name = Flips.shownName(id);
			Panel.search(name.replaceFirst(" [IVX]+$", ""), name);
		}
		return pressed;
	}

	/** The favorite at this place, null if there is none. */
	private static String at(double x, double y) {
		double dx = x - px - PAD, dy = y - py - PAD;
		if (dx < 0 || dy < 0 || dx % STEP >= SLOT || dy % STEP >= SLOT || dy >= rows * STEP) return null;
		int i = (int) (dx / STEP) * rows + (int) (dy / STEP);
		return i < shown.size() ? shown.get(i) : null;
	}

	/** The card comes last: in a small window it lies on the menu. */
	private static void overlay(Minecraft client, ContainerScreen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
		Data.Snapshot live = Data.live();
		String over = visible() ? at(mouseX, mouseY) : null;
		if (over != null && live != null && live.prices().containsKey(over)) card(g, client.font, over, live, cardY, screen.width, screen.height);
	}

	/** Skin calls this with the menu's background, so the tooltips of the menu stay on top. */
	static void draw(Minecraft client, ContainerScreen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
		Data.Snapshot live = Data.live();
		if (live == null || FlipsideClient.setting("favoritesPanel").equalsIgnoreCase("false")) return;
		if (!Skin.browses(screen)) return;
		List<String> all = FlipsideClient.favorites().stream().filter(live.prices()::containsKey).sorted(Comparator.comparing(Flips::shownName)).toList();
		if (all.isEmpty()) return;

		int menuHeight = 114 + screen.getMenu().getRowCount() * 18, menuRight = (screen.width + 176) / 2;
		int most = Math.max(1, (menuHeight - 2 * PAD + STEP - SLOT) / STEP), columns = (screen.width - menuRight - 2 * GAP - 2 * PAD + STEP - SLOT) / STEP;
		if (columns < 1) return;
		shown = all.subList(0, Math.min(all.size(), most * columns));
		rows = Math.min(most, shown.size());
		px = menuRight + GAP;
		py = Math.max(4, (screen.height - menuHeight) / 2);
		pw = (shown.size() + rows - 1) / rows * STEP - (STEP - SLOT) + 2 * PAD;
		ph = rows * STEP - (STEP - SLOT) + 2 * PAD;
		drawnAt = System.currentTimeMillis();

		Terminal.box(g, px, py, pw, ph, Terminal.BG, Terminal.QUIET);
		String over = at(mouseX, mouseY);
		cardY = py;
		for (int i = 0; i < shown.size(); i++) {
			String id = shown.get(i);
			int x = px + PAD + i / rows * STEP, y = py + PAD + i % rows * STEP;
			boolean here = id.equals(over);
			Terminal.slot(g, x, y, SLOT, Panel.ICONS.of(id), id.equals(Panel.item()) ? FlipsideClient.accent() : here ? Terminal.DIM : 0);
			if (here) cardY = y;
		}
	}

	/** Name and prices of the favorite under the mouse. */
	private static void card(GuiGraphicsExtractor g, Font font, String id, Data.Snapshot live, int y, int width, int height) {
		Market.Price p = live.prices().get(id);
		String name = Flips.shownName(id);
		Orders.Quote quote = FlipsideClient.orders().quote(name, live.deep().get(id));
		double each = quote.sell() * (1 - FlipsideClient.tax()) - quote.buy();
		String[][] lines = {{"Buy order", Terminal.price(quote.buy())}, {"Sell offer", Terminal.price(quote.sell())},
				{"Margin", Terminal.percent(each / quote.buy())}, {"Trades/h", Terminal.compact(Math.min(p.sellsPerHour(), p.buysPerHour()))}};
		int inner = font.width(name);
		for (String[] line : lines) inner = Math.max(inner, font.width(line[0]) + 10 + font.width(line[1]));
		int w = inner + 14, h = 14 + 8 + lines.length * 11;
		// next to the favorites, or on the menu if the window ends there
		int x = px + pw + 4 + w <= width ? px + pw + 4 : px - 4 - w;
		y = Math.max(4, Math.min(y, height - h - 4));
		Terminal.box(g, x, y, w, h, Terminal.BG, Terminal.QUIET);
		g.text(font, name, x + 7, y + 7, Terminal.TEXT, false);
		for (int i = 0; i < lines.length; i++) {
			int ly = y + 18 + i * 11;
			g.text(font, lines[i][0], x + 7, ly, Terminal.DIM, false);
			g.text(font, lines[i][1], x + w - 7 - font.width(lines[i][1]), ly, i == 2 ? each >= 0 ? Terminal.UP : Terminal.DOWN : Terminal.TEXT, false);
		}
	}

	private Shelf() {}
}
