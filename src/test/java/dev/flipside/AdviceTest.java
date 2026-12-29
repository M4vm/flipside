package dev.flipside;
import java.util.ArrayList;
import java.util.List;
public class AdviceTest {
	static final double TAX = 0.01;
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	static void near(double got, double want, String what) { check(Math.abs(got - want) < 1e-6 * Math.max(1, Math.abs(want)), what + ": got " + got + ", want " + want); }
	/** An outbid order at 100 (sell) or 90 (buy) that waits this many minutes. */
	static Orders.Order order(boolean buy, double minutes) { var o = new Orders.Order(buy, 1000, "Coal", buy ? 90 : 100, 1); o.outbid = true; o.rate = 60_000; o.ahead = Math.round(1000 * (buy ? (minutes - 1) / 3 : (minutes - 2) / 5)); return o; }
	static Advice sell(double minutes, double best, double paid) { return Advice.of(order(false, minutes), 1000, false, new Orders.Quote(90, best, false, false), paid, TAX, 600, 600); }
	public static void main(String[] a) {
		// 1000 items, 0.1 lower costs 99 after tax. The flip earns 1000 x (98.901 - 90) in 2 x 1.67 h + 0.5 h = 2322 an hour
		var move = sell(10, 99.9, 90); near(move.cost(), 99, "cost after tax"); near(move.profit(), 8901, "what is left");
		check(move.verdict() == Advice.Verdict.MOVE && move.first().equals("Better move, costs 99") && move.second().equals("Waiting: about 10 min"), "8 min of a flip are worth more: " + move);
		var wait = sell(4, 99.9, 90); check(wait.verdict() == Advice.Verdict.WAIT && wait.first().equals("Better wait, about 4 min") && wait.second().equals("Moving costs 99"), "not worth it for 2 min: " + wait);
		check(sell(2, 100, 90).verdict() == Advice.Verdict.WAIT, "never for less than moving takes");
		check(sell(10, 98, 90).verdict() == Advice.Verdict.WAIT && sell(600, 98, 90).verdict() == Advice.Verdict.MOVE, "a big step down needs a long wait");
		check(sell(600, 96, 90).verdict() == Advice.Verdict.WAIT && sell(3000, 96, 90).verdict() == Advice.Verdict.MOVE, "a guessed wait counts 3 h, a certain one in full");
		var loss = sell(600, 95, 95); check(loss.verdict() == Advice.Verdict.OPEN && loss.first().equals("Waiting: over 3 h") && loss.second().equals("Moving loses 950"), "below what you paid: " + loss);
		var already = sell(600, 99.9, 120); check(already.verdict() == Advice.Verdict.MOVE && already.profit() < 0, "it lost coins before too, so only the 0.1 counts: " + already);
		check(Terminal.compact(999_900).equals("1.0M") && Terminal.compact(999_400).equals("999k") && Terminal.compact(-999_960_000).equals("-1.0B") && Terminal.compact(9_999).equals("9,999"), "rounds into the next unit");
		check(loss.rows().getLast().loss() && loss.rows().getLast().value().equals("-950"), "the card says so too");
		var unknown = sell(10, 99.9, 0); check(unknown.verdict() == Advice.Verdict.MOVE && unknown.rows().size() == 3, "without a known cost the card leaves the profit out");
		check(sell(10, 101, 90).cost() == 0, "a better price costs nothing");

		// buying: moving up costs the difference, and the profit is from selling at today's price
		var buy = Advice.of(order(true, 30), 500, false, new Orders.Quote(90.4, 99.9, false, false), 0, TAX, 600, 600); near(buy.cost(), 200, "for the 500 that are left"); near(buy.profit(), 500 * (98.901 - 90.4), "profit");
		check(buy.verdict() == Advice.Verdict.MOVE, "buy order: " + buy);
		var none = Advice.of(order(true, 30), 500, false, new Orders.Quote(99, 99.9, false, false), 0, TAX, 600, 600); check(none.verdict() == Advice.Verdict.OPEN && none.second().equals("No profit if moved"), "no margin left: " + none);

		var slow = order(false, 10); slow.rate = 0; check(Advice.of(slow, 1000, false, new Orders.Quote(90, 99.9, false, false), 90, TAX, 600, 600).first().equals("Waiting: unknown"), "trades not known yet");
		check(Advice.of(order(false, 62), 1000, true, new Orders.Quote(90, 99.9, false, false), 90, TAX, 600, 600).time().equals("over 62 min"), "more could be ahead than the order book shows");
		check(Advice.time(0.01).equals("under 1 min") && Advice.time(1.4).equals("about 84 min") && Advice.time(2.2).equals("about 2 h") && Advice.time(47).equals("over 3 h"), "times");

		// from the order book
		var o = new Orders(); var mine = order(false, 2); mine.traded = 200; mine.claimed = 300; mine.outbid = false; o.open.add(mine);
		List<Data.Level> bids = List.of(new Data.Level(90, 10, 1)), asks = new ArrayList<>(); for (int i = 0; i < 30; i++) asks.add(new Data.Level(98 + i * 0.01, 1000, 2));
		var book = new Data.Book(asks, bids); check(o.advice(mine, book, TAX, 600, 600) == null, "nothing to say about the best order");
		o.alert(mine, book, 1); var advice = o.advice(mine, book, TAX, 600, 600); check(mine.ahead == 30_000 && advice.longer() && advice.price() == 97.9, "the end of the order book: " + advice); near(advice.cost(), 700 * 2.1 * 0.99, "what is left to sell");
		check(!o.advice(mine, new Data.Book(asks.subList(0, 5), bids), TAX, 600, 600).longer(), "all of a short order book is there");
		check(o.advice(mine, new Data.Book(asks, List.of()), TAX, 600, 600) == null, "a side is missing"); mine.filled = true; check(o.advice(mine, book, TAX, 600, 600) == null, "filled");
		System.out.println("all advice tests passed");
	}
}
