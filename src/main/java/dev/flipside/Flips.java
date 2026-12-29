package dev.flipside;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Market data and formulas. No Minecraft code in here.
 * Price history comes from SkyCofl: https://sky.coflnet.com/data
 */
public final class Flips {
	static final int MAX_ORDER = 71_680;
	static final double HANDLING = 0.5; // hours a flip costs on top of waiting, from the ranking replay
	private static final double LOAD = 1 / 60.0; // hours to claim a full inventory and to craft, sell or offer it. A guess
	private static final int SLOTS = 36;
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private static final long DAY_MS = 24 * 3_600_000;
	private static volatile Map<String, String> names;
	private static volatile Map<String, Look> looks = Map.of();
	private static Map<String, Double> npcPrices = Map.of();
	private static volatile java.util.Set<String> single = java.util.Set.of(); // items that don't stack
	private static long itemsUntil; // when to ask for a newer item list

	public record Settings(double coins, int slots, double tax, double share, double maxHours,
			double minHourly, double risk, double maxZ, int top, Ledger.Speeds speeds) {
		/** Every item gets the same share. */
		public Settings(double coins, int slots, double tax, double share, double maxHours, double minHourly, double risk, double maxZ, int top) {
			this(coins, slots, tax, share, maxHours, minHourly, risk, maxZ, top, null);
		}

		Settings withTax(double t) {
			return new Settings(coins, slots, t, share, maxHours, minHourly, risk, maxZ, top, speeds);
		}

		Settings withSpeeds(Ledger.Speeds measured) {
			return new Settings(coins, slots, tax, share, maxHours, minHourly, risk, maxZ, top, measured);
		}

		/** The part of an item's trades your buy order or sell offer gets. May wait for the item names. */
		double share(String id, boolean buy) {
			return speeds == null ? share : speeds.share(chatName(id), buy);
		}

		/** How many items all the coins can pay for. */
		int affordable(double each) {
			return (int) (coins / each);
		}

		Settings withCoins(double c) {
			return new Settings(c, slots, tax, share, maxHours, minHourly, risk, maxZ, top, speeds);
		}

		/** How many items a scan looks at closely. Some of them drop out, and a short list should still have the best ones. */
		int looked() {
			return Math.max(36, top * 3);
		}

		Settings withTop(int t) {
			return new Settings(coins, slots, tax, share, maxHours, minHourly, risk, maxZ, t, speeds);
		}

		/** The next higher (by = 1) or lower (by = -1) choice. now doesn't have to be one of them. */
		static double step(double[] choices, double now, int by) {
			for (int i = 0; i < choices.length; i++) {
				double c = choices[by > 0 ? i : choices.length - 1 - i];
				if (by > 0 ? c > now + 1e-9 : c < now - 1e-9) return c;
			}
			return now;
		}

		/** No limit on how long a flip may take. */
		Settings anyTime() {
			return new Settings(coins, slots, tax, share, Double.MAX_VALUE, minHourly, risk, maxZ, top, speeds);
		}
	}

	/** Which flips the player wants to see. 0 means no limit. */
	record Filter(java.util.Set<String> hidden, double minProfit, double minPrice, double maxPrice) {
		/** The profit is the one the plan shows: with all the coins, not only what trades within maxHours. */
		boolean takes(Flip f, double coins) {
			return !hidden.contains(f.id()) && f.buyAt() >= minPrice && (maxPrice <= 0 || f.buyAt() <= maxPrice)
					&& f.profit() * Math.min(f.most(), (int) (coins / f.buyAt())) >= minProfit;
		}

		boolean limits() {
			return minProfit > 0 || minPrice > 0 || maxPrice > 0;
		}
	}

	/** qty is for the ranking, so at most maxHours of trades. most is only what the bazaar or the NPC allows. work is the hours you are busy with it. */
	public record Flip(String id, double ask, double buyAt, double sellAt, double profit,
			int qty, int most, double hours, double score, double work) {
		public Flip(String id, double ask, double buyAt, double sellAt, double profit, int qty, int most, double hours, double score) {
			this(id, ask, buyAt, sellAt, profit, qty, most, hours, score, HANDLING);
		}

		/** With the coins per hour of waiting and work as the score. */
		static Flip of(String id, double ask, double buyAt, double sellAt, double profit, int qty, int most, double hours, double work) {
			return new Flip(id, ask, buyAt, sellAt, profit, qty, most, hours, profit * qty / (hours + work), work);
		}

		Flip withScore(double s) {
			return new Flip(id, ask, buyAt, sellAt, profit, qty, most, hours, s, work);
		}
	}

