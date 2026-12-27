package dev.flipside;
import com.google.gson.*;
import java.time.Instant;
import java.util.*;
public class ForecastTest {
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	static void near(double got, double want, String what) { check(Math.abs(got - want) < 1e-6 * Math.abs(want), what + ": got " + got + ", want " + want); }
	/** Swings between 100 and 101 every 2 h, so the usual move is ln(1.01). */
	static List<Data.Point> week() {
		var out = new ArrayList<Data.Point>();
		for (int i = 0; i < 81; i++) { double p = 100 + i % 2; out.add(new Data.Point(String.format("%03d", i), p, p * 0.95, p, p, 0, 0)); }
		return out;
	}
	static final long NOW = Market.EPOCH + 540 * Market.YEAR + Market.TERM_OFFSET + 86_400;
	/** Daily prices of 100, except during terms, which get the factor for that term (0 = oldest). */
	static List<Data.Point> daily(double[] factors) {
		var out = new ArrayList<Data.Point>(); long first = Market.EPOCH + (540 - factors.length) * Market.YEAR + Market.TERM_OFFSET;
		for (long t = (first / 86_400 - 6) * 86_400; t < NOW; t += 86_400) {
			long i = Math.floorDiv(t - first, Market.YEAR); double p = i >= 0 && i < factors.length ? 100 * factors[(int) i] : 100;
			out.add(new Data.Point(Instant.ofEpochSecond(t).toString(), p, p, p, p, 0, 0));
		}
		return out;
	}
	static List<Forecast.Term> terms(String... who) {
		var out = new ArrayList<Forecast.Term>();
		for (int i = 0; i < who.length; i++) out.add(new Forecast.Term(Market.EPOCH + (540 - who.length + i) * Market.YEAR + Market.TERM_OFFSET, who[i]));
		return out;
	}
	public static void main(String[] a) {
		var w = week(); double move = Math.log(1.01);
		var calm = Forecast.range(101, w, Inflation.check(101, 96, w));
		check(!calm.drifts() && calm.middle()[11] == 101, "a normal price has no direction");
		near(calm.low()[0], 101 * Math.exp(-0.72 * move), "low after 2 h");
		near(calm.high()[11], 101 * Math.exp(3.59 * move), "high after 24 h");
		for (int i = 1; i < Forecast.STEPS; i++) check(calm.high()[i] > calm.high()[i - 1] && calm.low()[i] < calm.low()[i - 1], "the range widens");
		var high = Forecast.range(130, w, Inflation.check(130, 120, w));
		double normal = Math.exp((Math.log(100) + Math.log(101)) / 2);
		check(high.drifts() && high.middle()[1] == 130, "no direction in the first 4 h");
		near(high.middle()[11], 130 * Math.pow(normal / 130, 0.30), "30% of the way back after 24 h");
		check(Forecast.range(100, w.subList(0, 40), Inflation.check(100, 95, w)) == null && Forecast.range(100, null, null) == null, "too little history");

		// the next hour, from 5 minute points that come in pairs, with one missing
		var day = new ArrayList<Data.Point>(); long t0 = 1_780_000_200L / 300 * 300;
		for (int i = 0; i < 200; i++) {
			if (i == 150) continue;
			double p = 100 + i % 2;
			day.add(new Data.Point(Instant.ofEpochSecond(t0 + i * 300 + 6).toString().replace("Z", ".43"), 500, 400, 500, 500, 0, 0));
			day.add(new Data.Point(Instant.ofEpochSecond(t0 + i * 300 + 26).toString(), p, p * 0.9, p, p, 0, 0));
		}
		var five = Forecast.fiveMinutes(day); check(five.size() == 200 && five.get(150).price() == 101 && five.get(151).price() == 101, "one point per 5 min, a missing one repeats: " + five.size());
		var soon = Forecast.hour(101, day); double small = Math.log(1.01) * Math.sqrt(142 / 144.0); // the gap costs two of the 144 moves
		near(soon.low()[11], 101 * Math.exp(-2.33 * small), "low after 1 h"); near(soon.high()[11], 101 * Math.exp(0.90 * small), "high after 1 h");
		check(!soon.drifts() && soon.span() == Forecast.Span.HOUR && Forecast.hour(101, day.subList(0, 200)) == null && Forecast.hour(101, null) == null, "no direction, and nothing from half a day");
		check(soon.span().ahead(6).equals("35 min") && soon.span().ahead(11).equals("1 h") && Forecast.Span.DAY.ahead(2).equals("6 h"), "names of the steps");
		// the margin. The gap never moves here, so the smallest move counts. 100 / 95 is normal, 100 / 80 is far too wide
		var usual = Forecast.margin(Forecast.Span.DAY, 100, 95, 0.01, w);
		check(!usual.drifts(), "a normal gap has no direction"); near(usual.middle()[11], 99.9 * 0.99 - 95.1, "margin now");
		near(usual.low()[11], (100 * Math.exp(-0.85 * 0.004) - 0.1) * 0.99 - 95.1, "margin low");
		var odd = Forecast.margin(Forecast.Span.DAY, 100, 80, 0.01, w); double off = Math.log(100 / 80.0) - Math.log(1 / 0.95);
		check(odd.drifts() && odd.middle()[11] < odd.middle()[0], "a wide gap closes"); near(odd.middle()[11], 99.9 * 0.99 - (80 * Math.exp(0.74 * off) + 0.1), "74% of the way back, by the buy orders");
		var dear = Forecast.margin(Forecast.Span.DAY, 130, 95, 0.01, w); near(dear.middle()[11], (130 * Math.exp(-0.74 * (Math.log(130 / 95.0) - Math.log(1 / 0.95))) - 0.1) * 0.99 - 95.1, "a high sell price comes down itself");
		check(Inflation.check(100, 9, w).collapsed() && !Inflation.check(100, 40, w).collapsed() && !Inflation.check(150, 95, w).collapsed(), "collapsed buy orders");
		check(Forecast.margin(Forecast.Span.HOUR, 101, 91, 0.01, day).span() == Forecast.Span.HOUR && Forecast.margin(Forecast.Span.HOUR, 101, 91, 0.01, w.subList(0, 0)) == null, "margin of the next hour");

		// Paul is 10% cheaper every time, Cole goes both ways. The terms between them are normal
		String[] who = {"Paul", "x", "Cole", "x", "Paul", "x", "Cole", "x", "Paul", "x", "Cole", "x", "Paul", "x", "Cole", "x", "Paul", "x"};
		double[] f = {.9, 1, 1.1, 1, .9, 1, .9, 1, .9, 1, 1.1, 1, .9, 1, .9, 1, .9, 1};
		var days = daily(f); var past = terms(who);
		var paul = Forecast.pattern("Paul", past, days, NOW, 105);
		check(paul != null && paul.same() == 5 && paul.terms() == 5, "Paul: " + paul);
		near(paul.usual(), -0.10, "usual change"); near(paul.now(), 0.05, "change so far");
		check(Forecast.pattern("Cole", past, days, NOW, 105) == null, "no habit, no pattern");
		check(Forecast.pattern("Foxy", past, days, NOW, 105) == null, "never seen");
		check(Forecast.pattern("Paul", terms(who).subList(5, 18), days, NOW, 105) == null, "3 terms are too few");
		check(Forecast.termStart(NOW) == NOW - 86_400, "term start");
		var leader = new Market.Candidate("Paul", 0.384, Set.of());
		var notes = Forecast.mayorNotes(new Market.Election(1, leader, "Cole", null, List.of(leader)), past, days, NOW, 105);
		check(notes.equals(List.of("If Paul wins (38% of votes): usually -10% (5 of 5 terms)")), notes.toString());
		check(Forecast.mayorNotes(new Market.Election(1, null, "Paul", null, List.of()), past, days, NOW, 105).equals(List.of("Paul: usually -10%, now +5% (5 of 5 terms)")), "sitting mayor");
		check(Forecast.mayorNotes(new Market.Election(1, null, null, null, List.of()), null, null, NOW, 105).isEmpty(), "still loading");
		var read = Market.terms(JsonParser.parseString("[{\"year\":533,\"winner\":{\"name\":\"Aatrox\"}},{\"year\":534,\"winner\":null}]").getAsJsonArray());
		check(read.size() == 1 && read.get(0).start() == Instant.parse("2026-12-26T19:15:00Z").getEpochSecond(), "terms");

		var seen = EnumSet.noneOf(Forecast.Style.class); var style = Forecast.Style.BAR;
		do { check(seen.add(style), "a style comes up twice"); check(Forecast.Style.of(style.label.toLowerCase()) == style, "saved and read back"); style = style.next(); } while (style != Forecast.Style.BAR);
		check(seen.size() == 4, "the button reaches every style");
		check(Forecast.Style.of(" Lines ") == Forecast.Style.LINES && Forecast.Style.of("pie") == Forecast.Style.BAR && Forecast.Style.of(null) == Forecast.Style.BAR, "typed by hand or missing");
		System.out.println("all forecast tests passed");
	}
}
