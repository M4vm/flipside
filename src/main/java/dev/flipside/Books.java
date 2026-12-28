package dev.flipside;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What books.json knows about enchanted books, made with tools/make_books.py. No Minecraft code in here. */
final class Books {
	private static final Map<String, Integer> HIGHEST = new HashMap<>(); // the level that combining stops at
	private static final Map<String, String> NAMES = new HashMap<>(); // only where the id says something else

	static {
		try (Reader in = new InputStreamReader(Books.class.getResourceAsStream("/books.json"), StandardCharsets.UTF_8)) {
			JsonObject all = JsonParser.parseReader(in).getAsJsonObject();
			for (var e : all.getAsJsonObject("combine").entrySet()) HIGHEST.put(e.getKey(), e.getValue().getAsInt());
			for (var e : all.getAsJsonObject("names").entrySet()) NAMES.put(e.getKey(), e.getValue().getAsString());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Two books of the same level make one of the next, for free. From every lower level that is traded. */
	static List<Market.Recipe> recipes(Set<String> traded) {
		List<Market.Recipe> out = new ArrayList<>();
		HIGHEST.forEach((enchantment, highest) -> {
			for (int high = 2; high <= highest; high++) {
				String book = enchantment + "_" + high;
				if (!traded.contains(book)) continue;
				for (int low = 1; low < high; low++) {
					String from = enchantment + "_" + low;
					if (traded.contains(from)) out.add(new Market.Recipe(book, 1, List.of(new Market.Need(from, 1 << high - low))));
				}
			}
		});
		return out;
	}

	/** True if a higher level of the same enchantment costs no more. Then only odd trades happen at this price, nobody needs the lower book. */
	static boolean overpriced(String id, Map<String, Market.Price> prices) {
		int end = id.lastIndexOf('_') + 1;
		for (int level = Integer.parseInt(id.substring(end)) + 1; level <= 10; level++) {
			Market.Price better = prices.get(id.substring(0, end) + level);
			if (better != null && better.ask() <= prices.get(id).ask()) return true;
		}
		return false;
	}

	/** The enchantment's name in the game without its level, or null if the id has it. */
	static String name(String id) {
		return NAMES.get(id.replaceFirst("_\\d+$", ""));
	}

	private Books() {}
}
