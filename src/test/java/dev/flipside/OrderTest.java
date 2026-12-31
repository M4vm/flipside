package dev.flipside;
public class OrderTest {
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	public static void main(String[] a) throws Exception {
		var o = new Orders();
		o.onChat("[Bazaar] Buy Order Setup! 5,000x Enchanted Coal for 5,000,500 coins.", 0.0125);
		o.onChat("[Bazaar] Sell Offer Setup! 64x Sharpness VI for 67,033 coins.", 0.0125);
		for (var x : o.open) System.out.println(x.describe());
		var buy = o.open.get(0); var sell = o.open.get(1);
		check(!buy.beaten(1000.1, 1100), "own buy"); check(buy.beaten(1000.2, 1100), "outbid");
		check(!sell.beaten(1, sell.price), "own sell"); check(sell.beaten(1, sell.price - 0.1), "undercut");
		check(o.onChat("[MVP+] Bob: [Bazaar] Your Buy Order for 5,000x Enchanted Coal was filled!", 0.0125) == null && o.open.size() == 2, "spoof");
		o.onChat("[Bazaar] Your Buy Order for 5,000x Enchanted Coal was filled!", 0.0125);
		check(o.open.size() == 2 && buy.filled, "filled");
		o.onChat("[Bazaar] Cancelled! Refunded 64x Sharpness VI from cancelling Sell Offer!", 0.0125);
		check(o.open.size() == 1, "cancel sell");
		o.onChat("[Bazaar] Claimed 5,000x Enchanted Coal worth 5,000,500 coins bought for 1,000.1 each!", 0.0125);
		check(o.open.isEmpty(), "claim");
		o.onChat("[Bazaar] Buy Order Setup! 10x Wheat for 61 coins.", 0.0125);
		o.onChat("[Bazaar] Cancelled! Refunded 61 coins from cancelling Buy Order!", 0.0125);
		check(o.open.isEmpty(), "cancel buy");
		var dir = java.nio.file.Files.createTempDirectory("flipside");
		java.nio.file.Files.writeString(dir.resolve("bazaarflips.properties"), "coins=5");
		java.nio.file.Files.writeString(dir.resolve("bazaarflips-profit.json"), "old");
		java.nio.file.Files.writeString(dir.resolve("flipside-profit.json"), "new");
		Orders.adoptOldFiles(dir);
		check(java.nio.file.Files.readString(dir.resolve("flipside.properties")).equals("coins=5") && !java.nio.file.Files.exists(dir.resolve("bazaarflips.properties")), "old settings move over");
		check(java.nio.file.Files.readString(dir.resolve("flipside-profit.json")).equals("new") && java.nio.file.Files.exists(dir.resolve("bazaarflips-profit.json")), "newer files stay");
		check(!java.nio.file.Files.exists(dir.resolve("flipside-state.json")), "nothing to move");
		// from a real log: 1% tax with the setting at 1.25% made the own offer look undercut
		var t = new Orders();
		t.onChat("[Bazaar] Sell Offer Setup! 14x Apex Dragon Shard for 5,711,200 coins.", 0.0125);
		t.onChat("[Bazaar] Buy Order Setup! 2,000x Soulflow for 89,950,200 coins.", 0.0125);
		var shard = t.open.get(0); var soul = t.open.get(1);
		check(shard.beaten(390000, 412063.5), "wrong tax looks undercut");
		check(Orders.realTax(shard, 412063.5, 1) == 0.01, "finds the 1% tax");
		check(Orders.realTax(shard, 412000, 1) == 0, "a real undercut says nothing about tax");
		check(Orders.realTax(shard, shard.price, 1) == 0 && Orders.realTax(soul, 1, 1) == 0, "nothing to correct");
		t.save(dir.resolve("tax.json"));
		t.retax(0.01);
		check(shard.price == 412063.5 && soul.price == 44975.1, "only sell offers change");
		check(!shard.beaten(390000, 412063.5) && !shard.beaten(500000, 412063.5), "own offer is best, buy orders don't matter");
		check(shard.beaten(390000, 412063.4), "still sees a real undercut");
		check(!soul.beaten(44975.1, 1) && soul.beaten(44975.5, 99999), "buy orders only look at buy orders");
		java.nio.file.Files.writeString(dir.resolve("old.json"), java.nio.file.Files.readString(dir.resolve("tax.json")).replaceAll("\"afterTax\":[^,]+,", ""));
		var old = new Orders(); old.load(dir.resolve("old.json"));
		check(Orders.realTax(old.open.get(0), 412063.5, 1) == 0.01, "offers saved by the older version");
		t.onChat("[Bazaar] Sell Offer Setup! 1,000x Wheat for 98,750 coins.", 0.0125);
		check(Orders.realTax(t.open.get(2), 99.7, 1) == 0, "cheap items can't tell the tax");
		var book = java.util.List.of(new Data.Level(412063.3, 40), new Data.Level(412063.4, 60), new Data.Level(412063.5, 14), new Data.Level(412070, 500));
		t.look(shard, new Data.Book(book, java.util.List.of())); check(shard.ahead == 100 && shard.queue().equals("100 ahead"), "ahead of a sell offer: " + shard.queue());
		shard.rate = 600; check(shard.queue().equals("100 ahead, about 52 min"), shard.queue()); shard.rate = 60_000; check(shard.queue().endsWith(", about 2 min") || shard.queue().endsWith(", about 3 min"), shard.queue());
		shard.rate = 25; check(shard.queue().endsWith("over 3 h"), shard.queue());
		t.look(soul, new Data.Book(java.util.List.of(), java.util.List.of(new Data.Level(44975.5, 7), new Data.Level(44975.1, 2000), new Data.Level(44000, 9)))); check(soul.ahead == 7, "ahead of a buy order");
		menu(dir);
		follow();
		quote();
		matched();
		options();
		System.out.println("all order tests passed");
	}
	static Orders.Listed read(String title, String... lore) { return Orders.listed(title, java.util.List.of(lore)); }
	static void menu(java.nio.file.Path dir) throws Exception {
		// texts as other mods' tests have them
		var l = read("§a§lBUY §fFig Log", "§7Worth §6200k coins", "", "§7Order amount: §a71,680x", "§7Filled: §a1.4k§7/71.7k (§e2%§7)", "§7Price per unit: §62.8 coins", "§eYou have §a1,429 items §eto claim!");
		check(l.buy() && l.name().equals("Fig Log") && l.qty() == 71680 && l.price() == 2.8 && l.traded() == 1400 && !l.exact() && l.claimable() == 1429 && l.claimExact() && l.owner() == null, "shortened: " + l);
		l = read("SELL Fig Log", "Offer amount: 71,680x", "Filled: 71.7k/71.7k 100%!", "Price per unit: 2.8 coins", "You have 1.2M coins to claim!", "By: [MVP+] Bob");
		check(!l.buy() && l.traded() == 71680 && l.exact() && l.claimable() == 1.2e6 && !l.claimExact() && l.owner().equals("Bob"), "full: " + l);
		check(read("BUY Coal", "Order amount: 51,200x", "Filled: 3.1k/51.2k (6.1%)", "Price per unit: 5 coins").traded() == 3123, "the finer number");
		l = read("BUY Coal", "Order amount: 1,500x", "Filled: 1.2k/1.5k (80.3%)", "Price per unit: 5 coins"); check(l.traded() == 1205 && !l.exact(), "percent is finer: " + l);
		check(read("BUY Coal", "Order amount: 8x", "Price per unit: 1,300,000 coins", " §cExpired! ").expired() && !read("BUY Coal", "Order amount: 8x", "Price per unit: 5 coins", "Not Expired!").expired(), "expired");
		check(read("BUY Coal", "something new") == null && Orders.isOrder("§aBUY Coal") && !Orders.isOrder("Go Back") && !Orders.isOrder("BUYER"), "unreadable or no order");

		long[] now = {10_000_000}; var o = new Orders(); o.clock = () -> now[0];
		o.onChat("[Bazaar] Sell Offer Setup! 14x Apex Dragon Shard for 5,711,200 coins.", 0.0125);
		o.onChat("[Bazaar] Buy Order Setup! 2,000x Soulflow for 89,950,200 coins.", 0.0125);
		o.onChat("[Bazaar] Buy Order Setup! 10x Wheat for 61 coins.", 0.0125);
		var shard = o.open.get(0); var soul = o.open.get(1); soul.rate = 1000; now[0] += 3_600_000;
		var shardL = read("SELL Apex Dragon Shard", "Offer amount: 14x", "Price per unit: 412,063.5 coins");
		var soulL = read("BUY Soulflow", "Order amount: 2,000x", "Filled: 300/2k (15%)", "Price per unit: 44,975.1 coins", "You have 200 items to claim!");
		var coalL = read("SELL Coal", "Offer amount: 1,000x", "Filled: 400/1k (40%)", "Price per unit: 10 coins", "You have 990 coins to claim!", "By: Me");
		var done = o.sync(java.util.List.of(shardL, soulL, coalL, read("BUY Coal", "Order amount: 5x", "Price per unit: 1 coins", "By: [VIP] Friend")), "Me", 0.0125, 1);
		check(done.added() == 1 && done.removed() == 1 && done.tax() == 0.01 && o.open.size() == 3, "one found, one gone, the friend's left out: " + done);
		check(shard.price == 412063.5 && shard.afterTax == -1, "exact price"); o.retax(0.01); check(shard.price == 412063.5, "stays exact");
		check(soul.traded == 300 && soul.claimed == 100 && soul.progress().equals("15%") && o.ledger.measuredHours() == 1, "fill counts for the speed: " + soul.claimed);
		var coal = o.open.get(2); check(coal.found && coal.traded == 400 && coal.claimed == 300 && coal.progress().equals("40%"), "found order: " + coal.claimed);
		check(o.sync(java.util.List.of(shardL, soulL, coalL), "Me", 0.01, 1).equals(new Orders.Synced(0, 0, 0)) && o.ledger.measuredHours() == 1, "nothing new the second time");
		now[0] += 1_800_000; o.onChat("[Bazaar] Claimed 200x Soulflow worth 8,995,020 coins bought for 44,975.1 each!", 0.01);
		o.onChat("[Bazaar] Cancelled! Refunded 76,457,670 coins from cancelling Buy Order!", 0.01);
		check(!o.open.contains(soul) && Math.abs(o.ledger.measuredHours() - 1.5) < 1e-9, "the rest is counted from the last reading");
		double worth = o.ledger.speeds(0.1).buy(); check(Math.abs(worth - (0.3 + 0 + 0.2) / 3.5) < 1e-9, "300 items once: " + worth);
		// shortened, but what was claimed gives the exact number
		o.onChat("[Bazaar] Buy Order Setup! 5,000x Fig Log for 5,000 coins.", 0.01); var fig = o.open.getLast(); now[0] += 60_000;
		o.sync(java.util.List.of(shardL, coalL, read("BUY Fig Log", "Order amount: 5,000x", "Filled: 1.4k/5k (28%)", "Price per unit: 1 coins", "You have 1,429 items to claim!")), "Me", 0.01, 1); check(fig.traded == 1429, "exact from the claim: " + fig.traded);
		o.sync(java.util.List.of(shardL, coalL, read("BUY Fig Log", "Order amount: 5,000x", "Filled: 5k/5k 100%!", "Price per unit: 1 coins", "You have 5k items to claim!")), "Me", 0.01, 1); check(fig.filled && fig.status().equals("Claim") && fig.progress().isEmpty(), "filled while away");
		o.onChat("[Bazaar] Claimed 5,000x Fig Log worth 5,000 coins bought for 1 each!", 0.01); check(!o.open.contains(fig), "claimed");
		o.onChat("[Bazaar] Buy Order Setup! 3x Clay for 30 coins.", 0.01); check(o.sync(java.util.List.of(shardL, coalL), "Me", 0.01, 1).removed() == 0, "a brand new order isn't dropped");
		o.save(dir.resolve("menu.json")); var back = new Orders(); back.load(dir.resolve("menu.json")); check(back.open.get(1).found && back.open.get(1).traded == 400 && back.open.get(1).exact, "saved");

		// your own better offer doesn't make the other one outbid
		var two = new Orders();
		two.sync(java.util.List.of(read("SELL Coal", "Offer amount: 100x", "Price per unit: 10 coins"), read("SELL Coal", "Offer amount: 50x", "Filled: 20/50 (40%)", "Price per unit: 9 coins")), "Me", 0.01, 1);
		var dear = two.open.get(0); var cheap = two.open.get(1);
		check(!two.look(dear, asks(9, 30, 10, 100)) && dear.second && dear.status().equals("2nd") && !two.look(cheap, asks(9, 30, 10, 100)) && !cheap.second, "own offer is better");
		check(!two.look(dear, asks(9, 50, 10, 100)), "the bazaar's numbers are older than the menu's");
		check(two.look(dear, asks(9, 90, 10, 100)) && dear.ahead == 60 && !dear.second, "someone else is at that price too: " + dear.ahead);
		check(two.look(dear, asks(8.5, 7, 9, 30)) && dear.ahead == 7 && two.look(cheap, asks(8.5, 7, 9, 30)), "someone is ahead of both");
		check(!two.look(dear, asks(10, 100)) && dear.status().equals("Best"), "best again");

		// outbid alerts: once per time, and only from as many items ahead as the player wants
		var told = new Orders(); told.onChat("[Bazaar] Sell Offer Setup! 100x Coal for 990 coins.", 0.01); var sold = told.open.getFirst();
		check(told.alert(sold, asks(9, 5, 10, 100), 1) && sold.outbid && !told.alert(sold, asks(9, 5, 10, 100), 1), "told once");
		check(!told.alert(sold, asks(10, 100), 1) && !sold.outbid && told.alert(sold, asks(9, 5, 10, 100), 1), "told again after being best");
		told.alert(sold, asks(10, 100), 50);
		check(!told.alert(sold, asks(9, 5, 10, 100), 50) && sold.outbid && !sold.alerted, "quiet with few items ahead, but still outbid");
		check(told.alert(sold, asks(9, 60, 10, 100), 50) && !told.alert(sold, asks(9, 70, 10, 100), 50), "told once there are enough");
		sold.outbid = false; // a new price from the menu
		check(!told.alert(sold, asks(9, 5, 10, 100), 50) && told.alert(sold, asks(9, 60, 10, 100), 50), "starts over");
	}
	static Data.Book sells(Data.Level... levels) { return new Data.Book(java.util.List.of(levels), java.util.List.of()); }
	static void matched() {
		var o = new Orders(); o.onChat("[Bazaar] Sell Offer Setup! 100x Coal for 990 coins.", 0.01); var coal = o.open.getFirst();
		check(!o.look(coal, sells(new Data.Level(10, 100, 1), new Data.Level(11, 900, 4))) && !coal.matched && coal.status().equals("Best"), "alone");
		check(!o.look(coal, sells(new Data.Level(10, 350, 2))) && coal.matched && coal.beside == 250 && coal.status().equals("Matched"), "shared: " + coal.beside);
		coal.traded = 60; o.look(coal, sells(new Data.Level(10, 50, 2))); check(coal.matched && coal.beside == 10, "less than yours, but two orders: " + coal.beside);
		o.look(coal, sells(new Data.Level(10, 5000, 1))); check(coal.matched, "yours isn't in the order book yet");
		check(o.look(coal, sells(new Data.Level(9, 5, 1), new Data.Level(10, 5000, 3))) && !coal.matched && coal.beside == 0, "outbid is not matched");
		o.onChat("[Bazaar] Sell Offer Setup! 40x Coal for 396 coins.", 0.01); coal.traded = 0;
		o.look(coal, sells(new Data.Level(10, 140, 2))); check(!coal.matched, "both are yours");
		o.look(coal, sells(new Data.Level(10, 200, 3))); check(coal.matched && coal.beside == 60, "two of yours and one more: " + coal.beside);
		o.onChat("[Bazaar] Your Sell Offer for 100x Coal was filled!", 0.01); check(!coal.matched && coal.status().equals("Claim"), "filled");
		o.onChat("[Bazaar] Buy Order Setup! 10x Wheat for 50 coins.", 0.01); var wheat = o.open.getLast();
		o.look(wheat, new Data.Book(java.util.List.of(new Data.Level(5, 9, 9)), java.util.List.of(new Data.Level(5, 30, 2)))); check(wheat.matched && wheat.beside == 20, "buy orders look at buy orders");
	}
	static void options() {
		// as the texts other mods look for, some over two lines
		check(Orders.cancels(true, java.util.List.of("§7You will be refunded §62,000", "§6coins §7from §a2,000x §7missing", "§7items.", "", "§eClick to cancel!")) == 2000, "over two lines");
		check(Orders.cancels(true, java.util.List.of("22x missing items.")) == 22 && Orders.cancels(true, java.util.List.of("from 1x missing item.")) == 1, "one line");
		check(Orders.cancels(false, java.util.List.of("You will be refunded", "71,680x items.")) == 71680, "sell offer");
		check(Orders.cancels(true, java.util.List.of("5x items.")) == 0 && Orders.cancels(false, java.util.List.of("5x missing items.")) == 0, "the other kind");
		check(Orders.cancels(true, java.util.List.of("Cannot cancel order while there are", "goods to claim!")) == 0, "something to claim");
		var o = new Orders(); o.onChat("[Bazaar] Buy Order Setup! 10x Wheat for 50 coins.", 0.01);
		check(o.tracked(read("BUY Wheat", "Order amount: 10x", "Price per unit: 5 coins")) == o.open.getFirst() && o.tracked(read("BUY Wheat", "Order amount: 10x", "Price per unit: 5.1 coins")) == null
				&& o.tracked(read("SELL Wheat", "Offer amount: 10x", "Price per unit: 5 coins")) == null, "the order of a menu's item");
	}
	static void quote() {
		var o = new Orders(); var bids = java.util.List.of(new Data.Level(10, 5, 1), new Data.Level(9, 5, 1)); var asks = java.util.List.of(new Data.Level(12.5, 5, 1)); var book = new Data.Book(asks, bids);
		check(o.quote("Coal", book).equals(new Orders.Quote(10.1, 12.4, false, false)), "just better than the best: " + o.quote("Coal", book));
		check(o.quote("Coal", new Data.Book(java.util.List.of(new Data.Level(10.1, 5, 1)), bids)).equals(new Orders.Quote(10, 10.1, false, false)), "no room in between, so it doesn't trade at once");
		check(o.quote("Coal", new Data.Book(java.util.List.of(new Data.Level(10.2, 5, 1)), bids)).equals(new Orders.Quote(10.1, 10.1, false, false)), "one step of room");
		o.onChat("[Bazaar] Buy Order Setup! 5x Coal for 50 coins.", 0.01);
		check(o.quote("Coal", book).equals(new Orders.Quote(10, 12.4, true, false)) && !o.quote("Wheat", book).ownBuy(), "doesn't beat your own order");
		check(o.quote("Coal", new Data.Book(asks, java.util.List.of(new Data.Level(10, 9, 2)))).buy() == 10.1, "someone else is at that price too");
		check(Flips.plain(412063.5).equals("412063.5") && Flips.plain(13_500_003.0).equals("13500003") && Flips.plain(0.1).equals("0.1") && Flips.plain(1234.96).equals("1235"), "numbers for a sign");
	}
	static Data.Book left(double price, long amount, int orders) { return new Data.Book(java.util.List.of(new Data.Level(9, 5000, 3), new Data.Level(price, amount, orders)), java.util.List.of()); }
	static void follow() {
		long[] now = {10_000_000}; var o = new Orders(); o.clock = () -> now[0]; long later = now[0] + 100_000;
		o.onChat("[Bazaar] Sell Offer Setup! 1,000x Coal for 9,900 coins.", 0.01); var coal = o.open.getFirst();
		o.follow(coal, left(10, 1, 1), now[0] + 60_000); check(!coal.live && coal.traded == 0, "the order book may be older than the order");
		o.follow(coal, left(10, 1000, 1), later); check(coal.live && coal.traded == 0 && coal.progress().isEmpty(), "nothing yet");
		o.follow(coal, left(10, 460, 1), later); check(coal.live && coal.progress().equals("54%"), "alone at this price: " + coal.traded);
		o.follow(coal, left(10, 700, 1), later); check(coal.traded == 540, "never goes back");
		o.follow(coal, left(10, 5000, 1), later); check(!coal.live && coal.traded == 540, "more than yours, so it is someone else's");
		o.follow(coal, left(10, 5000, 2), later); check(!coal.live && coal.traded == 540, "shared, nothing to learn");
		o.follow(coal, left(10, 300, 2), later); check(!coal.live && coal.traded == 700, "shared, but at least 700 are gone");
		o.follow(coal, left(10, 1, 0), later); o.follow(coal, left(11, 1, 1), later); check(coal.traded == 700, "unknown number of orders, or another price");
		coal.rate = 1000; now[0] += 1_800_000; o.follow(coal, left(10, 200, 1), now[0]); o.follow(coal, left(10, 100, 1), now[0]);
		check(o.ledger.measuredHours() == 0.5 && coal.counted == 800 && coal.traded == 900, "counts for the fill speed every half hour");
		o.onChat("[Bazaar] Sell Offer Setup! 1,000x Coal for 9,900 coins.", 0.01); o.follow(coal, left(10, 20, 1), now[0]); check(!coal.live && coal.traded == 900, "two of your own at one price can't be told apart");
		coal.filled = true; o.follow(coal, left(10, 20, 1), now[0]); check(coal.traded == 900, "filled");
	}
	static Data.Book asks(double... v) { var out = new java.util.ArrayList<Data.Level>(); for (int i = 0; i < v.length; i += 2) out.add(new Data.Level(v[i], (long) v[i + 1])); return new Data.Book(out, java.util.List.of()); }
}
