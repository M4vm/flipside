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

	record Price(double bid, double ask, double sellsPerHour, double buysPerHour) {}

	record Need(String id, int qty) {}

	record Recipe(String out, int count, List<Need> in) {}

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
			out.add(new Flips.Flip(e.getKey(), p.ask(), buyAt, npc, profit, qty, most, hours, profit * qty / Math.max(hours, 0.1)));
		}
		return best(out, s.top());
	}

	/** Buy ingredients with buy orders, craft, sell with a sell offer. */
	static List<Flips.Flip> craftFlips(Map<String, Price> prices, List<Recipe> recipes, Flips.Settings s) {
		Map<String, Flips.Flip> byOutput = new java.util.HashMap<>();
		recipes:
		for (Recipe r : recipes) {
			Price out = prices.get(r.out());
			if (out == null || out.buysPerHour() < s.minHourly()) continue;
			double cost = 0, slowestBuy = 0;
			for (Need n : r.in()) {
				Price p = prices.get(n.id());
				if (p == null || p.sellsPerHour() < s.minHourly()) continue recipes;
				cost += n.qty() * (p.bid() + 0.1);
				// hours to fill this ingredient, per crafted item
				slowestBuy = Math.max(slowestBuy, (double) n.qty() / r.count() / (s.share(n.id(), true) * p.sellsPerHour()));
			}
			double each = cost / r.count(), sellAt = out.ask() - 0.1;
			double profit = sellAt * (1 - s.tax()) - each;
			if (profit <= 0) continue;
			double hoursPerItem = slowestBuy + 1 / (s.share(r.out(), false) * out.buysPerHour());
			double most = MAX_ORDER;
			for (Need n : r.in()) most = Math.min(most, (double) MAX_ORDER * r.count() / n.qty());
			int whole = (int) (Math.min(Math.min(most, s.affordable(each)), s.maxHours() / hoursPerItem) / r.count()) * r.count();
			if (whole < 1) continue;
			double hours = whole * hoursPerItem;
			Flips.Flip flip = new Flips.Flip(r.out(), out.ask(), each, sellAt, profit, whole, (int) (most / r.count()) * r.count(), hours, profit * whole / Math.max(hours, 0.1));
			byOutput.merge(r.out(), flip, (a, b) -> a.score() >= b.score() ? a : b);
		}
		return best(new ArrayList<>(byOutput.values()), s.top());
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