	/** Hours it takes to carry this many items through your inventory. */
	static double carrying(String id, double items) {
		return items / (SLOTS * stack(id)) * LOAD;
	}

	/** How many of an item fit in one slot. 64 until the item list has loaded. */
	static int stack(String id) {
		return id.startsWith("ENCHANTMENT_") || single.contains(id) ? 1 : 64;
	}

	/** Returns null if the product is not worth flipping with these settings. */
	static Flip analyse(String id, Market.Price p, Settings s) {
		return Math.min(p.sellsPerHour(), p.buysPerHour()) < s.minHourly() ? null : plan(id, p, s);
	}

	/** One flip at these prices: how many, how long and what it earns. Null if it earns nothing or not even one is possible. */
	static Flip plan(String id, Market.Price p, Settings s) {
		double ask = p.ask(), buyAt = p.bid() + 0.1, sellAt = ask - 0.1;
		double profit = sellAt * (1 - s.tax()) - buyAt;
		if (profit <= 0) return null;

		double hoursPerItem = 1 / (s.share(id, true) * p.sellsPerHour()) + 1 / (s.share(id, false) * p.buysPerHour());
		int qty = (int) Math.min(Math.min(MAX_ORDER, s.affordable(buyAt)), s.maxHours() / hoursPerItem);
		if (qty < 1) return null;
		double hours = qty * hoursPerItem;
		return Flip.of(id, ask, buyAt, sellAt, profit, qty, MAX_ORDER, hours, HANDLING);
	}

	/** Returns the flip with a risk-adjusted score, or null if the history rejects it. */
	static Flip checkHistory(Flip f, List<Data.Point> history, Settings s) {
		double[] asks = history.stream().filter(p -> p.bid() > 0).mapToDouble(Data.Point::price).toArray();
		if (asks.length < 24) return null;
		double median = median(asks);
		double mad = median(Arrays.stream(asks).map(x -> Math.abs(x - median)).toArray());
		double z = (f.ask() - median) / Math.max(1.4826 * mad, 0.01 * median);
		if (z > s.maxZ()) return null;

		double[] returns = new double[asks.length - 1];
		for (int i = 0; i < returns.length; i++) returns[i] = Math.log(asks[i + 1] / asks[i]);
		double mean = Arrays.stream(returns).average().orElse(0);
		double variance = Arrays.stream(returns).map(r -> (r - mean) * (r - mean)).average().orElse(0);
		double sigma = Math.sqrt(variance) / Math.sqrt(2); // 2 h samples -> hourly

		double penalty = s.risk() * sigma * f.buyAt() * Math.sqrt(f.hours());
		double score = (f.profit() - penalty) * f.qty() / (f.hours() + f.work());
		return score > 0 ? f.withScore(score) : null;
	}

	/** Blocking: call from a background thread. Takes about 40 s for 12 flips because of SkyCofl's rate limit, less if histories are saved. */
	public static List<Flip> scan(Settings s, Filter filter) throws IOException, InterruptedException {
		List<Flip> candidates = new ArrayList<>();
		for (var entry : Data.latest().prices().entrySet()) {
			Flip f = analyse(entry.getKey(), entry.getValue(), s);
			if (f != null && filter.takes(f, s.coins())) candidates.add(f);
		}
		candidates.sort(Comparator.comparingDouble(Flip::score).reversed());
		return checked(candidates, Data.latest().prices(), s);
	}

	/** Blocking. Takes the best of these flips after a look at the past week of the items they sell: jumpy prices lower a flip, marked ones count half. */
	static List<Flip> checked(List<Flip> candidates, Map<String, Market.Price> prices, Settings s) throws InterruptedException {
		List<Flip> checked = new ArrayList<>();
		java.util.Set<String> marked = new java.util.HashSet<>();
		for (Flip f : candidates.subList(0, Math.min(candidates.size(), s.looked()))) {
			try {
				List<Data.Point> week = Data.weekNow(f.id());
				Flip ok = checkHistory(f, week, s);
				if (ok == null) continue;
				Inflation.Check check = Inflation.check(f.ask(), prices.get(f.id()).bid(), week);
				if (check != null && check.collapsed()) continue;
				checked.add(ok);
				if (check != null && check.level() != Inflation.Level.NORMAL) marked.add(f.id());
			} catch (IOException | RuntimeException e) {
				// no usable history: leave the item out rather than trust it
			}
		}
		return best(checked, marked, s.top());
	}

