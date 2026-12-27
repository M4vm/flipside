package dev.flipside;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Cached market data for the terminal. Nothing here blocks the game. No Minecraft code. */
final class Data {
	enum Range {
		HOUR("1H", "hour", 60_000), DAY("1D", "day", 300_000), WEEK("1W", "week", 1_800_000), MONTH("1M", null, 3_600_000);

		final String label, path;
		final long ttl;

		Range(String label, String path, long ttl) {
			this.label = label;
			this.path = path;
			this.ttl = ttl;
		}
	}

	/** price is the lowest sell offer, bid the highest buy order, traded the items bought in 7 days (0 if unknown). */
	record Point(String time, double price, double bid, double high, double low, double volume, double traded) {}

	record Candle(String time, double open, double close, double bid, double high, double low, double volume) {}

	record Level(double price, long amount) {}

	/** asks and bids are best first. */
	record Book(List<Level> asks, List<Level> bids) {
		double ask() {
			return asks.isEmpty() ? Double.MAX_VALUE : asks.getFirst().price();
		}

		double bid() {
			return bids.isEmpty() ? 0 : bids.getFirst().price();
		}
	}

	record Snapshot(long at, Map<String, Market.Price> prices, Map<String, Book> books, Map<String, String> idByName) {}

	private record Cached(List<Point> points, long expires) {}

	/** The last filled week, only the item that is shown needs one. */
	private record Filled(List<Point> week, List<Point> day, List<Point> points) {}

	private static final Map<String, Cached> HISTORY = new ConcurrentHashMap<>();
	private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
	private static final LinkedBlockingDeque<Runnable> QUEUE = new LinkedBlockingDeque<>();
	private static final ExecutorService HISTORY_WORKER = worker("flipside-history", QUEUE);
	private static final ExecutorService LIVE_WORKER = worker("flipside-live", new LinkedBlockingDeque<>());
	private static final DateTimeFormatter SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
	private static volatile Filled filled;
	private static volatile Snapshot snapshot;
	private static volatile List<Forecast.Term> terms;
	private static volatile long termsNext;
	private static volatile long snapshotTried;

