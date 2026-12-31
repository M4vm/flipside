package dev.flipside;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tracks your open orders from Bazaar chat messages and the orders menu. No Minecraft code in here. */
final class Orders {
	static final class Order {
		final boolean buy;
		final int qty;
		final String name;
		double price; // per item, before tax
		double afterTax; // sell offers: per item as chat showed it. 0 for buy orders, -1 if the price didn't come from it
		boolean outbid;
		boolean filled;   // waiting to be claimed, still uses a slot
		boolean dismissed; // outbid banner closed
		boolean alerted;   // you were told that it is outbid
		boolean expired;   // too old, it no longer trades. Only the menu tells
		boolean second;    // only your own other order is better
		boolean matched;   // nobody is better, but someone else has the same price
		boolean exact;     // the price comes from the menu
		boolean found;     // read from the menu, so nobody knows how old it is
		int claimed;       // taken out so far
		int traded;        // bought or sold so far, as far as known
		int counted;       // the part of that the fill speed already knows
		long since;        // when that was, 0 for placedAt
		double rate;       // items per hour the whole bazaar trades on this side, 0 if not known yet
		long placedAt;
		long filledAt;     // 0 if not known
		transient boolean live; // the bazaar's order book shows how much of it is left
		transient long ahead; // items other players have at better prices, which trade before yours
		transient long beside; // items other players have at the same price, while matched

		Order(boolean buy, int qty, String name, double price, long placedAt) {
			this.placedAt = placedAt;
			this.buy = buy;
			this.qty = qty;
			this.name = name;
			this.price = price;
		}

		String describe() {
			return String.format(java.util.Locale.US, "%s %,dx %s at %,.1f", buy ? "buy order" : "sell offer", qty, name, price);
		}

		/** True if someone's price is now better than yours. */
		boolean beaten(double bestBid, double bestAsk) {
			return behind(buy ? bestBid : bestAsk);
		}

		private boolean behind(double other) {
			return buy ? other > price + tolerance() : other < price - tolerance();
		}

		String status() {
			return filled ? "Claim" : expired ? "Expired" : outbid ? "Outbid" : second ? "2nd" : matched ? "Matched" : "Best";
		}

		/** How much has traded, like "86%". Empty if nothing has, as far as known. */
		String progress() {
			return traded <= 0 || filled ? "" : Math.max(1, 100L * traded / qty) + "%";
		}

		/** Like "1,200 ahead, about 8 min": how long it usually takes until you are first again. Empty if unknown. */
		String queue() {
			if (ahead <= 0) return "";
			String items = String.format(java.util.Locale.US, "%,d ahead", ahead);
			if (rate <= 0) return items;
			return items + ", " + Advice.time(Advice.waiting(buy, ahead, rate));
		}

		/** How long the order was up at that moment, or 0 if nobody knows. */
		long age(long at) {
			return found ? 0 : Math.max(0, at - placedAt);
		}

		private long start() {
			return since > 0 ? since : placedAt;
		}

		/** Chat totals are rounded, so prices worked out from them can be off by this much. */
		private double tolerance() {
			return exact ? 0.05 : Math.max(0.05, 1.0 / qty);
		}
	}

	/**
	 * An order as the orders menu shows it. price is before tax. exact and claimExact are false for numbers that were shortened, like 1.4k.
	 * claimable is in items for buy orders and in coins for sell offers. owner is null unless you are in a co-op.
	 */
	record Listed(boolean buy, String name, int qty, double price, int traded, boolean exact, double claimable, boolean claimExact, boolean expired, String owner) {}

	/** What reading the menu changed. tax is the rate your offers show (without the mayor's part), or 0. */
	record Synced(int added, int removed, double tax) {}

	enum What { PLACED, FILLED, DONE, CANCELLED }

	/**
	 * What a chat message was about. DONE is bought or sold: claimed, or instantly. coins is after tax, each before tax, 0 if unknown.
	 * paid is what counted of the sold items cost. took is in ms, 0 if unknown. name is null for a cancelled buy order that can't be told.
	 */
	record Event(What what, boolean buy, String name, int qty, double coins, double each, double paid, int counted, long took) {}

