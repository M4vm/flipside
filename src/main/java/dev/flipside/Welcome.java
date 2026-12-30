package dev.flipside;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

import static dev.flipside.Chat.*;

/** The chat message for the first time you join SkyBlock with the mod: a short guide between two lines. */
final class Welcome {
	private static final int DELAY = 60; // ticks, so that it comes after what Hypixel sends when you join

	private static int wait; // 0 if there is nothing to show

	private Welcome() {}

	static void soon() {
		wait = DELAY;
	}

	static void tick(Minecraft client) {
		if (wait > 0 && client.player != null && --wait == 0) client.player.sendSystemMessage(message(client));
	}

	private static Component message(Minecraft client) {
		String key = FlipsideClient.keyName();
		List<Component> rows = new ArrayList<>();
		rows.add(text("Welcome to ", TEXT).append(name()));
		rows.add(text(key.startsWith("/") ? " Type " : " Press ", TEXT).append(bold(key, COINS)).append(text(" for the best flips, with graphs and a plan", LABEL)));
		rows.add(text(" Open an item in the bazaar", TEXT).append(text(" for its prices, ready to copy", LABEL)));
		rows.add(text(" Place an order", TEXT).append(text(" and you hear when you are outbid", LABEL)));
		rows.add(text(" It only shows things, you place every order yourself.", QUIET));
		rows.add(Component.literal(" ").append(text("[", QUIET).append(text("Open Flipside", COINS)).append(text("]", QUIET)).withStyle(s -> s
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Opens the terminal"))).withClickEvent(new ClickEvent.RunCommand("/flips")))));

		// as wide as the longest row, but never so wide that the chat would break the line in two
		int width = 0, chat = (int) (ChatComponent.getWidth(client.options.chatWidth().get()) / Math.max(0.1, client.options.chatScale().get()));
		for (Component row : rows) width = Math.max(width, client.font.width(row));
		Component line = text(" ".repeat(Math.max(1, Math.min(width, chat) / client.font.width(" "))), BUY).withStyle(s -> s.withStrikethrough(true));
		MutableComponent out = Component.empty().append(line);
		for (Component row : rows) out.append("\n").append(row);
		return out.append("\n").append(line);
	}

	/** The name with its two i's in the colours of the logo's dots. */
	private static MutableComponent name() {
		return Component.empty().append(bold("Fl", TEXT)).append(bold("i", BUY)).append(bold("ps", TEXT)).append(bold("i", COINS)).append(bold("de", TEXT));
	}
}