	private static ExecutorService worker(String name, LinkedBlockingDeque<Runnable> queue) {
		ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, queue, task -> {
			Thread thread = new Thread(task, name);
			thread.setDaemon(true);
			return thread;
		});
		pool.prestartAllCoreThreads();
		return pool;
	}

	/** Latest live prices, or null before the first load. Refreshes itself every 15 s while asked. */
	static Snapshot live() {
		long now = System.currentTimeMillis();
		if (now - snapshotTried > 15_000) {
			snapshotTried = now;
			LIVE_WORKER.execute(() -> {
				try {
					snapshot = parse(Flips.get("https://api.hypixel.net/v2/skyblock/bazaar").getAsJsonObject(), true);
				} catch (IOException | RuntimeException e) {
					// keep the old one and try again
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
		}
		return snapshot;
	}

	static Snapshot parse(JsonObject data, boolean withNames) {
		Map<String, Market.Price> prices = new HashMap<>();
		Map<String, Book> books = new HashMap<>();
		Map<String, String> names = new HashMap<>();
		for (var entry : data.getAsJsonObject("products").entrySet()) {
			JsonObject product = entry.getValue().getAsJsonObject();
			// Hypixel's names are reversed: sell_summary = buy orders, buy_summary = sell offers
			List<Level> bids = levels(product.getAsJsonArray("sell_summary"), Comparator.comparingDouble(Level::price).reversed());
			List<Level> asks = levels(product.getAsJsonArray("buy_summary"), Comparator.comparingDouble(Level::price));
			if (bids.isEmpty() || asks.isEmpty()) continue;
			JsonObject q = product.getAsJsonObject("quick_status");
			prices.put(entry.getKey(), new Market.Price(bids.getFirst().price(), asks.getFirst().price(),
					q.get("sellMovingWeek").getAsDouble() / 168, q.get("buyMovingWeek").getAsDouble() / 168));
			books.put(entry.getKey(), new Book(asks, bids));
			if (withNames) names.put(Flips.chatName(entry.getKey()), entry.getKey());
		}
		return new Snapshot(System.currentTimeMillis(), prices, books, names);
	}

	/** Ids of the items whose name has every word of the query in it. Names that start with it come first, then shorter ones. */
	static List<String> search(Map<String, String> idByName, String query) {
		String wanted = query.strip().toLowerCase(Locale.ROOT);
		if (wanted.isEmpty()) return List.of();
		String[] words = wanted.split("\\s+");
		return idByName.keySet().stream()
				.filter(name -> Arrays.stream(words).allMatch(name.toLowerCase(Locale.ROOT)::contains))
				.sorted(Comparator.comparing((String name) -> !name.toLowerCase(Locale.ROOT).startsWith(wanted))
						.thenComparing(String::length).thenComparing(Comparator.naturalOrder()))
				.map(idByName::get).toList();
	}

	/** Every price Hypixel sends, best first: at most 30 on each side. */
	static Book book(JsonObject product) {
		return new Book(sorted(product.getAsJsonArray("buy_summary"), Comparator.comparingDouble(Level::price)),
				sorted(product.getAsJsonArray("sell_summary"), Comparator.comparingDouble(Level::price).reversed()));
	}

	/** Where the wanted name is in a menu. An enchantment without its own level there is looked for without the level. */
	static List<Integer> sameName(List<String> names, String wanted) {
		String name = names.contains(wanted) ? wanted : wanted.replaceFirst(" [IVX]+$", "");
		return java.util.stream.IntStream.range(0, names.size()).filter(i -> names.get(i).equals(name)).boxed().toList();
	}

	private static List<Level> levels(JsonArray orders, Comparator<Level> bestFirst) {
		List<Level> out = sorted(orders, bestFirst);
		return out.size() > 5 ? List.copyOf(out.subList(0, 5)) : out;
	}

	private static List<Level> sorted(JsonArray orders, Comparator<Level> bestFirst) {
		List<Level> out = new ArrayList<>();
		if (orders == null) return out;
		for (JsonElement e : orders) {
			JsonObject o = e.getAsJsonObject();
			out.add(new Level(o.get("pricePerUnit").getAsDouble(), o.get("amount").getAsLong()));
		}
		out.sort(bestFirst);
		return out;
	}

	/** Price history, or null while loading. urgent requests jump the queue. */
	static List<Point> history(String id, Range range, boolean urgent) {
		String key = id + "|" + range;
		Cached cached = HISTORY.get(key);
		if ((cached == null || cached.expires() < System.currentTimeMillis()) && PENDING.add(key)) {
			Runnable task = () -> {
				Instant now = Instant.now();
				load(id, range.path != null ? "/" + range.path : "?start=" + now.minusSeconds(30L * 86_400) + "&end=" + now, range.ttl, key);
			};
			if (urgent) QUEUE.addFirst(task);
			else QUEUE.addLast(task);
		}
		return cached == null ? null : cached.points();
	}

	/**
	 * The 1W history, or null while loading. Its last hours are often missing, up to 8 h of them, so they are taken from the 1D history
	 * if that is loaded. A point of 2 hours is the first price of that time, just like the site's own ones.
	 */
	static List<Point> week(String id) {
		List<Point> week = history(id, Range.WEEK, false);
		Cached day = HISTORY.get(id + "|" + Range.DAY);
		if (week == null || day == null) return week;
		Filled last = filled;
		if (last == null || last.week() != week || last.day() != day.points()) filled = last = new Filled(week, day.points(), fill(week, day.points()));
		return last.points();
	}

	static List<Point> fill(List<Point> week, List<Point> day) {
		if (week.isEmpty() || day.isEmpty()) return week;
		List<Point> out = new ArrayList<>(week);
		long after = Forecast.seconds(week.getLast().time()) / 7200, slot = after;
		for (Point p : day) {
			long s = Forecast.seconds(p.time()) / 7200;
			if (s <= after) continue;
			if (s == slot) {
				Point first = out.getLast();
				out.set(out.size() - 1, new Point(first.time(), first.price(), first.bid(), Math.max(first.high(), p.high()), Math.min(first.low(), p.low()), first.volume(), first.traded()));
			} else {
				out.add(new Point(SECONDS.format(LocalDateTime.ofEpochSecond(s * 7200, 0, ZoneOffset.UTC)), p.price(), p.bid(), p.high(), p.low(), p.volume(), p.traded()));
				slot = s;
			}
		}
		return out;
	}

	/** Two years of daily prices, or null while loading. */
	static List<Point> years(String id) {
		String key = id + "|years";
		Cached cached = HISTORY.get(key);
		if ((cached == null || cached.expires() < System.currentTimeMillis()) && PENDING.add(key)) {
			QUEUE.addFirst(() -> load(id, "?start=" + Instant.now().minusSeconds(730L * 86_400) + "&end=" + Instant.now(), 6 * 3_600_000, key));
		}
		return cached == null ? null : cached.points();
	}

	/** Mayor terms of the last two years, or null while loading. */
	static List<Forecast.Term> terms() {
		if (System.currentTimeMillis() > termsNext && PENDING.add("terms")) {
			QUEUE.addFirst(() -> {
				try {
					Instant now = Instant.now();
					terms = Market.terms(Flips.get("https://sky.coflnet.com/api/mayor?from=" + now.minusSeconds(730L * 86_400) + "&to=" + now).getAsJsonArray());
					termsNext = System.currentTimeMillis() + 6 * 3_600_000;
				} catch (IOException | RuntimeException e) {
					termsNext = System.currentTimeMillis() + 300_000;
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} finally {
					PENDING.remove("terms");
				}
			});
		}
		return terms;
	}

	/** Keeps history that was downloaded elsewhere, so it isn't requested twice. */
	static void remember(String id, Range range, JsonArray history) {
		HISTORY.put(id + "|" + range, new Cached(points(history), System.currentTimeMillis() + range.ttl));
	}

	private static void load(String id, String part, long ttl, String key) {
		try {
			String url = "https://sky.coflnet.com/api/bazaar/" + URLEncoder.encode(id, StandardCharsets.UTF_8) + "/history" + part;
			HISTORY.put(key, new Cached(points(Flips.get(url).getAsJsonArray()), System.currentTimeMillis() + ttl));
		} catch (IOException | RuntimeException e) {
			HISTORY.put(key, new Cached(List.of(), System.currentTimeMillis() + 60_000));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			PENDING.remove(key);
		}
	}

	/** Sorted oldest first. Prices are the lowest sell offer, which is also the instant buy price. */
	static List<Point> points(JsonArray history) {
		List<Point> out = new ArrayList<>();
		for (JsonElement e : history) {
			JsonObject h = e.getAsJsonObject();
			if (!Flips.positive(h, "buy")) continue;
			double price = h.get("buy").getAsDouble();
			out.add(new Point(h.get("timestamp").getAsString(), price,
					Flips.positive(h, "sell") ? h.get("sell").getAsDouble() : 0,
					Flips.positive(h, "maxBuy") ? Math.max(price, h.get("maxBuy").getAsDouble()) : price,
					Flips.positive(h, "minBuy") ? Math.min(price, h.get("minBuy").getAsDouble()) : price,
					Flips.positive(h, "buyVolume") ? h.get("buyVolume").getAsDouble() : 0,
					Flips.positive(h, "buyMovingWeek") ? h.get("buyMovingWeek").getAsDouble() : 0));
		}
		out.sort(Comparator.comparing(Point::time));
		return out;
	}

	/** Groups points into at most max candles. */
	static List<Candle> candles(List<Point> points, int max) {
		List<Candle> out = new ArrayList<>();
		int n = Math.min(max, points.size());
		for (int i = 0; i < n; i++) {
			List<Point> group = points.subList(i * points.size() / n, (i + 1) * points.size() / n);
			double open = out.isEmpty() ? group.getFirst().price() : out.getLast().close();
			double close = group.getLast().price(), high = Math.max(open, close), low = Math.min(open, close), volume = 0;
			for (Point p : group) {
				high = Math.max(high, p.high());
				low = Math.min(low, p.low());
				volume += p.volume() / group.size();
			}
			out.add(new Candle(group.getLast().time(), open, close, group.getLast().bid(), high, low, volume));
		}
		return out;
	}

	static double change(List<Point> points) {
		return points == null || points.size() < 2 ? 0 : points.getLast().price() / points.getFirst().price() - 1;
	}

	static String risk(List<Point> points) {
		if (points == null || points.size() < 3) return "...";
		double sum = 0;
		for (int i = 1; i < points.size(); i++) sum += Math.pow(Math.log(points.get(i).price() / points.get(i - 1).price()), 2);
		double typical = Math.sqrt(sum / (points.size() - 1));
		return typical < 0.01 ? "low risk" : typical < 0.03 ? "med risk" : "high risk";
	}

	/** For example "Spooky 2d 04h", worked out from the SkyBlock clock. */
	static String nextEvent(long now) {
		String[] names = {"Spooky", "Zoo", "Zoo", "Jerry", "New Year"};
		int[][] dates = {{7, 29, 3}, {3, 1, 3}, {9, 1, 3}, {11, 24, 3}, {11, 29, 3}}; // month, day, length
		long best = Long.MAX_VALUE;
		String name = "";
		long year = (now - Market.EPOCH) / Market.YEAR;
		for (int i = 0; i < names.length; i++) {
			for (long y = year; y <= year + 1; y++) {
				long start = Market.EPOCH + y * Market.YEAR + (dates[i][0] * 31L + dates[i][1] - 1) * 1200;
				if (start + dates[i][2] * 1200L <= now) continue;
				long wait = Math.max(0, start - now);
				if (wait < best) {
					best = wait;
					name = names[i];
				}
			}
		}
		if (best == 0) return name + " now";
		return best >= 86_400 ? String.format("%s %dd %02dh", name, best / 86_400, best % 86_400 / 3600)
				: String.format("%s %dh %02dm", name, best / 3600, best % 3600 / 60);
	}
}
