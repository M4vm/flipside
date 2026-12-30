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
		var w = week(); double move = Math.log(1.01), gap = -Math.log(0.95);
		// sizes for a normal price: every step is ln(1.01), the prices are half of it from the middle, and the gap never moves
		double middle = Math.log(100) + move / 2;
		var calm = Forecast.range(100.5, 100.5 * 0.95, w); double now = Math.log(100.5) - middle, step = Math.sqrt((11 * move * move + Math.pow(Math.log(101 / 100.5), 2)) / 12); if (w.getLast().price() == 100) step = Math.sqrt((11 * move * move + Math.pow(Math.log(100.5 / 100), 2)) / 12);
		check(!calm.drifts() && calm.middle()[11] == 100.5 && Math.abs(now) < 1e-4, "a normal price has no direction");
		double up = Math.log(calm.high()[11] / 100.5), down = Math.log(100.5 / calm.low()[11]), away = move / 2 * 40 / 41;
		check(Math.abs(up / (0.829 * Math.pow(step, 0.245) * Math.pow(away, 0.218) * Math.pow(gap, -0.381 + 0.633)) - 1) < 0.01, "high after 24 h: " + up);
		check(Math.abs(down / (0.959 * Math.pow(step, 0.187) * Math.pow(away, 0.333) * Math.pow(gap, 0.437 - 0.0555)) - 1) < 0.01, "low after 24 h: " + down);
		for (int i = 0; i < Forecast.STEPS; i++) check(calm.low()[i] <= calm.nearLow()[i] && calm.nearLow()[i] <= 100.5 && calm.nearHigh()[i] >= 100.5 && calm.nearHigh()[i] <= calm.high()[i], "half of the prices are inside the 80%");
		// one old spike hardly widens the range, one in the last day does
		var old = new ArrayList<>(w); old.set(55, new Data.Point("055", 150, 142, 150, 150, 0, 0)); var fresh = new ArrayList<>(w); fresh.set(75, new Data.Point("075", 150, 142, 150, 150, 0, 0));
		double before = calm.high()[11] - 100.5, withOld = Forecast.range(100.5, 95.475, old).high()[11] - 100.5, withFresh = Forecast.range(100.5, 95.475, fresh).high()[11] - 100.5;
		check(withOld < 1.4 * before && withFresh > 1.7 * before, "old and fresh spikes: " + before + " " + withOld + " " + withFresh);
		// a spike the buy orders didn't follow leans down and falls back a bit, a dip leaves room above
		var spike = Forecast.range(140, 94, w); check(spike.drifts() && spike.middle()[11] < 135 && spike.middle()[11] > spike.low()[11] && Math.log(140 / spike.low()[11]) > 1.5 * Math.log(spike.high()[11] / 140), "a spike: " + spike.middle()[11]);
		near(spike.middle()[11], 140 * Math.exp(-0.41 * (Math.log(140) - middle)), "41% of the way back, 10% and 31%");
		var dip = Forecast.range(85, 85 * 0.95, w); check(!dip.drifts() && Math.log(dip.high()[11] / 85) > 1.5 * Math.log(85 / dip.low()[11]), "a dip has more room above, but no direction");
		check(Forecast.range(100, 95, w.subList(0, 39)) == null && Forecast.range(100, 95, null) == null && Forecast.range(100, 0, w) == null, "too little history");

		// the next hour, from 5 minute points that come in pairs, with one missing
		var day = new ArrayList<Data.Point>(); long t0 = 1_780_000_200L / 300 * 300;
		for (int i = 0; i < 200; i++) {
			if (i == 150) continue;
			double p = 100 + i % 2;
			day.add(new Data.Point(Instant.ofEpochSecond(t0 + i * 300 + 6).toString().replace("Z", ".43"), 500, 400, 500, 500, 0, 0));
			day.add(new Data.Point(Instant.ofEpochSecond(t0 + i * 300 + 26).toString(), p, p * 0.9, p, p, 0, 0));
		}
		var five = Forecast.fiveMinutes(day); check(five.size() == 200 && five.get(150).price() == 101 && five.get(151).price() == 101, "one point per 5 min, a missing one repeats: " + five.size());
		var soon = Forecast.hour(101, 90.9, day);
		for (int i = 0; i < Forecast.STEPS; i++) near(soon.high()[i] / 101, 101 / soon.low()[i], "as far up as down for a normal price");
		near(soon.high()[10], 101 * Math.exp(1.04 * Math.sqrt(move * move * Math.sqrt(11 / 12.0))), "high after 55 min"); // the price now repeats the last one
		var low = Forecast.hour(90, 81, day); near(Math.log(low.high()[11] / 90) - Math.log(90 / low.low()[11]), (0.986 - 0.0517) * (middle - Math.log(90)), "below its last hour it has more room above");
		check(!low.drifts() && low.middle()[11] == 90 && low.nearLow() == null, "but no direction and no band for the half");
		check(Forecast.hour(101, 91, day.subList(0, 200)) == null && Forecast.hour(101, 91, null) == null, "nothing from half a day");
		check(soon.span().ahead(6).equals("35 min") && soon.span().ahead(11).equals("1 h") && Forecast.Span.DAY.ahead(2).equals("6 h"), "names of the steps");
		// the margin. The gap never moves here, so the smallest move counts. 100 / 95 is normal, 100 / 80 is far too wide
		var usual = Forecast.margin(Forecast.Span.DAY, 100, 95, 0.01, w); double least = Math.pow(0.002, 0.75);
		check(!usual.drifts(), "a normal gap has no direction"); near(usual.middle()[11], 99.9 * 0.99 - 95.1, "margin now");
		near(usual.low()[11], (100 * Math.exp(-1.02 * least) - 0.1) * 0.99 - 95.1, "margin low");
		var odd = Forecast.margin(Forecast.Span.DAY, 100, 80, 0.01, w); double off = Math.log(100 / 80.0) - gap;
		check(odd.drifts() && odd.middle()[11] < odd.middle()[0], "a wide gap closes"); near(odd.middle()[11], 99.9 * 0.99 - (80 * Math.exp(0.6 * off) + 0.1), "60% of the way back, by the buy orders");
		var dear = Forecast.margin(Forecast.Span.DAY, 130, 95, 0.01, w); near(dear.middle()[11], (130 * Math.exp(-0.6 * (Math.log(130 / 95.0) - gap)) - 0.1) * 0.99 - 95.1, "a high sell price comes down itself");
		var thin = Forecast.margin(Forecast.Span.DAY, 100, 99, 0.01, fresh); check(!thin.drifts() && thin.low()[11] >= Flips.profit(100, 100, 0.01) - 1e-6 && thin.high()[11] - thin.middle()[11] > thin.middle()[11] - thin.low()[11], "sell offers don't fall below the buy orders, and a narrow gap has room to open");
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
		check(Forecast.Style.of(" Lines ") == Forecast.Style.LINES && Forecast.Style.of("pie") == Forecast.Style.BRACKETS && Forecast.Style.of(null) == Forecast.Style.BRACKETS, "typed by hand or missing");
		System.out.println("all forecast tests passed");
	}
}
