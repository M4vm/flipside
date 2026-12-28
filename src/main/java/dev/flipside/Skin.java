package dev.flipside;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Draws the bazaar's menus in another look. The mixins call it in place of Minecraft's own drawing.
 * It only draws: the slots stay where they are and the clicks stay Minecraft's.
 */
public final class Skin {
	private static final int CLAIM = 0xFFE9EAEC, INVENTORY = 97;

	/** What is known about the open menu. Read again every 50 ms, that is as often as a menu can change. */
	private static WeakReference<Screen> screen = new WeakReference<>(null);
	private static boolean fits, browses; // the open menu is one of the bazaar's, and one where you look for items or orders
	private static long readAt, fitAt;
	private static MenuLook look = MenuLook.MINECRAFT;
	private static boolean[] hidden = {}, star = {};
	private static int[] tone = {}, frame = {};
	private static double[] traded = {}; // share of an order, -1 if the slot is none
	private static int chosen;           // the slot of the open category, -1 if there is none

	/** True if this menu gets another look. */
	public static boolean on(Screen open) {
		return look(open) && look != MenuLook.MINECRAFT;
	}

	/** True for the bazaar's menus where you look for items or orders. */
	static boolean browses(Screen open) {
		return look(open) && browses;
	}

	/** Finds out what the menu is, at most every 50 ms. False if it isn't one of the bazaar's. */
	private static boolean look(Screen open) {
		if (!(open instanceof ContainerScreen chest)) return false;
		long now = System.currentTimeMillis();
		boolean same = screen.get() == open;
		if (same && now - readAt < 50) return fits;
		Container menu = chest.getMenu().getContainer();
		String title = open.getTitle().getString().replaceAll("§.", "").strip();
		if (!same) {
			boolean after = fits && now - fitAt < 2000;
			fits = MenuLook.fits(title, after);
			browses = MenuLook.browses(title, after);
			screen = new WeakReference<>(open);
		}
		// an item's page can have any title
		boolean item = menu.getContainerSize() > 10 && name(menu.getItem(10)).equals("Buy Instantly");
		if (item) fits = browses = true;
		readAt = now;
		if (!fits) return false;
		fitAt = now;
		look = MenuLook.of(FlipsideClient.setting("bazaarLook"));
		if (look != MenuLook.MINECRAFT) read(menu, title, item);
		return true;
	}

	private static void read(Container menu, String title, boolean item) {
		int size = menu.getContainerSize();
		hidden = new boolean[size];
		star = new boolean[size];
		tone = new int[size];
		frame = new int[size];
		traded = new double[size];
		chosen = -1;
		Data.Snapshot live = Data.live();
		boolean orders = title.endsWith("Bazaar Orders"), items = !orders && live != null && browses && !item;
		for (int i = 0; i < size; i++) {
			ItemStack stack = menu.getItem(i);
			String name = name(stack);
			traded[i] = -1;
			hidden[i] = stack.isEmpty() || name.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("glass_pane");
			if (hidden[i]) continue;
			tone[i] = MenuLook.buys(name) ? Terminal.UP : MenuLook.sells(name) ? Terminal.GOLD : 0;
			if (i % 9 == 0 && title.equals("Bazaar ➜ " + name)) chosen = i;
			if (items) {
				String id = Panel.shown(stack, live);
				star[i] = id != null && FlipsideClient.favorite(id);
			}
			if (orders) order(i, stack);
		}
	}

	private static void order(int i, ItemStack stack) {
		String title = stack.getHoverName().getString();
		if (!Orders.isOrder(title)) return;
		var lore = stack.get(DataComponents.LORE);
		Orders.Listed listed = Orders.listed(title, lore == null ? List.of() : lore.lines().stream().map(Component::getString).toList());
		if (listed == null) return;
		traded[i] = (double) listed.traded() / listed.qty();
		// co-op members' orders aren't followed, so nothing is known about their place
		boolean outbid = listed.owner() == null && listed.traded() < listed.qty() && FlipsideClient.orders().open.stream().anyMatch(o -> o.outbid && !o.filled
				&& o.buy == listed.buy() && o.qty == listed.qty() && o.name.equals(listed.name()) && Math.abs(o.price - listed.price()) < 0.06);
		frame[i] = outbid || listed.expired() && listed.claimable() <= 0 ? Terminal.GOLD : listed.claimable() > 0 || listed.traded() >= listed.qty() ? CLAIM : 0;
	}

	private static String name(ItemStack stack) {
		return stack.isEmpty() ? "" : Data.bare(stack.getHoverName().getString());
	}

