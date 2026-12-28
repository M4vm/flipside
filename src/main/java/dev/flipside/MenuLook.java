package dev.flipside;

import java.util.Locale;
import java.util.Set;

/** The looks for the bazaar's menus, and what the menus and buttons are called. */
enum MenuLook {
	TERMINAL("Terminal", "Dark, every button in its own slot"),
	CARDS("Cards", "Dark, buttons that touch share a card"),
	GLASS("Glass", "See-through, with light slots"),
	MINECRAFT("Minecraft", "The chest as Minecraft draws it");

	/** The steps of a new order or an instant trade. */
	static final Set<String> STEPS = Set.of("How many do you want?", "How much do you want to pay?", "At what price are you selling?", "How many are you selling?",
			"Confirm Buy Order", "Confirm Sell Offer", "Confirm Instant Buy", "Confirm Instant Sell");
	private static final Set<String> OTHERS = Set.of("Order options", "Instasell Ignore List");
	/** Titles other menus on Hypixel have too. They only count right after a bazaar menu. */
	private static final Set<String> SHARED = Set.of("Confirm", "Are you sure?");
	private static final Set<String> BUYS = Set.of("Buy Instantly", "Create Buy Order", "Buy only one!", "Buy a stack!", "Fill my inventory!", "Buy Order");
	private static final Set<String> SELLS = Set.of("Sell Instantly", "Create Sell Offer", "Sell Inventory Now", "Sell Sacks Now", "Sell Essence Now", "Sell whole inventory!", "Sell Offer");

	final String label, about;

	MenuLook(String label, String about) {
		this.label = label;
		this.about = about;
	}

	static MenuLook of(String setting) {
		for (MenuLook look : values()) if (look.key().equalsIgnoreCase(setting.strip())) return look;
		return setting.strip().equalsIgnoreCase("default") ? MINECRAFT : TERMINAL; // its name in the first test version
	}

	String key() {
		return name().toLowerCase(Locale.ROOT);
	}

	MenuLook next() {
		return values()[(ordinal() + 1) % values().length];
	}

	/** True for the title of a bazaar menu. after: the menu before it was one. */
	static boolean fits(String title, boolean after) {
		return browses(title, after) || STEPS.contains(title) || OTHERS.contains(title) || after && SHARED.contains(title) || instant(title) || title.endsWith("➜ Graphs");
	}

	/**
	 * True for a menu where you look for items or orders, not for the steps of a new order. An item's page is called after its group,
	 * like "Voidgloom Seraph ➜ Soulflow", so its title alone doesn't tell. A long one can lose its arrow.
	 */
	static boolean browses(String title, boolean after) {
		return Data.bazaar(title) && !instant(title) || after && !instant(title) && !STEPS.contains(title) && (title.contains("➜") || title.length() >= 30);
	}

	private static boolean instant(String title) {
		return title.endsWith("➜ Instant Buy") || title.endsWith("➜ Instant");
	}

	static boolean buys(String button) {
		return BUYS.contains(button);
	}

	static boolean sells(String button) {
		return SELLS.contains(button);
	}
}
