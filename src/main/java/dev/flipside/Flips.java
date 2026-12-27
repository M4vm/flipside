package dev.flipside;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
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
import java.util.Map;

/**
 * Market data and formulas. No Minecraft code in here.
 * Price history comes from SkyCofl: https://sky.coflnet.com/data
 */
public final class Flips {
	private static final int MAX_ORDER = 71_680;
	private static final double HANDLING = 0.5; // hours a flip costs on top of waiting, from the ranking replay
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private static volatile Map<String, String> names;
	private static volatile Map<String, Look> looks = Map.of();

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

	/** qty is for the ranking, so at most maxHours of trades. most is only what the bazaar or the NPC allows. */
	public record Flip(String id, double ask, double buyAt, double sellAt, double profit,
			int qty, int most, double hours, double score) {
		Flip withScore(double s) {
			return new Flip(id, ask, buyAt, sellAt, profit, qty, most, hours, s);
		}
	}

	/** Returns null if the product is not worth flipping with these settings. */
	static Flip analyse(String id, JsonObject product, Settings s) {
		// Hypixel's names are reversed: sell_summary = buy orders, buy_summary = sell offers
		JsonArray bids = product.getAsJsonArray("sell_summary");
		JsonArray asks = product.getAsJsonArray("buy_summary");
		if (bids == null || asks == null || bids.isEmpty() || asks.isEmpty()) return null;

		double bid = 0;
		for (JsonElement o : bids) bid = Math.max(bid, o.getAsJsonObject().get("pricePerUnit").getAsDouble());
		double ask = Double.MAX_VALUE;
		for (JsonElement o : asks) ask = Math.min(ask, o.getAsJsonObject().get("pricePerUnit").getAsDouble());

		JsonObject q = product.getAsJsonObject("quick_status");
		double instantSells = q.get("sellMovingWeek").getAsDouble() / 168; // fills your buy order
		double instantBuys = q.get("buyMovingWeek").getAsDouble() / 168;   // fills your sell offer
		if (Math.min(instantSells, instantBuys) < s.minHourly()) return null;
		return plan(id, new Market.Price(bid, ask, instantSells, instantBuys), s);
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
		return new Flip(id, ask, buyAt, sellAt, profit, qty, MAX_ORDER, hours, profit * qty / (hours + HANDLING));
	}

	/** Returns the flip with a risk-adjusted score, or null if the history rejects it. */
	static Flip checkHistory(Flip f, JsonArray history, Settings s) {
		List<JsonObject> points = new ArrayList<>();
		for (JsonElement e : history) {
			JsonObject h = e.getAsJsonObject();
			if (positive(h, "buy") && positive(h, "sell")) points.add(h);
		}
		if (points.size() < 24) return null;
		points.sort(Comparator.comparing((JsonObject h) -> h.get("timestamp").getAsString()));

		double[] asks = points.stream().mapToDouble(h -> h.get("buy").getAsDouble()).toArray();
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
		double score = (f.profit() - penalty) * f.qty() / (f.hours() + HANDLING);
		return score > 0 ? f.withScore(score) : null;
	}

	/** Blocking: call from a background thread. Takes about 40 s because of SkyCofl's rate limit. */
	public static List<Flip> scan(Settings s, Filter filter) throws IOException, InterruptedException {
		JsonObject products = get("https://api.hypixel.net/v2/skyblock/bazaar")
				.getAsJsonObject().getAsJsonObject("products");
		List<Flip> candidates = new ArrayList<>();
		for (var entry : products.entrySet()) {
			Flip f = analyse(entry.getKey(), entry.getValue().getAsJsonObject(), s);
			if (f != null && filter.takes(f, s.coins())) candidates.add(f);
		}
		candidates.sort(Comparator.comparingDouble(Flip::score).reversed());

		List<Flip> checked = new ArrayList<>();
		java.util.Set<String> marked = new java.util.HashSet<>();
		for (Flip f : candidates.subList(0, Math.min(candidates.size(), s.top() * 3))) {
			try {
				String id = URLEncoder.encode(f.id(), StandardCharsets.UTF_8);
				JsonArray week = get("https://sky.coflnet.com/api/bazaar/" + id + "/history/week").getAsJsonArray();
				Data.remember(f.id(), Data.Range.WEEK, week);
				Flip ok = checkHistory(f, week, s);
				if (ok == null) continue;
				Inflation.Check check = Inflation.check(f.ask(), f.buyAt() - 0.1, Data.points(week));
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
		JsonObject products = get("https://api.hypixel.net/v2/skyblock/bazaar")
				.getAsJsonObject().getAsJsonObject("products");
		Map<String, Data.Book> found = new HashMap<>();
		for (var entry : products.entrySet()) {
			String name = chatName(entry.getKey());
			if (!wanted.contains(name)) continue;
			JsonObject product = entry.getValue().getAsJsonObject();
			found.put(name, Data.book(product));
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

	/** Live prices for every product. */
	static Map<String, Market.Price> prices() throws IOException, InterruptedException {
		JsonObject products = get("https://api.hypixel.net/v2/skyblock/bazaar")
				.getAsJsonObject().getAsJsonObject("products");
		Map<String, Market.Price> out = new HashMap<>();
		for (var entry : products.entrySet()) {
			JsonObject product = entry.getValue().getAsJsonObject();
			JsonArray bids = product.getAsJsonArray("sell_summary"), asks = product.getAsJsonArray("buy_summary");
			if (bids == null || asks == null || bids.isEmpty() || asks.isEmpty()) continue;
			double bid = 0, ask = Double.MAX_VALUE;
			for (JsonElement o : bids) bid = Math.max(bid, o.getAsJsonObject().get("pricePerUnit").getAsDouble());
			for (JsonElement o : asks) ask = Math.min(ask, o.getAsJsonObject().get("pricePerUnit").getAsDouble());
			JsonObject q = product.getAsJsonObject("quick_status");
			out.put(entry.getKey(), new Market.Price(bid, ask,
					q.get("sellMovingWeek").getAsDouble() / 168, q.get("buyMovingWeek").getAsDouble() / 168));
		}
		return out;
	}

	static Map<String, Double> npcPrices() throws IOException, InterruptedException {
		Map<String, Double> out = new HashMap<>();
		for (JsonElement e : get("https://api.hypixel.net/v2/resources/skyblock/items")
				.getAsJsonObject().getAsJsonArray("items")) {
			JsonObject item = e.getAsJsonObject();
			if (item.has("npc_sell_price")) out.put(item.get("id").getAsString(), item.get("npc_sell_price").getAsDouble());
		}
		return out;
	}

	/** In-game name to show and search for. */
	public static synchronized String name(String id) {
		if (names == null) {
			try {
				Map<String, String> loaded = new HashMap<>();
				Map<String, Look> seen = Look.bundled(); // the list goes over it
				for (JsonElement e : get("https://api.hypixel.net/v2/resources/skyblock/items")
						.getAsJsonObject().getAsJsonArray("items")) {
					JsonObject item = e.getAsJsonObject();
					loaded.put(item.get("id").getAsString(), plainName(item.get("name").getAsString()));
					Look look = Look.of(item);
					if (look != null) seen.put(item.get("id").getAsString(), look);
				}
				looks = seen;
				names = loaded;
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

	static JsonElement get(String url) throws IOException, InterruptedException {
		if (url.startsWith("https://sky.coflnet.com/")) throttle();
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.header("User-Agent", "flipside/0.4").timeout(Duration.ofSeconds(20)).build();
		HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode() + " from " + request.uri().getHost());
		return JsonParser.parseString(response.body());
	}
}