	/** What the last message given to onChat was about, or null if the mod doesn't know it. */
	Event event;

	private static final Pattern PROGRESS = Pattern.compile("^\\[Bazaar\\] [A-Z][a-z]+ing [a-z ]+\\.\\.\\.$");

	/** True for messages that only say something is about to happen, like "Cancelling order...". */
	static boolean progress(String text) {
		return PROGRESS.matcher(text).find();
	}

	private static final Pattern TITLE = Pattern.compile("^(BUY|SELL) (.+)$");
	private static final Pattern AMOUNT = Pattern.compile("^(?:Order|Offer) amount: ([\\d,]+)x");
	private static final Pattern TRADED = Pattern.compile("^Filled: ([\\d,.]+[kMB]?)/\\S+ \\(?([\\d.]+)%");
	private static final Pattern PRICE = Pattern.compile("^Price per unit: ([\\d,.]+) coins?");
	private static final Pattern CLAIMABLE = Pattern.compile("^You have ([\\d,.]+[kMB]?) (?:items?|coins?) to claim");
	private static final Pattern OWNER = Pattern.compile("^By: (?:\\[[^]]+] )?(\\S+)");
	private static final Pattern MISSING = Pattern.compile("([\\d,]+)x missing items?\\b"), BACK = Pattern.compile("([\\d,]+)x items?\\b");
	private static final long SETTLED = 90_000; // Hypixel's data is up to a minute old
	private static final long PART = 30 * 60_000; // an open order counts for the fill speed this often
	private static final int DEEPEST = 30; // the most prices Hypixel sends for one side

	// anchored at the start, so another player's chat line can't fake one
	private static final Pattern SETUP = Pattern.compile("^\\[Bazaar\\] (Buy Order|Sell Offer) Setup! ([\\d,]+)x (.+) for ([\\d,.]+) coins");
	private static final Pattern FILLED = Pattern.compile("^\\[Bazaar\\] Your (Buy Order|Sell Offer) for ([\\d,]+)x (.+) was filled!");
	private static final Pattern CANCEL_SELL = Pattern.compile("^\\[Bazaar\\] Cancelled! Refunded ([\\d,]+)x (.+) from cancelling");
	private static final Pattern CANCEL_BUY = Pattern.compile("^\\[Bazaar\\] Cancelled! Refunded ([\\d,.]+) coins from cancelling");

	static final double DAILY_LIMIT = 15_000_000_000.0;
	private static final Pattern INSTANT = Pattern.compile("^\\[Bazaar\\] (Bought|Sold) ([\\d,]+)x (.+) for ([\\d,.]+[kMB]?) coins");
	/** Turning a filled buy order straight into a sell offer. The coins are the expected profit before tax. */
	private static final Pattern FLIPPED = Pattern.compile("^\\[Bazaar\\] Order Flipped! ([\\d,]+)x (.+) for (-?[\\d,.]+[kMB]?) coins of total expected profit");

	// large amounts are shortened here, like 4.8M
	private static final Pattern CLAIM_BUY = Pattern.compile("^\\[Bazaar\\] Claimed ([\\d,]+)x (.+) worth ([\\d,.]+[kMB]?) coins");
	private static final Pattern CLAIM_SELL = Pattern.compile("^\\[Bazaar\\] Claimed ([\\d,.]+[kMB]?) coins from selling ([\\d,]+)x (.+) at ");

	/** Bazaar tax without a mayor's perk: with no, one or two account upgrades. */
	private static final double[] TAXES = {0.0125, 0.01125, 0.01};

	final Ledger ledger = new Ledger();
	java.util.function.LongSupplier clock = System::currentTimeMillis;
	final List<Order> open = new ArrayList<>();
	private double used;
	private String day = "";
	private Data.Snapshot followed;

	/** Coins counted towards today's limit. Resets at 00:00 GMT. */
	double used() {
		String today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
		if (!today.equals(day)) {
			day = today;
			used = 0;
		}
		return used;
	}

