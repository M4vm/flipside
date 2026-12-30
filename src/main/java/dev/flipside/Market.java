package dev.flipside;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** NPC flips, craft flips, mayor data. No Minecraft code in here. */
final class Market {
	static final long EPOCH = 1_560_275_700L; // SkyBlock year 1 (unix seconds)
	static final long YEAR = 446_400L;
	static final long TERM_OFFSET = 88 * 1200L; // Late Spring 27
	private static final int MAX_ORDER = 71_680;
	private static final double NPC_DAILY_COINS = 500_000_000;
	private static final double COMBINE = 4 / 3600.0; // hours to combine two books in the anvil. A guess

	record Price(double bid, double ask, double sellsPerHour, double buysPerHour) {}

	record Need(String id, int qty) {}

	/** in is what you buy. between is what you craft from it first. */
	record Recipe(String out, int count, List<Need> in, List<Need> between) {
		Recipe(String out, int count, List<Need> in) {
			this(out, count, in, List.of());
		}
	}

	record Craft(Flips.Flip flip, Recipe recipe) {}

	/** True on the last day of an election. */
	static boolean voting(long now) {
		return !election.candidates().isEmpty() && lastDay(now);
	}

	/** The next mayor takes office within a day. */
	static boolean lastDay(long now) {
		return YEAR - Math.floorMod(now - EPOCH - TERM_OFFSET, YEAR) <= 86_400;
	}

	record Candidate(String name, double share, Set<String> perks) {}

	record Election(double taxMultiplier, Candidate leader, String mayor, String minister, List<Candidate> candidates) {}

	private static volatile Election election = new Election(1, null, null, null, List.of());
	private static volatile long electionAt;

	static Election election() {
		return election;
	}

	/** Blocking. Keeps the old data if the request fails. */
	static void refreshElection() throws InterruptedException {
		if (System.currentTimeMillis() - electionAt < 600_000) return;
		try {
			election = parseElection(Flips.get("https://api.hypixel.net/v2/resources/skyblock/election").getAsJsonObject());
			electionAt = System.currentTimeMillis();
		} catch (IOException | RuntimeException e) {
			// try again next time
		}
	}

	static Election parseElection(JsonObject data) {
		double tax = 1;
		if (data.has("mayor")) {
			JsonObject mayor = data.getAsJsonObject("mayor");
			List<String> active = new ArrayList<>(perkNames(mayor));
			if (mayor.has("minister") && mayor.getAsJsonObject("minister").has("perk")) {
				active.add(mayor.getAsJsonObject("minister").getAsJsonObject("perk").get("name").getAsString());
			}
			if (active.stream().anyMatch(p -> p.toUpperCase(java.util.Locale.ROOT).contains("QUAD TAXES"))) tax = 4;
		}
		List<Candidate> candidates = new ArrayList<>();
		if (data.has("current") && data.getAsJsonObject("current").has("candidates")) {
			JsonArray list = data.getAsJsonObject("current").getAsJsonArray("candidates");
			double total = 0;
			for (JsonElement e : list) total += votes(e.getAsJsonObject());
			if (total > 0) {
				for (JsonElement e : list) {
					JsonObject c = e.getAsJsonObject();
					candidates.add(new Candidate(c.get("name").getAsString(), votes(c) / total, perkNames(c)));
				}
				candidates.sort(Comparator.comparingDouble(Candidate::share).reversed());
			}
		}
		String mayorName = null, minister = null;
		if (data.has("mayor")) {
			JsonObject mayor = data.getAsJsonObject("mayor");
			if (mayor.has("name")) mayorName = mayor.get("name").getAsString();
			if (mayor.has("minister") && mayor.getAsJsonObject("minister").has("name")) {
				minister = mayor.getAsJsonObject("minister").get("name").getAsString();
			}
		}
		return new Election(tax, candidates.isEmpty() ? null : candidates.getFirst(), mayorName, minister, candidates);
	}

	private static double votes(JsonObject candidate) {
		return candidate.has("votes") ? candidate.get("votes").getAsDouble() : 0;
	}

	private static Set<String> perkNames(JsonObject who) {
		Set<String> names = new HashSet<>();
		if (who.has("perks")) {
			for (JsonElement p : who.getAsJsonArray("perks")) names.add(p.getAsJsonObject().get("name").getAsString());
		}
		return names;
	}

	/** Buy with a buy order, sell to an NPC. No tax. */
	static List<Flips.Flip> npcFlips(Map<String, Price> prices, Map<String, Double> npcPrices, Flips.Settings s) {
		List<Flips.Flip> out = new ArrayList<>();
		for (var e : prices.entrySet()) {
			Double npc = npcPrices.get(e.getKey());
			Price p = e.getValue();
			if (npc == null || p.sellsPerHour() < s.minHourly()) continue;
			double buyAt = p.bid() + 0.1, profit = npc - buyAt;
			if (profit <= 0) continue;
			double rate = s.share(e.getKey(), true) * p.sellsPerHour();
			int most = (int) Math.min(MAX_ORDER, NPC_DAILY_COINS / npc), qty = (int) Math.min(Math.min(most, s.affordable(buyAt)), s.maxHours() * rate);
			if (qty < 1) continue;
			double hours = qty / rate;
			out.add(Flips.Flip.of(e.getKey(), p.ask(), buyAt, npc, profit, qty, most, hours, Flips.HANDLING + Flips.carrying(e.getKey(), qty)));
		}
		return best(out, s.top());
	}

