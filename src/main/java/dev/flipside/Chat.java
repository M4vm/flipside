package dev.flipside;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.client.Minecraft;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.ResolvableProfile;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

/** The mod's own chat lines for the bazaar: one line with the item's icon, and a card with the details when you point at it. */
final class Chat {
	static final int BUY = 0x5EE6C1, SELL = 0x7FB8FF, COINS = 0xFFCC66, LOSS = 0xFF7A85, TEXT = 0xF2F2F4, LABEL = 0xA6A6AE, QUIET = 0x85858F;

	private Chat() {}

	/** tax includes the mayor's part. */
	static Component line(Orders.Event e, double tax) {
		int side = e.buy() ? BUY : SELL;
		if (e.name() == null) return Component.empty().append(text("Cancelled ", LABEL)).append(text("buy order", TEXT)).append(text("  " + Draw.compact(e.coins()) + " back", QUIET));
		MutableComponent line = Component.empty().append(icon(e.name())), card = title(e.name());
		String word = switch (e.what()) {
			case PLACED -> e.buy() ? "Buying" : "Selling";
			case FILLED -> "Filled";
			case DONE -> e.buy() ? "Bought" : "Sold";
			case CANCELLED -> "Cancelled";
		};
		boolean cancelled = e.what() == Orders.What.CANCELLED;
		line.append(text(word + " ", cancelled ? LABEL : side)).append(text(String.format(Locale.US, "%,d ", e.qty()) + e.name(), TEXT));
		if (cancelled) {
			line.append(text(e.buy() ? "  " + Draw.compact(e.coins()) + " back" : "  sell offer", QUIET));
			row(card, "Cancelled", e.buy() ? "buy order" : "sell offer", TEXT);
			row(card, "You got back", e.buy() ? whole(e.coins()) + " coins" : String.format(Locale.US, "%,d items", e.qty()), COINS);
			return finish(line, card, e.name());
		}
		if (e.coins() > 0) line.append(text("  " + Draw.compact(e.coins()), COINS));
		if (e.each() > 0) row(card, "Price", Draw.price(e.each()) + " each", TEXT);
		double gross = e.buy() ? e.coins() : e.coins() / (1 - tax);
		if (!e.buy() && e.coins() > 0) row(card, "Tax", "-" + whole(gross - e.coins()), LOSS);
		if (e.coins() > 0) row(card, e.buy() ? "Total" : e.what() == Orders.What.DONE ? "You got" : "You get", whole(e.coins()), COINS);
		if (e.counted() > 0) {
			// what was sold may be more than what is known to be bought
			double profit = e.coins() * e.counted() / e.qty() - e.paid();
			row(card, "Paid", Draw.price(e.paid() / e.counted()) + " each", TEXT);
			if (e.what() == Orders.What.DONE) line.append(bold("  " + Draw.signed(profit), profit < 0 ? LOSS : BUY));
			row(card, e.what() == Orders.What.DONE ? "Profit" : "Profit if it sells", (profit > 0 ? "+" : "") + whole(profit), profit < 0 ? LOSS : BUY);
			if (e.counted() < e.qty()) row(card, "Counted", String.format(Locale.US, "%,d of %,d", e.counted(), e.qty()), LABEL);
		} else if (!e.buy() && e.what() == Orders.What.DONE) {
			row(card, "Profit", "unknown, not bought here", LABEL);
		}
		if (e.took() > 0) row(card, "Took", took(e.took()), TEXT);
		if (e.what() == Orders.What.PLACED && e.each() > 0) line.append(text("  " + Draw.compactPrice(e.each()) + " each", QUIET));
		else if (e.took() > 0 && (e.buy() || e.what() == Orders.What.FILLED)) line.append(text("  in " + took(e.took()), QUIET));
		if (e.what() == Orders.What.FILLED) line.append(orders());
		return finish(line, card, e.name());
	}

	/** best is the best price of another player. advice may be null. */
	static Component outbid(Orders.Order o, double best, Advice advice) {
		MutableComponent line = Component.empty().append(icon(o.name)), card = title(o.name);
		line.append(text("Outbid ", COINS)).append(text(String.format(Locale.US, "%,d ", o.qty) + o.name, TEXT))
				.append(text("  " + (advice != null ? advice.line() : o.ahead > 0 ? o.queue() : "best is " + Draw.compactPrice(best)), QUIET)).append(orders());
		row(card, o.buy ? "Your buy order" : "Your sell offer", Draw.price(o.price), TEXT);
		row(card, "Best now", Draw.price(best), COINS);
		if (o.ahead > 0) row(card, "Before yours", String.format(Locale.US, "%,d", o.ahead), TEXT);
		if (advice != null) {
			for (Advice.Row r : advice.rows()) row(card, r.label(), r.value(), r.loss() ? LOSS : TEXT);
			card.append(text("\n" + advice.first(), COINS));
		} else if (o.ahead > 0) row(card, "Waiting", o.queue(), TEXT);
		return finish(line, card, o.name);
	}

