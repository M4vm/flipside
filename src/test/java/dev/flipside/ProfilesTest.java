package dev.flipside;
import java.io.IOException;
import java.nio.file.*;
import java.util.stream.Stream;
public class ProfilesTest {
	static final String A = "11111111-1111-4222-8333-444455556666", B = "22222222-1111-4222-8333-444455556666", C = "33333333-1111-4222-8333-444455556666";
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	static boolean join(Profiles p, Orders o, String name, String id) throws IOException {
		check(!p.seen("You are playing on profile: " + name, o), "the name alone changes nothing");
		return p.seen("Profile ID: " + id, o);
	}
	static Orders say(Orders o, String... lines) { for (String l : lines) o.onChat("[Bazaar] " + l, 0.0125); return o; }
	public static void main(String[] a) throws Exception {
		Path dir = Files.createTempDirectory("flipside-profiles"), folder = dir.resolve("flipside-profiles");
		try {
			// what was saved before goes to the first profile, and the old files stay
			var old = say(new Orders(), "Buy Order Setup! 64x Coal for 640 coins.", "Buy Order Setup! 10x Sand for 100 coins.", "Your Buy Order for 10x Sand was filled!", "Claimed 10x Sand worth 100 coins bought for 10 each!");
			old.ledger.measured("Coal", true, 3, 100, 100);
			old.save(dir.resolve("flipside-state.json")); old.ledger.save(dir.resolve("flipside-profit.json"));
			String before = Files.readString(dir.resolve("flipside-profit.json"));
			var p = new Profiles(dir); var o = new Orders(); p.start(o);
			check(o.open.size() == 1 && o.ledger.unsold() == 100 && p.name().isEmpty(), "the old files, no profile yet");
			check(join(p, o, "Mango (Co-op)", A) && p.name().equals("Mango"), "first profile, name without co-op");
			check(o.open.size() == 1 && o.ledger.unsold() == 100, "it gets what was there");
			check(Files.readString(dir.resolve("flipside-profit.json")).equals(before), "the old files stay the same");
			check(!join(p, o, "Mango (Co-op)", A), "joining again changes nothing");

			// another profile starts empty, but with the daily limit and the fill speeds
			double used = o.used(), hours = o.ledger.measuredHours();
			check(used == 740 && hours == 3, "some limit used, " + used + ", " + hours);
			check(!p.seen("Your profile was changed to: Kiwi", o), "only the id counts");
			check(join(p, o, "Kiwi", B) && p.name().equals("Kiwi"), "second profile");
			check(o.open.isEmpty() && o.ledger.unsold() == 0 && o.ledger.sales().isEmpty(), "nothing from the first one");
			check(o.used() == used && o.ledger.measuredHours() == hours, "one limit, one fill speed");
			say(o, "Sell Offer Setup! 5x Clay for 50 coins."); o.ledger.measured("Clay", false, 2, 100, 100); p.save(o);

			// and back: each has its own again, the newer limit and speeds come along
			check(join(p, o, "Mango (Co-op)", A) && o.open.size() == 1 && o.open.getFirst().name.equals("Coal") && o.ledger.unsold() == 100, "the first one again");
			check(o.used() > used && o.ledger.measuredHours() == 5, "what the other profile added");
			check(join(p, o, "Kiwi", B) && o.open.size() == 1 && o.open.getFirst().name.equals("Clay"), "the second one again");

			// after a restart the last one is there, before you join
			var p2 = new Profiles(dir); var o2 = new Orders(); p2.start(o2);
			check(p2.name().equals("Kiwi") && o2.open.size() == 1 && o2.open.getFirst().name.equals("Clay") && o2.used() == o.used() && o2.ledger.measuredHours() == 5, "restart");
			check(join(p2, o2, "Mango (Co-op)", A) && o2.open.getFirst().name.equals("Coal"), "then the other one");

			// players can't fake it, and other texts are left alone
			for (String s : new String[] {"[MVP+] Someone: Profile ID: " + C, "From Someone: Profile ID: " + C, "Profile ID: ../../evil", "Profile ID: " + C + " x", "Party > Someone: You are playing on profile: Lime"}) check(!p2.seen(s, o2) && p2.name().equals("Mango"), s);
			check(join(p2, o2, "Lime", C) && p2.name().equals("Lime"), "a third one");

			// broken files: that profile starts new, the file is kept, the others are fine
			Files.writeString(folder.resolve(B + "-profit.json"), "{broken");
			check(join(p2, o2, "Kiwi", B) && o2.open.size() == 1 && o2.ledger.unsold() == 0 && o2.ledger.measuredHours() == 5, "only the profit is new");
			check(Files.readString(folder.resolve(B + "-profit.broken.json")).equals("{broken"), "kept");
			Files.writeString(folder.resolve("profiles.json"), "{broken");
			var p3 = new Profiles(dir); var o3 = new Orders(); p3.start(o3);
			check(p3.name().isEmpty(), "no list");
			check(join(p3, o3, "Kiwi", B) && o3.open.size() == 1 && o3.open.getFirst().name.equals("Clay"), "the files are still found, the oldest ones don't replace them");
			check(join(p3, o3, "Mango (Co-op)", A) && o3.open.getFirst().name.equals("Coal"), "also the other one");

			// a full disk: says so, and still doesn't mix them up
			try (Stream<Path> all = Files.list(folder)) { check(all.noneMatch(f -> f.toString().endsWith(".tmp")), "no temporary files left"); }
			Files.delete(folder.resolve(A + "-orders.json")); Files.createDirectories(folder.resolve(A + "-orders.json").resolve("x"));
			boolean told = false;
			try { join(p3, o3, "Kiwi", B); } catch (IOException e) { told = true; }
			check(told && p3.name().equals("Kiwi") && o3.open.getFirst().name.equals("Clay"), "could not save, but changed");
		} finally {
			try (Stream<Path> all = Files.walk(dir)) { for (Path f : all.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(f); }
		}
		System.out.println("all profile tests passed");
	}
}
