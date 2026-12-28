package dev.flipside;
import java.nio.file.*;
import java.util.List;
public class SearchesTest {
	static void check(boolean b, String m) { if (!b) throw new AssertionError(m); }
	static String title(String s) { return "Bazaar ➜ \"" + s + "\""; }
	public static void main(String[] a) throws Exception {
		var s = new Searches();
		check(s.seen("Bazaar ➜ Mining") == null && s.seen("Oddities ➜ Soulflow") == null && s.seen("Bazaar ➜ \"") == null && s.seen(title("")) == null && s.before(null).isEmpty(), "other menus are no searches");
		for (String q : List.of("one", "two", "three", "four", "five", "six", "seven")) check(q.equals(s.seen(title(q))), q);
		check(s.seen(title("seven")).equals("seven"), "the same title again");
		check(s.before("seven").equals(List.of("six", "five", "four", "three", "two")), "five without the open one: " + s.before("seven"));
		check(s.seen("Bazaar ➜ Mining") == null && s.before(null).equals(List.of("seven", "six", "five", "four", "three")), "all five on the main page");
		s.seen(title("FOUR"));
		check(s.before(null).equals(List.of("FOUR", "seven", "six", "five", "three")), "an old one moves up: " + s.before(null));
		s.sent("Enchanted Lapis Lazuli Block");
		check(s.seen("Bazaar ➜ \"Enchanted Lapis Lazul").equals("Enchanted Lapis Lazuli Block"), "cut off, but the mod sent it");
		s.sent("");
		s.seen(title("one"));
		check(s.seen("Bazaar ➜ \"Enchanted Lapis Lazu").equals("Enchanted Lapis Lazuli Block"), "cut off, but known");
		check(s.seen("Bazaar ➜ \"Some other very long th").equals("Some other very long th"), "cut off and new");
		Path file = Files.createTempDirectory("flipside").resolve("s.json");
		new Searches().load(file);
		s.save(file);
		var t = new Searches(); t.load(file);
		check(t.before(null).equals(s.before(null)) && t.before(null).size() == 5, "saved and read");
		Files.writeString(file, "[null,\" \",\"a\"]"); t = new Searches(); t.load(file);
		check(t.before(null).equals(List.of("a")), "odd lines in the file");
		System.out.println("all search tests passed");
	}
}
