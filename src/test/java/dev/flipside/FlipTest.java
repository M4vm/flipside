package dev.flipside;
import com.google.gson.*;
/** Expected numbers are worked out by hand from the formulas in CLAUDE.md, not copied from the mod's output. */
public class FlipTest {
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	static void near(double got, double want, String what) { check(Math.abs(got - want) <= 1e-6 * Math.max(1, Math.abs(want)), what + ": got " + got + ", want " + want); }
	static JsonArray levels(double... prices) {
		var out = new JsonArray();
		for (double p : prices) { var o = new JsonObject(); o.addProperty("pricePerUnit", p); o.addProperty("amount", 1); out.add(o); }
		return out;
	}
	static Market.Price product(JsonArray bids, JsonArray asks, double weekly) {
		var q = new JsonObject(); q.addProperty("sellMovingWeek", weekly); q.addProperty("buyMovingWeek", weekly);
		var p = new JsonObject(); p.add("sell_summary", bids); p.add("buy_summary", asks); p.add("quick_status", q);
		var all = new JsonObject(); all.add("X", p); var d = new JsonObject(); d.add("products", all);
		return Data.parse(d, false).prices().get("X");
	}
	static java.util.List<Data.Point> history(int n) {
		var h = new JsonArray();
		for (int i = 0; i < n; i++) { var o = new JsonObject(); o.addProperty("timestamp", String.format("%03d", i)); o.addProperty("buy", 1050 + (i % 5) * 5); o.addProperty("sell", 1000); h.add(o); }
		return Data.points(h);
	}
	static Flips.Flip withAsk(double ask) { return new Flips.Flip("x", ask, 1000.1, 1059.9, 46.55, 5000, 5000, 6, 0); }

