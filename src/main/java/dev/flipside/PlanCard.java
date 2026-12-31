package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/** The plan for the item that is open, its order book, and your open orders. */
final class PlanCard extends Part {
	int orderScroll;

	PlanCard(Terminal terminal) {
		super(terminal);
	}

	/** The plan for the item that is open, as a strip at the bottom. Returns where it starts. */
	int plan(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Data.Snapshot live, int x, int w) {
		int bottom = terminal.vh - PAD;
		// an item from the search or the favorites is worked out here, with live prices
		Market.Price p = live == null || terminal.selected == null ? null : live.prices().get(terminal.selected);
		if (p == null) return bottom + PAD;
		FlipsideClient.Entry entry = entry(entries);
		Flips.Settings now = FlipsideClient.planning();
		Flips.Flip f = entry != null ? entry.flip() : Flips.plan(terminal.selected, p, now.anyTime());
		FlipsideClient.Kind kind = entry == null ? FlipsideClient.Kind.FLIP : entry.kind();
		double buyAt = kind == FlipsideClient.Kind.CRAFT ? f.buyAt() : p.bid() + 0.1, sellAt = kind == FlipsideClient.Kind.NPC ? f.sellAt() : p.ask() - 0.1;
		double each = f == null ? flipProfit(p) : kind == FlipsideClient.Kind.NPC ? sellAt - buyAt : sellAt * (1 - FlipsideClient.tax()) - buyAt;
		int qty = f == null ? 0 : quantity(entry, f, buyAt);
		double kept = FlipsideClient.keptBack();
		String few = kept > 0 ? "Too few, " + compact(kept) + " is kept back" : "Not enough coins for one";
		String note = f == null ? each <= 0 ? "No profit right now" : now.affordable(buyAt) < 1 ? few : "No trades this week"
				: qty < 1 ? few
				: qty + batch(entry) > f.most() ? kind == FlipsideClient.Kind.NPC ? "Most the NPC buys in a day" : "Most that fits in one order"
				: FlipsideClient.usesPurse() ? kept > 0 ? compact(kept) + " is kept back" : "" : "For " + compact(now.coins()) + " coins, not your purse";
		List<Market.Need> needs = entry == null ? List.of() : entry.ingredients();
		List<String> steps = entry == null ? List.of() : steps(entry);
		int columns = Math.clamp(needs.size(), 1, 3), rows = (note.isEmpty() ? 0 : 1) + (needs.size() + columns - 1) / columns + (steps.isEmpty() ? 0 : 1);
		int height = rows == 0 ? 35 : 36 + rows * 13, y = bottom - height, buttonW = 104;
		box(g, x, y, w, height, CARD, LINE);

		int column = (w - 16 - buttonW - 8) / 5, at = x + 8;
		stat(g, at, y, column, kind == FlipsideClient.Kind.CRAFT ? "Inputs, each" : "Buy order", price(buyAt), buyAt, TEXT);
		stat(g, at += column, y, column, kind == FlipsideClient.Kind.NPC ? "Sell to NPC" : "Sell offer", price(sellAt), sellAt, TEXT);
		if (f == null) {
			stat(g, at + column, y, column, "Profit each", (each >= 0 ? "+" : "") + compactPrice(each), 0, each >= 0 ? UP : DOWN);
		} else {
			stat(g, at += column, y, column, "Quantity", number(qty), qty, TEXT);
			stat(g, at += column, y, column, "Est. time", hours(f.hours() / f.qty() * qty), 0, TEXT);
			stat(g, at + column, y, column, "Est. profit", (each >= 0 ? "+" : "") + compact(each * qty), 0, each >= 0 ? UP : DOWN);
		}
		openButton(g, x + w - 8 - buttonW, y + 9, buttonW, () -> terminal.open(entry == null ? Flips.shownName(terminal.selected) : entry.name(), entry));

		// what limits the quantity
		int row = y + 34;
		if (!note.isEmpty()) {
			text(g, fit(note, w - 16), x + 8, row, DIM);
			row += 13;
		}
		int needW = (w - 16) / columns;
		for (int i = 0; i < needs.size(); i++) {
			Market.Need need = needs.get(i);
			String name = Flips.shownName(need.id());
			double wanted = (double) need.qty() / f.qty() * qty;
			int needX = x + 8 + i % columns * needW;
			if (i > 0 && i % columns == 0) row += 13;
			String shown = fit(number(wanted) + "x " + name, needW - 14) + " >";
			int shownW = this.font.width(shown);
			text(g, shown, needX, row, over(needX - 3, row - 3, shownW + 6, 13) ? TEXT : DIM);
			hits.add(new Hit(needX - 3, row - 3, shownW + 6, 13, () -> terminal.open(name, entry)));
		}
		if (!needs.isEmpty()) row += 13;
		if (!steps.isEmpty()) text(g, fit(String.join(". ", steps), w - 16), x + 8, row, DIM);
		return y;
	}

