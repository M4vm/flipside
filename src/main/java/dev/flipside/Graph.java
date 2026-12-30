package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/** The page of one item: its price, the tabs, the forecast, the graph and the margin. */
final class Graph extends Part {
	private static final int[] BRACKETS = {2, 5, 11}; // the forecast steps for 6, 12 and 24 h, or 15, 30 and 60 min

	/** One of your prices, drawn as a line in the graph. */
	private record Own(String label, double price) {}

	/** The candles of the graph, kept until the prices change. */
	private record Drawn(List<Data.Point> points, int max, List<Data.Candle> candles) {}

	/** The ranges that are shown, kept until a price or the history changes. */
	private record Ranges(List<Data.Point> past, Forecast.Span span, double tax, Market.Price price, Forecast.Range forecast, Forecast.Range margin) {}

	private Data.Range range = Data.Range.DAY;
	private Drawn drawnCandles;
	private List<String> reasons = List.of(); // why the price counts as unusual, only while you point at that text
	private int reasonsX;
	private Ranges ranges;
	private List<String> notes = List.of(); // mayor notes, worked out once in a while
	private String notesFor;
	private long notesAt;

	Graph(Terminal terminal) {
		super(terminal);
	}

	/** The page of an item: its price, one of the tabs, and the plan at the bottom. */
	void draw(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Data.Snapshot live) {
		int x = LEFT + PAD, w = terminal.vw - LEFT - 2 * PAD;
		String id = terminal.selected;
		Market.Price price = live == null || id == null ? null : live.prices().get(id);
		List<Data.Point> points = id == null ? null : Data.current(id, range, true), week = id == null ? null : Data.week(id);
		Inflation.Check check = price == null ? null : Inflation.check(price.ask(), price.bid(), week);
		Forecast.Span span = FlipsideClient.forecastSpan();
		Forecast.Range forecast = null, margin = null;
		if (price != null) {
			// the day is also needed for 24 h, it has the last hours that the week is missing
			List<Data.Point> day = Data.history(id, Data.Range.DAY, false), past = span == Forecast.Span.HOUR ? day : week;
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
		reasons = List.of();
		if (id == null) text(g, "Pick an item on the left", x, TOP + 20, DIM);
		else header(g, live, price, points, check, shown ? forecast : null, x, w);
		tabs(g, x, TOP + 52, w);

		int y = TOP + 76, h = terminal.plan.plan(g, entries, live, x, w) - PAD - y;
		switch (terminal.tab) {
			case BOOK -> terminal.plan.book(g, live, x, y, w, h);
			case ORDERS -> terminal.plan.orderList(g, live, x, y, w, h);
			case ALERTS -> terminal.alerts.draw(g, live, x, y, w, h);
			default -> {
				Forecast.Style style = FlipsideClient.forecastStyle();
				int chartY = terminal.tab == Terminal.Tab.GRAPH && price != null ? above(g, entries, price, points, shown, forecast, style, x, y, w) : y;
				// a day ahead would squash the graph of one hour
				boolean drawn = shown && style != Forecast.Style.BAR && (range != Data.Range.HOUR || span == Forecast.Span.HOUR);
				chart(g, points, check, drawn ? forecast : null, shown ? margin : null, style, price, ownPrices(live), x, chartY, w, h - (chartY - y));
			}
		}
	}

	private void header(GuiGraphicsExtractor g, Data.Snapshot live, Market.Price price, List<Data.Point> points, Inflation.Check check, Forecast.Range forecast, int x, int w) {
		String id = terminal.selected, hide = FlipsideClient.hidden(id) ? "Show in flips" : "Hide from flips";
		int nameX = x + 44, y = TOP + 8, hideW = this.font.width(hide) + 9;
		slot(g, x, y, 36, icons.of(id), 0);
		quiet(g, x + w - hideW, y, hideW, 13, hide, false, () -> FlipsideClient.toggleHidden(id));
		starButton(g, id, nameX, y + 4);
		text(g, fit(Flips.shownName(id), w - 44 - 10 - hideW - 8), nameX + 10, y + 4, TEXT);
		if (price == null) return;
		String ask = price(price.ask());
		g.pose().pushMatrix();
		g.pose().translate(nameX, y + 18);
		g.pose().scale(2, 2);
		text(g, ask, 0, 0, TEXT);
		g.pose().popMatrix();
		double change = Data.change(points);
		String moved = String.format(Locale.US, "%+.1f%% %s", change * 100, range.label);
		int after = nameX + this.font.width(ask) * 2 + 8;
		text(g, moved, after, y + 25, change >= 0 ? UP : DOWN);
		if (check == null || check.level() == Inflation.Level.NORMAL) return;
		// why is in a card, the dots under the text show that there is one
		String badge = check.level() == Inflation.Level.INFLATED ? "Possibly inflated" : "Unusually wide gap";
		after += this.font.width(moved) + 10;
		int badgeW = this.font.width(badge);
		text(g, badge, after, y + 25, GOLD);
		for (int dot = after; dot < after + badgeW - 1; dot += 3) g.fill(dot, y + 35, dot + 1, y + 36, GOLD);
		if (!over(after - 3, y + 20, badgeW + 6, 18)) return;
		String event = Data.nextEvent(System.currentTimeMillis() / 1000);
		reasons = new ArrayList<>(Inflation.reasons(check, price.ask(), Data.history(id, Data.Range.MONTH, false), live.books().get(id),
				price.buysPerHour(), event.endsWith(" now") ? event.substring(0, event.length() - 4) : null));
		if (forecast != null && forecast.drifts()) reasons.add("May drift to " + compactPrice(forecast.middle()[Forecast.STEPS - 1]));
		reasonsX = after - 7;
	}

	/** Why a price counts as unusual, while you point at that text. Drawn last. */
	void reasonsCard(GuiGraphicsExtractor g) {
		if (reasons.isEmpty()) return;
		int w = 14, y = TOP + 47;
		for (String reason : reasons) w = Math.max(w, this.font.width(reason) + 14);
		int x = Math.min(reasonsX, terminal.vw - PAD - w);
		box(g, x, y, w, reasons.size() * 12 + 10, BG, 0xFF5C6066);
		for (int i = 0; i < reasons.size(); i++) text(g, reasons.get(i), x + 7, y + 7 + i * 12, TEXT);
	}

	/** The tabs as plain words on a line, and right of them what the two graphs show. */
	private void tabs(GuiGraphicsExtractor g, int x, int y, int w) {
		g.fill(x, y + 16, x + w, y + 17, LINE);
		int at = x;
		for (Terminal.Tab tab : Terminal.Tab.values()) {
			int labelW = this.font.width(tab.label) - 1;
			boolean on = tab == terminal.tab;
			text(g, tab.label, at, y + 4, on || over(at - 6, y, labelW + 12, 17) ? TEXT : DIM);
			if (on) g.fill(at, y + 15, at + labelW, y + 17, FlipsideClient.accent());
			hits.add(new Hit(at - 6, y, labelW + 12, 17, () -> terminal.tab = tab));
			// gold if an order needs you, white if there is something to claim or an alert was reached
			int dot = tab == Terminal.Tab.ORDERS ? PlanCard.waiting() : tab == Terminal.Tab.ALERTS && FlipsideClient.alerts().anyNew() ? TEXT : 0;
			if (dot != 0) g.fill(at + labelW + 3, y + 4, at + labelW + 6, y + 7, dot);
			at += labelW + 16;
		}
		if (terminal.tab != Terminal.Tab.GRAPH && terminal.tab != Terminal.Tab.MARGIN) return;
		int chipX = x + w - 4 * 28 + 1;
		boolean shown = FlipsideClient.forecastShown(), day = FlipsideClient.forecastSpan() == Forecast.Span.DAY;
		// the next 24 hours, the next hour, off
		quiet(g, chipX - 66, y, 58, 13, !shown ? "No range" : day ? "Next 24 h" : "Next 1 h", false,
				() -> FlipsideClient.setForecast(!shown || day, shown && day ? Forecast.Span.HOUR : Forecast.Span.DAY, FlipsideClient.forecastStyle()));
		for (Data.Range r : Data.Range.values()) {
			quiet(g, chipX, y, 27, 13, r.label, r == range, () -> range = r);
			chipX += 28;
		}
	}

	/** The range, how often the price gets beaten, and what is known about the mayor, above the graph. Returns where the graph can start. */
	private int above(GuiGraphicsExtractor g, List<FlipsideClient.Entry> entries, Market.Price price, List<Data.Point> points, boolean shown, Forecast.Range forecast, Forecast.Style style, int x, int y, int w) {
		Forecast.Span span = FlipsideClient.forecastSpan();
		int left = w - terminal.plan.competition(g, entries, price, x + w, y) - 14; // for the range, on the same line
		if (shown) {
			if (forecast == null) {
				text(g, span == Forecast.Span.HOUR ? "No 1 h range without a day of history" : "No 24 h range without a week of history", x, y, DIM);
			} else if (style == Forecast.Style.BAR) {
				rangeBar(g, forecast, price.ask(), x, y, left);
			} else {
				int last = Forecast.STEPS - 1;
				text(g, fit(span.label + ": " + compactPrice(forecast.low()[last]) + " - " + compactPrice(forecast.high()[last]) + " (80%), "
						+ (forecast.drifts() ? "may drift to " + compactPrice(forecast.middle()[last]) : "no clear direction"), left), x, y, DIM);
			}
		}
		y += 14;
		if (points == null) return y;
		for (String note : mayorNotes(price.ask())) {
			text(g, fit(note, w), x, y, VIOLET);
			y += 12;
		}
		return y;
	}

	private List<String> mayorNotes(double ask) {
		long now = System.currentTimeMillis();
		if (!terminal.selected.equals(notesFor) || now - notesAt > 3000) {
			notes = Forecast.mayorNotes(Market.election(), Data.terms(), Data.years(terminal.selected), now / 1000, ask);
			notesFor = terminal.selected;
			notesAt = now;
		}
		return notes;
	}

	/** Your open orders and alerts for the selected item, and what you paid for the ones you still have. */
	private List<Own> ownPrices(Data.Snapshot live) {
		List<Own> out = new ArrayList<>();
		if (live == null || terminal.selected == null) return out;
		String name = null;
		for (Orders.Order o : FlipsideClient.orders().open) {
			if (!terminal.selected.equals(live.idByName().get(o.name))) continue;
			name = o.name;
			Own own = new Own(o.buy ? "You buy" : "You sell", o.price);
			if (!out.contains(own)) out.add(own);
		}
		double paid = FlipsideClient.orders().ledger.paid(name == null ? Flips.shownName(terminal.selected) : name);
		// a buy order that is partly claimed already has its line
		if (paid > 0 && out.stream().noneMatch(o -> Math.abs(o.price() / paid - 1) < 0.0005)) out.add(new Own("Paid", paid));
		for (Alerts.Alert a : FlipsideClient.alerts().of(terminal.selected).stream().limit(3).toList()) out.add(new Own("Alert", a.price));
		out.sort(java.util.Comparator.comparingDouble(Own::price).reversed());
		return out;
	}

	private void chart(GuiGraphicsExtractor g, List<Data.Point> points, Inflation.Check check, Forecast.Range forecast,
			Forecast.Range margin, Forecast.Style style, Market.Price price, List<Own> own, int x, int y, int w, int h) {
		box(g, x, y, w, h, CARD, LINE);
		if (points == null || points.isEmpty()) {
			text(g, terminal.selected == null ? "" : points == null ? "Loading history" : "No history for this item", x + 8, y + 8, DIM);
			return;
		}
		// the forecast gets its own part on the right, always as wide
		int ahead = forecast == null ? 0 : style == Forecast.Style.BRACKETS ? 24 * BRACKETS.length
				: style == Forecast.Style.LINES ? Math.max(50, (w - 60) * 14 / 100) : (w - 60) * 28 / 100;
		int past = w - 60 - ahead;
		Drawn known = drawnCandles;
		if (known == null || known.points() != points || known.max() != past / 6) known = drawnCandles = new Drawn(points, past / 6, Data.candles(points, past / 6, range.hole));
		List<Data.Candle> candles = known.candles();
		int split = x + 4 + past;
		double step = (double) past / candles.size();
		if (terminal.tab == Terminal.Tab.MARGIN) {
			if (price != null) marginGraph(g, candles, margin, forecast != null, style, price, x, y, w, h, step, split, ahead);
			return;
		}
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
		if (forecast != null) {
			g.fill(split, plot, split + 1, plot + priceH, 0x60A996FF);
			if (style == Forecast.Style.BRACKETS) brackets(g, forecast, split, plot, priceH, y + h - 10, low, high);
			else fan(g, forecast, price.ask(), split, ahead, plot, priceH, low, high, style == Forecast.Style.SHADED);
		}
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
		int index = (int) ((terminal.mx - x - 4) / step);
		boolean inside = terminal.my >= y && terminal.my < y + h;
		String title = "Sell offers", more = "";
		if (inside && forecast != null && terminal.mx >= split && terminal.mx < split + ahead) {
			int i = style == Forecast.Style.BRACKETS ? BRACKETS[(terminal.mx - split) / 24] : (terminal.mx - split) * Forecast.STEPS / ahead;
			title = "In " + forecast.span().ahead(i);
			more = forecast.nearLow() == null ? "80% range " + price(forecast.low()[i]) + " - " + price(forecast.high()[i])
					: "80%: " + compactPrice(forecast.low()[i]) + " - " + compactPrice(forecast.high()[i])
							+ ", 50%: " + compactPrice(forecast.nearLow()[i]) + " - " + compactPrice(forecast.nearHigh()[i]);
		} else if (inside && terminal.mx >= x + 4 && index >= 0 && index < candles.size()) {
			Data.Candle c = candles.get(index);
			String when = c.time().replace('T', ' ');
			// the prices you would place orders at, as in the plan card
			title = c.missing() ? "No prices from this time" : (when.length() >= 16 ? when.substring(5, 16) + " UTC" : when) + "  Sell offer " + price(c.close() - 0.1);
			more = c.bid() > 0 ? "Buy order " + price(c.bid() + 0.1) : "";
		} else {
			inside = false;
		}
		if (inside) g.fill(terminal.mx, plot, terminal.mx + 1, y + h - 1, 0x55FFFFFF);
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

	/** What one item earned after tax at the prices of each moment, at the same times as in the graph. */
	private void marginGraph(GuiGraphicsExtractor g, List<Data.Candle> candles, Forecast.Range margin, boolean drawn, Forecast.Style style,
			Market.Price price, int x, int y, int w, int h, double step, int split, int ahead) {
		boolean over = terminal.my >= y && terminal.my < y + h;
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
		int plot = y + 20, plotH = h - 28;
		for (int i = 0; i <= 4; i++) {
			int gy = plot + plotH * i / 4;
			g.fill(x + 1, gy, x + w - 52, gy + 1, LINE);
			textRight(g, coins(high - (high - low) * i / 4), x + w - 4, gy - 3, DIM);
		}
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
		int index = (int) ((terminal.mx - x - 4) / step);
		String title = "Margin", value = coins(now), more = known.length == 0 ? "" : "usually " + coins(usual);
		if (margin != null) {
			int last = Forecast.STEPS - 1;
			more = margin.span().label + ": " + coins(margin.low()[last]) + " to " + coins(margin.high()[last]) + " (80%)";
			String drift = margin.drifts() ? ", may drift to " + coins(margin.middle()[last]) : "";
			if (this.font.width(title + value + more + drift) + 21 <= w - 12) more += drift;
		}
		if (over && drawn && terminal.mx >= split && terminal.mx < split + ahead) {
			int i = style == Forecast.Style.BRACKETS ? BRACKETS[(terminal.mx - split) / 24] : (terminal.mx - split) * Forecast.STEPS / ahead;
			title = "Margin in " + margin.span().ahead(i);
			value = coins(margin.low()[i]) + " to " + coins(margin.high()[i]);
			more = "80% range";
		} else if (over && terminal.mx >= x + 4 && index >= 0 && index < past.length) {
			title = "Margin then";
			value = Double.isNaN(past[index]) ? "-" : coins(past[index]);
			more = known.length == 0 ? "" : "usually " + coins(usual);
		} else {
			over = false;
		}
		if (over) g.fill(terminal.mx, plot - 2, terminal.mx + 1, y + h - 1, 0x55FFFFFF);
		text(g, title, x + 6, y + 6, DIM);
		int at = x + 6 + this.font.width(title) + 5;
		text(g, value, at, y + 6, TEXT);
		at += this.font.width(value) + 10;
		text(g, fit(more, x + w - 6 - at), at, y + 6, DIM);
	}

	/**
	 * The range on one line: its ends are the 80% range, the thick part is where half of the prices end, the white mark is the price now, the gold arrow where an
	 * inflated price may drift. Pointing along the line goes through the hours.
	 */
	private void rangeBar(GuiGraphicsExtractor g, Forecast.Range f, double ask, int x, int y, int w) {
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
		boolean over = terminal.my >= y - 2 && terminal.my < y + 10 && terminal.mx >= start && terminal.mx < start + length;
		int i = over ? (terminal.mx - start) * Forecast.STEPS / length : Forecast.STEPS - 1;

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
}
