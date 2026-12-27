package dev.flipside;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.world.inventory.Slot;

import java.util.List;

/** Frames the item you opened from the terminal in Hypixel's search results. It only draws, the click is yours. */
final class Pointer {
	private static final int COLOR = 0xFF5EE6C1;
	private static String wanted; // null when there is nothing to point at
	private static boolean seen;  // the bazaar has opened since
	private static int idle;      // ticks without any menu

	static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof ContainerScreen chest) {
				ScreenEvents.afterExtract(screen).register((same, g, mouseX, mouseY, delta) -> draw(chest, g));
			}
		});
	}

	static void pointAt(String name) {
		wanted = name;
		seen = false;
		idle = 0;
	}

	/** Stops once the bazaar is closed, or didn't open within 5 s. Menus can be gone for a moment between two pages. */
	static void tick(Minecraft client) {
		if (wanted == null) return;
		idle = client.gui.screen() == null ? idle + 1 : 0;
		if (idle > (seen ? 20 : 100)) wanted = null;
	}

	private static void draw(ContainerScreen screen, GuiGraphicsExtractor g) {
		if (wanted == null) return;
		// enchantments can have a page for their levels in between, with another title
		if (screen.getTitle().getString().contains("Bazaar")) seen = true;
		if (!seen) return;
		int rows = screen.getMenu().getRowCount();
		List<Slot> slots = screen.getMenu().slots.subList(0, rows * 9);
		List<String> names = slots.stream().map(s -> s.getItem().isEmpty() ? "" : s.getItem().getHoverName().getString().replaceAll("§.", "").strip()).toList();
		if (names.contains("Buy Instantly")) { // the item's own page, so it was found
			wanted = null;
			return;
		}
		// where a chest menu puts its top left corner
		int left = (screen.width - 176) / 2, top = (screen.height - 114 - rows * 18) / 2;
		for (int i : Data.sameName(names, wanted)) {
			int x = left + slots.get(i).x, y = top + slots.get(i).y;
			g.outline(x - 1, y - 1, 18, 18, COLOR);
			g.outline(x - 2, y - 2, 20, 20, COLOR);
		}
	}

	private Pointer() {}
}