	/**
	 * Buy ingredients with buy orders, craft, sell with a sell offer. The best way to make each item, best first.
	 * minHourly doesn't count for books, few of them trade that often. What fits into maxHours still keeps slow ones out.
	 */
	static List<Craft> crafts(Map<String, Price> prices, List<Recipe> recipes, Flips.Settings s) {
		Map<String, List<Recipe>> byOut = new java.util.HashMap<>();
		for (Recipe r : recipes) byOut.computeIfAbsent(r.out(), k -> new ArrayList<>()).add(r);
		Map<String, Craft> best = new java.util.HashMap<>();
		for (Recipe r : recipes) {
			if (!prices.containsKey(r.out())) continue;
			for (Recipe way : ways(r, byOut, prices)) {
				Flips.Flip flip = craft(way, prices, s);
				if (flip != null) best.merge(r.out(), new Craft(flip, way), (a, b) -> a.flip().score() >= b.flip().score() ? a : b);
			}
		}
		return best.values().stream().sorted(Comparator.comparingDouble((Craft c) -> c.flip().score()).reversed()).toList();
	}

	private static Flips.Flip craft(Recipe r, Map<String, Price> prices, Flips.Settings s) {
		Price out = prices.get(r.out());
		boolean book = r.out().startsWith("ENCHANTMENT_");
		double least = book ? 0 : s.minHourly();
		if (out.buysPerHour() <= 0 || out.buysPerHour() < least || book && Books.overpriced(r.out(), prices)) return null;
		// loads of the inventory per crafted item: once in, once out, and once more for what is crafted in between
		double cost = 0, slowestBuy = 0, most = MAX_ORDER, work = Flips.carrying(r.out(), 1);
		for (Need n : r.in()) {
			Price p = prices.get(n.id());
			if (p == null || p.sellsPerHour() <= 0 || p.sellsPerHour() < least) return null;
			double each = (double) n.qty() / r.count();
			cost += each * (p.bid() + 0.1);
			// hours to fill this ingredient, per crafted item
			slowestBuy = Math.max(slowestBuy, each / (s.share(n.id(), true) * p.sellsPerHour()));
			most = Math.min(most, MAX_ORDER / each);
			work += Flips.carrying(n.id(), each);
			if (book) work += (each - 1) * COMBINE;
		}
		for (Need n : r.between()) work += Flips.carrying(n.id(), (double) n.qty() / r.count());
		double sellAt = out.ask() - 0.1, profit = sellAt * (1 - s.tax()) - cost;
		if (profit <= 0) return null;
		double hoursPerItem = slowestBuy + 1 / (s.share(r.out(), false) * out.buysPerHour());
		int whole = (int) (Math.min(Math.min(most, s.affordable(cost)), s.maxHours() / hoursPerItem) / r.count()) * r.count();
		if (whole < 1) return null;
		return Flips.Flip.of(r.out(), out.ask(), cost, sellAt, profit, whole, (int) (most / r.count()) * r.count(), whole * hoursPerItem, Flips.HANDLING + whole * work);
	}

	/** The recipe itself, and with some ingredients crafted too, if that is cheaper or the bazaar doesn't have them. */
	private static List<Recipe> ways(Recipe r, Map<String, List<Recipe>> byOut, Map<String, Price> prices) {
		Map<Need, Recipe> own = new java.util.LinkedHashMap<>();
		for (Need n : r.in()) {
			if (n.id().startsWith("ENCHANTMENT_")) continue; // books already come in every number of steps
			Price p = prices.get(n.id());
			double cheapest = p == null ? Double.MAX_VALUE : n.qty() * (p.bid() + 0.1);
			for (Recipe sub : byOut.getOrDefault(n.id(), List.of())) {
				if (sub.in().stream().anyMatch(x -> x.id().equals(r.out()) || !prices.containsKey(x.id()))) continue;
				double cost = 0;
				for (Need x : sub.in()) cost += (double) times(n, sub) * x.qty() * (prices.get(x.id()).bid() + 0.1);
				if (cost >= cheapest) continue;
				cheapest = cost;
				own.put(n, sub);
			}
		}
		List<Need> made = List.copyOf(own.keySet());
		List<Recipe> out = new ArrayList<>();
		for (int pick = 0; pick < 1 << Math.min(made.size(), 5); pick++) {
			Map<String, Integer> in = new java.util.LinkedHashMap<>();
			List<Need> between = new ArrayList<>();
			for (Need n : r.in()) {
				int at = made.indexOf(n);
				if (at < 0 || (pick >> at & 1) == 0) {
					in.merge(n.id(), n.qty(), Integer::sum);
					continue;
				}
				between.add(n);
				for (Need x : own.get(n).in()) in.merge(x.id(), times(n, own.get(n)) * x.qty(), Integer::sum);
			}
			out.add(new Recipe(r.out(), r.count(), in.entrySet().stream().map(e -> new Need(e.getKey(), e.getValue())).toList(), between));
		}
		return out;
	}

