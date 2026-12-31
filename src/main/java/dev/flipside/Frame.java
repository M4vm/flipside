package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/** What is around the pages: the bar at the top, the popups and the card for an outbid order. */
final class Frame extends Part {
	static final int OUTBID = 45; // how high the popup is

	Orders.Order pointed; // the outbid order under the mouse, its card comes last
	int pointedY; // where that order is drawn, the card goes above it
	String cookieNote; // what to do by hand, set once a command failed for lack of a Booster Cookie

	Frame(Terminal terminal) {
		super(terminal);
	}

	void topBar(GuiGraphicsExtractor g, Data.Snapshot live) {
		g.fill(0, 0, terminal.vw, TOP, BAR);
		g.fill(0, TOP - 1, terminal.vw, TOP, LINE);
		logo(g, PAD, 7);
		text(g, "Flipside", PAD + 23, 12, TEXT);
		int gearX = terminal.vw - PAD - 17;
		icon(g, gearX, 7, 17, 17, GEAR, terminal.settings ? TEXT : 0, terminal.settings, () -> {
			terminal.settings = !terminal.settings;
			terminal.page = Terminal.Page.GRAPH;
			if (terminal.settings) FlipsideClient.settingsOpened();
		});
		// everything on one line with the buttons, from the right
		int right = gearX - 6 - 48, y = 12;
		pageButton(g, right, "Profit", Terminal.Page.PROFIT);
		right -= 51;
		pageButton(g, right, "Stock", Terminal.Page.STOCK);
		right -= 16;
		String limit = String.format(Locale.US, "%.1fB of 15B", FlipsideClient.orders().used() / 1e9);
		textRight(g, limit, right, y, TEXT);
		right -= this.font.width(limit) + 6;
		textRight(g, "Daily limit", right, y, DIM);
		right -= this.font.width("Daily limit") + 16;
		textRight(g, FlipsideClient.purse(), right, y, GOLD);
		right -= this.font.width(FlipsideClient.purse()) + 6;
		textRight(g, "Purse", right, y, DIM);
		// new ones come every few seconds, so this only shows if something is wrong
		long old = live == null ? 0 : (System.currentTimeMillis() - live.at()) / 1000;
		if (old > 60) {
			right -= this.font.width("Purse") + 16;
			String late = "Prices " + (old < 120 ? old + " s" : old / 60 + " min") + " old";
			textRight(g, late, right, y, GOLD);
			right += this.font.width("Purse") - this.font.width(late);
		}
		// whose orders and profit these are
		int nameX = PAD + 23 + this.font.width("Flipside") + 8, room = right - this.font.width("Purse") - 16 - nameX;
		if (room >= 30) text(g, fit(FlipsideClient.profile(), room), nameX, y, DIM);
	}

	/** Opens a page, or goes back to the graph if it is open. */
	private void pageButton(GuiGraphicsExtractor g, int x, String label, Terminal.Page to) {
		chip(g, x, 7, 48, 17, label, terminal.page == to, () -> {
			terminal.page = terminal.page == to ? Terminal.Page.GRAPH : to;
			terminal.money.removing = null;
			terminal.settings = false;
		});
	}

	void toast(GuiGraphicsExtractor g) {
		if (cookieNote != null) {
			int x = LEFT + 16, y = terminal.vh - 120, w = 270; // above the plan, also when that has ingredients
			box(g, x, y, w, 33, RAISED, GOLD);
			text(g, "This needs an active Booster Cookie", x + 8, y + 6, GOLD);
			text(g, fit("At the Hub's Bazaar, " + cookieNote, w - 38), x + 8, y + 20, TEXT);
			icon(g, x + w - 25, y + 8, 17, 17, CROSS, 0, false, () -> cookieNote = null);
			return;
		}
	}

	/** The order the outbid popup is about, or null. */
	static Orders.Order beaten() {
		for (Orders.Order o : FlipsideClient.orders().open) if (o.outbid && o.alerted && !o.filled && !o.dismissed) return o;
		return null;
	}

	void outbid(GuiGraphicsExtractor g, Orders.Order o, int x, int y, int w) {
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
			terminal.openOrders();
		});
	}

	/** The numbers behind "wait or move" or behind "Matched", above the order. */
	void orderCard(GuiGraphicsExtractor g, Orders.Order o) {
		Advice advice = FlipsideClient.advice(o);
		if (advice == null && !o.matched) return;
		String title = advice == null ? "Someone else has your price" : advice.first();
		List<Advice.Row> rows = new ArrayList<>(List.of(new Advice.Row(o.buy ? "Your buy order" : "Your sell offer", price(o.price), false)));
		if (advice != null) {
			rows.add(new Advice.Row("Items ahead", number(o.ahead), false));
			rows.addAll(advice.rows());
		} else if (o.beside > 0) {
			rows.add(new Advice.Row("Items of others", number(o.beside), false));
		}
		int inner = this.font.width(title);
		for (Advice.Row r : rows) inner = Math.max(inner, this.font.width(r.label()) + 12 + this.font.width(r.value()));
		int w = inner + 14, h = 25 + rows.size() * 11, x = Math.max(4, Math.min(terminal.mx + 8, terminal.vw - w - 4)), y = Math.max(TOP + 4, pointedY - h - 3);
		box(g, x, y, w, h, BG, 0xFF5C6066);
		text(g, title, x + 7, y + 7, advice == null ? TEXT : GOLD);
		for (int i = 0; i < rows.size(); i++) {
			Advice.Row r = rows.get(i);
			text(g, r.label(), x + 7, y + 20 + i * 11, DIM);
			textRight(g, r.value(), x + w - 7, y + 20 + i * 11, r.loss() ? DOWN : TEXT);
		}
	}
}
