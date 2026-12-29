package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/** The left column: the tabs, the search, the flips or favorites, and the mayor card. */
final class FlipList extends Part {
	private static final int ROWS = 12, SECOND = 10; // rows that fit in a large window, and how far the second line of one is below the first

	static boolean favorites; // the list shows your favorites
	final EditBox search; // has the keyboard only after a click on it, else the inventory key closes the terminal
	int scroll;
	List<String> found = List.of(); // ids that match the search, worked out again for new text or prices
	private String foundFor = "";
	private Data.Snapshot foundIn;

	FlipList(Terminal terminal) {
		super(terminal);
		search = new EditBox(this.font, 0, 0, LEFT - 1 - 2 * PAD - 55, 9, Component.literal("Search items"));
		search.setBordered(false);
		search.setMaxLength(40);
		search.setTextColor(TEXT);
		search.setTextShadow(false);
		search.setResponder(text -> scroll = 0);
	}

	/** The tabs, the search, the list and the mayor card. */
	void draw(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Data.Snapshot live) {
		boolean tight = terminal.vh < 420; // small windows: less air, so that all rows still fit
		int electionH = Market.election().candidates().isEmpty() ? 43 : tight ? 66 : 72, cardTop = terminal.vh - BOTTOM - PAD - electionH;
		g.fill(LEFT - 1, TOP, LEFT, terminal.vh - BOTTOM, LINE);
		int tabX = PAD;
		for (FlipsideClient.Kind k : FlipsideClient.Kind.values()) {
			String label = k == FlipsideClient.Kind.FLIP ? "Flips" : k == FlipsideClient.Kind.NPC ? "NPC" : "Craft";
			chip(g, tabX, TOP + (tight ? 4 : 6), 35, tight ? 13 : 15, label, k == terminal.kind && !listing(), () -> {
				terminal.kind = k;
				favorites = false;
				search.setValue("");
				terminal.select(null);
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
		if (beaten != null) terminal.frame.outbid(g, beaten, PAD, cardTop - 4 - Frame.OUTBID, LEFT - 1 - 2 * PAD);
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
			boolean on = f.id().equals(terminal.selected);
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
			hits.add(new Hit(0, y, LEFT, row, () -> terminal.select(f.id())));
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

	boolean searching() {
		return !search.getValue().isBlank();
	}

	private void searchBar(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		box(g, x, y, w, h, over(x, y, w, h) ? RAISED : CARD, search.isFocused() ? DIM : QUIET);
		hits.add(new Hit(x, y, w, h, () -> terminal.setFocused(search)));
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
		search.extractRenderState(g, terminal.mx, terminal.my, 0);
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
			boolean on = id.equals(terminal.selected);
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
			hits.add(new Hit(0, y, LEFT, row, () -> terminal.select(id)));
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
}