	/**
	 * Chat shows sell offers after tax, so with the wrong tax your own offer looks like someone else's better one.
	 * Returns the tax (without the mayor's part) at which this offer is exactly the best one, or 0 if the price is fine or it can't be told.
	 */
	static double realTax(Order o, double bestAsk, double mayor) {
		if (o.buy || o.afterTax <= 0 || Math.abs(bestAsk - o.price) <= o.tolerance()) return 0;
		for (double tax : TAXES) {
			double price = o.afterTax / (1 - tax * mayor);
			// on cheap items the rates give nearly the same price, so a match there could be another player's offer
			if (Math.abs(price - bestAsk) <= o.tolerance() && Math.abs(price - o.price) > 10 * o.tolerance()) return tax;
		}
		return 0;
	}

	/** Works out the prices of your sell offers again. tax includes the mayor's part. */
	void retax(double tax) {
		for (Order o : open) if (!o.buy && !o.filled && o.afterTax > 0) o.price = Math.round(o.afterTax / (1 - tax) * 10) / 10.0;
	}

	/** True if an item in the orders menu is an order. */
	static boolean isOrder(String title) {
		return TITLE.matcher(clean(title)).find();
	}

	private static String clean(String text) {
		return text.replaceAll("§.", "").strip();
	}

	/** Reads one order from its name and description in the menu, or returns null if it looks different than expected. */
	static Listed listed(String title, List<String> lore) {
		Matcher name = TITLE.matcher(clean(title));
		if (!name.find()) return null;
		int qty = 0, traded = 0;
		double price = 0, claimable = 0;
		boolean exact = true, claimExact = true, expired = false;
		String owner = null;
		for (String raw : lore) {
			String line = clean(raw);
			Matcher m = AMOUNT.matcher(line);
			if (m.find()) qty = (int) number(m.group(1));
			m = PRICE.matcher(line);
			if (m.find()) price = number(m.group(1));
			m = CLAIMABLE.matcher(line);
			if (m.find()) {
				claimable = number(m.group(1));
				claimExact = !Character.isLetter(m.group(1).charAt(m.group(1).length() - 1));
			}
			m = OWNER.matcher(line);
			if (m.find()) owner = m.group(1);
			if (line.equals("Expired!")) expired = true;
			m = TRADED.matcher(line);
			if (!m.find()) continue;
			if (qty == 0) return null; // the amount always comes first
			String shown = m.group(1), percent = m.group(2);
			traded = (int) Math.round(number(shown));
			if (line.endsWith("100%!")) {
				traded = qty;
			} else if (Character.isLetter(shown.charAt(shown.length() - 1))) {
				// both numbers are rounded, take the finer one
				exact = false;
				double unit = number("1" + shown.charAt(shown.length() - 1)), step = percent.contains(".") ? 0.001 : 0.01;
				if (step * qty < unit / 10) traded = (int) Math.round(Double.parseDouble(percent) / 100 * qty);
				traded = Math.min(traded, qty - 1);
			}
		}
		return qty <= 0 || price <= 0 ? null : new Listed(name.group(1).equals("BUY"), name.group(2), qty, price, traded, exact, claimable, claimExact, expired, owner);
	}

