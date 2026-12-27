package dev.flipside;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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

	// 80% of prices ended between these, 2 h to 24 h ahead, in units of the item's usual 2 h move
	private static final double[] LOW = {-0.72, -1.13, -1.44, -1.71, -1.93, -2.16, -2.34, -2.52, -2.67, -2.81, -2.96, -3.12};
	private static final double[] HIGH = {0.64, 1.18, 1.64, 2.03, 2.33, 2.60, 2.84, 2.96, 3.16, 3.31, 3.45, 3.59};
	// how much of the way back to normal an inflated price has gone. Other prices showed no usable direction
	private static final double[] BACK = {0, 0, 0.08, 0.12, 0.14, 0.16, 0.20, 0.22, 0.24, 0.28, 0.30, 0.30};
	// the same for 5 to 60 minutes ahead, in units of the usual 5 min move
	private static final double[] HOUR_LOW = {-0.10, -0.10, -0.10, -0.14, -0.54, -0.81, -1.09, -1.33, -1.58, -1.83, -2.04, -2.33};
	private static final double[] HOUR_HIGH = {0.10, 0.10, 0.10, 0.10, 0.10, 0.10, 0.10, 0.16, 0.31, 0.58, 0.80, 0.90};
	// and for ln(sell offer / buy order), the gap your profit comes from
	private static final double[] HOUR_GAP_LOW = {-0.10, -0.10, -0.51, -0.93, -1.21, -1.52, -1.68, -1.92, -2.26, -2.44, -2.72, -2.84};
	private static final double[] HOUR_GAP_HIGH = {0.10, 0.10, 0.10, 0.10, 0.10, 0.26, 0.47, 0.65, 0.91, 1.16, 1.27, 1.36};
	// the gap 2 to 24 h ahead, in units of its usual 24 h move
	private static final double[] GAP_LOW = {-0.28, -0.39, -0.56, -0.61, -0.63, -0.68, -0.76, -0.75, -0.79, -0.85, -0.86, -0.85};
	private static final double[] GAP_HIGH = {0.25, 0.42, 0.58, 0.75, 0.89, 1.10, 1.16, 1.38, 1.43, 1.44, 1.49, 1.55};
	// a gap further from normal than its usual 24 h move goes part of the way back, but less surely
	private static final double[] ODD_LOW = {-0.69, -0.73, -0.91, -0.87, -1.07, -0.95, -1.11, -1.12, -1.08, -1.06, -0.95, -0.95};
	private static final double[] ODD_HIGH = {0.78, 0.94, 1.07, 1.30, 1.73, 1.94, 2.40, 2.26, 2.98, 3.39, 4.39, 4.75};
	private static final double[] ODD_BACK = {0.31, 0.28, 0.32, 0.44, 0.38, 0.48, 0.52, 0.51, 0.54, 0.59, 0.65, 0.74};
	private static final int WINDOW = 40, HOUR_WINDOW = 144;
	private static final double LEAST = 0.002, HOUR_LEAST = 0.0005;
	private static final long HALF_DAY = 43_200;

	/** Prices at every step from now. drifts is false when the middle is simply the current price. */
	record Range(Span span, double[] low, double[] middle, double[] high, boolean drifts) {}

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

		/** From the config. Anything unknown gives the bar. */
		static Style of(String name) {
			for (Style s : values()) if (name != null && s.label.equalsIgnoreCase(name.trim())) return s;
			return BAR;
		}
	}

	record Term(long start, String mayor) {}

	/** usual and now are changes against the days before the term. same of terms moved the usual way. */
	record Pattern(String mayor, double usual, int same, int terms, double now) {}

	/** week is the 1W history. Returns null if there is too little of it. */
	static Range range(double ask, List<Data.Point> week, Inflation.Check check) {
		if (week == null || check == null || ask <= 0 || week.size() <= WINDOW) return null;
		double[] logs = week.subList(week.size() - WINDOW - 1, week.size()).stream().mapToDouble(p -> Math.log(p.price())).toArray();
		double squares = 0;
		for (int i = 1; i < logs.length; i++) squares += (logs[i] - logs[i - 1]) * (logs[i] - logs[i - 1]);
		double move = Math.max(0.002, Math.sqrt(squares / WINDOW));
		double above = Math.log(ask) - Flips.median(java.util.Arrays.copyOfRange(logs, 1, logs.length));
		boolean drifts = check.level() == Inflation.Level.INFLATED && above > 0;

		double[] low = new double[STEPS], middle = new double[STEPS], high = new double[STEPS];
		for (int i = 0; i < STEPS; i++) {
			double back = drifts ? -BACK[i] * above : 0;
			middle[i] = ask * Math.exp(back);
			low[i] = ask * Math.exp(back + LOW[i] * move);
			high[i] = ask * Math.exp(back + HIGH[i] * move);
		}
		return new Range(Span.DAY, low, middle, high, drifts);
	}

	/** The next hour. day is the 1D history. Returns null if there is too little of it. */
	static Range hour(double ask, List<Data.Point> day) {
		double[] logs = last(fiveMinutes(day), HOUR_WINDOW, p -> Math.log(p.price()));
		return ask <= 0 || logs == null ? null : around(Span.HOUR, HOUR_LOW, HOUR_HIGH, null, 0, move(logs, 1, HOUR_LEAST), v -> ask * Math.exp(v));
	}

	/**
	 * The profit per item if you bought and sold at the prices of that moment. history is the 1D history for the
	 * next hour and the 1W history for 24 h. Returns null if there is too little of it.
	 */
	static Range margin(Span span, double ask, double bid, double tax, List<Data.Point> history) {
		if (ask <= 0 || bid <= 0 || history == null) return null;
		boolean hour = span == Span.HOUR;
		List<Data.Point> past = history.stream().filter(p -> p.bid() > 0).toList();
		double[] gaps = last(hour ? fiveMinutes(past) : past, hour ? HOUR_WINDOW : WINDOW, p -> Math.log(p.price() / p.bid()));
		if (gaps == null) return null;
		// the side that is further from normal is the one that moves
		double normalAsk = Flips.median(past.stream().mapToDouble(Data.Point::price).toArray()), normalBid = Flips.median(past.stream().mapToDouble(Data.Point::bid).toArray());
		boolean bidMoves = Math.abs(Math.log(bid / normalBid)) > Math.abs(Math.log(ask / normalAsk));
		java.util.function.DoubleUnaryOperator profit = v -> bidMoves ? Flips.profit(ask, bid * Math.exp(-v), tax) : Flips.profit(ask * Math.exp(v), bid, tax);
		if (hour) return around(span, HOUR_GAP_LOW, HOUR_GAP_HIGH, null, 0, move(gaps, 1, HOUR_LEAST), profit);
		double move = move(gaps, STEPS, 2 * LEAST), off = Math.log(ask / bid) - Flips.median(java.util.Arrays.copyOfRange(gaps, 1, gaps.length));
		return Math.abs(off) > move ? around(span, ODD_LOW, ODD_HIGH, ODD_BACK, off, move, profit) : around(span, GAP_LOW, GAP_HIGH, null, 0, move, profit);
	}

	/** off is how far the value is from normal, back how much of that is gone at each step, or null. */
	private static Range around(Span span, double[] low, double[] high, double[] back, double off, double move, java.util.function.DoubleUnaryOperator value) {
		double[] from = new double[STEPS], middle = new double[STEPS], to = new double[STEPS];
		for (int i = 0; i < STEPS; i++) {
			double drift = back == null ? 0 : -back[i] * off;
			from[i] = value.applyAsDouble(drift + low[i] * move);
			middle[i] = value.applyAsDouble(drift);
			to[i] = value.applyAsDouble(drift + high[i] * move);
		}
		return new Range(span, from, middle, to, back != null);
	}

	/** The last window + 1 values, or null if there are fewer. */
	private static double[] last(List<Data.Point> points, int window, java.util.function.ToDoubleFunction<Data.Point> value) {
		return points.size() <= window ? null : points.subList(points.size() - window - 1, points.size()).stream().mapToDouble(value).toArray();
	}

	/** The usual size of a move over that many steps, but at least least. */
	private static double move(double[] values, int steps, double least) {
		double squares = 0;
		for (int i = steps; i < values.length; i++) squares += (values[i] - values[i - steps]) * (values[i] - values[i - steps]);
		return Math.max(least, Math.sqrt(squares / (values.length - steps)));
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

	private static long seconds(String time) {
		return LocalDateTime.parse(time.substring(0, 19)).toEpochSecond(ZoneOffset.UTC);
	}
}
