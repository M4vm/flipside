package dev.flipside;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What your flips really earned. Items you buy on the bazaar wait here until you sell them there. No Minecraft code.
 * Coins from items that were not bought on the bazaar are kept apart, because their cost isn't known.
 */
final class Ledger {
	private static final int KEEP = 1000, FILLS = 1000;
	private static final double TRUST = 2; // hours of your own orders that count as much as the starting value

	static final class Lot {
		final String name;
		final double each;
		final long at; // when the buy order was placed
		int qty;

		Lot(String name, int qty, double each, long at) {
			this.name = name;
			this.qty = qty;
			this.each = each;
			this.at = at;
		}
	}

	/** One sell offer or instant sale. earned is after tax. order tells partial claims of one offer apart from other sales. */
	record Sale(String name, int qty, double earned, double cost, long from, long to, long order) {
		double profit() {
			return earned - cost;
		}
	}

	/** An order that ended: the hours it was up, and what it traded as hours of the whole bazaar's trades in that item. */
	record Fill(String name, boolean buy, double hours, double worth) {}

	/** The share of an item's trades that your orders get. A copy, so other threads can use it. */
	record Speeds(double buy, double sell, Map<String, Double> items) {
		double share(String name, boolean buying) {
			return items.getOrDefault(key(name, buying), buying ? buy : sell);
		}
	}

	/** hours is the usual time from placing the buy order to claiming the coins. */
	record Item(String name, int flips, double profit, double hours) {}

	private static final class State {
		List<Lot> lots = new ArrayList<>();
		List<Sale> sales = new ArrayList<>();
		List<Fill> fills = new ArrayList<>();
		double older;    // profit of sales that are no longer in the list
		double unpriced; // coins from items with an unknown cost
	}

	private State state = new State();

	void bought(String name, int qty, double coins, long at) {
		if (qty > 0) state.lots.add(new Lot(name, qty, coins / qty, at));
	}

	/** coins is what you got after tax. The oldest items count as sold first. Returns the part with a known cost, or null. */
	Sale sold(String name, int qty, double coins, long order, long now) {
		if (qty <= 0) return null;
		int left = qty;
		double cost = 0;
		long from = now;
		for (var lots = state.lots.iterator(); left > 0 && lots.hasNext();) {
			Lot lot = lots.next();
			if (!lot.name.equals(name)) continue;
			int take = Math.min(left, lot.qty);
			cost += take * lot.each;
			from = Math.min(from, lot.at);
			lot.qty -= take;
			left -= take;
			if (lot.qty == 0) lots.remove();
		}
		int known = qty - left;
		state.unpriced += coins * left / qty;
		if (known == 0) return null;
		Sale part = new Sale(name, known, coins * known / qty, cost, from, now, order), sale = part;
		for (int i = 0; order != 0 && i < state.sales.size(); i++) {
			Sale s = state.sales.get(i);
			if (s.order() != order || !s.name().equals(name)) continue;
			state.sales.remove(i);
			sale = new Sale(name, s.qty() + known, s.earned() + sale.earned(), s.cost() + cost, Math.min(s.from(), from), now, order);
			break;
		}
		state.sales.add(sale);
		if (state.sales.size() > KEEP) state.older += state.sales.removeFirst().profit();
		return part;
	}

	/** rate is the items per hour the whole bazaar trades on that side. */
	void measured(String name, boolean buy, double hours, int traded, double rate) {
		if (rate <= 0 || hours <= 0) return;
		// in a rush an order can trade more than the weekly average. That says little about the next one, so it counts as all of it
		state.fills.add(new Fill(name, buy, hours, Math.min(hours, traded / rate)));
		if (state.fills.size() > FILLS) state.fills.removeFirst();
	}

	private static String key(String name, boolean buy) {
		return (buy ? "b " : "s ") + name;
	}

	/** Starts from the given share. All your orders move it for every item, and an item's own orders move it further for that item. */
	Speeds speeds(double start) {
		double buy = share(start, state.fills.stream().filter(Fill::buy).toList());
		double sell = share(start, state.fills.stream().filter(f -> !f.buy()).toList());
		Map<String, List<Fill>> byItem = new HashMap<>();
		for (Fill f : state.fills) byItem.computeIfAbsent(key(f.name(), f.buy()), k -> new ArrayList<>()).add(f);
		Map<String, Double> items = new HashMap<>();
		byItem.forEach((key, fills) -> items.put(key, share(fills.getFirst().buy() ? buy : sell, fills)));
		return new Speeds(buy, sell, Map.copyOf(items));
	}

