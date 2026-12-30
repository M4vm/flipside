package dev.flipside;
import com.google.gson.*;
import java.util.*;
public class MarketTest {
	static void check(boolean b, String w) { if (!b) throw new AssertionError(w); }
	static void near(double got, double want, String w) { check(Math.abs(got - want) < 1e-6 * Math.max(1, Math.abs(want)), w + ": got " + got + ", want " + want); }
	static Market.Need need(String id, int qty) { return new Market.Need(id, qty); }
	static void ways(Flips.Settings s) {
		// 9 A (10.1 each) make one B, 2 B make one C. B costs 200.1 to buy and 90.9 to craft
		var a = new Market.Price(10, 12, 1e6, 1e6); var b = new Market.Price(200, 210, 1e6, 1e6); var c = new Market.Price(300, 600, 1e6, 1e6);
		var toB = new Market.Recipe("B", 1, List.of(need("A", 9))); var toC = new Market.Recipe("C", 1, List.of(need("B", 2), need("A", 1)));
		var best = of(Market.crafts(Map.of("A", a, "B", b, "C", c), List.of(toB, toC), s), "C");
		near(best.flip().buyAt(), 19 * 10.1, "two steps are cheaper"); check(best.recipe().in().equals(List.of(need("A", 19))) && best.recipe().between().equals(List.of(need("B", 2))), "what to buy and craft first: " + best.recipe());
		best = of(Market.crafts(Map.of("A", a, "B", new Market.Price(80, 85, 1e6, 1e6), "C", c), List.of(toB, toC), s), "C");
		near(best.flip().buyAt(), 2 * 80.1 + 10.1, "buying the middle step is cheaper"); check(best.recipe().between().isEmpty(), "one step");
		near(of(Market.crafts(Map.of("A", a, "C", c), List.of(toB, toC), s), "C").flip().buyAt(), 19 * 10.1, "the bazaar doesn't have the middle step");
		// a craft that makes 4 at once: 9 needed, so 3 crafts, the 3 left over are lost
		near(of(Market.crafts(Map.of("A", a, "C", c), List.of(new Market.Recipe("B", 4, List.of(need("A", 5))), new Market.Recipe("C", 1, List.of(need("B", 9)))), s), "C").flip().buyAt(), 15 * 10.1, "leftovers are lost");
		check(Market.crafts(Map.of("A", a, "B", b), List.of(toB, new Market.Recipe("A", 9, List.of(need("B", 1)))), s).size() == 1, "there and back is no loop");
		// slow raw materials: crafting the middle step is cheaper but takes far longer
		check(of(Market.crafts(Map.of("A", new Market.Price(10, 12, 100, 1e6), "B", new Market.Price(100, 110, 1e6, 1e6), "C", c), List.of(toB, new Market.Recipe("C", 1, List.of(need("B", 2)))), s), "C").recipe().between().isEmpty(), "cheaper is not always faster");

		// books: 5 trades an hour are too few for minHourly, but one still fits into 2 h
		String w = "ENCHANTMENT_ULTIMATE_WISE_", l = "ENCHANTMENT_LIFE_STEAL_"; var low = new Market.Price(1000, 1500, 2000, 100); var high = new Market.Price(30_000, 60_000, 20, 20);
		var books = Books.recipes(Set.of(w + 1, w + 4, w + 5, l + 1, l + 3, l + 4, l + 5, "ENCHANTMENT_COMPACT_1", "ENCHANTMENT_COMPACT_2"));
		check(books.contains(new Market.Recipe(w + 5, 1, List.of(need(w + 1, 16)))) && books.contains(new Market.Recipe(w + 5, 1, List.of(need(w + 4, 2)))), "16 of level 1 or 2 of level 4 make level 5");
		check(books.contains(new Market.Recipe(l + 3, 1, List.of(need(l + 1, 4)))) && books.stream().noneMatch(r -> r.out().equals(l + 4) || r.out().equals(l + 5) || r.out().contains("COMPACT")), "levels that can't be combined");
		var book = of(Market.crafts(Map.of(w + 1, low, w + 5, high), books, s), w + 5).flip();
		near(book.buyAt(), 16 * 1000.1, "16 books"); near(book.profit(), 59_999.9 * 0.9875 - 16 * 1000.1, "book profit"); check(book.qty() == 3, "2 h at 0.08 + 0.5 h each, got " + book.qty());
		// 0.5 h, then per book: 17 slots of 36 are a minute each, and 15 times 4 s in the anvil
		near(book.work(), 0.5 + 3 * (17 / 36.0 / 60 + 15 * 4 / 3600.0), "work"); near(book.score(), book.profit() * 3 / (3 * 0.58 + book.work()), "waiting and work");
		// Duplex on 2026-12-28: level IV was offered for 8M and level V for 4.4M
		check(Market.crafts(Map.of(w + 1, low, w + 4, high, w + 5, new Market.Price(30_000, 59_000, 20, 20)), Books.recipes(Set.of(w + 1, w + 4, w + 5)), s).stream().allMatch(x -> x.recipe().out().equals(w + 5)), "a book that costs more than a better one");
		// the NPC: 71,680 items are 31.1 inventories
		var npc = Market.npcFlips(Map.of("COAL", new Market.Price(4, 6, 1e6, 1e6)), Map.of("COAL", 5.0), s).getFirst();
		near(npc.work(), 0.5 + 71_680 / 2304.0 / 60, "carrying"); near(npc.score(), 0.9 * 71_680 / (0.7168 + npc.work()), "NPC score");
	}
	static Market.Craft of(List<Market.Craft> all, String out) { return all.stream().filter(c -> c.recipe().out().equals(out)).findFirst().orElseThrow(() -> new AssertionError("no way to make " + out)); }
	public static void main(String[] a) throws Exception {
		var s = new Flips.Settings(1_000_000, 14, 0.0125, 0.1, 2, 100, 1, 3, 8);
		var prices = Map.of("COAL", new Market.Price(4, 6, 1e6, 1e6), "ENCHANTED_COAL", new Market.Price(900, 1000, 1e4, 1e4));
		var recipes = Market.recipes();
		var craft = Market.crafts(prices, recipes, s).stream().map(Market.Craft::flip).toList();
		System.out.println(craft);
		check(!craft.isEmpty() && Math.abs(craft.getFirst().buyAt() - 160 * 4.1) < 1e-6, "craft cost");
		ways(s);
		System.out.println(Market.npcFlips(prices, Map.of("COAL", 5.0), s));
		var el = Market.parseElection(JsonParser.parseString("{\"mayor\":{\"perks\":[{\"name\":\"QUAD TAXES!!!\"}]},\"current\":{\"candidates\":[{\"name\":\"A\",\"votes\":1},{\"name\":\"B\",\"votes\":3,\"perks\":[{\"name\":\"p\"}]}]}}").getAsJsonObject());
		check(el.taxMultiplier() == 4 && el.leader().name().equals("B") && el.leader().share() == 0.75, "election");
		var h = new JsonArray();
		for (int i = 0; i < 10; i++) { var o = new JsonObject(); o.addProperty("timestamp", java.time.Instant.ofEpochSecond(1000 + i * 100).toString()); o.addProperty("buy", i < 5 ? 101 : 121); o.addProperty("sell", i < 5 ? 99 : 119); h.add(o); }
		check(Math.abs(Market.change(h, 1500) - 0.2) < 1e-9, "term change");
		var orders = new Orders();
		orders.onChat("[Bazaar] Buy Order Setup! 10x Wheat for 61 coins.", 0.0125);
		orders.onChat("[Bazaar] Bought 5x Wheat for 39 coins!", 0.0125);
		var file = java.nio.file.Files.createTempFile("flipside", ".json");
		orders.save(file);
		var again = new Orders(); again.load(file);
		check(again.open.size() == 1 && again.used() == 100, "persist");
		long office = Market.EPOCH + 5L * Market.YEAR + Market.TERM_OFFSET;
		check(Market.lastDay(office - 1) && Market.lastDay(office - 86_400) && !Market.lastDay(office - 86_401) && !Market.lastDay(office), "votes only stay open on the last day");
		System.out.println("all market tests passed");
	}
}