	/** How often a recipe is needed for an ingredient. Leftovers count as lost. */
	private static int times(Need n, Recipe sub) {
		return (n.qty() + sub.count() - 1) / sub.count();
	}

	private static List<Flips.Flip> best(List<Flips.Flip> flips, int top) {
		flips.sort(Comparator.comparingDouble(Flips.Flip::score).reversed());
		return List.copyOf(flips.subList(0, Math.min(top, flips.size())));
	}

	static List<Recipe> recipes() throws IOException {
		try (Reader in = new InputStreamReader(Market.class.getResourceAsStream("/recipes.json"), StandardCharsets.UTF_8)) {
			List<Recipe> out = new ArrayList<>();
			for (JsonElement e : JsonParser.parseReader(in).getAsJsonArray()) {
				JsonObject r = e.getAsJsonObject();
				List<Need> needs = new ArrayList<>();
				for (var n : r.getAsJsonObject("in").entrySet()) needs.add(new Need(n.getKey(), n.getValue().getAsInt()));
				out.add(new Recipe(r.get("out").getAsString(), r.get("count").getAsInt(), needs));
			}
			return out;
		}
	}

	/** Every term with a known winner in a reply from SkyCofl's /api/mayor. */
	static List<Forecast.Term> terms(JsonArray periods) {
		List<Forecast.Term> out = new ArrayList<>();
		for (JsonElement e : periods) {
			JsonObject p = e.getAsJsonObject();
			if (!p.has("winner") || p.get("winner").isJsonNull()) continue;
			out.add(new Forecast.Term(EPOCH + p.get("year").getAsLong() * YEAR + TERM_OFFSET, p.getAsJsonObject("winner").get("name").getAsString()));
		}
		return out;
	}

	/** Start times of the last few finished terms of this mayor with a shared perk. Blocking. */
	static List<Long> pastTerms(Candidate who, int count) throws IOException, InterruptedException {
		long now = Instant.now().getEpochSecond();
		JsonArray periods = Flips.get("https://sky.coflnet.com/api/mayor?from=" + Instant.ofEpochSecond(EPOCH)
				+ "&to=" + Instant.ofEpochSecond(now)).getAsJsonArray();
		List<Long> starts = new ArrayList<>();
		for (JsonElement e : periods) {
			JsonObject p = e.getAsJsonObject();
			if (!p.has("winner") || p.get("winner").isJsonNull()) continue;
			JsonObject winner = p.getAsJsonObject("winner");
			if (!winner.get("name").getAsString().equals(who.name())) continue;
			Set<String> had = perkNames(winner);
			if (!who.perks().isEmpty() && had.stream().noneMatch(who.perks()::contains)) continue;
			long start = EPOCH + p.get("year").getAsLong() * YEAR + TERM_OFFSET;
			if (start + YEAR < now) starts.add(start);
		}
		starts.sort(Comparator.naturalOrder());
		return starts.subList(Math.max(0, starts.size() - count), starts.size());
	}

	/** Median price change during each term compared with the term before. Returns {median, cases} or null. Blocking. */
	static double[] termChange(String id, List<Long> starts) throws InterruptedException {
		List<Double> changes = new ArrayList<>();
		for (long start : starts) {
			try {
				String url = "https://sky.coflnet.com/api/bazaar/" + URLEncoder.encode(id, StandardCharsets.UTF_8)
						+ "/history?start=" + Instant.ofEpochSecond(start - YEAR) + "&end=" + Instant.ofEpochSecond(start + YEAR);
				Double c = change(Flips.get(url).getAsJsonArray(), start);
				if (c != null) changes.add(c);
			} catch (IOException | RuntimeException e) {
				// skip terms without usable data
			}
		}
		if (changes.isEmpty()) return null;
		return new double[] {Flips.median(changes.stream().mapToDouble(Double::doubleValue).toArray()), changes.size()};
	}

	static Double change(JsonArray history, long split) {
		List<Double> before = new ArrayList<>(), after = new ArrayList<>();
		for (JsonElement e : history) {
			JsonObject h = e.getAsJsonObject();
			if (!Flips.positive(h, "buy") || !Flips.positive(h, "sell")) continue;
			double mid = (h.get("buy").getAsDouble() + h.get("sell").getAsDouble()) / 2;
			(seconds(h.get("timestamp").getAsString()) < split ? before : after).add(mid);
		}
		if (before.size() < 3 || after.size() < 3) return null;
		double a = Flips.median(before.stream().mapToDouble(Double::doubleValue).toArray());
		double b = Flips.median(after.stream().mapToDouble(Double::doubleValue).toArray());
		return b / a - 1;
	}

	private static long seconds(String timestamp) {
		try {
			return OffsetDateTime.parse(timestamp).toEpochSecond();
		} catch (DateTimeParseException e) {
			return LocalDateTime.parse(timestamp).toEpochSecond(ZoneOffset.UTC); // no zone given
		}
	}
}
