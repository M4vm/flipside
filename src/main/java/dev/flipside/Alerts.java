package dev.flipside;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Prices you want to hear about. Each one tells once and then waits until you use it again. No Minecraft code in here. */
final class Alerts {
	private static final Pattern TYPED = Pattern.compile("([0-9][0-9,]*(?:\\.[0-9]*)?|\\.[0-9]+)\\s*([kmb]?)");
	private static final double MOST = 1e11; // more than anything in the bazaar costs

	static final class Alert {
		String id;
		boolean sell;     // the best sell offer, else the best buy order
		double price;
		boolean up;       // reached from below
		boolean ready;    // false until the price has been on the other side again
		long setAt;
		long reachedAt;   // 0 while it waits
		double reachedPrice;
		boolean seen;     // you have looked at the list since it was reached

		boolean waiting() {
			return reachedAt == 0;
		}

		private boolean reached(double now) {
			return up ? now >= price : now <= price;
		}

		/** How far the price has to move, as a part of the price now. Below 0 if it is already past. */
		double away(double now) {
			return (up ? price - now : now - price) / now;
		}

		/** Like "Sell offer rises to". */
		String when() {
			return (sell ? "Sell offer " : "Buy order ") + (up ? "rises to" : "falls to");
		}

		String moved() {
			return (sell ? "sell offer " : "buy order ") + (up ? "rose to" : "fell to");
		}
	}

	private List<Alert> list = new ArrayList<>();

	/** The price an alert looks at. 0 if there is none right now. */
	static double now(Market.Price p, boolean sell) {
		return p == null ? 0 : sell ? p.ask() : p.bid();
	}

	/** Adds an alert, the price now tells from which side it will be reached. Null if that is the price already. */
	Alert add(String id, boolean sell, double price, double now, long time) {
		if (price <= 0 || now <= 0 || price == now) return null;
		list.removeIf(a -> a.id.equals(id) && a.sell == sell && a.price == price);
		Alert a = new Alert();
		a.id = id;
		a.sell = sell;
		a.price = price;
		a.up = price > now;
		a.ready = true;
		a.setAt = time;
		list.add(a);
		return a;
	}

	void remove(Alert a) {
		list.remove(a);
	}

	/** Lets one that was reached wait again. It tells once the price has gone back and comes again. */
	void again(Alert a, long time) {
		a.reachedAt = 0;
		a.reachedPrice = 0;
		a.ready = a.seen = false;
		a.setAt = time;
	}

	/** Compares all with new prices. Returns the ones that were reached now. */
	List<Alert> check(Map<String, Market.Price> prices, long time) {
		List<Alert> out = new ArrayList<>();
		for (Alert a : list) {
			double now = now(prices.get(a.id), a.sell);
			// without any order there is no price, that is not a fall to 0
			if (!a.waiting() || now <= 0) continue;
			if (!a.ready) {
				a.ready = !a.reached(now);
			} else if (a.reached(now)) {
				a.reachedAt = time;
				a.reachedPrice = now;
				out.add(a);
			}
		}
		return out;
	}

	boolean anyWaiting() {
		return list.stream().anyMatch(Alert::waiting);
	}

	/** True if one was reached and you haven't looked at the list since. */
	boolean anyNew() {
		return list.stream().anyMatch(a -> !a.waiting() && !a.seen);
	}

	/** You look at the list. True if that changed something. */
	boolean seen() {
		boolean any = anyNew();
		for (Alert a : list) if (!a.waiting()) a.seen = true;
		return any;
	}

	/** The reached ones first, the last one on top, then the others by how close they are. */
	List<Alert> sorted(Map<String, Market.Price> prices) {
		List<Alert> out = new ArrayList<>(list);
		out.sort(Comparator.comparingLong((Alert a) -> -a.reachedAt).thenComparingDouble(a -> {
			double now = now(prices.get(a.id), a.sell);
			return now <= 0 ? Double.MAX_VALUE : Math.abs(a.away(now));
		}));
		return out;
	}

	/** The prices that still wait for this item. */
	List<Alert> of(String id) {
		return list.stream().filter(a -> a.waiting() && a.id.equals(id)).toList();
	}

	/** Reads "1,234.5", "250k" or "1.2m". 0 if it isn't a price. Prices have one decimal. */
	static double typed(String text) {
		Matcher m = TYPED.matcher(text.strip().toLowerCase(Locale.ROOT));
		if (!m.matches()) return 0;
		double times = switch (m.group(2)) {
			case "k" -> 1e3;
			case "m" -> 1e6;
			case "b" -> 1e9;
			default -> 1;
		};
		double price = Math.round(Double.parseDouble(m.group(1).replace(",", "")) * times * 10) / 10.0;
		return price > MOST ? 0 : price;
	}

	/** Writes to a temporary file first, so a crash can't leave a half-written one. */
	void save(Path file) throws IOException {
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(temp, new Gson().toJson(list));
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
	}

	/** A file that can't be read is kept under another name, because the next save would replace it. */
	void load(Path file) throws IOException {
		if (!Files.exists(file)) return;
		Alert[] read;
		try {
			read = new Gson().fromJson(Files.readString(file), Alert[].class);
		} catch (JsonParseException e) {
			Files.move(file, file.resolveSibling(file.getFileName().toString().replace(".json", ".broken.json")), StandardCopyOption.REPLACE_EXISTING);
			throw new IOException(e);
		}
		list = new ArrayList<>();
		if (read != null) for (Alert a : read) if (a != null && a.id != null && a.price > 0) list.add(a);
	}
}
