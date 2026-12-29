package dev.flipside;
import java.nio.file.*;
import java.time.ZoneOffset;
public class LedgerTest {
	static final double TAX = 0.0125;
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	static void near(double got, double want, String what) { check(Math.abs(got - want) < 1e-6 * Math.max(1, Math.abs(want)), what + ": got " + got + ", want " + want); }
	static Orders say(Orders o, String... lines) { for (String l : lines) o.onChat("[Bazaar] " + l, TAX); return o; }
	public static void main(String[] a) throws Exception {
		// a whole flip: 64 for 10.0, sold for 20.0 each less 1.25% tax
		var o = say(new Orders(), "Buy Order Setup! 64x Coal for 640 coins.", "Your Buy Order for 64x Coal was filled!");
		check(o.ledger.total() == 0 && o.ledger.unsold() == 0, "nothing before the claim");
		say(o, "Claimed 64x Coal worth 640 coins bought for 10 each!");
		near(o.ledger.unsold(), 640, "waiting to be sold");
		say(o, "Sell Offer Setup! 64x Coal for 1,264 coins.", "Your Sell Offer for 64x Coal was filled!", "Claimed 1,264 coins from selling 64x Coal at 20.0 each!");
		near(o.ledger.total(), 624, "profit after tax"); check(o.open.isEmpty() && o.ledger.unsold() == 0, "all done");

		// parts of one offer are one flip, and the order stays open until all of it is claimed
		o = say(new Orders(), "Buy Order Setup! 100x Coal for 1,000 coins.", "Claimed 40x Coal worth 400 coins bought for 10 each!");
		check(o.open.size() == 1 && o.open.getFirst().claimed == 40, "partly claimed before it filled");
		say(o, "Your Buy Order for 100x Coal was filled!", "Claimed 60x Coal worth 600 coins bought for 10 each!");
		check(o.open.isEmpty(), "rest claimed");
		say(o, "Sell Offer Setup! 100x Coal for 1,975 coins.", "Claimed 592.5 coins from selling 30x Coal at 20.0 each!", "Claimed 1,382.5 coins from selling 70x Coal at 20.0 each!");
		check(o.ledger.sales().size() == 1 && o.ledger.sales().getFirst().qty() == 100, "one flip"); near(o.ledger.total(), 975, "both parts");

		// large claims are shortened in chat. The order knows better
		o = say(new Orders(), "Buy Order Setup! 24x Nessie Shard for 4,848,002 coins.", "Your Buy Order for 24x Nessie Shard was filled!", "Claimed 24x Nessie Shard worth 4.8M coins bought for 202k each!");
		check(o.open.isEmpty(), "short amounts are understood"); near(o.ledger.unsold(), 24 * 202000.1, "exact cost");
		near(say(new Orders(), "Claimed 24x Nessie Shard worth 4.8M coins bought for 202k each!").ledger.unsold(), 4_800_000, "no order seen: as shown");

		// a filled buy order turned into a sell offer. The message has the profit before tax
		o = say(new Orders(), "Buy Order Setup! 5x Coal for 50 coins.", "Your Buy Order for 5x Coal was filled!", "Order Flipped! 5x Coal for 13.0 coins of total expected profit.");
		check(o.open.size() == 1 && !o.open.getFirst().buy && o.open.getFirst().price == 12.6, "now a sell offer: " + o.open);
		say(o, "Your Sell Offer for 5x Coal was filled!", "Claimed 62.2 coins from selling 5x Coal at 12.6 each!");
		near(o.ledger.total(), 12.2, "flipped"); check(o.open.isEmpty(), "flip finished");
		check(new Orders().onChat("[Bazaar] Order Flipped! 5x Coal for 13.0 coins of total expected profit.", TAX).contains("isn't counted"), "says so if the order is unknown");

		// items that were not bought here have no known cost
		o = say(new Orders(), "Bought 10x Wheat for 100 coins!", "Sold 40x Wheat for 200 coins!", "Sold 5x Rotten Flesh for 30 coins!");
		near(o.ledger.total(), 50 - 100, "only the 10 with a known cost"); near(o.ledger.unpriced(), 150 + 30, "the rest is kept apart");
		check(say(new Orders(), "Buy Order Setup! 5x Coal for 50 coins.").onChat("[MVP+] Bob: [Bazaar] Claimed 5x Coal worth 50 coins", TAX) == null, "spoof");

		// the stock page: what you still have, what is on sale, and what it would bring
		long[] when = {1_000_000}; o = new Orders(); o.clock = () -> when[0];
		say(o, "Bought 100x Coal for 1,000 coins!"); when[0] += 5000; say(o, "Bought 100x Coal for 1,400 coins!", "Bought 10x Wheat for 5,000 coins!", "Bought 4x Gone for 8 coins!");
		var asks = java.util.List.of(new Data.Level(20, 500, 3)); var books = java.util.Map.of("Coal", new Data.Book(asks, java.util.List.of(new Data.Level(9, 10, 1))), "Wheat", new Data.Book(java.util.List.of(), java.util.List.of()));
		var st = o.stock(books::get, TAX); var coal = st.get(1);
		check(st.size() == 3 && st.getFirst().name().equals("Wheat") && Double.isNaN(st.getFirst().value()), "most coins first, no offers means no price: " + st);
		check(st.get(2).name().equals("Gone") && Double.isNaN(st.get(2).value()), "not on the bazaar");
		check(coal.qty() == 200 && coal.from() == 1_000_000 && coal.listed() == 0 && coal.each() == 19.9, "joined, oldest time: " + coal);
		near(coal.paid(), 2400, "paid"); near(coal.profit(), 200 * 19.9 * (1 - TAX) - 2400, "profit after tax"); near(coal.idle(), 2400, "nothing on sale");
		say(o, "Sell Offer Setup! 150x Coal for 4,443.75 coins."); coal = o.stock(books::get, TAX).get(1);
		check(coal.listed() == 150 && coal.sold() == 0, "on sale: " + coal); near(coal.idle(), 600, "the rest isn't");
		o.open.getFirst().traded = 40; coal = o.stock(books::get, TAX).get(1);
		check(coal.listed() == 110 && coal.sold() == 40, "partly sold: " + coal); near(coal.value(), (40 * 30 + 160 * 19.9) * (1 - TAX), "sold ones count at their own price");
		say(o, "Claimed 1,185 coins from selling 40x Coal at 30.0 each!"); coal = o.stock(books::get, TAX).get(1);
		check(coal.qty() == 160 && coal.listed() == 110 && coal.sold() == 0, "claimed ones are gone: " + coal);
		say(o, "Your Sell Offer for 150x Coal was filled!"); coal = o.stock(books::get, TAX).get(1);
		check(coal.listed() == 0 && coal.sold() == 110, "all sold, not claimed: " + coal);
		o.open.getFirst().filled = false; o.open.getFirst().expired = true; check(o.stock(books::get, TAX).get(1).listed() == 0, "an expired offer doesn't sell");
		o = say(new Orders(), "Bought 10x Coal for 100 coins!", "Sell Offer Setup! 64x Coal for 1,264 coins."); check(o.stock(books::get, TAX).getFirst().listed() == 10, "never more than you bought");

		// items you used up are taken off the list. Others stay, and what you earned too
		o = say(new Orders(), "Bought 10x Coal for 100 coins!", "Bought 5x Coal for 60 coins!", "Bought 2x Wheat for 8 coins!", "Sold 5x Coal for 100 coins!"); double before = o.ledger.total();
		o.ledger.remove("Coal"); o.ledger.remove("Nothing");
		check(o.ledger.held().size() == 1 && o.ledger.held().getFirst().name().equals("Wheat") && o.ledger.unsold() == 8, "only that item is gone"); near(o.ledger.total(), before, "profit stays");
		say(o, "Sold 10x Coal for 300 coins!"); near(o.ledger.total(), before, "selling it later is no profit"); near(o.ledger.unpriced(), 300, "but kept apart");

		// what the mod's own chat lines say
		long[] t = {1_000_000}; o = new Orders(); o.clock = () -> t[0];
		say(o, "Buy Order Setup! 910x Soulflow for 49,100,870 coins."); var e = o.event;
		check(e.what() == Orders.What.PLACED && e.buy() && e.qty() == 910 && e.coins() == 49_100_870 && Math.abs(e.each() - 53_957) < 0.1, "placed: " + e);
		t[0] += 24 * 60_000; say(o, "Your Buy Order for 910x Soulflow was filled!"); e = o.event;
		check(e.what() == Orders.What.FILLED && e.took() == 24 * 60_000 && Math.abs(e.coins() - 49_100_870) < 100, "filled: " + e);
		t[0] += 3_600_000; say(o, "Claimed 910x Soulflow worth 49.1M coins bought for 53,957 each!"); e = o.event;
		check(e.what() == Orders.What.DONE && e.buy() && e.took() == 24 * 60_000 && e.coins() > 49_100_000, "bought, the time until it was filled: " + e);
		say(o, "Sell Offer Setup! 910x Soulflow for 50,303,000 coins."); e = o.event;
		check(!e.buy() && e.counted() == 910 && Math.abs(e.paid() - 49_100_870) < 100, "selling knows what was paid: " + e);
		t[0] += 60_000; say(o, "Claimed 50,303,000 coins from selling 910x Soulflow at 55,977 each!"); e = o.event;
		check(e.what() == Orders.What.DONE && !e.buy() && e.counted() == 910 && Math.abs(e.coins() - e.paid() - 1_202_130) < 100 && e.took() == 85 * 60_000, "sold: " + e);
		say(o, "Sold 40x Wheat for 200 coins!"); check(o.event.counted() == 0 && o.event.qty() == 40, "unknown cost");
		say(o, "Buy Order Setup! 10x Coal for 50 coins.", "Cancelled! Refunded 50 coins from cancelling Buy Order!"); check(o.event.what() == Orders.What.CANCELLED && o.event.name().equals("Coal") && o.event.coins() == 50, "cancelled");
		say(o, "Cancelled! Refunded 77 coins from cancelling Buy Order!"); check(o.event.name() == null && o.event.coins() == 77, "cancelled, but which one");
		say(o, "You cannot afford this!"); check(o.event == null, "unknown messages stay as they are");
		o.onChat("[MVP+] Bob: [Bazaar] Sold 40x Wheat for 200 coins!", TAX); check(o.event == null, "a player can't fake one");
		for (String x : new String[] {"Putting goods in escrow...", "Cancelling order...", "Submitting sell offer...", "Submitting buy order...", "Claiming order...", "Executing instant buy..."}) check(Orders.progress("[Bazaar] " + x), x);
		for (String x : new String[] {"You cannot afford this!", "Buy Order Setup! 1x Coal for 5 coins.", "There are no buy orders..."}) check(!Orders.progress("[Bazaar] " + x), x);
		check(!Orders.progress("Bob: [Bazaar] Cancelling order..."), "only at the start");

		// oldest first, days, items, order times
		long day = 86_400_000L, now = 20_000 * day + 3_600_000;
		var l = new Ledger();
		l.bought("A", 1, 10, now - 3 * day); l.bought("A", 1, 20, now - day - 7_200_000); l.bought("B", 1, 50, now - 1000);
		l.sold("A", 1, 15, 1, now - day); l.sold("A", 1, 27, 2, now); l.sold("B", 1, 40, 3, now);
		double[] days = l.days(3, now, ZoneOffset.UTC);
		near(days[0], 0, "2 days ago"); near(days[1], 5, "yesterday"); near(days[2], 7 - 10, "today");
		var items = l.items();
		check(items.size() == 2 && items.getFirst().name().equals("A") && items.getFirst().flips() == 2, "best first"); near(items.getFirst().hours(), (48 + 26) / 2.0, "usual time");
		near(l.speeds(0.1).buy(), 0.1, "nothing measured: the starting share");
		l.measured("A", true, 1, 300, 1000); l.measured("A", true, 1, 100, 1000); l.measured("A", true, 5, 1, 0);
		// 2 h up, traded 0.4 h of the market. With 2 h of trust in 10%: (0.4 + 0.2) / 4 for all, (0.4 + 0.3) / 4 for A
		var v = l.speeds(0.1); near(v.buy(), 0.15, "all buy orders"); near(v.share("A", true), 0.175, "A itself"); near(v.share("Z", true), 0.15, "another item");
		near(v.share("A", false), 0.1, "selling is measured apart"); near(l.measuredHours(), 2, "unknown rates don't count");
		l.measured("R", false, 0.1, 90_000, 1000); near(l.speeds(0.1).sell(), 0.3 / 2.1, "a rush counts as all trades, not more");
		l.measured("R", false, 50, 50_000, 1000); near(l.speeds(0.1).share("R", false), 0.5, "never over half");

		var some = new Ledger(); some.bought("A", 10, 1000, 1); some.bought("A", 30, 3600, 2); some.bought("B", 1, 5, 3);
		near(some.paid("A"), 115, "average paid"); check(some.paid("C") == 0, "none left");

		// an offer that was relisted: 100 up for 1 h and 30 traded, then the other 70 in half an hour
		long[] clock = {1_000_000};
		o = new Orders(); o.clock = () -> clock[0];
		say(o, "Sell Offer Setup! 100x Coal for 1,975 coins."); o.open.getFirst().rate = 200; clock[0] += 3_600_000;
		say(o, "Claimed 592.5 coins from selling 30x Coal at 20.0 each!", "Cancelled! Refunded 70x Coal from cancelling Sell Offer!");
		check(o.open.isEmpty(), "cancelled"); near(o.ledger.measuredHours(), 1, "first part");
		near(o.ledger.speeds(0.1).sell(), (30 / 200.0 + 0.2) / 3, "30 in an hour");
		say(o, "Sell Offer Setup! 70x Coal for 1,382.5 coins."); o.open.getFirst().rate = 200; clock[0] += 1_800_000;
		say(o, "Your Sell Offer for 70x Coal was filled!", "Claimed 1,382.5 coins from selling 70x Coal at 20.0 each!");
		near(o.ledger.speeds(0.1).sell(), (100 / 200.0 + 0.2) / 3.5, "both parts, counted once");
		// a buy order, cancelled after a part was claimed. And two offers of one item: the refund says which one
		o = new Orders(); o.clock = () -> clock[0];
		say(o, "Buy Order Setup! 100x Coal for 1,000 coins."); o.open.getFirst().rate = 100; clock[0] += 3_600_000;
		say(o, "Claimed 40x Coal worth 400 coins bought for 10 each!", "Cancelled! Refunded 600 coins from cancelling Buy Order!");
		near(o.ledger.speeds(0.1).buy(), (0.4 + 0.2) / 3, "partly bought");
		say(o, "Sell Offer Setup! 1,600x Coal for 31,600 coins.", "Sell Offer Setup! 131x Coal for 2,587.3 coins.", "Cancelled! Refunded 131x Coal from cancelling Sell Offer!");
		check(o.open.size() == 1 && o.open.getFirst().qty == 1600, "the right offer is gone");
		for (int i = 0; i < 1100; i++) { l.bought("C", 1, 1, now); l.sold("C", 1, 2, 100 + i, now); }
		check(l.sales().size() == 1000, "old sales are dropped"); near(l.total(), 2 + 1100, "but their profit stays");
		Path file = Files.createTempFile("ledger", ".json"); l.save(file); var back = new Ledger(); back.load(file); Files.delete(file);
		near(back.total(), l.total(), "saved"); check(back.measuredHours() == l.measuredHours() && back.items().size() == l.items().size(), "saved lists");

		Files.writeString(file, "{\"fills\":[{\"hours\":1.0,\"expected\":2.0}]}"); back.load(file); Files.delete(file);
		check(back.measuredHours() == 0 && back.total() == 0, "fills saved by the older version are dropped");

		// the quantity
		var s = new Flips.Settings(1e7, 14, TAX, .1, 2, 100, 1, 3, 12);
		check(s.withCoins(1e8).affordable(1_500_000) == 66 && s.withCoins(900).affordable(1000) == 0, "all coins for one item, never split");
		// starting over keeps what is still needed
		var again = new Ledger();
		again.bought("Coal", 10, 100, 1); again.sold("Coal", 4, 60, 7, 2); again.sold("Dirt", 1, 5, 0, 2); again.measured("Coal", true, 1, 10, 100);
		again.clear();
		check(again.total() == 0 && again.unpriced() == 0 && again.items().isEmpty() && again.measuredHours() == 1, "profit is gone, the fill speed isn't");
		near(again.unsold(), 60, "unsold items stay"); again.sold("Coal", 6, 90, 7, 3); near(again.total(), 30, "and count once they are sold");
		System.out.println("all ledger tests passed");
	}
}
