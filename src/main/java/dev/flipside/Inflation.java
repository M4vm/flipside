package dev.flipside;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Marks prices that are far from normal and tend to snap back. It can't tell why a price moved. No Minecraft code.
 * The limits were tested on SkyCofl history, see "Inflated price check" in CLAUDE.md before changing them.
 */
final class Inflation {
	enum Level { NORMAL, WIDE_GAP, INFLATED }

	/** Ratios are current / normal. Gaps are (ask - bid) / ask. trading is the change in weekly sales, 0 if unknown. */
	record Check(Level level, double normal, double cutoff, double askRatio, double bidRatio,
			double gap, double normalGap, double trading) {
		/** True if there are next to no buy orders left, like 0.2 coins for an item worth 57k. The next player will bid far more. */
		boolean collapsed() {
			return bidRatio < 0.1;
		}
	}

	private static final int WINDOW = 40, FEWEST = 24; // points of 2 h
	private static final double ABOVE = 1.15, SPREADS = 3, EXTRA_GAP = 0.15;

	/** week is the 1W history. Returns null if there is too little of it to judge. */
	static Check check(double ask, double bid, List<Data.Point> week) {
		if (week == null || ask <= 0 || bid <= 0) return null;
		List<Data.Point> past = week.stream().filter(p -> p.bid() > 0).toList();
		if (past.size() < FEWEST) return null;
		past = past.subList(Math.max(0, past.size() - WINDOW), past.size());

		double normal = Flips.median(past.stream().mapToDouble(Data.Point::price).toArray());
		double mad = Flips.median(past.stream().mapToDouble(p -> Math.abs(p.price() - normal)).toArray());
		double cutoff = Math.max(ABOVE * normal, normal + SPREADS * Math.max(1.4826 * mad, 0.01 * normal));
		double normalBid = Flips.median(past.stream().mapToDouble(Data.Point::bid).toArray());
		double normalGap = Flips.median(past.stream().mapToDouble(p -> 1 - p.bid() / p.price()).toArray());
		double gap = 1 - bid / ask;
		double before = past.getFirst().traded(), now = past.getLast().traded();

		Level level = ask > cutoff ? Level.INFLATED : gap > normalGap + EXTRA_GAP ? Level.WIDE_GAP : Level.NORMAL;
		return new Check(level, normal, cutoff, ask / normal, bid / normalBid, gap, normalGap,
				before > 0 && now > 0 ? now / before : 0);
	}

	/** Why it was marked, most important first. month, book and event may be null. */
	static List<String> reasons(Check c, double ask, List<Data.Point> month, Data.Book book, double buysPerHour, String event) {
		List<String> out = new ArrayList<>();
		if (c.level() == Level.NORMAL) return out;
		if (c.level() == Level.INFLATED) {
			out.add(percent(c.askRatio() - 1) + " above its normal " + String.format(Locale.US, "%,.1f", c.normal()));
			if (month != null && month.size() >= 14) {
				double usual = ask / Flips.median(month.stream().mapToDouble(Data.Point::price).toArray()) - 1;
				out.add(usual >= 0.10 ? percent(usual) + " above its 30-day normal" : "Not unusual for the last 30 days");
			}
			out.add(c.bidRatio() >= 1.10 ? "Buy orders rose too, " + percent(c.bidRatio() - 1) : "Buy orders did not follow");
			if (c.trading() > 0 && c.trading() < 1.1) out.add("Trading has not picked up");
		}
		if (c.gap() > c.normalGap() + EXTRA_GAP) {
			out.add("Buy/sell gap " + percent(c.gap()) + ", normally " + percent(c.normalGap()));
			if (c.bidRatio() < 0.9) out.add("Buy orders are " + percent(1 - c.bidRatio()) + " below normal");
		}
		double hours = hoursOnOffer(ask, book, buysPerHour);
		if (hours >= 0 && hours < 1) out.add("Few sell offers near this price");
		if (event != null) out.add(event + " is on and may be the cause");
		return out;
	}

	/** Hours of buying covered by offers within 2% of the best, or -1 if the known offers don't reach that far. */
	private static double hoursOnOffer(double ask, Data.Book book, double buysPerHour) {
		if (book == null || buysPerHour <= 0) return -1;
		double amount = 0;
		for (Data.Level l : book.asks()) {
			if (l.price() > ask * 1.02) return amount / buysPerHour;
			amount += l.amount();
		}
		return -1;
	}

	private static String percent(double v) {
		return Math.round(v * 100) + "%";
	}
}