	/** Coins per item for a buy order and a sell offer that are just the best ones, after tax. */
	static double profit(double ask, double bid, double tax) {
		return (ask - 0.1) * (1 - tax) - (bid + 0.1);
	}

	/** Best first. Marked items count half: their prices often fall before you can sell, but their margins are wide. */
	static List<Flip> best(List<Flip> flips, java.util.Set<String> marked, int top) {
		return flips.stream().sorted(Comparator.comparingDouble((Flip f) -> f.score() * (marked.contains(f.id()) ? 0.5 : 1)).reversed()).limit(top).toList();
	}

	/** Buy orders and sell offers for each in-game name, for checking your orders. */
	static Map<String, Data.Book> books(java.util.Collection<String> wanted) throws IOException, InterruptedException {
		Data.Snapshot live = Data.latest();
		Map<String, Data.Book> found = new HashMap<>();
		for (String name : wanted) {
			String id = live.idByName().get(name);
			if (id != null) found.put(name, live.deep().get(id));
		}
		return found;
	}

	/** Like name(), but keeps an enchantment's level, as chat messages do. */
	static String chatName(String id) {
		if (!id.startsWith("ENCHANTMENT_")) return name(id);
		String[] roman = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
		int level = Integer.parseInt(id.substring(id.lastIndexOf('_') + 1));
		return guessName(id) + " " + (level >= 1 && level <= 10 ? roman[level - 1] : String.valueOf(level));
	}

	/** Like chatName(), but never waits for the network, so it is safe to call while drawing. */
	static String shownName(String id) {
		Map<String, String> loaded = names;
		if (id.startsWith("ENCHANTMENT_") || loaded == null) return id.startsWith("ENCHANTMENT_") ? chatName(id) : guessName(id);
		return loaded.getOrDefault(id, guessName(id));
	}

	/** The item's icon, or null if it is unknown or the item list hasn't loaded yet. Never waits. */
	static Look look(String id) {
		return id.startsWith("ENCHANTMENT_") ? Look.BOOK : looks.get(id);
	}

	/** What NPCs pay for each item. Blocking. */
	static synchronized Map<String, Double> npcPrices() throws IOException, InterruptedException {
		if (System.currentTimeMillis() >= itemsUntil) loadItems();
		return npcPrices;
	}

	static synchronized void forgetItems() {
		itemsUntil = 0;
	}

	/** Hypixel's item list, 5 MB: from the disk if it was checked in the last day, else only downloaded if it changed. */
	private static synchronized void loadItems() throws IOException, InterruptedException {
		String url = "https://api.hypixel.net/v2/resources/skyblock/items";
		long now = System.currentTimeMillis();
		Cache.Entry saved = Cache.read("items");
		if (saved != null && saved.fresh(now)) {
			useItems(saved.body());
			itemsUntil = saved.expires();
			return;
		}
		Reply reply;
		try {
			reply = fetch(url, saved == null ? "" : saved.modified());
		} catch (IOException e) {
			if (saved == null) throw e;
			useItems(saved.body()); // an old list is better than none
			itemsUntil = now + 600_000;
			return;
		}
		String body = reply.changed() ? reply.body() : saved.body();
		useItems(body);
		itemsUntil = now + DAY_MS;
		Cache.write("items", new Cache.Entry(body, now, itemsUntil, reply.changed() ? reply.modified() : saved.modified()));
	}

	private static void useItems(String body) throws IOException {
		Map<String, String> loaded = new HashMap<>();
		Map<String, Look> seen = Look.bundled(); // the list goes over it
		Map<String, Double> npc = new HashMap<>();
		java.util.Set<String> alone = new java.util.HashSet<>();
		for (JsonElement e : JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("items")) {
			JsonObject item = e.getAsJsonObject();
			String id = item.get("id").getAsString();
			loaded.put(id, plainName(item.get("name").getAsString()));
			Look look = Look.of(item);
			if (look != null) seen.put(id, look);
			if (item.has("unstackable") && item.get("unstackable").getAsBoolean()) alone.add(id);
			if (item.has("npc_sell_price")) npc.put(id, item.get("npc_sell_price").getAsDouble());
		}
		looks = seen;
		npcPrices = npc;
		single = alone;
		names = loaded;
	}

