package dev.flipside;
import com.google.gson.*;
import java.util.*;
public class MarketTest {
	static void check(boolean b, String w) { if (!b) throw new AssertionError(w); }
	public static void main(String[] a) throws Exception {
		var s = new Flips.Settings(1_000_000, 14, 0.0125, 0.1, 2, 100, 1, 3, 8);
		var prices = Map.of("COAL", new Market.Price(4, 6, 1e6, 1e6), "ENCHANTED_COAL", new Market.Price(900, 1000, 1e4, 1e4));
		var recipes = Market.recipes();
		var craft = Market.craftFlips(prices, recipes, s);
		System.out.println(craft);
		check(!craft.isEmpty() && Math.abs(craft.getFirst().buyAt() - 160 * 4.1) < 1e-6, "craft cost");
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
		System.out.println("all market tests passed");
	}
}