	public static void main(String[] a) throws Exception {
		var s = new Flips.Settings(5_000_000, 14, 0.0125, 0.25, 6, 100, 1, 3, 8);
		var d = JsonParser.parseString(new String(FlipTest.class.getResourceAsStream("/fixture.json").readAllBytes())).getAsJsonObject();
		var live = Data.parse(d, false).prices();

		// bid 1000, ask 1060; 10,000/h fill the buy order and 5,000/h the sell offer, we get a quarter of each
		var f = Flips.analyse("EXAMPLE", live.get("EXAMPLE"), s);
		check(f != null, "EXAMPLE is a flip");
		near(f.buyAt(), 1000.1, "buy at");
		near(f.sellAt(), 1059.9, "sell at");
		near(f.profit(), 46.55125, "profit = 1059.9 * 0.9875 - 1000.1");
		check(f.qty() == 4999, "5M per slot buys 4999, got " + f.qty());
		near(f.hours(), 5.9988, "hours = 4999 * (1/2500 + 1/1250)");
		near(f.score(), 46.55125 * 4999 / 6.4988, "profit per hour, with half an hour of handling");
		for (String id : new String[] {"NO_MARGIN", "THIN"})
			check(Flips.analyse(id, live.get(id), s) == null, id + " is rejected");
		check(live.size() == 3 && !live.containsKey("EMPTY"), "nothing on sale, no price");

		// best buy order is the highest, best sell offer the lowest, whatever the order in the list
		var cap = Flips.analyse("CAP", product(levels(9, 10, 8), levels(25, 20, 30), 1e9), s);
		near(cap.buyAt(), 10.1, "highest buy order");
		near(cap.ask(), 20, "lowest sell offer");
		check(cap.qty() == 71_680, "max order size, got " + cap.qty());
		var slow = Flips.analyse("SLOW", product(levels(10), levels(20), 168 * 1001), s);
		check(slow.qty() == 750, "6 h at 250.25/h each way fills 750, got " + slow.qty());

		// asks cycle 1050..1070: median 1060, so the cutoff is 1060 + 3 * 10.6 = 1091.8
		var ok = Flips.checkHistory(withAsk(1060), history(80), s);
		check(ok != null, "normal price passes the history check");
		near(ok.score(), 25438.642527 * 6 / 6.5, "risk-adjusted score");
		check(Flips.checkHistory(withAsk(1091), history(80), s) != null, "just under the cutoff passes");
		check(Flips.checkHistory(withAsk(1092), history(80), s) == null, "just over the cutoff is rejected");
		check(Flips.checkHistory(withAsk(1060), history(24), s) != null, "24 points are enough");
		check(Flips.checkHistory(withAsk(1060), history(23), s) == null, "23 points are too few");

		check(Flips.guessName("ENCHANTMENT_ULTIMATE_LEGION_5").equals("Legion"), "enchantment name");
		check(Flips.chatName("ENCHANTMENT_ULTIMATE_WISE_5").equals("Ultimate Wise V") && Flips.chatName("ENCHANTMENT_ULTIMATE_REITERATE_1").equals("Duplex I"), "names that the id doesn't have");
		check(Flips.guessName("ESSENCE_WITHER").equals("Wither Essence"), "essence name");
		check(Flips.plainName("%%red%%Volcanic Rock").equals("Volcanic Rock") && Flips.plainName("§cRed Gift").equals("Red Gift"), "colour codes");
		var ranked = new java.util.ArrayList<String>();
		var list = new java.util.ArrayList<Flips.Flip>();
		for (int k = 1; k <= 5; k++) list.add(new Flips.Flip("I" + k, 1, 1, 1, 1, 1, 1, 1, k));
		for (var x : Flips.best(list, java.util.Set.of("I5", "I2"), 4)) ranked.add(x.id());
		check(ranked.equals(java.util.List.of("I4", "I3", "I5", "I1")), "marked items count half: " + ranked);
		// twice the share on both sides is half the time per item
		var fast = Flips.analyse("ENCHANTMENT_SLOW_1", product(levels(10), levels(20), 168 * 1001), s.withSpeeds(new Ledger.Speeds(0.5, 0.5, java.util.Map.of())));
		check(fast.qty() == 1501, "measured speed changes the quantity, got " + fast.qty());
		// L.A.S.R.'s Eye on 2026-12-27: the coins were split over 14 orders, which gave 2
		var eye = new Market.Price(1_500_002.7, 1_879_582.6, 130.8, 134.3);
		var rich = new Flips.Settings(1e8, 14, 0.01, 0.1, 2, 100, 1, 3, 12);
		check(Flips.plan("EYE", eye, rich).qty() == 13, "the ranking counts at most 2 h of trades");
		var all = Flips.plan("EYE", eye, rich.anyTime());
		check(all.qty() == 66 && all.hours() > 9 && all.hours() < 11, "all coins, got " + all.qty() + " in " + all.hours());
		check(Flips.plan("EYE", eye, rich.withCoins(1e6)) == null, "can't pay for one");
		check(Flips.plan("EYE", new Market.Price(10, 20, 0, 5), rich.anyTime()) == null, "never trades");
		// the buttons in the settings: also from a value that isn't one of the choices
		double[] hours = {0.5, 1, 2, 4};
		check(Flips.Settings.step(hours, 1, 1) == 2 && Flips.Settings.step(hours, 1, -1) == 0.5, "next and previous choice");
		check(Flips.Settings.step(hours, 3.3, 1) == 4 && Flips.Settings.step(hours, 3.3, -1) == 2, "from a value of your own");
		check(Flips.Settings.step(hours, 4, 1) == 4 && Flips.Settings.step(hours, 0.5, -1) == 0.5 && Flips.Settings.step(hours, 9, -1) == 4, "stops at the ends");
		// the filters: 100 coins profit each, bought for 1000, at most 71,680
		var flip = new Flips.Flip("COAL", 1200, 1000, 1120, 100, 5, 71_680, 1, 1);
		var none = java.util.Set.<String>of();
		check(new Flips.Filter(none, 0, 0, 0).takes(flip, 100), "no filter takes everything");
		check(!new Flips.Filter(java.util.Set.of("COAL"), 0, 0, 0).takes(flip, 1e6), "hidden");
		check(new Flips.Filter(none, 100_000, 0, 0).takes(flip, 1e6) && !new Flips.Filter(none, 100_001, 0, 0).takes(flip, 1e6), "profit with all the coins");
		check(!new Flips.Filter(none, 7_168_001, 0, 0).takes(flip, 1e12), "but not more than one order");
		check(new Flips.Filter(none, 0, 1000, 1000).takes(flip, 1e6) && !new Flips.Filter(none, 0, 1001, 0).takes(flip, 1e6) && !new Flips.Filter(none, 0, 0, 999).takes(flip, 1e6), "price range");
		System.out.println("all flip tests passed");
	}
}
