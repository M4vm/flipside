package dev.flipside;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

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
		HOUR("1H", "hour", 60_000, 120), DAY("1D", "day", 300_000, 900), WEEK("1W", "week", 3_600_000, 6 * 3600), MONTH("1M", null, 3_600_000, 3 * 86_400);

		final String label, path;
		final long ttl, hole; // hole: points further apart than this many seconds have missing data between them

		Range(String label, String path, long ttl, long hole) {
			this.label = label;
			this.path = path;
			this.ttl = ttl;
			this.hole = hole;
		}
	}

	/** price is the lowest sell offer, bid the highest buy order, traded the items bought in 7 days (0 if unknown). */
	record Point(String time, double price, double bid, double high, double low, double volume, double traded) {}

	record Candle(String time, double open, double close, double bid, double high, double low, double volume) {
		/** Stands for a time without data. */
		static final Candle MISSING = new Candle("", Double.NaN, Double.NaN, 0, Double.NaN, Double.NaN, 0);

		boolean missing() {
			return this == MISSING;
		}
	}

	/** orders is how many orders share the price, 0 if unknown. */
	record Level(double price, long amount, int orders) {
		Level(double price, long amount) {
			this(price, amount, 0);
		}
	}

	/** asks and bids are best first. */
	record Book(List<Level> asks, List<Level> bids) {
		double ask() {
			return asks.isEmpty() ? Double.MAX_VALUE : asks.getFirst().price();
		}

		double bid() {
			return bids.isEmpty() ? 0 : bids.getFirst().price();
		}
	}

	/** books has the 5 best prices on each side, deep every price Hypixel sends (at most 30). */
	record Snapshot(long at, Map<String, Market.Price> prices, Map<String, Book> books, Map<String, Book> deep, Map<String, String> idByName) {}

	private record Cached(List<Point> points, long expires) {
		boolean fresh() {
			return System.currentTimeMillis() < expires;
		}
	}

	/** The last filled week, only the item that is shown needs one. */
	private record Filled(List<Point> week, List<Point> day, List<Point> points) {}

	private record Joined(List<Point> base, List<Point> hour, long at, List<Point> points) {}

	private static final Map<String, Joined> JOINED = new HashMap<>(); // only used while drawing

	private static final Map<String, Cached> HISTORY = new ConcurrentHashMap<>();
	private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
	private static final LinkedBlockingDeque<Runnable> QUEUE = new LinkedBlockingDeque<>();
	private static final ExecutorService HISTORY_WORKER = worker("flipside-history", QUEUE);
	private static final ExecutorService LIVE_WORKER = worker("flipside-live", new LinkedBlockingDeque<>());
	private static final DateTimeFormatter SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
	private static volatile Filled filled;
	private static volatile Snapshot snapshot;
	static final Rivals RIVALS = new Rivals(); // learns from every download of the live prices
	private static volatile List<Forecast.Term> terms;
	private static volatile long termsNext;
	private static volatile long snapshotTried;
	private static final long SHARED_MS = 10_000, DAY_MS = 24 * 3_600_000, SAVED_FROM = 3_600_000; // shorter lived history isn't worth a file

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
					latest();
				} catch (IOException | RuntimeException e) {
					// keep the old one and try again
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
		}
		return snapshot;
	}

	/** Blocking. Live prices for everything that needs them, at most 10 s old, so a scan and an open terminal share one download. */
	static synchronized Snapshot latest() throws IOException, InterruptedException {
		Snapshot last = snapshot;
		if (last == null || System.currentTimeMillis() - last.at() > SHARED_MS) {
			Snapshot fresh = parse(Flips.get("https://api.hypixel.net/v2/skyblock/bazaar").getAsJsonObject(), true);
			if (last != null) RIVALS.seen(last, fresh);
			snapshot = last = fresh;
		}
		return last;
	}

	static Snapshot parse(JsonObject data, boolean withNames) {
		long at = System.currentTimeMillis(); // the names may have to be loaded first
		Map<String, Market.Price> prices = new HashMap<>();
		Map<String, Book> books = new HashMap<>(), deep = new HashMap<>();
		Map<String, String> names = new HashMap<>();
		for (var entry : data.getAsJsonObject("products").entrySet()) {
			JsonObject product = entry.getValue().getAsJsonObject();
			// Hypixel's names are reversed: sell_summary = buy orders, buy_summary = sell offers
			List<Level> bids = sorted(product.getAsJsonArray("sell_summary"), Comparator.comparingDouble(Level::price).reversed());
			List<Level> asks = sorted(product.getAsJsonArray("buy_summary"), Comparator.comparingDouble(Level::price));
			if (bids.isEmpty() || asks.isEmpty()) continue;
			JsonObject q = product.getAsJsonObject("quick_status");
			prices.put(entry.getKey(), new Market.Price(bids.getFirst().price(), asks.getFirst().price(),
					q.get("sellMovingWeek").getAsDouble() / 168, q.get("buyMovingWeek").getAsDouble() / 168));
			books.put(entry.getKey(), new Book(best(asks), best(bids)));
			deep.put(entry.getKey(), new Book(asks, bids));
			if (withNames) names.put(Flips.chatName(entry.getKey()), entry.getKey());
		}
		return new Snapshot(at, prices, books, deep, names);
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

	/** True for the title of a bazaar menu where you look for items or orders. Not for the steps of a new order. */
	static boolean bazaar(String title) {
		return title.matches("(\\(\\d+/\\d+\\) )?(Bazaar|Farming|Mining|Combat|Woods & Fishes|Oddities) ➜.*|(Your|Co-op) Bazaar Orders");
	}

	/** An item's name without colours and the symbol in front of gemstones. */
	static String bare(String name) {
		return name.replaceAll("§.", "").replaceFirst("^[^\\p{L}\\p{N}]+", "").strip();
	}

	/** Where the wanted name is in a menu. An enchantment without its own level there is looked for without the level. */
	static List<Integer> sameName(List<String> names, String wanted) {
		String name = names.contains(wanted) ? wanted : wanted.replaceFirst(" [IVX]+$", "");
		return java.util.stream.IntStream.range(0, names.size()).filter(i -> names.get(i).equals(name)).boxed().toList();
	}

	private static List<Level> best(List<Level> sorted) {
		return sorted.size() > 5 ? List.copyOf(sorted.subList(0, 5)) : sorted;
	}

	private static List<Level> sorted(JsonArray orders, Comparator<Level> bestFirst) {
		List<Level> out = new ArrayList<>();
		if (orders == null) return out;
		for (JsonElement e : orders) {
			JsonObject o = e.getAsJsonObject();
			out.add(new Level(o.get("pricePerUnit").getAsDouble(), o.get("amount").getAsLong(), o.has("orders") ? o.get("orders").getAsInt() : 0));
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
		return fill(week, day, 7200);
	}

	/** Adds what comes after the end of a history from a finer one, as points of so many seconds. */
	private static List<Point> fill(List<Point> coarse, List<Point> fine, int seconds) {
		if (coarse.isEmpty() || fine.isEmpty()) return coarse;
		List<Point> out = new ArrayList<>(coarse);
		long after = Forecast.seconds(coarse.getLast().time()) / seconds, slot = after;
		for (Point p : fine) {
			long s = Forecast.seconds(p.time()) / seconds;
			if (s <= after) continue;
			if (s == slot) {
				Point first = out.getLast();
				out.set(out.size() - 1, new Point(first.time(), first.price(), first.bid(), Math.max(first.high(), p.high()), Math.min(first.low(), p.low()), first.volume(), first.traded()));
			} else {
				out.add(new Point(SECONDS.format(LocalDateTime.ofEpochSecond(s * seconds, 0, ZoneOffset.UTC)), p.price(), p.bid(), p.high(), p.low(), p.volume(), p.traded()));
				slot = s;
			}
		}
		return out;
	}

	/**
	 * History for showing, up to the live price. The site's 1D history ends up to 2 h ago, so its end comes from the 1H history. That one is only
	 * downloaded for the item that is open (urgent), a list would need too many. Forecasts and marks use the plain history, they were tested with it.
	 */
	static List<Point> current(String id, Range range, boolean urgent) {
		List<Point> base = history(id, range, urgent);
		if (range == Range.WEEK) base = week(id);
		if (base == null || base.isEmpty()) return base;
		List<Point> hour = null;
		if (range == Range.DAY) {
			if (urgent) history(id, Range.HOUR, false);
			Cached cached = HISTORY.get(id + "|" + Range.HOUR);
			if (cached != null) hour = cached.points();
		}
		Snapshot live = live();
		Market.Price price = live == null ? null : live.prices().get(id);
		long at = price == null ? 0 : live.at();
		String key = id + "|" + range;
		Joined last = JOINED.get(key);
		if (last == null || last.base() != base || last.hour() != hour || last.at() != at) {
			JOINED.put(key, last = new Joined(base, hour, at, join(base, hour, price, at / 1000)));
		}
		return last.points();
	}

	/** hour and price can be null. at is the time of the price in seconds. */
	static List<Point> join(List<Point> base, List<Point> hour, Market.Price price, long at) {
		List<Point> out = hour == null ? base : fill(base, hour, 300);
		if (out.isEmpty() || price == null) return out;
		Point end = out.getLast();
		if (at <= Forecast.seconds(end.time())) return out;
		out = new ArrayList<>(out);
		out.add(new Point(SECONDS.format(LocalDateTime.ofEpochSecond(at, 0, ZoneOffset.UTC)), price.ask(), price.bid(), price.ask(), price.ask(), end.volume(), end.traded()));
		return out;
	}

	/** Two years of daily prices, or null while loading. */
	static List<Point> years(String id) {
		String key = id + "|years";
		Cached cached = HISTORY.get(key);
		if ((cached == null || cached.expires() < System.currentTimeMillis()) && PENDING.add(key)) {
			QUEUE.addFirst(() -> load(id, "?start=" + Instant.now().minusSeconds(730L * 86_400) + "&end=" + Instant.now(), DAY_MS, key));
		}
		return cached == null ? null : cached.points();
	}

	/** Mayor terms of the last two years, or null while loading. */
	static List<Forecast.Term> terms() {
		if (System.currentTimeMillis() > termsNext && PENDING.add("terms")) {
			QUEUE.addFirst(() -> {
				try {
					loadTerms();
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

	private static void loadTerms() throws IOException, InterruptedException {
		long now = System.currentTimeMillis();
		Cache.Entry saved = Cache.read("mayors");
		if (saved == null || !saved.fresh(now)) {
			Instant end = Instant.ofEpochMilli(now);
			String body = Flips.fetch("https://sky.coflnet.com/api/mayor?from=" + end.minusSeconds(730L * 86_400) + "&to=" + end, "").body();
			saved = new Cache.Entry(body, now, termsGood(Market.terms(JsonParser.parseString(body).getAsJsonArray()), now), "");
			Cache.write("mayors", saved);
		}
		terms = Market.terms(JsonParser.parseString(saved.body()).getAsJsonArray());
		termsNext = saved.expires();
	}

	/** Until when these terms are complete: the end of the current one. If that is still missing, it is looked for again in 6 h. */
	static long termsGood(List<Forecast.Term> terms, long now) {
		long end = (terms.stream().mapToLong(Forecast.Term::start).max().orElse(0) + Market.YEAR) * 1000;
		return end > now ? end : now + 6 * 3_600_000;
	}

	/** Blocking. The 1W history for a scan: from memory or the disk if it is less than an hour old, else downloaded. */
	static List<Point> weekNow(String id) throws IOException, InterruptedException {
		String key = id + "|" + Range.WEEK;
		Cached cached = HISTORY.get(key);
		if (cached == null || !cached.fresh() || cached.points().isEmpty()) { // empty may be a failed download
			cached = obtain(id, "/" + Range.WEEK.path, Range.WEEK.ttl, key);
			HISTORY.put(key, cached);
		}
		return cached.points();
	}

	private static void load(String id, String part, long ttl, String key) {
		try {
			HISTORY.put(key, obtain(id, part, ttl, key));
		} catch (IOException | RuntimeException e) {
			HISTORY.put(key, new Cached(List.of(), System.currentTimeMillis() + 60_000));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			PENDING.remove(key);
		}
	}

	/** Blocking. History from the disk if it is still good, else downloaded and saved. */
	private static Cached obtain(String id, String part, long ttl, String key) throws IOException, InterruptedException {
		boolean keep = ttl >= SAVED_FROM;
		Cache.Entry saved = keep ? Cache.read(key) : null;
		if (saved != null && saved.fresh(System.currentTimeMillis())) return new Cached(points(JsonParser.parseString(saved.body()).getAsJsonArray()), saved.expires());
		String body = Flips.fetch("https://sky.coflnet.com/api/bazaar/" + URLEncoder.encode(id, StandardCharsets.UTF_8) + "/history" + part, "").body();
		List<Point> points = points(JsonParser.parseString(body).getAsJsonArray());
		long now = System.currentTimeMillis();
		if (keep && !points.isEmpty()) Cache.write(key, new Cache.Entry(body, now, now + ttl, ""));
		return new Cached(points, now + ttl);
	}

	/** Forgets what is out of date, in memory and on disk. What is on the screen gets renewed all the time, so it is never that old. */
	static void clean() {
		long now = System.currentTimeMillis();
		HISTORY.values().removeIf(c -> c.expires() + 600_000 < now);
		Cache.clean(now);
	}

	/** Deletes all saved market data, so everything is downloaded again when it is needed. False if a file couldn't be deleted. */
	static boolean clear() {
		boolean all = Cache.clear();
		HISTORY.clear();
		termsNext = 0;
		Flips.forgetItems();
		return all;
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

	/** Groups points into about max candles. Where points are more than hole seconds apart, that time gets missing candles, as wide as it was long. */
	static List<Candle> candles(List<Point> points, int max, long hole) {
		List<Integer> starts = new ArrayList<>(List.of(0)); // the first point of each part without a hole
		List<Long> holes = new ArrayList<>();
		long[] times = points.stream().mapToLong(p -> Forecast.seconds(p.time())).toArray();
		for (int i = 1; i < times.length; i++) {
			if (times[i] - times[i - 1] <= hole) continue;
			starts.add(i);
			holes.add(times[i] - times[i - 1]);
		}
		if (holes.isEmpty()) return candles(points, max);
		starts.add(points.size());
		int slots = Math.min(max, points.size());
		double whole = times[times.length - 1] - times[0], known = whole - holes.stream().mapToLong(Long::longValue).sum();
		int[] empty = holes.stream().mapToInt(h -> Math.max(1, (int) Math.round(slots * h / whole))).toArray();
		int left = Math.max(1, slots - java.util.Arrays.stream(empty).sum());
		List<Candle> out = new ArrayList<>();
		double close = Double.NaN;
		for (int k = 0; k + 1 < starts.size(); k++) {
			int from = starts.get(k), to = starts.get(k + 1);
			double part = known <= 0 ? 0 : (times[to - 1] - times[from]) / known;
			if (k > 0) for (int i = 0; i < empty[k - 1]; i++) out.add(Candle.MISSING);
			group(out, points.subList(from, to), Math.max(1, (int) Math.round(left * part)), close);
			close = out.getLast().close();
		}
		return out;
	}

	/** Groups points into at most max candles. */
	static List<Candle> candles(List<Point> points, int max) {
		List<Candle> out = new ArrayList<>();
		group(out, points, max, Double.NaN);
		return out;
	}

	/** before is the price the first candle starts at, if known. */
	private static void group(List<Candle> out, List<Point> points, int max, double before) {
		int n = Math.min(max, points.size());
		for (int i = 0; i < n; i++) {
			List<Point> group = points.subList(i * points.size() / n, (i + 1) * points.size() / n);
			double open = Double.isNaN(before) ? group.getFirst().price() : before;
			double close = group.getLast().price(), high = Math.max(open, close), low = Math.min(open, close), volume = 0;
			for (Point p : group) {
				high = Math.max(high, p.high());
				low = Math.min(low, p.low());
				volume += p.volume() / group.size();
			}
			out.add(new Candle(group.getLast().time(), open, close, group.getLast().bid(), high, low, volume));
			before = close;
		}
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
