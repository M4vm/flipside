package dev.flipside;
public class MenuLookTest {
	static void check(boolean b, String m) { if (!b) throw new AssertionError(m); }
	public static void main(String[] a) {
		for (String t : new String[] {"Bazaar ➜ Mining", "Oddities ➜ Soulflow", "Your Bazaar Orders", "Confirm Buy Order", "How many do you want?", "Order options", "Soulflow ➜ Instant Buy", "Soulflow ➜ Graphs"}) check(MenuLook.fits(t, false), t);
		for (String t : new String[] {"Large Chest", "Museum ➜ Weapons", "Auction House", "Confirm", "Are you sure?", ""}) check(!MenuLook.fits(t, false), t);
		check(MenuLook.fits("Confirm", true) && MenuLook.fits("Are you sure?", true) && !MenuLook.fits("Large Chest", true), "right after a bazaar menu");
		String page = "Voidgloom Seraph ➜ Soulflow";
		check(!MenuLook.fits(page, false) && MenuLook.fits(page, true) && MenuLook.browses(page, true) && MenuLook.browses("Bazaar ➜ Mining", false), "pages called after a group");
		check(!MenuLook.browses("Confirm Buy Order", true) && !MenuLook.browses("How many do you want?", true) && !MenuLook.browses("Soulflow ➜ Instant Buy", true) && !MenuLook.browses("Order options", true), "steps are no place to browse");
		check(MenuLook.of("GLASS ") == MenuLook.GLASS && MenuLook.of("nonsense") == MenuLook.TERMINAL && MenuLook.of("") == MenuLook.TERMINAL && MenuLook.of("default") == MenuLook.MINECRAFT, "setting");
		MenuLook look = MenuLook.TERMINAL; for (int i = 0; i < 4; i++) { check(MenuLook.of(look.key()) == look, "key"); look = look.next(); }
		check(look == MenuLook.TERMINAL, "once around");
		check(MenuLook.buys("Create Buy Order") && MenuLook.sells("Sell Instantly") && !MenuLook.buys("BUY Enchanted Diamond") && !MenuLook.buys("Go Back") && !MenuLook.sells("Go Back"), "buttons");
		System.out.println("all menu look tests passed");
	}
}