	static Component reached(Alerts.Alert a) {
		String name = Flips.shownName(a.id);
		MutableComponent line = Component.empty().append(icon(name)), card = title(name);
		line.append(text("Alert ", COINS)).append(text(name, TEXT)).append(text("  " + a.moved() + " ", QUIET)).append(text(Draw.price(a.reachedPrice), TEXT));
		row(card, a.sell ? "Sell offer now" : "Buy order now", Draw.price(a.reachedPrice), TEXT);
		row(card, "Your alert", Draw.price(a.price), COINS);
		return finish(line, card, name);
	}

	private static MutableComponent finish(MutableComponent line, MutableComponent card, String name) {
		card.append(text("\n\nClick for the graph", COINS));
		return line.withStyle(s -> s.withHoverEvent(new HoverEvent.ShowText(card)).withClickEvent(new ClickEvent.RunCommand("/flips item " + name)));
	}

	/** Has its own click: one command that opens the orders. */
	private static MutableComponent orders() {
		return text("  [", QUIET).append(text("Orders", COINS)).append(text("]", QUIET)).withStyle(s -> s
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Open your bazaar orders")))
				.withClickEvent(new ClickEvent.RunCommand("/flips manage")));
	}

	private static MutableComponent title(String name) {
		return Component.empty().append(icon(name)).append(bold(name, TEXT));
	}

	static void row(MutableComponent card, String label, String value, int color) {
		card.append(text("\n" + label + "  ", LABEL)).append(text(value, color));
	}

	static MutableComponent text(String s, int color) {
		return Component.literal(s).withStyle(style -> style.withColor(color));
	}

	static MutableComponent bold(String s, int color) {
		return text(s, color).withStyle(style -> style.withBold(true));
	}

	private static String whole(double coins) {
		return String.format(Locale.US, "%,.0f", coins);
	}

	static String took(long ms) {
		long minutes = ms / 60_000;
		if (minutes < 1) return "under 1 min";
		if (minutes < 60) return minutes + " min";
		if (minutes < 1440) return minutes / 60 + " h" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
		return minutes / 1440 + " d" + (minutes % 1440 < 60 ? "" : " " + minutes % 1440 / 60 + " h");
	}

	/** The item's picture and a space, or nothing if it isn't known (yet). */
	static Component icon(String name) {
		Data.Snapshot live = Data.live();
		String id = live == null ? null : live.idByName().get(name);
		Look look = id == null ? null : Flips.look(id);
		if (look == null) return Component.empty();
		MutableComponent picture = null;
		// Hypixel's own pictures are only there while its resource pack is loaded
		if (look.model() != null) picture = sprite(AtlasIds.ITEMS, Identifier.tryParse(look.model()));
		if (picture == null && look.skin() != null) {
			var textures = new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", look.skin())));
			UUID uuid = UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8));
			picture = Component.object(new PlayerSprite(ResolvableProfile.createResolved(new GameProfile(uuid, "", textures)), true), Component.empty());
		}
		// a few items have more than one picture, and blocks only have sides
		for (String end : new String[] {"", "_00", "_standby"}) if (picture == null) picture = sprite(AtlasIds.ITEMS, vanilla("item/" + look.item() + end));
		for (String end : new String[] {"", "_front", "_side", "_top"}) if (picture == null) picture = sprite(AtlasIds.BLOCKS, vanilla("block/" + look.item() + end));
		return picture == null ? Component.empty() : Component.empty().append(picture.withStyle(s -> s.withColor(0xFFFFFF))).append(" ");
	}

	private static Identifier vanilla(String path) {
		return Identifier.tryParse("minecraft:" + path.replace("minecraft:", ""));
	}

	private static MutableComponent sprite(Identifier atlas, Identifier picture) {
		if (picture == null) return null;
		var all = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(atlas);
		return all.getSprite(picture) == all.missingSprite() ? null : Component.object(new AtlasSprite(atlas, picture), Component.empty()); // without a name in the log
	}
}
