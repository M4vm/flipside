package dev.flipside;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.List;

/** Your open orders in a corner of the game while you play SkyBlock. */
final class Hud {
	private static final int ROWS = 6, ROW = 11;
	static final int WIDTH = 190;
	private static final int BACK = 0xB0121315, TEXT = 0xFFE9EAEC, DIM = 0xFF9DA0A6, GOLD = 0xFFFFCC66;

	static void register() {
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("flipside", "orders"), (g, delta) -> draw(g));
	}

	private static void draw(GuiGraphicsExtractor g) {
		Minecraft client = Minecraft.getInstance();
		List<Orders.Order> orders = FlipsideClient.orders().open;
		if (orders.isEmpty() || !FlipsideClient.hudShown() || client.gui.screen() instanceof Terminal || client.gui.screen() instanceof HudMove || client.debugEntries.isOverlayVisible() || !FlipsideClient.onSkyblock()) return;
		int x = left(g.guiWidth()), y = top(g.guiHeight());
		if (!Panel.covers(x, y, WIDTH, height()) && !Shelf.covers(x, y, WIDTH, height())) list(g, x, y);
	}

	static int left(int width) {
		return Math.clamp(FlipsideClient.hudX(), 0, Math.max(0, width - WIDTH));
	}

	static int top(int height) {
		return Math.clamp(FlipsideClient.hudY(), 0, Math.max(0, height - height()));
	}

	/** Without orders there is one line, which only shows while you move the list. */
	static int height() {
		return Math.clamp(FlipsideClient.orders().open.size(), 1, ROWS) * ROW + 4;
	}

	static void list(GuiGraphicsExtractor g, int x, int y) {
		List<Orders.Order> orders = FlipsideClient.orders().sorted();
		int shown = orders.size() <= ROWS ? orders.size() : ROWS - 1, more = orders.size() - shown;
		Font font = Minecraft.getInstance().font;
		g.fill(x, y, x + WIDTH, y + height(), BACK);
		if (orders.isEmpty()) g.text(font, "Your orders show up here", x + 4, y + 4, DIM, false);
		for (int i = 0; i < shown; i++) {
			Orders.Order o = orders.get(i);
			int ty = y + 4 + i * ROW, right = x + WIDTH - 4;
			String status = o.status(), done = o.progress();
			g.text(font, status, right - font.width(status), ty, o.outbid && !o.filled || o.expired ? GOLD : o.filled ? TEXT : DIM, false);
			right -= 40;
			g.text(font, done, right - font.width(done), ty, DIM, false);
			if (!done.isEmpty()) right -= 26;
			g.text(font, o.buy ? "Buy" : "Sell", x + 4, ty, DIM, false);
			g.text(font, fit(font, o.name, right - x - 28), x + 28, ty, TEXT, false);
		}
		if (more > 0) g.text(font, more + " more", x + 4, y + 4 + shown * ROW, DIM, false);
	}

	private static String fit(Font font, String s, int width) {
		return font.width(s) <= width ? s : font.plainSubstrByWidth(s, width - font.width("...")) + "...";
	}

	private Hud() {}
}
