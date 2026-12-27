package dev.flipside;
import com.google.gson.*;
import java.util.*;
public class InflationTest {
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	/** Asks cycle 98..102 around 100 with buy orders 10 lower, so the normal gap is 10%. */
	static List<Data.Point> week(int n) {
		var h = new JsonArray();
		for (int i = 0; i < n; i++) {
			var o = new JsonObject(); o.addProperty("timestamp", String.format("%03d", i));
			o.addProperty("buy", 98 + i % 5); o.addProperty("sell", (98 + i % 5) * 0.9); o.addProperty("buyMovingWeek", 1000); h.add(o);
		}
		return Data.points(h);
	}
	static Inflation.Level level(double ask, double bid) { return Inflation.check(ask, bid, week(81)).level(); }
	public static void main(String[] a) {
		// median 100, MAD 1, so 3 spreads is only 4.4 and the 15% limit decides
		check(level(100, 90) == Inflation.Level.NORMAL, "normal");
		check(level(114.9, 104) == Inflation.Level.NORMAL, "just under 15% above");
		check(level(115.1, 104) == Inflation.Level.INFLATED, "just over 15% above");
		check(level(80, 72) == Inflation.Level.NORMAL, "a low price is not inflated");
		// the gap is marked past 10% + 15%
		check(level(100, 75.1) == Inflation.Level.NORMAL, "gap just under the limit");
		check(level(100, 74.9) == Inflation.Level.WIDE_GAP, "gap just over the limit");
		check(level(130, 60) == Inflation.Level.INFLATED, "inflated wins over a wide gap");
		check(Inflation.check(200, 90, week(23)) == null && Inflation.check(200, 90, null) == null, "too little history");
		// only the last 40 points count: an old high price does not hide a new jump
		var old = new ArrayList<Data.Point>();
		for (var p : week(41)) old.add(new Data.Point("0" + p.time(), 300, 270, 300, 300, 0, 0));
		for (var p : week(40)) old.add(new Data.Point("1" + p.time(), p.price(), p.bid(), p.high(), p.low(), 0, 0));
		check(Inflation.check(130, 117, old).level() == Inflation.Level.INFLATED, "recent window");
		// a jumpy item needs a bigger move: asks swing 60..140, MAD 40, cutoff 100 + 3 * 59.3
		var jumpy = new ArrayList<Data.Point>();
		for (int i = 0; i < 41; i++) { double p = i % 2 == 0 ? 60 : i % 4 == 1 ? 140 : 100; jumpy.add(new Data.Point("" + i, p, p * 0.9, p, p, 0, 0)); }
		check(Inflation.check(130, 117, jumpy).level() == Inflation.Level.NORMAL, "jumpy item");

		var c = Inflation.check(130, 91, week(81));
		var thin = new Data.Book(List.of(new Data.Level(130, 10), new Data.Level(140, 900)), List.of());
		var why = Inflation.reasons(c, 130, null, thin, 100, "Spooky");
		check(why.equals(List.of("30% above its normal 100.0", "Buy orders did not follow", "Trading has not picked up",
				"Buy/sell gap 30%, normally 10%", "Few sell offers near this price", "Spooky is on and may be the cause")), why.toString());
		var deep = new Data.Book(List.of(new Data.Level(130, 10), new Data.Level(131, 5)), List.of());
		check(!Inflation.reasons(c, 130, null, deep, 100, null).contains("Few sell offers near this price"), "unknown depth is not called thin");
		check(Inflation.reasons(Inflation.check(100, 90, week(81)), 100, null, thin, 100, "Spooky").isEmpty(), "no reasons when normal");
		System.out.println("all inflation tests passed");
	}
}
