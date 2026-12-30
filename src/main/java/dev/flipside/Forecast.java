package dev.flipside;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleUnaryOperator;
import java.util.function.UnaryOperator;
import java.util.stream.DoubleStream;

/**
 * An honest price range for the next 24 hours, and how an item usually moves under a mayor. No Minecraft code.
 * The numbers were fitted and tested on SkyCofl history, see "Price forecast" in CLAUDE.md before changing them.
 */
final class Forecast {
	static final int STEPS = 12;

	/** How far ahead a range looks. Both have 12 steps. */
	enum Span {
		HOUR("1 h", "+1H", 5), DAY("24 h", "+24H", 120);

		final String label, button;
		final int minutes; // of one step

		Span(String label, String button, int minutes) {
			this.label = label;
			this.button = button;
			this.minutes = minutes;
		}

		/** Like "35 min" or "6 h", for a step counted from 0. */
		String ahead(int step) {
			int m = (step + 1) * minutes;
			return m < 60 ? m + " min" : m / 60 + " h";
		}
	}

	/**
	 * How far one end of a range is from the price now, in logs: step[k] times the item's own movement to these powers, plus
	 * more room (start at the first step, start + grow at the last) for how far the price is from its normal.
	 */
	private record Edge(double[] step, double[] power, double[] start, double[] grow) {
		/** sizes are the logs of the item's movement at step k. */
		double at(int k, double[] sizes, double[] moved) {
			double power = 0, room = 0;
			for (int i = 0; i < this.power.length; i++) power += this.power[i] * sizes[i];
			for (int i = 0; i < start.length; i++) room += (start[i] + grow[i] * k / (STEPS - 1)) * moved[i];
			return Math.max(0, step[k] * Math.exp(power) + room);
		}
	}

	// The four ends of each range: up and down for 80% of the prices, and for half of them. An hour has no band for the half,
	// most prices hardly move in it. Fitted on 62 items and four times of the year, tested on 45 others at other times
	// moved: above its last day, above its last days while the buy orders didn't follow, below its last day
	private static final Edge PRICE_UP = new Edge(new double[] {0.0336, 0.0991, 0.179, 0.277, 0.339, 0.425, 0.506, 0.57, 0.632, 0.711, 0.77, 0.829},
			new double[] {0.245, 0.218, -0.381, 0.633}, new double[] {0.083, -0.0603, 0.858}, new double[] {-0.0302, -0.247, -0.498});
	private static final Edge PRICE_DOWN = new Edge(new double[] {0.181, 0.302, 0.414, 0.472, 0.547, 0.646, 0.694, 0.731, 0.817, 0.861, 0.881, 0.959},
			new double[] {0.187, 0.333, 0.437, -0.0555}, new double[] {0.406, 0.217}, new double[] {-0.0736, -0.00946});
	private static final Edge PRICE_UP_HALF = new Edge(new double[] {0, 0, 0.000526, 0.00808, 0.0204, 0.0362, 0.0557, 0.0776, 0.0982, 0.118, 0.139, 0.162},
			new double[] {0.376, 0.261, -0.662, 0.564}, new double[] {0.00499, 0.0317, 0.42}, new double[] {-0.0286, -0.185, 0.0816});
	private static final Edge PRICE_DOWN_HALF = new Edge(new double[] {0.00459, 0.0885, 0.2, 0.273, 0.329, 0.383, 0.424, 0.472, 0.533, 0.561, 0.575, 0.643},
			new double[] {0.299, 0.414, 0.456, -0.195}, new double[] {0.192, 0.123}, new double[] {0.0261, 0.154});
	// moved: above its normal, below it
	private static final Edge GAP_UP = new Edge(new double[] {0.168, 0.338, 0.412, 0.513, 0.572, 0.641, 0.75, 0.831, 0.85, 0.972, 1.02, 0.975},
			new double[] {0.375, 0.375}, new double[] {-0.073, 0.626}, new double[] {-0.283, 0.548});
	private static final Edge GAP_DOWN = new Edge(new double[] {0.263, 0.405, 0.53, 0.596, 0.639, 0.745, 0.789, 0.817, 0.903, 0.948, 0.94, 1.02},
			new double[] {0.375, 0.375}, new double[] {0.83}, new double[] {0.0447});
	private static final Edge GAP_UP_HALF = new Edge(new double[] {0.009, 0.0447, 0.0814, 0.111, 0.147, 0.165, 0.187, 0.194, 0.211, 0.238, 0.242, 0.245},
			new double[] {0.375, 0.375}, new double[] {-0.0199, 0.125}, new double[] {-0.525, 0.472});
	private static final Edge GAP_DOWN_HALF = new Edge(new double[] {0.0232, 0.11, 0.188, 0.235, 0.263, 0.313, 0.334, 0.354, 0.387, 0.405, 0.413, 0.443},
			new double[] {0.375, 0.375}, new double[] {0.711}, new double[] {0.141});
	// moved: below its last hour
	private static final Edge HOUR_UP = new Edge(new double[] {0.00263, 0.0279, 0.0865, 0.164, 0.382, 0.522, 0.612, 0.772, 0.894, 0.963, 1.04, 1.15},
			new double[] {0.5, 0.5}, new double[] {0.986}, new double[] {-0.0517});
	private static final Edge HOUR_DOWN = new Edge(new double[] {0.00263, 0.0279, 0.0865, 0.164, 0.382, 0.522, 0.612, 0.772, 0.894, 0.963, 1.04, 1.15},
			new double[] {0.5, 0.5}, new double[] {}, new double[] {});
	private static final Edge HOUR_GAP_UP = new Edge(new double[] {0.027, 0.305, 0.54, 0.708, 0.891, 1.08, 1.2, 1.45, 1.64, 1.73, 1.9, 2.01},
			new double[] {0.5, 0.5}, new double[] {0.871}, new double[] {-0.237});
	private static final Edge HOUR_GAP_DOWN = new Edge(new double[] {0.027, 0.305, 0.54, 0.708, 0.891, 1.08, 1.2, 1.45, 1.64, 1.73, 1.9, 2.01},
			new double[] {0.5, 0.5}, new double[] {}, new double[] {});
	private static final int WINDOW = 40, LONG_WINDOW = 80, HOUR_WINDOW = 144;
	private static final double LEAST = 0.002, HOUR_LEAST = 0.0002, LEAST_GAP = 0.001;
	private static final long HALF_DAY = 43_200;

