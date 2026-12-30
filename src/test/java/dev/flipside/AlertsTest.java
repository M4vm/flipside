package dev.flipside;
import java.nio.file.*;
import java.util.*;
public class AlertsTest {
	static void check(boolean b, String m) { if (!b) throw new AssertionError(m); }
	static Map<String, Market.Price> at(double bid, double ask) { return Map.of("COAL", new Market.Price(bid, ask, 1, 1)); }
	public static void main(String[] x) throws Exception {
		Object[][] typed = {{"1,234.5", 1234.5}, {"250k", 250e3}, {"1.2M", 1.2e6}, {" 3 b ", 3e9}, {".5", .5}, {"7.", 7.0}, {"1.26", 1.3}, {"0", 0.0}, {"0.01", 0.0}, {"", 0.0}, {"abc", 0.0}, {"1.2.3", 0.0}, {"-5", 0.0}, {"1e9", 0.0}, {"5kk", 0.0}, {"999999b", 0.0}, {"9999999999999999", 0.0}};
		for (Object[] t : typed) check(Alerts.typed((String) t[0]) == (Double) t[1], t[0] + " is " + Alerts.typed((String) t[0]));

		var s = new Alerts();
		check(s.add("COAL", true, 100, 100, 1) == null && s.add("COAL", true, 0, 100, 1) == null && s.add("COAL", true, 90, 0, 1) == null && !s.anyWaiting(), "nothing to wait for");
		var up = s.add("COAL", true, 110, 100, 1);
		var down = s.add("COAL", false, 80, 90, 1);
		check(up.up && !down.up && up.when().equals("Sell offer rises to") && down.when().equals("Buy order falls to"), "the side comes from the price now");
		check(s.check(at(90, 109.9), 5).isEmpty() && s.check(Map.of(), 5).isEmpty() && s.check(at(0, 0), 5).isEmpty(), "not reached, no such item, no orders");
		check(s.check(at(110, 100), 5).isEmpty(), "each looks at its own side");
		check(Math.abs(up.away(100) - 0.1) < 1e-9 && Math.abs(down.away(100) - 0.2) < 1e-9 && up.away(120) < 0, "how far");
		check(s.sorted(at(82, 100)).equals(List.of(down, up)), "the closest first");
		check(s.check(at(90, 110), 7).equals(List.of(up)) && up.reachedAt == 7 && up.reachedPrice == 110 && s.anyNew(), "reached exactly");
		check(s.check(at(90, 130), 8).isEmpty(), "tells once");
		check(s.sorted(at(82, 100)).equals(List.of(up, down)) && s.of("COAL").equals(List.of(down)), "reached ones first, and not in the graph");
		check(s.seen() && !s.anyNew() && !s.seen(), "looked at");
		s.again(up, 9);
		check(s.check(at(90, 120), 10).isEmpty() && s.check(at(90, 105), 11).isEmpty() && s.check(at(90, 111), 12).equals(List.of(up)), "again: goes back first, then tells");
		check(s.check(at(50, 300), 13).equals(List.of(down)) && !s.anyWaiting(), "a jump past it counts");
		check(s.add("COAL", true, 110, 100, 14) != up && s.sorted(at(1, 1)).size() == 2, "the same one again replaces the old");

		Path file = Files.createTempDirectory("flipside").resolve("a.json");
		new Alerts().load(file);
		s.save(file);
		var t = new Alerts(); t.load(file);
		var read = t.sorted(at(90, 100));
		check(read.size() == 2 && read.get(0).reachedAt == 13 && read.get(1).price == 110 && read.get(1).ready && read.get(1).up && read.get(1).sell, "saved and read");
		check(t.check(at(90, 200), 20).size() == 1, "reached while the game was closed");
		Files.writeString(file, "[null,{\"id\":\"A\"},{\"price\":5},{\"id\":\"B\",\"price\":5}]"); t = new Alerts(); t.load(file);
		check(t.sorted(Map.of()).size() == 1, "odd lines in the file");
		Files.writeString(file, "[{broken"); boolean told = false;
		try { new Alerts().load(file); } catch (java.io.IOException e) { told = true; }
		check(told && !Files.exists(file) && Files.exists(file.resolveSibling("a.broken.json")), "a broken file is kept");
		System.out.println("all alert tests passed");
	}
}
