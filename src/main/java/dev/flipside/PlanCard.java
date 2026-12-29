package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/** The right column with the order book and the plan for the item that is open, and your open orders under the graph. */
final class PlanCard extends Part {
	PlanCard(Terminal terminal) {
		super(terminal);
	}

	void side(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Data.Snapshot live) {
		int left = terminal.vw - RIGHT, x = left + 1 + PAD, w = RIGHT - 1 - 2 * PAD, top = TOP;
		g.fill(left, top, left + 1, terminal.vh - BOTTOM, LINE);
		text(g, "Order book", x, top + 8, DIM);
		textRight(g, "Amount", x + w, top + 8, DIM);
		if (terminal.selected == null || live == null || !live.books().containsKey(terminal.selected)) {
			text(g, live == null ? "Loading" : "-", x, top + 20, DIM);
			return;
		}
		Data.Book book = live.books().get(terminal.selected);
		long most = 1;
		for (Data.Level l : book.asks()) most = Math.max(most, l.amount());
		for (Data.Level l : book.bids()) most = Math.max(most, l.amount());
		int y = top + 20;
		for (int i = 4; i >= 0; i--, y += 11) {
			if (i < book.asks().size()) level(g, book.asks().get(i), most, x, y, w, 0xFF3A2226);
		}
		Market.Price p = live.prices().get(terminal.selected);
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
		FlipsideClient.Entry entry = entries.stream().filter(e -> e.flip().id().equals(terminal.selected)).findFirst().orElse(null);
		int bottom = terminal.vh - BOTTOM - PAD;
		List<String> extra = entry == null ? List.of() : steps(entry);
		int ingredients = entry == null ? 0 : Math.min(3, entry.ingredients().size());
		// an item from the search or the favorites is worked out here, with live prices
		Flips.Settings now = FlipsideClient.planning();
		Market.Price p = live.prices().get(terminal.selected);
		Flips.Flip f = entry != null ? entry.flip() : Flips.plan(terminal.selected, p, now.anyTime());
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
		boolean hidden = FlipsideClient.hidden(terminal.selected);
		String hide = hidden ? "Show in flips" : "Hide from flips", id = terminal.selected;
		int hideW = this.font.width(hide) + 9;
		chip(g, x + w - hideW, y - 17, hideW, 13, hide, false, () -> FlipsideClient.toggleHidden(id));
		if (f == null) {
			double each = flipProfit(p);
			int row = pair(g, x, y + 8, w, "Buy order", price(p.bid() + 0.1), TEXT);
			row = pair(g, x, row, w, "Sell offer", price(p.ask() - 0.1), TEXT);
			row = pair(g, x, row, w, "Profit each", (each >= 0 ? "+" : "") + compactPrice(each), each >= 0 ? UP : DOWN);
			row = competition(g, x, row, w, p, kind);
			text(g, each <= 0 ? "No profit right now" : now.affordable(buyAt) < 1 ? few : "No trades this week", x + 8, row, DIM);
			openButton(g, x + 4, bottom - 21, w - 8, () -> terminal.open(Flips.shownName(terminal.selected), null));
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
				terminal.open(name, entry);
			}));
			row += 11;
		}
		for (String step : extra) {
			text(g, fit(step, w - 16), x + 8, row, DIM);
			row += 11;
		}
		openButton(g, x + 4, bottom - 21, w - 8, () -> terminal.open(entry == null ? Flips.shownName(terminal.selected) : entry.name(), entry));
	}

	/** How often the best price gets beaten. */
	private int competition(GuiGraphicsExtractor g, int x, int y, int w, Market.Price p, FlipsideClient.Kind kind) {
		Rivals.Rating rating = rivals(terminal.selected, p, kind);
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
	static int quantity(FlipsideClient.Entry entry, Flips.Flip f, double buyAt) {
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

	void orderList(GuiGraphicsExtractor g, Data.Snapshot live, int x, int y, int w, int h) {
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
			text(g, o.buy ? "Buy" : "Sell", x, ry + 3 + terminal.half, DIM);
			text(g, fit(o.name + " x" + number(o.qty), w - 204), x + 28, ry + 3 + terminal.half, TEXT);
			textRight(g, price(o.price), x + w - 106, ry + 3 + terminal.half, TEXT);
			// how much has traded. Its age while nobody knows
			if (o.filled || o.live || o.traded > 0) fillBar(g, o, x + w - 98, ry + 2);
			else textRight(g, o.found ? "" : age(o.placedAt), x + w - 50, ry + 3 + terminal.half, DIM);
			String status = o.status();
			boolean beaten = o.outbid && !o.filled;
			if (beaten && over(x, ry, w, 13)) {
				terminal.frame.pointed = o;
				terminal.frame.pointedY = ry;
			}
			int statusX = x + w - this.font.width(status) - 4;
			textRight(g, status, x + w, ry + 3 + terminal.half, o.expired ? GOLD : o.filled || beaten && over(statusX, ry, x + w - statusX, 13) ? TEXT : beaten ? GOLD : DIM);
			String id = live == null ? null : live.idByName().get(o.name);
			if (id != null) hits.add(new Hit(x, ry, w, 13, () -> terminal.select(id)));
			if (beaten) hits.add(new Hit(statusX, ry, x + w - statusX, 13, terminal::openOrders));
		}
		if (open.isEmpty()) text(g, "Orders you place show up here", x, y + 15, DIM);
	}

	private void fillBar(GuiGraphicsExtractor g, Orders.Order o, int x, int y) {
		int w = 48, h = 9, done = o.filled ? o.qty : o.traded;
		g.pose().pushMatrix();
		g.pose().translate(0, terminal.half); // on one line with the row's text
		g.fill(x, y, x + w, y + h, RAISED);
		// a third of the accent colour, so that the text on it is easy to read
		if (done > 0) g.fill(x, y, x + Math.max(1, (int) ((long) w * done / o.qty)), y + h, mix(RAISED, FlipsideClient.accent()));
		label(g, o.filled ? "100%" : done <= 0 ? "0%" : o.progress(), x, y, w, h, TEXT);
		g.pose().popMatrix();
	}
}