	private static double share(double start, List<Fill> fills) {
		double hours = fills.stream().mapToDouble(Fill::hours).sum(), worth = fills.stream().mapToDouble(Fill::worth).sum();
		return Math.clamp((worth + start * TRUST) / (hours + TRUST), 0.01, 0.5);
	}

	/** Forgets what you earned. Items that aren't sold yet stay, their price is needed later, and so do the fill speeds. */
	void clear() {
		state.sales.clear();
		state.older = 0;
		state.unpriced = 0;
	}

	double total() {
		return state.older + state.sales.stream().mapToDouble(Sale::profit).sum();
	}

	double unpriced() {
		return state.unpriced;
	}

	List<Sale> sales() {
		return state.sales;
	}

	/** Profit per day, the last one is today. */
	double[] days(int count, long now, ZoneId zone) {
		LocalDate today = LocalDate.ofInstant(Instant.ofEpochMilli(now), zone);
		double[] out = new double[count];
		for (Sale s : state.sales) {
			long ago = ChronoUnit.DAYS.between(LocalDate.ofInstant(Instant.ofEpochMilli(s.to()), zone), today);
			if (ago >= 0 && ago < count) out[count - 1 - (int) ago] += s.profit();
		}
		return out;
	}

	/** Most profitable first. */
	List<Item> items() {
		Map<String, List<Sale>> byName = new HashMap<>();
		for (Sale s : state.sales) byName.computeIfAbsent(s.name(), k -> new ArrayList<>()).add(s);
		List<Item> out = new ArrayList<>();
		byName.forEach((name, sales) -> out.add(new Item(name, sales.size(), sales.stream().mapToDouble(Sale::profit).sum(),
				Flips.median(sales.stream().mapToDouble(s -> (s.to() - s.from()) / 3_600_000.0).toArray()))));
		out.sort(Comparator.comparingDouble(Item::profit).reversed());
		return out;
	}

	/** What you paid on average for the items of this name you still have, or 0 without any. */
	double paid(String name) {
		double qty = 0, coins = 0;
		for (Lot l : state.lots) {
			if (!l.name.equals(name)) continue;
			qty += l.qty;
			coins += l.qty * l.each;
		}
		return qty == 0 ? 0 : coins / qty;
	}

	/** Items of one name that you haven't sold yet. paid is for all of them, from is when the oldest were ordered. */
	record Held(String name, int qty, double paid, long from) {}

	/** Everything you bought on the bazaar and haven't sold there yet, one entry per name. */
	List<Held> held() {
		Map<String, Held> byName = new HashMap<>();
		for (Lot l : state.lots) {
			byName.merge(l.name, new Held(l.name, l.qty, l.qty * l.each, l.at),
					(a, b) -> new Held(a.name(), a.qty() + b.qty(), a.paid() + b.paid(), Math.min(a.from(), b.from())));
		}
		return new ArrayList<>(byName.values());
	}

	/** Forgets the unsold items of this name, for example because you used them. Selling some later has no known cost. */
	void remove(String name) {
		state.lots.removeIf(l -> l.name.equals(name));
	}

	/** What you paid for bazaar items that you haven't sold there yet. */
	double unsold() {
		return state.lots.stream().mapToDouble(l -> l.qty * l.each).sum();
	}

	/** Hours of your own orders behind speeds(). */
	double measuredHours() {
		return state.fills.stream().mapToDouble(Fill::hours).sum();
	}

	/** Writes to a temporary file first, so a crash can't leave a half-written one. */
	void save(Path file) throws IOException {
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(temp, new Gson().toJson(state));
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
	}

	/** Forgets everything and loads this file, for another profile. keepFills: the fill speeds stay, what they say counts for all profiles. */
	void change(Path file, boolean keepFills) throws IOException {
		List<Fill> fills = state.fills;
		state = new State();
		try {
			load(file);
		} finally {
			if (keepFills) state.fills = fills;
		}
	}

	void load(Path file) throws IOException {
		if (!Files.exists(file)) return;
		State read = new Gson().fromJson(Files.readString(file), State.class);
		if (read == null) return;
		state = read;
		state.fills.removeIf(f -> f.name() == null); // from before 2026-12-27, when they had no name
	}
}