	/** The open item in the list of flips, or null if it isn't there. */
	private FlipsideClient.Entry entry(List<FlipsideClient.Entry> entries) {
		return entries.stream().filter(e -> e.flip().id().equals(terminal.selected)).findFirst().orElse(null);
	}

	/** How often the best price of the open item gets beaten, ending at the right. Returns how wide it is. */
	int competition(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Market.Price p, int right, int y) {
		FlipsideClient.Entry entry = entry(entries);
		Rivals.Rating rating = rivals(terminal.selected, p, entry == null ? FlipsideClient.Kind.FLIP : entry.kind());
		String outbid = "Outbid " + rating.every();
		int w = 12 + this.font.width(outbid);
		bars(g, rating.level(), right - w, y);
		text(g, outbid, right - w + 12, y, rating.level() == Rivals.Level.HIGH ? GOLD : DIM);
		return w;
	}

	/** A number with its name above. A price that is too long is shortened. */
	private void stat(GuiGraphicsExtractor g, int x, int y, int w, String label, String value, double exact, int color) {
		text(g, label, x, y + 8, DIM);
		text(g, this.font.width(value) > w - 6 && exact != 0 ? compactPrice(exact) : value, x, y + 19, color);
	}

	/** The best buy orders and sell offers next to each other. */
	void book(GuiGraphicsExtractor g, Data.Snapshot live, int x, int y, int w, int h) {
		Data.Book book = live == null || terminal.selected == null ? null : live.deep().get(terminal.selected);
		if (book == null) {
			text(g, live == null ? "Loading" : "No orders for this item", x, y, DIM);
			return;
		}
		int side = (w - 24) / 2, rows = Math.min((h - 30) / 13, Math.max(book.bids().size(), book.asks().size()));
		long most = 1;
		for (List<Data.Level> levels : List.of(book.bids(), book.asks())) for (Data.Level l : levels.subList(0, Math.min(rows, levels.size()))) most = Math.max(most, l.amount());
		side(g, "Buy orders", book.bids(), rows, most, x, y, side, 0xFF1C332D);
		side(g, "Sell offers", book.asks(), rows, most, x + w - side, y, side, 0xFF3A2226);
		Market.Price p = live.prices().get(terminal.selected);
		text(g, "Difference " + price(p.ask() - p.bid()) + " before tax", x, y + 19 + rows * 13, DIM);
	}

	private void side(GuiGraphicsExtractor g, String title, List<Data.Level> levels, int rows, long most, int x, int y, int w, int depth) {
		text(g, title, x, y, DIM);
		textRight(g, "Amount", x + w, y, DIM);
		for (int i = 0; i < Math.min(rows, levels.size()); i++) {
			Data.Level l = levels.get(i);
			int ry = y + 14 + i * 13;
			g.fill(x + w - (int) (w * 0.6 * l.amount() / most), ry, x + w, ry + 11, depth);
			text(g, price(l.price()), x, ry + 2, TEXT);
			textRight(g, number(l.amount()), x + w - 3, ry + 2, TEXT);
		}
	}

	/** Everything this craft needs for all your coins, null if it is no craft or there are too few coins for one. */
	static Shopping shopping(FlipsideClient.Entry entry) {
		if (entry == null || entry.ingredients().isEmpty()) return null;
		Flips.Flip f = entry.flip();
		int qty = quantity(entry, f, f.buyAt());
		return qty < 1 ? null : new Shopping(entry.name(), entry.ingredients().stream()
				.map(n -> new Shopping.Item(n.id(), Flips.shownName(n.id()), (int) Math.round((double) n.qty() / f.qty() * qty))).toList());
	}

	/** What there is to do besides one craft. */
	private static List<String> steps(FlipsideClient.Entry entry) {
		List<String> out = new ArrayList<>();
		if (!entry.between().isEmpty()) out.add("Craft first: " + entry.between().stream().map(n -> Flips.shownName(n.id())).collect(java.util.stream.Collectors.joining(", ")));
		if (entry.flip().id().startsWith("ENCHANTMENT_") && entry.ingredients().size() == 1) {
			out.add("Combine " + entry.ingredients().getFirst().qty() / entry.flip().qty() + " into 1 in an anvil");
		}
		return out;
	}

	/** How many all your coins can buy right now, in whole crafts. */
	static int quantity(FlipsideClient.Entry entry, Flips.Flip f, double buyAt) {
		return Math.min(f.most(), FlipsideClient.planning().affordable(buyAt)) / batch(entry) * batch(entry);
	}

	private static int batch(FlipsideClient.Entry entry) {
		return entry == null ? 1 : entry.batch();
	}

