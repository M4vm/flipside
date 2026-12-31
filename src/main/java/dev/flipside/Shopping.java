package dev.flipside;

import java.util.List;

/** What a craft flip from the terminal still needs from the bazaar. It only counts, the player orders everything. No Minecraft code. */
final class Shopping {
	static final class Item {
		final String id, name;
		final int need;
		private int ordered;

		Item(String id, String name, int need) {
			this.id = id;
			this.name = name;
			this.need = need;
		}

		/** What there is no buy order for yet. */
		int left() {
			return Math.max(0, need - ordered);
		}
	}

	final String craft;
	final List<Item> items;

	Shopping(String craft, List<Item> items) {
		this.craft = craft;
		this.items = List.copyOf(items);
	}

	/** Counts new buy orders and what you bought instantly, and takes off what a cancelled order didn't get. text is the message the event is from. */
	void seen(Orders.Event e, String text) {
		if (!e.buy() || e.name() == null) return;
		// claiming an order is DONE too, but that one was counted when it was placed
		boolean more = e.what() == Orders.What.PLACED || e.what() == Orders.What.DONE && text.startsWith("[Bazaar] Bought ");
		if (!more && e.what() != Orders.What.CANCELLED) return;
		for (Item i : items) if (i.name.equals(e.name())) i.ordered = Math.max(0, i.ordered + (more ? e.qty() : -e.qty()));
	}

	/** How many of this item are still to be ordered, 0 if it isn't on the list. */
	int left(String id) {
		return items.stream().filter(i -> i.id.equals(id)).mapToInt(Item::left).sum();
	}

	boolean done() {
		return items.stream().allMatch(i -> i.left() == 0);
	}
}
