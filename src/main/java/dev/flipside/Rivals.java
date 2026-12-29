package dev.flipside;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How often the best price of an item gets beaten, so how long your order would stay the best one. Starts from the coins an item trades per hour
 * and gets better from every live price the mod downloads anyway. The numbers were measured, see "Competition" in the notes. No Minecraft code.
 */
final class Rivals {
	enum Level {
		LOW("low"), MED("med"), HIGH("high");

		final String label;

		Level(String label) {
			this.label = label;
		}
	}

	/** perHour is how often a better price than the best one shows up. */
	record Rating(double perHour) {
		Level level() {
			return perHour < 15 ? Level.LOW : perHour < 40 ? Level.MED : Level.HIGH; // chosen for good flips, which are fought over more than most items
		}

		/** Like "every 5 min". */
		String every() {
			double minutes = 60 / perHour;
			return minutes < 1.5 ? "every minute" : minutes < 50 ? "every " + Math.round(minutes) + " min" : minutes < 90 ? "every hour" : "rarely";
		}
	}

	private static final long LONGEST = 45_000; // ms between two looks. With more, several changes would count as one
	private static final double START = 0.1; // hours of watching that the guess from the coins counts as
	private static final double HALF = 1; // hours until what was seen counts half. A guess
	private static final double STEP = 0.05;

	private final Map<String, double[]> beaten = new HashMap<>(); // sell offers, buy orders
	private double watched; // hours

	/** Compares two live prices of everything. */
	synchronized void seen(Data.Snapshot before, Data.Snapshot now) {
		long gap = now.at() - before.at();
		if (gap <= 0 || gap > LONGEST) return;
		double hours = gap / 3_600_000.0, fade = Math.pow(0.5, hours / HALF);
		watched = watched * fade + hours;
		for (double[] counts : beaten.values()) {
			counts[0] *= fade;
			counts[1] *= fade;
		}
		now.books().forEach((id, book) -> {
			Data.Book old = before.books().get(id);
			if (old == null) return;
			boolean sell = better(old.asks(), book.asks(), 1), buy = better(old.bids(), book.bids(), -1);
			if (!sell && !buy) return;
			double[] counts = beaten.computeIfAbsent(id, k -> new double[2]);
			if (sell) counts[0]++;
			if (buy) counts[1]++;
		});
	}

	/** An empty side has no best price to beat. */
	private static boolean better(List<Data.Level> old, List<Data.Level> now, int sign) {
		return !old.isEmpty() && !now.isEmpty() && sign * (old.getFirst().price() - now.getFirst().price()) > STEP;
	}

	/** For one side of an item. */
	synchronized double perHour(String id, Market.Price p, boolean buy) {
		double coins = Math.log10(Math.max(1000, Math.min(p.sellsPerHour(), p.buysPerHour()) * p.ask()));
		double start = buy ? Math.exp(-3.5 + 0.83 * coins) : Math.exp(-3 + 0.8 * coins);
		double[] counts = beaten.get(id);
		return (start * START + (counts == null ? 0 : counts[buy ? 1 : 0])) / (START + watched);
	}

	/** For what a flip needs: a buy order, a sell offer or both. */
	Rating rating(String id, Market.Price p, boolean buying, boolean selling) {
		double buy = perHour(id, p, true), sell = perHour(id, p, false);
		return new Rating(buying && selling ? (buy + sell) / 2 : buying ? buy : sell);
	}
}