	/**
	 * Prices at every step from now. drifts is false when the middle is simply the current price.
	 * Half of the prices end between nearLow and nearHigh. Those are null where that isn't known or next to nothing.
	 */
	record Range(Span span, double[] low, double[] middle, double[] high, boolean drifts, double[] nearLow, double[] nearHigh) {}

	/** How the terminal draws the range. BAR sits above the graph, the others are drawn inside it. */
	enum Style {
		BAR("Bar"), BRACKETS("Brackets"), LINES("Lines"), SHADED("Shaded");

		final String label;

		Style(String label) {
			this.label = label;
		}

		Style next() {
			return values()[(ordinal() + 1) % values().length];
		}

		/** From the config. Anything unknown gives the brackets, the default. */
		static Style of(String name) {
			for (Style s : values()) if (name != null && s.label.equalsIgnoreCase(name.trim())) return s;
			return BRACKETS;
		}
	}

	record Term(long start, String mayor) {}

	/** usual and now are changes against the days before the term. same of terms moved the usual way. */
	record Pattern(String mayor, double usual, int same, int terms, double now) {}

	/** The next 24 hours. week is the 1W history. Returns null if there is too little of it. */
	static Range range(double ask, double bid, List<Data.Point> week) {
		double[] asks = values(week, LONG_WINDOW, WINDOW, ask, bid, false), gaps = values(week, LONG_WINDOW, WINDOW, ask, bid, true);
		if (asks == null) return null;
		double day = above(asks, STEPS), rise = Math.max(0, day), spike = Math.max(0, Math.min(above(asks, WINDOW), above(gaps, WINDOW)));
		double[] back = new double[STEPS];
		for (int k = 0; k < STEPS; k++) back[k] = 0.10 * Math.min(1, (k + 1) / 8.0) * rise + 0.31 * (k + 1) / STEPS * spike;
		return build(Span.DAY, new Edge[] {PRICE_UP, PRICE_DOWN, PRICE_UP_HALF, PRICE_DOWN_HALF}, daySizes(asks, gaps),
				new double[] {rise, spike, Math.max(0, -day)}, back, Double.MAX_VALUE, v -> ask * Math.exp(v));
	}