	/** True for the glass that only fills the menu. on() comes first. */
	public static boolean hides(Slot slot) {
		return slot != null && slot.index < hidden.length && hidden[slot.index];
	}

	/** The panels next to the bazaar's menus, in every look. */
	public static void beside(ContainerScreen open, GuiGraphicsExtractor g, int mouseX, int mouseY) {
		Minecraft client = Minecraft.getInstance();
		Panel.draw(client, open, g, mouseX, mouseY);
		Shelf.draw(client, open, g, mouseX, mouseY);
	}

	/** The menu and its slots, in place of the chest's picture. */
	public static void background(GuiGraphicsExtractor g, List<Slot> slots, int x, int y, int w, int h) {
		int split = y + h - INVENTORY;
		if (look == MenuLook.GLASS) {
			Terminal.round(g, x, y, w, h, 0x50FFFFFF);
			Terminal.round(g, x + 1, y + 1, w - 2, h - 2, 0xB0121417);
			g.fill(x + 8, y + 15, x + w - 8, y + 16, 0x20FFFFFF);
			g.fill(x + 8, split + 1, x + w - 8, split + 2, 0x20FFFFFF);
		} else {
			Terminal.box(g, x, y, w, h, Terminal.BG, Terminal.QUIET);
			if (look == MenuLook.TERMINAL) g.fill(x + 1, split + 1, x + w - 1, split + 2, Terminal.LINE);
		}
		if (look == MenuLook.CARDS) {
			// first all the edges, then what is inside, so slots that touch grow together
			for (int out = 3; out >= 2; out--) {
				for (Slot s : slots) {
					if (hides(s)) continue;
					int color = out == 3 ? 0xFF3A3D43 : s.index < hidden.length ? 0xFF26282D : 0xFF1C1E21;
					g.fill(x + s.x - out, y + s.y - out, x + s.x + 16 + out, y + s.y + 16 + out, color);
				}
			}
		}
		for (Slot s : slots) if (!hides(s)) slot(g, s.index, x + s.x - 1, y + s.y - 1);
	}

	private static void slot(GuiGraphicsExtractor g, int i, int x, int y) {
		boolean top = i < hidden.length, open = top && i == chosen;
		int tint = top ? tone[i] : 0, edge = top ? frame[i] : 0, accent = FlipsideClient.accent();
		switch (look) {
			case TERMINAL -> {
				if (edge == 0) edge = open ? accent : tint == 0 ? 0 : Terminal.mix(Terminal.mix(Terminal.QUIET, tint), tint);
				Terminal.slot(g, x, y, 18, ItemStack.EMPTY, edge);
				if (top) g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF383C42); // light enough for dark items
			}
			case CARDS -> {
				if (edge != 0) Terminal.box(g, x, y, 18, 18, 0xFF26282D, edge);
				else if (open || tint != 0) Terminal.round(g, x, y, 18, 18, Terminal.mix(Terminal.RAISED, open ? accent : tint));
			}
			case GLASS -> {
				g.fill(x + 1, y + 1, x + 17, y + 17, top ? 0x26FFFFFF : 0x10FFFFFF);
				if (open) g.fill(x - 3, y + 2, x - 1, y + 16, accent);
				if (tint != 0) g.fill(x + 1, y + 17, x + 17, y + 18, tint);
				if (edge != 0) g.outline(x, y, 18, 18, edge);
			}
			default -> {
			}
		}
	}

	/** Both titles, at Minecraft's own places. */
	public static void labels(GuiGraphicsExtractor g, Font font, Component title, int x, int y, Component inventory, int ix, int iy) {
		g.text(font, title.getString().replaceAll("§.", ""), x, y, Terminal.TEXT, false);
		g.text(font, inventory.getString(), ix, iy, Terminal.DIM, false);
	}

	/** What stands on top of the items: stars on favorites, and how much of an order has traded. */
	public static void marks(GuiGraphicsExtractor g, List<Slot> slots) {
		for (Slot s : slots) {
			if (s.index >= hidden.length || hidden[s.index]) continue;
			if (star[s.index]) Terminal.star(g, s.x + 10, s.y - 1, Terminal.GOLD);
			double done = traded[s.index];
			if (done < 0) continue;
			g.fill(s.x + 1, s.y + 13, s.x + 15, s.y + 15, 0xFF070808);
			if (done > 0) g.fill(s.x + 1, s.y + 13, s.x + 1 + Math.max(1, (int) (14 * Math.min(1, done))), s.y + 15, FlipsideClient.accent());
		}
	}

	private Skin() {}
}