	/** Takes over what the open orders menu shows. It must be complete: orders that are not in it are gone. tax includes the mayor's part. */
	Synced sync(List<Listed> menu, String player, double tax, double mayor) {
		long now = clock.getAsLong();
		List<Order> left = new ArrayList<>(open);
		int added = 0;
		double learned = 0;
		for (Listed l : menu) {
			// a wrong tax setting can put the price of an offer off by some percent
			Order o = left.stream().filter(x -> x.buy == l.buy() && x.qty == l.qty() && x.name.equals(l.name()) && Math.abs(x.price / l.price() - 1) < 0.06)
					.min(Comparator.comparingDouble(x -> Math.abs(x.price - l.price()))).orElse(null);
			boolean full = l.traded() >= l.qty();
			double waiting = l.buy() ? l.claimable() : l.claimable() / (l.price() * (1 - tax));
			if (o == null) {
				if (l.owner() != null && !l.owner().equals(player)) continue; // a co-op member's
				o = new Order(l.buy(), l.qty(), l.name(), l.price(), now);
				while (tracked(o.placedAt)) o.placedAt++; // tells partial claims apart
				o.found = true;
				o.since = now;
				o.counted = l.traded();
				o.claimed = (int) Math.clamp(Math.round(l.traded() - waiting), 0, l.qty() - 1);
				open.add(o);
				added++;
			} else {
				left.remove(o);
				if (learned == 0) learned = shownTax(o, l.price(), mayor);
			}
			o.price = l.price();
			o.exact = true;
			o.afterTax = l.buy() ? 0 : -1;
			int traded = l.traded();
			boolean exact = l.exact();
			// what you took out and what waits is the exact number, if it fits the shortened one
			if (!exact && l.buy() && l.claimExact() && Math.abs(o.claimed + waiting - traded) <= 100) {
				traded = o.claimed + (int) waiting;
				exact = true;
			} else if (exact && l.buy() && l.claimExact() && traded - (int) waiting >= 0 && traded - (int) waiting < o.qty) {
				o.claimed = traded - (int) waiting; // also what you claimed on another device
			}
			o.traded = Math.max(traded, o.claimed);
			o.expired = l.expired() && !full;
			if (full) o.filled = true; // if this is news, nobody knows when it happened
			if (full || o.expired) o.outbid = o.second = o.matched = false;
			if (!full && !o.expired && exact && o.rate > 0 && now - o.start() >= PART) {
				measure(o, o.traded);
				o.since = now;
				o.counted = o.traded;
			}
		}
		// the newest order may not be in the menu yet
		left.removeIf(o -> now - o.placedAt < 5000);
		open.removeAll(left);
		return new Synced(added, left.size(), learned);
	}

	private boolean tracked(long placedAt) {
		return open.stream().anyMatch(o -> o.placedAt == placedAt);
	}

	/** The tax at which the coins from chat give the price from the menu, or 0 if it can't be told. */
	private static double shownTax(Order o, double price, double mayor) {
		if (o.buy || o.afterTax <= 0) return 0;
		double found = 0;
		for (double tax : TAXES) {
			if (Math.abs(price * (1 - tax * mayor) - o.afterTax) > Math.max(0.05, 1.0 / o.qty)) continue;
			if (found != 0) return 0; // cheap items fit several rates
			found = tax;
		}
		return found;
	}

	/** Reads from the order book how much of each open order has traded. Does nothing if it has seen this snapshot. */
	void follow(Data.Snapshot bazaar) {
		if (bazaar == followed) return;
		followed = bazaar;
		for (Order o : open) {
			String id = bazaar.idByName().get(o.name);
			if (id != null) follow(o, bazaar.deep().get(id), bazaar.at());
		}
	}

	/** at is when the order book was downloaded. */
	void follow(Order o, Data.Book book, long at) {
		o.live = false;
		// right after placing it, the order book can still be the one from before
		if (o.filled || o.expired || at - o.placedAt < SETTLED) return;
		Data.Level level = (o.buy ? book.bids() : book.asks()).stream().filter(l -> Math.abs(l.price() - o.price) <= o.tolerance())
				.min(Comparator.comparingDouble(l -> Math.abs(l.price() - o.price))).orElse(null);
		if (level == null || level.orders() < 1) return;
		if (open.stream().anyMatch(x -> x != o && !x.filled && x.buy == o.buy && x.name.equals(o.name) && Math.abs(x.price - level.price()) <= x.tolerance())) return;
		if (level.orders() == 1 && level.amount() > o.qty) return; // someone else's
		// alone at this price, what is left there is yours. With others it can't be more than all of it, so at least the rest has traded
		o.traded = Math.max(o.traded, (int) Math.max(0, o.qty - level.amount()));
		o.live = level.orders() == 1;
		long now = clock.getAsLong();
		if (o.live && o.rate > 0 && now - o.start() >= PART) {
			measure(o, o.traded);
			o.since = now;
			o.counted = o.traded;
		}
	}

