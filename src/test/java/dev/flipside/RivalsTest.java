package dev.flipside;
import java.util.List;
import java.util.Map;
public class RivalsTest {
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	static Data.Book book(double ask, double bid) { return new Data.Book(ask <= 0 ? List.of() : List.of(new Data.Level(ask, 5, 1)), List.of(new Data.Level(bid, 5, 1))); }
	static Data.Snapshot at(double seconds, double ask, double bid) { var b = Map.of("COAL", book(ask, bid), "CALM", book(50, 40)); return new Data.Snapshot((long) (seconds * 1000), Map.of(), b, b, Map.of()); }
	public static void main(String[] a) {
		var p = new Market.Price(90, 100, 10_000, 20_000); // a million coins an hour
		var r = new Rivals(); double sell = r.perHour("COAL", p, false), buy = r.perHour("COAL", p, true);
		check(Math.abs(sell - Math.exp(1.8)) < 1e-9 && buy < sell, "starts from the coins that trade: " + sell + " " + buy);
		check(r.perHour("COAL", new Market.Price(90, 100, 1_000_000, 2_000_000), false) > 4 * sell && r.perHour("X", new Market.Price(0, 0, 0, 0), true) > 0, "more coins, more competition");
		// ten minutes: the sell offer is beaten every 20 s, the buy order never, it only falls
		for (int i = 0; i < 30; i++) r.seen(at(i * 20, 100 - i * 0.1, 90 - i * 0.1), at(i * 20 + 20, 99.9 - i * 0.1, 89.9 - i * 0.1));
		double busy = r.perHour("COAL", p, false), calm = r.perHour("CALM", p, false);
		check(busy > 100 && busy < 180 && r.rating("COAL", p, false, true).level() == Rivals.Level.HIGH, "beaten all the time: " + busy);
		check(r.perHour("COAL", p, true) < buy / 2 && calm < sell / 2 && r.rating("CALM", p, true, true).level() == Rivals.Level.LOW, "falling back is not beaten: " + calm);
		check(Math.abs(r.rating("COAL", p, true, true).perHour() - (busy + r.perHour("COAL", p, true)) / 2) < 1e-9, "a flip needs both sides");
		// what doesn't count
		var none = new Rivals(); none.seen(at(0, 100, 90), at(46, 90, 95)); none.seen(at(5, 100, 90), at(5, 90, 95)); none.seen(at(9, 100, 90), at(5, 90, 95));
		check(none.perHour("COAL", p, false) == sell, "too long ago, or no time between");
		none.seen(at(0, 0, 90), at(20, 100, 90)); none.seen(at(20, 100, 90), at(40, 0, 90)); check(none.perHour("COAL", p, false) < sell, "an empty side is not beaten");
		// old sightings fade
		double before = r.perHour("COAL", p, false); for (int i = 0; i < 1080; i++) r.seen(at(i * 20, 100, 90), at(i * 20 + 20, 100, 90)); check(r.perHour("COAL", p, false) < before / 30, "quiet for six hours");
		check(new Rivals.Rating(60).every().equals("every minute") && new Rivals.Rating(20).every().equals("every 3 min") && new Rivals.Rating(1).every().equals("every hour") && new Rivals.Rating(0.2).every().equals("rarely"), "texts");
		check(new Rivals.Rating(14.9).level() == Rivals.Level.LOW && new Rivals.Rating(15).level() == Rivals.Level.MED && new Rivals.Rating(40).level() == Rivals.Level.HIGH, "levels");
		System.out.println("all rivals tests passed");
	}
}
