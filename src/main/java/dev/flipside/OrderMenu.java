package dev.flipside;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Reads your orders while you have the bazaar's orders menu open. It never opens it and never clicks. */
final class OrderMenu {
	private static final int SETTLED = 5; // ticks without a change, so chat messages about it have been handled
	private static List<Orders.Listed> last;
	private static int same;

	static void tick(Minecraft client) {
		if (!(client.gui.screen() instanceof ContainerScreen screen)) {
			last = null;
			return;
		}
		String title = screen.getTitle().getString().replaceAll("§.", "").strip();
		if (!is(title)) {
			last = null;
			return;
		}
		List<Orders.Listed> now = read(screen.getMenu().getContainer());
		same = now != null && now.equals(last) ? same + 1 : 0;
		last = now;
		if (same == SETTLED) FlipsideClient.ordersSeen(now);
	}

	/** Null while the menu is loading, or if an order can't be read: then it is not known which ones are gone. */
	private static List<Orders.Listed> read(Container menu) {
		// the frame is filled last
		if (menu.getItem(menu.getContainerSize() - 1).isEmpty()) return null;
		List<Orders.Listed> out = new ArrayList<>();
		for (int i = 0; i < menu.getContainerSize(); i++) {
			ItemStack item = menu.getItem(i);
			if (item.isEmpty() || !Orders.isOrder(item.getHoverName().getString())) continue;
			Orders.Listed order = listed(item);
			if (order == null) return null;
			out.add(order);
		}
		return out;
	}

	/** The order this item in the menu stands for, null if it isn't one or can't be read. */
	static Orders.Listed listed(ItemStack item) {
		return item.isEmpty() ? null : Orders.listed(item.getHoverName().getString(), lore(item));
	}

	/** An item's description, line by line. */
	static List<String> lore(ItemStack item) {
		var lore = item.get(DataComponents.LORE);
		return lore == null ? List.of() : lore.lines().stream().map(Component::getString).toList();
	}

	/** True for the menu with your orders. */
	static boolean is(String title) {
		return title.equals("Your Bazaar Orders") || title.equals("Co-op Bazaar Orders");
	}

	private OrderMenu() {}
}