	private static String hours(double h) {
		return h < 48 ? String.format(Locale.US, "%.1f h", h) : String.format(Locale.US, "%,.1f days", h / 24);
	}

	private void openButton(GuiGraphicsExtractor g, int x, int y, int w, Runnable action) {
		round(g, x, y, w, 17, over(x, y, w, 17) ? lighter(FlipsideClient.accent()) : FlipsideClient.accent());
		label(g, "Open in bazaar", x, y, w, 17, 0xFF06110E);
		hits.add(new Hit(x, y, w, 17, action));
	}

	/** An NPC flip has no sell offer, and what you craft is only sold. */
	static Rivals.Rating rivals(String id, Market.Price p, FlipsideClient.Kind kind) {
		return Data.RIVALS.rating(id, p, kind != FlipsideClient.Kind.CRAFT, kind != FlipsideClient.Kind.NPC);
	}

	/** Coins per item for a buy order and a sell offer at the live prices, after tax. */
	static double flipProfit(Market.Price p) {
		return Flips.profit(p.ask(), p.bid(), FlipsideClient.tax());
	}

	/** The colour of the dot next to "My orders": gold if one needs you, white if there is something to claim, else 0. */
	static int waiting() {
		int colour = 0;
		for (Orders.Order o : FlipsideClient.orders().open) {
			if (o.filled) colour = TEXT;
			else if (o.outbid || o.expired) return GOLD;
		}
		return colour;
	}

	void orderList(GuiGraphicsExtractor g, Data.Snapshot live, int x, int y, int w, int h) {
		List<Orders.Order> sorted = FlipsideClient.orders().sorted();
		int row = 20, visible = Math.max(1, (h - 16) / row);
		orderScroll = Math.max(0, Math.min(orderScroll, sorted.size() - visible));
		String used = sorted.size() + " of " + FlipsideClient.slots() + " slots used";
		if (sorted.size() > visible) used += ", " + (orderScroll + 1) + " to " + (orderScroll + visible) + " shown";
		text(g, used, x, y + 1, DIM);
		quiet(g, x + w - 92, y - 2, 92, 13, FlipsideClient.hudShown() ? "On screen: on" : "On screen: off", false, FlipsideClient::toggleHud);
		for (int i = 0; i < Math.min(visible, sorted.size()); i++) {
			Orders.Order o = sorted.get(i + orderScroll);
			int ry = y + 14 + i * row, textY = ry + 7;
			String id = live == null ? null : live.idByName().get(o.name);
			if (id != null && over(x, ry, w, row)) g.fill(x, ry + 1, x + w, ry + row, CARD);
			g.fill(x, ry, x + w, ry + 1, LINE);
			slot(g, x, ry + 2, 17, id == null ? net.minecraft.world.item.ItemStack.EMPTY : icons.of(id), 0);
			text(g, o.buy ? "Buy" : "Sell", x + 24, textY, DIM);
			text(g, fit(o.name + " x" + number(o.qty), w - 236), x + 50, textY, TEXT);
			textRight(g, price(o.price), x + w - 116, textY, TEXT);
			// how much has traded. Its age while nobody knows
			if (o.filled || o.live || o.traded > 0) fillBar(g, o, x + w - 106, ry + 6);
			else textRight(g, o.found ? "" : age(o.placedAt), x + w - 58, textY, DIM);
			String status = o.status();
			boolean beaten = o.outbid && !o.filled;
			if ((beaten || o.matched) && over(x, ry, w, row)) {
				terminal.frame.pointed = o;
				terminal.frame.pointedY = ry;
			}
			int statusX = x + w - this.font.width(status) - 7;
			textRight(g, status, x + w - 3, textY, o.expired ? GOLD : o.filled || beaten && over(statusX, ry, x + w - statusX, row) ? TEXT : beaten ? GOLD : DIM);
			if (id != null) hits.add(new Hit(x, ry, w, row, () -> terminal.select(id)));
			if (beaten) hits.add(new Hit(statusX, ry, x + w - statusX, row, terminal::openOrders));
		}
		if (sorted.isEmpty()) text(g, "Orders you place show up here", x, y + 18, DIM);
	}

	private void fillBar(GuiGraphicsExtractor g, Orders.Order o, int x, int y) {
		int w = 48, h = 9, done = o.filled ? o.qty : o.traded;
		g.fill(x, y, x + w, y + h, RAISED);
		// a third of the accent colour, so that the text on it is easy to read
		if (done > 0) g.fill(x, y, x + Math.max(1, (int) ((long) w * done / o.qty)), y + h, mix(RAISED, FlipsideClient.accent()));
		label(g, o.filled ? "100%" : done <= 0 ? "0%" : o.progress(), x, y, w, h, TEXT);
	}
}