	/** Compares an order with the bazaar. Returns true if another player is ahead of it. Your own better orders don't count. */
	boolean look(Order o, Data.Book book) {
		o.ahead = 0;
		o.second = false;
		for (Data.Level l : o.buy ? book.bids() : book.asks()) {
			if (!o.behind(l.price())) break; // best first
			long all = 0, rest = 0;
			for (Order x : open) {
				if (x == o || x.filled || x.buy != o.buy || !x.name.equals(o.name) || Math.abs(x.price - l.price()) > x.tolerance()) continue;
				all += x.qty;
				rest += x.qty - x.traded;
			}
			if (all > 0) o.second = true;
			// the bazaar's numbers can be older than what is known about your order
			if (l.amount() > all) o.ahead += l.amount() - rest;
		}
		if (o.ahead > 0) o.second = false;
		o.matched = false;
		o.beside = 0;
		if (o.ahead == 0 && !o.second) match(o, o.buy ? book.bids() : book.asks());
		return o.ahead > 0;
	}

	/** Looks for other players at the price of an order that nobody beats. */
	private void match(Order o, List<Data.Level> levels) {
		for (Data.Level l : levels) {
			if (Math.abs(l.price() - o.price) > o.tolerance()) continue;
			long all = 0, rest = 0;
			int own = 0;
			for (Order x : open) {
				if (x.filled || x.expired || x.buy != o.buy || !x.name.equals(o.name) || Math.abs(x.price - l.price()) > x.tolerance()) continue;
				own++;
				all += x.qty;
				rest += x.qty - x.traded;
			}
			// more than all of yours counts too: right after placing it, yours isn't in the order book yet
			if (l.orders() <= own && l.amount() <= all) continue;
			o.matched = true;
			o.beside += Math.max(0, l.amount() - rest);
		}
	}

	/** The order you follow that the menu shows like this, or null. */
	Order tracked(Listed l) {
		return open.stream().filter(o -> o.buy == l.buy() && o.qty == l.qty() && o.name.equals(l.name()) && Math.abs(o.price - l.price()) < 0.06).findFirst().orElse(null);
	}

	/**
	 * How many items you still miss (buy orders) or get back (sell offers), from the description of "Cancel Order" in the menu "Order options".
	 * 0 if it doesn't say: an order can't be cancelled while there is something to claim.
	 */
	static int cancels(boolean buy, List<String> lore) {
		// a sentence can go over two lines
		Matcher m = (buy ? MISSING : BACK).matcher(clean(String.join(" ", lore)).replaceAll("\\s+", " "));
		return m.find() ? (int) number(m.group(1)) : 0;
	}

	/** Whether to wait or to move this order, or null if it isn't outbid or a price is missing. The two numbers are the items per hour your own orders get. */
	Advice advice(Order o, Data.Book book, double tax, double buying, double selling) {
		if (!o.outbid || o.filled || o.expired || book == null || book.asks().isEmpty() || book.bids().isEmpty()) return null;
		List<Data.Level> side = o.buy ? book.bids() : book.asks();
		boolean longer = side.size() >= DEEPEST && o.behind(side.getLast().price());
		return Advice.of(o, Math.max(1, o.qty - Math.max(o.traded, o.claimed)), longer, quote(o.name, book), o.buy ? 0 : ledger.paid(o.name), tax, buying, selling);
	}

	/** Prices for a new order that is just the best one. If your own order already is, there is no use in beating it, so that is its price. */
	record Quote(double buy, double sell, boolean ownBuy, boolean ownSell) {}

	Quote quote(String name, Data.Book book) {
		double bid = book.bid(), ask = book.ask();
		boolean ownBuy = own(name, true, book.bids()), ownSell = own(name, false, book.asks());
		// without room between them, a better price would trade at once
		boolean room = ask - bid > 0.15;
		return new Quote(ownBuy || !room ? bid : Math.round(bid * 10 + 1) / 10.0, ownSell || !room ? ask : Math.round(ask * 10 - 1) / 10.0, ownBuy, ownSell);
	}

	/**
	 * Items you bought and still have. listed of them are in open sell offers, sold were bought from those but not claimed yet.
	 * each is the price of a new sell offer and value what all of them bring after tax, both NaN if nobody knows a price.
	 */
	record Stock(String name, int qty, double paid, long from, int listed, int sold, double each, double value) {
		double profit() {
			return value - paid;
		}