	/** The next hour. day is the 1D history. Returns null if there is too little of it. */
	static Range hour(double ask, double bid, List<Data.Point> day) {
		double[] asks = values(fiveMinutes(day), HOUR_WINDOW, HOUR_WINDOW, ask, bid, false);
		return asks == null ? null : build(Span.HOUR, new Edge[] {HOUR_UP, HOUR_DOWN}, hourSizes(asks),
				new double[] {Math.max(0, -above(asks, STEPS))}, null, Double.MAX_VALUE, v -> ask * Math.exp(v));
	}

	/**
	 * The profit per item if you bought and sold at the prices of that moment. history is the 1D history for the
	 * next hour and the 1W history for 24 h. Returns null if there is too little of it.
	 */
	static Range margin(Span span, double ask, double bid, double tax, List<Data.Point> history) {
		if (ask <= 0 || bid <= 0 || history == null) return null;
		boolean hour = span == Span.HOUR;
		List<Data.Point> past = history.stream().filter(p -> p.bid() > 0).toList();
		double[] gaps = values(hour ? fiveMinutes(past) : past, hour ? HOUR_WINDOW : LONG_WINDOW, hour ? HOUR_WINDOW : WINDOW, ask, bid, true);
		if (gaps == null) return null;
		// the side that is further from normal is the one that moves
		double normalAsk = Flips.median(past.stream().mapToDouble(Data.Point::price).toArray()), normalBid = Flips.median(past.stream().mapToDouble(Data.Point::bid).toArray());
		boolean bidMoves = Math.abs(Math.log(bid / normalBid)) > Math.abs(Math.log(ask / normalAsk));
		DoubleUnaryOperator profit = v -> bidMoves ? Flips.profit(ask, bid * Math.exp(-v), tax) : Flips.profit(ask * Math.exp(v), bid, tax);
		double now = gaps[gaps.length - 1], least = Math.max(0, now); // sell offers don't stay below the buy orders
		if (hour) return build(span, new Edge[] {HOUR_GAP_UP, HOUR_GAP_DOWN}, hourSizes(gaps), new double[] {Math.max(0, -above(gaps, STEPS))}, null, least, profit);
		// normal is halfway between the middle of the last day and the average of the week
		double normal = (now - above(gaps, STEPS) + Arrays.stream(gaps, 0, gaps.length - 1).average().orElse(now)) / 2;
		double wide = Math.max(0, now - normal);
		double[] back = new double[STEPS];
		for (int k = 0; k < STEPS; k++) back[k] = 0.60 * Math.min(1, (k + 1) / 9.0) * wide;
		return build(span, new Edge[] {GAP_UP, GAP_DOWN, GAP_UP_HALF, GAP_DOWN_HALF}, daySizes(gaps, gaps), wide > 0 || now == normal ? new double[] {wide, 0} : new double[] {0, normal - now}, back, least, profit);
	}

	/**
	 * edges are up, down and, if known, the same for half of the prices. sizes has the movement for each step. The lower ends don't
	 * use the last of moved, how far the price is below normal. back is how far the price usually falls back, or null.
	 */
	private static Range build(Span span, Edge[] edges, double[][] sizes, double[] moved, double[] back, double lowest, DoubleUnaryOperator value) {
		double[][] ends = new double[edges.length][STEPS];
		for (int e = 0; e < edges.length; e++) {
			for (int k = 0; k < STEPS; k++) {
				double far = edges[e].at(k, sizes[k], moved);
				ends[e][k] = e % 2 == 0 ? far : -Math.min(far, lowest);
			}
		}
		if (edges.length == 4) {
			for (int k = 0; k < STEPS; k++) {
				ends[2][k] = Math.min(ends[2][k], ends[0][k]);
				ends[3][k] = Math.max(ends[3][k], ends[1][k]);
			}
		}
		// a small pull back isn't worth a direction
		int last = STEPS - 1;
		boolean drifts = back != null && back[last] > (ends[0][last] - ends[1][last]) * 0.1;
		double[] middle = new double[STEPS];
		if (drifts) for (int k = 0; k < STEPS; k++) middle[k] = Math.max(-back[k], ends[3][k]);
		UnaryOperator<double[]> prices = v -> Arrays.stream(v).map(value).toArray();
		return new Range(span, prices.apply(ends[1]), prices.apply(middle), prices.apply(ends[0]), drifts,
				edges.length < 4 ? null : prices.apply(ends[3]), edges.length < 4 ? null : prices.apply(ends[2]));
	}