	/** In-game name to show and search for. */
	public static synchronized String name(String id) {
		if (names == null) {
			try {
				loadItems();
			} catch (IOException | RuntimeException e) {
				return guessName(id);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return guessName(id);
			}
		}
		String known = names.get(id);
		return known != null ? known : guessName(id);
	}

	/** Hypixel's item list has colour codes in some names, as §c or %%red%%. */
	static String plainName(String name) {
		return name.replaceAll("§.|%%[a-z_]+%%", "");
	}

	static String guessName(String id) {
		String book = id.startsWith("ENCHANTMENT_") ? Books.name(id) : null;
		if (book != null) return book;
		if (id.startsWith("ENCHANTMENT_")) id = id.substring(12).replaceFirst("^ULTIMATE_", "").replaceFirst("_\\d+$", "");
		else if (id.startsWith("ESSENCE_")) id = id.substring(8) + "_ESSENCE";
		else if (id.startsWith("SHARD_")) id = id.substring(6) + "_SHARD";
		StringBuilder out = new StringBuilder();
		for (String word : id.split("[_:]")) {
			if (word.isEmpty()) continue;
			if (!out.isEmpty()) out.append(' ');
			out.append(word.charAt(0)).append(word.substring(1).toLowerCase(java.util.Locale.ROOT));
		}
		return out.toString();
	}

	static boolean positive(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() && o.get(key).getAsDouble() > 0;
	}

	static String number(double v) {
		return Math.abs(v - Math.rint(v)) < 0.05 ? String.format(Locale.US, "%,.0f", v) : String.format(Locale.US, "%,.1f", v);
	}

	static String price(double v) {
		return String.format(Locale.US, "%,.1f", v);
	}

	static String compact(double v) {
		double a = Math.abs(v);
		// from where it would round up to the next unit
		if (a >= 999.95e6) return String.format(Locale.US, "%.1fB", v / 1e9);
		if (a >= 999_500) return String.format(Locale.US, "%.1fM", v / 1e6);
		if (a >= 1e4) return String.format(Locale.US, "%.0fk", v / 1e3);
		return number(Math.round(v));
	}

	static String signed(double v) {
		return (Math.round(v) > 0 ? "+" : "") + compact(v);
	}

	/** A price as you would type it into a sign: no commas, and a decimal only if there is one. */
	static String plain(double price) {
		long tenths = Math.round(price * 10);
		return tenths % 10 == 0 ? String.valueOf(tenths / 10) : tenths / 10 + "." + tenths % 10;
	}

	static double median(double[] values) {
		double[] v = values.clone();
		Arrays.sort(v);
		int n = v.length;
		return n % 2 == 1 ? v[n / 2] : (v[n / 2 - 1] + v[n / 2]) / 2;
	}

	private static long lastCofl;

	private static synchronized void throttle() throws InterruptedException {
		long wait = lastCofl + 1100 - System.currentTimeMillis();
		if (wait > 0) Thread.sleep(wait);
		lastCofl = System.currentTimeMillis();
	}

	/** changed is false if the server says that nothing changed since the date that was sent, there is no body then. */
	record Reply(String body, String modified, boolean changed) {}

	static JsonElement get(String url) throws IOException, InterruptedException {
		return JsonParser.parseString(fetch(url, "").body());
	}

	/** since is the date of a saved reply, or empty. Java doesn't ask for compressed replies by itself: the bazaar is 0.5 MB with and 3.7 MB without. */
	static Reply fetch(String url, String since) throws IOException, InterruptedException {
		if (url.startsWith("https://sky.coflnet.com/")) throttle();
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
				.header("User-Agent", "flipside/0.4").header("Accept-Encoding", "gzip").timeout(Duration.ofSeconds(20));
		if (!since.isEmpty()) request.header("If-Modified-Since", since);
		HttpResponse<byte[]> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
		if (response.statusCode() == 304 && !since.isEmpty()) return new Reply("", since, false);
		if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode() + " from " + response.uri().getHost());
		byte[] body = response.body();
		if (response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")) {
			try (var in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(body))) {
				body = in.readAllBytes();
			}
		}
		return new Reply(new String(body, StandardCharsets.UTF_8), response.headers().firstValue("Last-Modified").orElse(""), true);
	}
}