		/** What you paid for the part that is in no sell offer. */
		double idle() {
			return paid * (qty - listed - sold) / qty;
		}
	}

	/** Your unsold items, the ones with the most coins in them first. books gives the order book for an item's name, or null. */
	List<Stock> stock(java.util.function.Function<String, Data.Book> books, double tax) {
		List<Stock> out = new ArrayList<>();
		for (Ledger.Held h : ledger.held()) {
			int listed = 0, sold = 0;
			double earned = 0;
			for (Order o : open) {
				if (o.buy || !o.name.equals(h.name())) continue;
				// more than you bought here can be on sale, only what was bought counts
				int gone = Math.min(h.qty() - listed - sold, Math.max(0, (o.filled ? o.qty : o.traded) - o.claimed));
				sold += gone;
				earned += gone * o.price;
				if (!o.filled && !o.expired) listed += Math.min(h.qty() - listed - sold, Math.max(0, o.qty - Math.max(o.traded, o.claimed)));
			}
			Data.Book book = books.apply(h.name());
			int left = h.qty() - sold;
			double each = book == null || book.asks().isEmpty() ? Double.NaN : quote(h.name(), book).sell();
			double value = (earned + (left == 0 ? 0 : left * each)) * (1 - tax);
			out.add(new Stock(h.name(), h.qty(), h.paid(), h.from(), listed, sold, each, value));
		}
		out.sort(Comparator.comparingDouble(Stock::paid).reversed().thenComparing(Stock::name));
		return out;
	}

	/** True if the best price is one order, and that is yours. */
	private boolean own(String name, boolean buy, List<Data.Level> levels) {
		if (levels.isEmpty() || levels.getFirst().orders() != 1) return false;
		double best = levels.getFirst().price();
		return open.stream().anyMatch(o -> !o.filled && !o.expired && o.buy == buy && o.name.equals(name) && Math.abs(o.price - best) <= o.tolerance());
	}

	/** Looks at an order again. Returns true if you should be told now that it is outbid: once, and only from this many items ahead. */
	boolean alert(Order o, Data.Book book, double from) {
		boolean beaten = look(o, book);
		if (!o.outbid) o.alerted = false;
		boolean tell = beaten && !o.alerted && o.ahead >= from;
		if (tell) o.alerted = true;
		if (!beaten) o.dismissed = false;
		o.outbid = beaten;
		return tell;
	}

	/** Orders that need you come first. */
	List<Order> sorted() {
		return open.stream().sorted(Comparator.comparingInt(o -> o.outbid ? 0 : o.filled || o.expired ? 1 : 2)).toList();
	}

	private void count(double coins) {
		used = used() + Math.min(coins, 1_000_000_000); // only the first 1B of an order counts
	}