	/** Logs of the last prices, or of sell offer / buy order, at most window of them and then the one now. Null if there are fewer than fewest. */
	private static double[] values(List<Data.Point> points, int window, int fewest, double ask, double bid, boolean gap) {
		if (points == null || ask <= 0 || bid <= 0) return null;
		List<Data.Point> past = points.stream().filter(p -> p.bid() > 0).toList();
		if (past.size() < fewest) return null;
		past = past.subList(Math.max(0, past.size() - window), past.size());
		return DoubleStream.concat(past.stream().mapToDouble(p -> Math.log(gap ? p.price() / p.bid() : p.price())), DoubleStream.of(Math.log(gap ? ask / bid : ask))).toArray();
	}

	/** How far the last value is above the middle of the steps before it. */
	private static double above(double[] values, int steps) {
		int now = values.length - 1;
		return values[now] - Flips.median(Arrays.copyOfRange(values, now - steps, now));
	}

	/** The usual step of the last 12. */
	private static double lately(double[] values) {
		double squares = 0;
		for (int i = values.length - STEPS; i < values.length; i++) squares += (values[i] - values[i - 1]) * (values[i] - values[i - 1]);
		return Math.sqrt(squares / STEPS);
	}

	/** Logs of the usual step of the last day, the usual distance from the middle, the gap now and the usual gap. The same for every step. */
	private static double[][] daySizes(double[] values, double[] gaps) {
		double[] recent = Arrays.copyOfRange(values, values.length - WINDOW - 1, values.length), gap = Arrays.copyOfRange(gaps, gaps.length - WINDOW - 1, gaps.length);
		double middle = Flips.median(recent), away = Arrays.stream(recent).map(v -> Math.abs(v - middle)).average().orElse(0);
		double[] sizes = {Math.log(Math.max(LEAST, lately(values))), Math.log(Math.max(LEAST, away)),
				Math.log(Math.max(LEAST_GAP, gap[WINDOW])), Math.log(Math.max(LEAST_GAP, Flips.median(gap)))};
		double[][] out = new double[STEPS][];
		Arrays.fill(out, sizes);
		return out;
	}

	/** Logs of how far the item moved within 1 to 12 steps in 80% of the last 12 hours, and of the usual step of the last one. */
	private static double[][] hourSizes(double[] values) {
		double lately = Math.log(Math.max(HOUR_LEAST, lately(values)));
		double[][] out = new double[STEPS][];
		for (int k = 1; k <= STEPS; k++) {
			double[] moves = new double[values.length - k];
			for (int i = 0; i < moves.length; i++) moves[i] = Math.abs(values[i + k] - values[i]);
			Arrays.sort(moves);
			double at = 0.8 * (moves.length - 1);
			int below = (int) at;
			double far = moves[below] + (at - below) * (moves[Math.min(below + 1, moves.length - 1)] - moves[below]);
			out[k - 1] = new double[] {Math.log(Math.max(HOUR_LEAST, far)), lately};
		}
		return out;
	}

	/** The last point of every 5 minutes. The history has uneven gaps, and a missing one repeats the point before. */
	static List<Data.Point> fiveMinutes(List<Data.Point> points) {
		List<Data.Point> out = new ArrayList<>();
		long last = 0;
		for (Data.Point p : points == null ? List.<Data.Point>of() : points) {
			long slot = Math.floorDiv(seconds(p.time()), 300);
			if (!out.isEmpty() && slot == last) out.removeLast();
			else for (long i = last + 1; !out.isEmpty() && i < Math.min(slot, last + HOUR_WINDOW); i++) out.add(out.getLast());
			out.add(p);
			last = slot;
		}
		return out;
	}

