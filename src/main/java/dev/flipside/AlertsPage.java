package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Map;

import static dev.flipside.Draw.*;

/** The tab with the price alerts: a line to add one for the open item, and all that there are. */
final class AlertsPage extends Part {
	private static final int[] STEPS = {-10, -5, 5, 10}; // percent from the price now
	private static final int ROW = 20, LIST = 38; // the height of a row, and where the list starts

	final EditBox price; // has the keyboard only after a click on it, like the search
	int scroll;
	private boolean sell = true;
	private String typedFor; // the item the price in the field is for

	AlertsPage(Terminal terminal) {
		super(terminal);
		price = new EditBox(this.font, 0, 0, 78, 9, Component.literal("Alert price"));
		price.setBordered(false);
		price.setMaxLength(16);
		price.setTextColor(TEXT);
		price.setTextShadow(false);
		price.visible = false;
	}

	/** The field must not take keys while it isn't on screen. */
	void hide() {
		price.visible = false;
		if (price.isFocused()) terminal.setFocused(null);
	}

	void draw(GuiGraphicsExtractor g, Data.Snapshot live, int x, int y, int w, int h) {
		FlipsideClient.alertsSeen();
		String id = terminal.selected;
		if (id == null || !id.equals(typedFor)) {
			typedFor = id;
			price.setValue("");
		}
		double now = now(live);
		if (now > 0) {
			price.visible = true;
			form(g, now, x, y, w);
		} else {
			hide();
			text(g, id == null ? "Pick an item on the left to add an alert" : live == null || old(live) ? "Prices loading" : "No price for this item right now", x, y + 4, DIM);
		}
		list(g, live == null ? Map.of() : live.prices(), x, y + LIST, w, h - LIST);
	}

	/** The price the open item has now, on the chosen side. 0 if it isn't known, or too old to tell from which side an alert is reached. */
	private double now(Data.Snapshot live) {
		return live == null || old(live) || terminal.selected == null ? 0 : Alerts.now(live.prices().get(terminal.selected), sell);
	}

	private static boolean old(Data.Snapshot live) {
		return System.currentTimeMillis() - live.at() > FlipsideClient.OLD_PRICES;
	}

	private void form(GuiGraphicsExtractor g, double now, int x, int y, int w) {
		int at = x;
		chip(g, at, y, 61, 15, "Sell offer", sell, () -> sell = true);
		chip(g, at += 63, y, 61, 15, "Buy order", !sell, () -> sell = false);
		at += 69;
		box(g, at, y, 90, 15, over(at, y, 90, 15) ? RAISED : CARD, price.isFocused() ? DIM : QUIET);
		hits.add(new Hit(at, y, 90, 15, () -> terminal.setFocused(price)));
		price.setX(at + 6);
		price.setY(y + 4);
		if (price.getValue().isEmpty()) text(g, "Price", at + 8, y + 4, DIM);
		price.extractRenderState(g, terminal.mx, terminal.my, 0);
		at += 96;
		for (int step : STEPS) {
			quiet(g, at, y, 33, 15, (step > 0 ? "+" : "") + step + "%", false, () -> price.setValue(plain(Math.round(now * (100 + step) / 10) / 10.0)));
			at += 34;
		}
		double typed = Alerts.typed(price.getValue());
		boolean fits = typed > 0 && typed != now;
		int addX = x + w - 41;
		round(g, addX, y, 41, 15, !fits ? QUIET : over(addX, y, 41, 15) ? lighter(FlipsideClient.accent()) : FlipsideClient.accent());
		label(g, "Add", addX, y, 41, 15, fits ? 0xFF06110E : DIM);
		if (fits) hits.add(new Hit(addX, y, 41, 15, this::add));
		// says in words what the alert will do, so that a wrong zero shows before it is added
		String side = sell ? "sell offer" : "buy order", hint = price.getValue().isBlank() ? "The best " + side + " is at " + price(now) + ". Type a price, like 1,250 or 1.2m"
				: typed <= 0 ? "Not a price. Type something like 1,250 or 1.2m"
				: !fits ? "The " + side + " is at this price right now"
				: "Tells you when the " + side + (typed > now ? " rises to " : " falls to ") + price(typed) + ", " + percent(Math.abs(typed - now) / now) + " from now";
		text(g, fit(hint, w), x, y + 21, DIM);
	}

	/** Also for the enter key. */
	void add() {
		double now = now(Data.live());
		if (!price.visible || !FlipsideClient.addAlert(terminal.selected, sell, Alerts.typed(price.getValue()), now)) return;
		price.setValue("");
		scroll = 0;
	}

	private void list(GuiGraphicsExtractor g, Map<String, Market.Price> prices, int x, int y, int w, int h) {
		List<Alerts.Alert> all = FlipsideClient.alerts().sorted(prices);
		int visible = Math.max(1, h / ROW);
		scroll = Math.max(0, Math.min(scroll, all.size() - visible));
		if (all.isEmpty()) {
			g.fill(x, y, x + w, y + 1, LINE);
			text(g, "Your price alerts show up here", x, y + 8, DIM);
		}
		for (int i = 0; i < Math.min(visible, all.size()); i++) {
			Alerts.Alert a = all.get(i + scroll);
			int ry = y + i * ROW, textY = ry + 7;
			boolean over = over(x, ry, w, ROW);
			if (over) g.fill(x, ry + 1, x + w, ry + ROW, CARD);
			g.fill(x, ry, x + w, ry + 1, LINE);
			slot(g, x, ry + 2, 17, icons.of(a.id), 0);
			hits.add(new Hit(x, ry, w, ROW, () -> {
				terminal.select(a.id);
				terminal.tab = Terminal.Tab.GRAPH;
			}));
			int right = x + w - 3 - 13;
			icon(g, right, ry + 4, 13, 13, CROSS, 0, false, () -> FlipsideClient.removeAlert(a));
			right -= 6;
			double now = Alerts.now(prices.get(a.id), a.sell);
			if (!a.waiting()) {
				chip(g, right - 37, ry + 4, 37, 13, "Again", false, () -> FlipsideClient.alertAgain(a));
				right -= 43;
			}
			String status = !a.waiting() ? System.currentTimeMillis() - a.reachedAt < 60_000 ? "just reached" : "reached " + age(a.reachedAt) + " ago" : now <= 0 ? "no price" : a.away(now) <= 0 ? "past it now" : percent(a.away(now)) + " away";
			textRight(g, status, right, textY, a.waiting() ? DIM : GOLD);
			// the texts before it stay in place, whatever the status says
			right = x + w - 16 - 6 - 43 - this.font.width("reached 59m ago") - 10;
			String value = price(a.price);
			textRight(g, value, right, textY, TEXT);
			right -= this.font.width(value) + 5;
			textRight(g, a.when(), right, textY, DIM);
			right -= this.font.width(a.when()) + 10;
			text(g, fit(Flips.shownName(a.id), right - x - 24), x + 24, textY, TEXT);
		}
		if (all.size() > visible) {
			int size = Math.max(8, visible * ROW * visible / all.size()), top = y + (visible * ROW - size) * scroll / (all.size() - visible);
			g.fill(x + w + 2, top, x + w + 4, top + size, QUIET);
		}
	}
}