	/** Returns something to tell the player, or null. */
	String onChat(String text, double tax) {
		event = null;
		Matcher m = SETUP.matcher(text);
		if (m.find()) {
			boolean buy = m.group(1).equals("Buy Order");
			int qty = (int) number(m.group(2));
			double each = number(m.group(4)) / qty;
			// sell totals are shown after tax
			Order order = new Order(buy, qty, m.group(3), Math.round((buy ? each : each / (1 - tax)) * 10) / 10.0, clock.getAsLong());
			if (!buy) order.afterTax = each;
			open.add(order);
			count(number(m.group(4)));
			placed(order, number(m.group(4)));
			return "Watching " + order.describe();
		}
		m = INSTANT.matcher(text);
		if (m.find()) {
			int qty = (int) number(m.group(2));
			double coins = number(m.group(4));
			count(coins);
			long now = clock.getAsLong();
			if (m.group(1).equals("Bought")) {
				ledger.bought(m.group(3), qty, coins, now);
				event = new Event(What.DONE, true, m.group(3), qty, coins, coins / qty, 0, 0, 0);
			} else {
				sold(m.group(3), qty, coins, ledger.sold(m.group(3), qty, coins, 0, now), tax);
			}
			return null;
		}
		m = FLIPPED.matcher(text);
		if (m.find()) return flipped((int) number(m.group(1)), m.group(2), number(m.group(3)), tax);
		m = FILLED.matcher(text);
		if (m.find()) {
			boolean buy = m.group(1).equals("Buy Order");
			int qty = (int) number(m.group(2));
			String name = m.group(3);
			event = new Event(What.FILLED, buy, name, qty, 0, 0, 0, 0, 0);
			open.stream().filter(o -> !o.filled && o.buy == buy && o.qty == qty && o.name.equals(name)).findFirst()
					.ifPresent(o -> {
						o.filled = true;
						o.outbid = o.second = o.matched = false;
						o.traded = qty;
						o.filledAt = clock.getAsLong();
						event = new Event(What.FILLED, buy, name, qty, o.price * qty * (buy ? 1 : 1 - tax), o.price, 0, 0, o.age(o.filledAt));
						measure(o, qty);
					});
			return null;
		}
		m = CLAIM_BUY.matcher(text);
		if (m.find()) {
			int qty = (int) number(m.group(1));
			Order order = claimed(true, qty, m.group(2));
			long at = order == null ? clock.getAsLong() : order.placedAt;
			double coins = exact(m.group(3), order == null ? 0 : order.price * qty);
			ledger.bought(m.group(2), qty, coins, at);
			event = new Event(What.DONE, true, m.group(2), qty, coins, coins / qty, 0, 0, order == null ? 0 : order.age(order.filledAt > 0 ? order.filledAt : clock.getAsLong()));
			return null;
		}
		m = CLAIM_SELL.matcher(text);
		if (m.find()) {
			int qty = (int) number(m.group(2));
			Order order = claimed(false, qty, m.group(3));
			double coins = exact(m.group(1), order == null ? 0 : order.price * qty * (1 - tax));
			sold(m.group(3), qty, coins, ledger.sold(m.group(3), qty, coins, order == null ? 0 : order.placedAt, clock.getAsLong()), tax);
			return null;
		}
		m = CANCEL_SELL.matcher(text);
		if (m.find()) {
			String name = m.group(2);
			int left = (int) number(m.group(1));
			event = new Event(What.CANCELLED, false, name, left, 0, 0, 0, 0, 0);
			// what is left should be what wasn't claimed. If not, the name has to do
			open.stream().filter(o -> !o.filled && !o.buy && o.name.equals(name) && o.qty >= left)
					.min(Comparator.comparing(o -> o.qty - o.claimed != left)).ifPresent(o -> {
						open.remove(o);
						measure(o, o.qty - left);
					});
			return null;
		}
		m = CANCEL_BUY.matcher(text);
		if (m.find()) {
			// this message has no item name: match on the refunded amount
			double coins = number(m.group(1));
			List<Order> matches = open.stream()
					.filter(o -> !o.filled && o.buy && Math.abs(o.price * (o.qty - o.claimed) - coins) <= Math.max(1, coins * 0.001)).toList();
			if (matches.size() == 1) {
				Order o = matches.getFirst();
				open.remove(o);
				measure(o, o.claimed);
				event = new Event(What.CANCELLED, true, o.name, o.qty - o.claimed, coins, o.price, 0, 0, 0);
				return null;
			}
			event = new Event(What.CANCELLED, true, null, 0, coins, 0, 0, 0, 0);
			return "Not sure which buy order you cancelled. Open your bazaar orders once and the list is right again.";
		}
		return null;
	}

	private void placed(Order o, double coins) {
		double paid = o.buy ? 0 : ledger.paid(o.name);
		event = new Event(What.PLACED, o.buy, o.name, o.qty, coins, o.price, paid * o.qty, paid > 0 ? o.qty : 0, 0);
	}

	private void sold(String name, int qty, double coins, Ledger.Sale known, double tax) {
		event = new Event(What.DONE, false, name, qty, coins, coins / qty / (1 - tax), known == null ? 0 : known.cost(), known == null ? 0 : known.qty(),
				known == null ? 0 : known.to() - known.from());
	}

	/** Remembers how much of an order traded while it was up. Relisting ends one order and starts the next, so every part counts. */
	private void measure(Order o, int traded) {
		ledger.measured(o.name, o.buy, (clock.getAsLong() - o.start()) / 3_600_000.0, Math.max(0, traded - o.counted), o.rate);
	}