	/**
	 * How the item moved in this mayor's past terms, or null unless there is a clear pattern.
	 * daily is two years of daily prices, now is in unix seconds.
	 */
	static Pattern pattern(String mayor, List<Term> terms, List<Data.Point> daily, long now, double ask) {
		if (mayor == null || terms == null || daily == null || daily.isEmpty()) return null;
		long[] times = daily.stream().mapToLong(p -> seconds(p.time())).toArray();
		List<Double> all = new ArrayList<>(), his = new ArrayList<>();
		for (Term t : terms) {
			if (t.start() + Market.YEAR > now) continue;
			double before = middle(daily, times, t.start() - 3 * 86_400 - HALF_DAY, t.start() - HALF_DAY, 2);
			double during = middle(daily, times, t.start(), t.start() + Market.YEAR - HALF_DAY, 3);
			if (Double.isNaN(before) || Double.isNaN(during)) continue;
			double change = Math.log(during / before);
			all.add(change);
			if (t.mayor().equals(mayor)) his.add(change);
		}
		int n = his.size();
		if (n < 4) return null;
		double mean = his.stream().mapToDouble(v -> v).average().orElse(0);
		double spread = Math.max(0.005, Math.max(deviation(his, n - 1), 0.5 * deviation(all, all.size())));
		if (Math.abs(mean) / (spread / Math.sqrt(n)) < 3) return null;
		double usual = Flips.median(his.stream().mapToDouble(v -> v).toArray());
		int same = (int) his.stream().filter(v -> v * usual > 0).count();
		if (same * 3 < n * 2) return null; // a few big moves are not a habit

		long start = termStart(now);
		double before = middle(daily, times, start - 3 * 86_400 - HALF_DAY, start - HALF_DAY, 2);
		return new Pattern(mayor, Math.exp(usual) - 1, same, n, ask / before - 1);
	}

	/** When the current mayor took office. */
	static long termStart(long now) {
		long first = Market.EPOCH + Market.TERM_OFFSET;
		return first + Math.floorDiv(now - first, Market.YEAR) * Market.YEAR;
	}

	/** Lines for under the price. Only patterns that are clear are mentioned. */
	static List<String> mayorNotes(Market.Election e, List<Term> terms, List<Data.Point> daily, long now, double ask) {
		List<String> out = new ArrayList<>();
		Pattern sitting = pattern(e.mayor(), terms, daily, now, ask);
		if (sitting != null) {
			String current = Double.isNaN(sitting.now()) ? "" : ", now " + percent(sitting.now());
			out.add(String.format(Locale.US, "%s: usually %s%s (%d of %d terms)", sitting.mayor(), percent(sitting.usual()), current, sitting.same(), sitting.terms()));
		}
		Market.Candidate leader = e.leader();
		Pattern next = leader == null ? null : pattern(leader.name(), terms, daily, now, ask);
		if (next != null) {
			out.add(String.format(Locale.US, "If %s wins (%d%% of votes): usually %s (%d of %d terms)",
					next.mayor(), Math.round(leader.share() * 100), percent(next.usual()), next.same(), next.terms()));
		}
		return out;
	}

	private static String percent(double v) {
		return String.format(Locale.US, "%+d%%", Math.round(v * 100));
	}

	private static double middle(List<Data.Point> daily, long[] times, long from, long to, int fewest) {
		double[] found = java.util.stream.IntStream.range(0, times.length).filter(i -> times[i] >= from && times[i] < to)
				.mapToDouble(i -> daily.get(i).price()).toArray();
		return found.length < fewest ? Double.NaN : Flips.median(found);
	}

	private static double deviation(List<Double> values, int divisor) {
		double mean = values.stream().mapToDouble(v -> v).average().orElse(0);
		return Math.sqrt(values.stream().mapToDouble(v -> (v - mean) * (v - mean)).sum() / divisor);
	}

	static long seconds(String time) {
		return LocalDateTime.parse(time.substring(0, 19)).toEpochSecond(ZoneOffset.UTC);
	}
}
