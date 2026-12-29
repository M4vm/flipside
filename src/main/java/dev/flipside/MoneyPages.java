package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/** What your flips earned, and what you bought and still have. */
final class MoneyPages extends Part {
	int stockScroll;
	String removing; // the item on the stock page that waits for a yes

	MoneyPages(Terminal terminal) {
		super(terminal);
	}

	/** What your finished flips earned: totals, a bar per day and a line per item. */
	void profitPage(GuiGraphicsExtractor g, Data.Snapshot live) {
		Ledger ledger = FlipsideClient.orders().ledger;
		int x = LEFT + PAD, w = terminal.vw - LEFT - RIGHT - 2 * PAD, y = TOP + 8;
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
		int bottom = terminal.vh - BOTTOM - PAD - notes.size() * 11;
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
			if (id != null) hits.add(new Hit(x, y, w, 18, () -> terminal.select(id)));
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
	void stockPage(GuiGraphicsExtractor g, Data.Snapshot live) {
		int x = LEFT + PAD, w = terminal.vw - LEFT - RIGHT - 2 * PAD, y = TOP + 8, row = 26;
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
		int bottom = terminal.vh - BOTTOM - PAD - notes.size() * 11;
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
			if (id != null) hits.add(new Hit(x, y, w, row, () -> terminal.select(id)));
			// after the row, so that it gets the click
			glyph(g, CROSS, x + 3, y + 11, over(x, y + 1, 12, row - 1) ? TEXT : 0xFF6B6F76);
			hits.add(new Hit(x, y + 1, 12, row - 1, () -> removing = s.name()));
		}
	}
}