	/** Finds the order a claim belongs to, or null. It frees its slot once everything is claimed. */
	private Order claimed(boolean buy, int qty, String name) {
		// also orders that are partly filled, or were filled while you were offline
		Order order = open.stream().filter(o -> o.buy == buy && o.name.equals(name) && o.qty - o.claimed >= qty)
				.min(Comparator.comparing((Order o) -> !o.filled).thenComparing(o -> o.qty - o.claimed != qty)).orElse(null);
		if (order == null) return null;
		order.claimed += qty;
		order.traded = Math.max(order.traded, order.claimed);
		if (order.claimed >= order.qty) open.remove(order);
		return order;
	}

	private String flipped(int qty, String name, double profit, double tax) {
		Order bought = claimed(true, qty, name);
		if (bought == null) return "You flipped an order the mod didn't see, so its profit isn't counted.";
		ledger.bought(name, qty, bought.price * qty, bought.placedAt);
		Order offer = new Order(false, qty, name, Math.round((bought.price + profit / qty) * 10) / 10.0, clock.getAsLong());
		offer.afterTax = -1;
		// partial claims are told apart by this time, so it must be different for each order
		while (tracked(offer.placedAt)) offer.placedAt++;
		open.add(offer);
		count(offer.price * qty * (1 - tax));
		placed(offer, offer.price * qty * (1 - tax));
		return "Watching " + offer.describe();
	}

	/** Chat shortens large amounts. The order's own numbers are more exact, if they agree with it. */
	private static double exact(String shown, double known) {
		double coins = number(shown);
		return Character.isLetter(shown.charAt(shown.length() - 1)) && Math.abs(known / coins - 1) < 0.02 ? known : coins;
	}

	private record State(List<Order> open, double used, String day) {}

	/** Writes to a temporary file first, so a crash can't leave a half-written one. */
	void save(java.nio.file.Path file) throws java.io.IOException {
		java.nio.file.Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		java.nio.file.Files.writeString(temp, new com.google.gson.Gson().toJson(new State(open, used, day)));
		java.nio.file.Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
	}

	/** Forgets everything and loads this file, for another profile. keepUsed: today's limit stays, it is the same for all profiles. */
	void change(java.nio.file.Path file, boolean keepUsed) throws java.io.IOException {
		double usedNow = used;
		String dayNow = day;
		open.clear();
		followed = null;
		used = 0;
		day = "";
		try {
			load(file);
		} finally {
			if (keepUsed) {
				used = usedNow;
				day = dayNow;
			}
		}
	}

	void load(java.nio.file.Path file) throws java.io.IOException {
		if (!java.nio.file.Files.exists(file)) return;
		State state = new com.google.gson.Gson().fromJson(java.nio.file.Files.readString(file), State.class);
		if (state == null) return;
		if (state.open() != null) open.addAll(state.open());
		// offers saved before afterTax existed: nearly all of them used the default tax
		for (Order o : open) if (!o.buy && o.afterTax == 0) o.afterTax = o.price * (1 - TAXES[0]);
		used = state.used();
		day = state.day() == null ? "" : state.day();
	}

	private static double number(String s) {
		double unit = s.endsWith("k") ? 1e3 : s.endsWith("M") ? 1e6 : s.endsWith("B") ? 1e9 : 1;
		return Double.parseDouble(unit == 1 ? s.replace(",", "") : s.substring(0, s.length() - 1).replace(",", "")) * unit;
	}

	/** The mod was called Bazaar Flips before. Moves its settings, orders and profit to the new names, never over newer files. */
	static void adoptOldFiles(java.nio.file.Path config) {
		for (String end : new String[] {".properties", "-state.json", "-profit.json"}) {
			var old = config.resolve("bazaarflips" + end);
			var now = config.resolve("flipside" + end);
			try {
				if (java.nio.file.Files.exists(old) && !java.nio.file.Files.exists(now)) java.nio.file.Files.move(old, now);
			} catch (java.io.IOException e) {
				System.err.println("[Flipside] could not take over " + old + ": " + e);
			}
		}
	}
}
