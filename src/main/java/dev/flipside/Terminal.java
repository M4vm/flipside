package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.flipside.Draw.*;

/**
 * The trading terminal. It draws in its own coordinate space so it looks the same at any GUI scale.
 * The only thing it ever sends to the server is one command per click: /bz from an "open" button, or /managebazaarorders for an outbid order.
 * This class has the window, the mouse, the keys and those commands. Each Part draws its own area.
 */
public class Terminal extends Screen {
	/** What is open in the middle. */
	enum Page { GRAPH, PROFIT, STOCK }

	/** What the page of an item shows, one at a time. */
	enum Tab {
		GRAPH("Graph"), MARGIN("Margin"), BOOK("Order book"), ORDERS("My orders"), ALERTS("Alerts");

		final String label;

		Tab(String label) {
			this.label = label;
		}
	}

	private static Terminal opened; // the terminal that sent the last /bz, to come back to if that fails
	private static long openedAt;
	private String asked; // what to do by hand if the last command fails

	// what the parts share
	FlipsideClient.Kind kind;
	Page page;
	Tab tab = Tab.GRAPH;
	boolean settings; // the settings are open in place of the item
	String selected; // the id of the open item
	int mx, my; // the mouse, in the terminal's own units
	int vw, vh; // the size, in the terminal's own units
	float half; // the half of a unit, in whole real pixels
	final List<Part.Hit> hits = new ArrayList<>(); // what can be clicked in this frame
	final Icons icons = new Icons();

	private int left, top; // the place, in the terminal's own units
	private float scale = 1;
	private double mouseScaleX = 1, mouseScaleY = 1; // the mouse comes in Minecraft's rounded units

	// the parts, after what they share
	private final FlipList list = new FlipList(this);
	private final Graph graph = new Graph(this);
	private final SettingsPage settingsPage = new SettingsPage(this);
	final MoneyPages money = new MoneyPages(this);
	final PlanCard plan = new PlanCard(this);
	final AlertsPage alerts = new AlertsPage(this);
	final Frame frame = new Frame(this);

	public Terminal(FlipsideClient.Kind kind) {
		this(kind, Page.GRAPH);
	}

	/** Opens with this item. */
	Terminal(String id) {
		this(FlipsideClient.Kind.FLIP, Page.GRAPH);
		selected = id;
	}

	Terminal(FlipsideClient.Kind kind, Page page) {
		super(Component.literal("Flipside"));
		this.kind = kind;
		this.page = page;
	}

	@Override
	protected void init() {
		addWidget(list.search);
		addWidget(alerts.price);
		FlipsideClient.scanIfStale(kind);
	}

	/** Minecraft would give the search the keyboard when the terminal was opened with a key. */
	@Override
	protected void setInitialFocus() {}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		g.fill(0, 0, this.width, this.height, 0x99000000); // dim the game around the terminal
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		// whole real pixels per unit, as large as still fits 720x405 units in its part of the window
		int pixels = this.minecraft.getWindow().getWidth();
		int pixelsHigh = this.minecraft.getWindow().getHeight();
		// a small window needs a larger part, or not everything fits
		double size = Math.min(1, Math.max(FlipsideClient.windowSize(), Math.max(720.0 / pixels, 405.0 / pixelsHigh)));
		int zoom = Math.max(1, (int) (Math.min(pixels * size / 720, pixelsHigh * size / 405) + 1e-6));
		// not from this.width, which is rounded up: every unit has to be exactly zoom pixels, or letters and lines get uneven
		scale = (float) zoom / this.minecraft.getWindow().getGuiScale();
		mouseScaleX = (double) zoom * this.width / pixels;
		mouseScaleY = (double) zoom * this.height / pixelsHigh;
		half = zoom / 2 / (float) zoom;
		vw = (int) Math.round((double) pixels / zoom * size);
		vh = (int) Math.round((double) pixelsHigh / zoom * size);
		left = Math.round(((float) pixels / zoom - vw) / 2);
		top = Math.round(((float) pixelsHigh / zoom - vh) / 2);
		mx = (int) Math.floor(mouseX / mouseScaleX) - left;
		my = (int) Math.floor(mouseY / mouseScaleY) - top;

		hits.clear();
		frame.pointed = null;
		g.pose().pushMatrix();
		g.pose().scale(scale, scale);
		g.pose().translate(left, top);
		g.fill(-1, -1, vw + 1, vh + 1, LINE);
		g.fill(0, 0, vw, vh, BG);
		List<FlipsideClient.Entry> entries = FlipsideClient.entries(kind);
		Data.Snapshot live = Data.live();
		FlipsideClient.scanIfMissing(kind);
		if (!settings) FlipsideClient.scanIfChanged(kind);
		if (selected == null && !entries.isEmpty()) selected = entries.getFirst().flip().id();
		if (live != null) FlipsideClient.orders().follow(live);
		FlipsideClient.compareAlerts(live);
		if (settings || page != Page.GRAPH || tab != Tab.ALERTS) alerts.hide();
		frame.topBar(g, live);
		list.draw(g, entries, live);
		if (settings) {
			settingsPage.draw(g);
		} else {
			switch (page) {
				case PROFIT -> money.profitPage(g, live);
				case STOCK -> money.stockPage(g, live);
				case GRAPH -> graph.draw(g, entries, live);
			}
		}
		if (!settings && page == Page.GRAPH) graph.reasonsCard(g);
		if (frame.pointed != null) frame.orderCard(g, frame.pointed);
		frame.toast(g);
		g.pose().popMatrix();
	}

	void select(String id) {
		selected = id;
		if (tab == Tab.ORDERS) tab = Tab.GRAPH; // the other tabs stay, to compare items
		page = Page.GRAPH;
		settings = false;
	}

	/** Closes the terminal and sends one /bz command. */
	void open(String name, FlipsideClient.Entry entry) {
		this.minecraft.gui.setScreen(null);
		if (this.minecraft.player == null) return;
		Panel.shop(PlanCard.shopping(entry));
		// the panel next to the menu has these numbers, so chat only gets them without it
		if (entry != null && FlipsideClient.setting("panel").equalsIgnoreCase("false")) {
			Flips.Flip f = entry.flip();
			FlipsideClient.say(String.format(Locale.US, "%s: quantity %,d, buy about %,.1f, sell about %,.1f. Check the live prices.",
					entry.name(), PlanCard.quantity(entry, f, f.buyAt()), f.buyAt(), f.sellAt()));
		}
		String search = name.replaceFirst(" [IVX]+$", "");
		Pointer.pointAt(name);
		FlipsideClient.SEARCHES.sent(search);
		send("bz " + search, "search " + search);
	}

	/** Closes the terminal and opens your bazaar orders with one command. */
	void openOrders() {
		this.minecraft.gui.setScreen(null);
		if (this.minecraft.player != null) send("managebazaarorders", "open Manage Orders");
	}

	private void send(String command, String byHand) {
		opened = this;
		openedAt = System.currentTimeMillis();
		asked = byHand;
		this.minecraft.player.connection.sendCommand(command);
	}

	/** Hypixel refused the command. Goes back to the terminal it came from and says why. */
	static void noCookie() {
		Terminal t = opened;
		opened = null;
		var client = net.minecraft.client.Minecraft.getInstance();
		if (t == null || System.currentTimeMillis() - openedAt > 5000 || client.gui.screen() != null) return;
		t.frame.cookieNote = t.asked;
		client.gui.setScreen(t);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		double x = click.x() / mouseScaleX - left, y = click.y() / mouseScaleY - top;
		MouseButtonEvent inside = new MouseButtonEvent(x, y, click.buttonInfo());
		for (var field : List.of(list.search, alerts.price)) {
			if (!field.mouseClicked(inside, doubled)) continue;
			setFocused(field);
			return true;
		}
		setFocused(null);
		// last drawn is on top
		for (int i = hits.size() - 1; i >= 0; i--) {
			Part.Hit h = hits.get(i);
			if (x >= h.x() && x < h.x() + h.w() && y >= h.y() && y < h.y() + h.h()) {
				h.action().run();
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent key) {
		if (alerts.price.isFocused() && (key.isEscape() || key.isConfirmation())) {
			if (key.isConfirmation()) alerts.add();
			else setFocused(null);
			return true;
		}
		if (key.isEscape() && !list.search.getValue().isEmpty()) {
			list.search.setValue("");
			return true;
		}
		if (key.isConfirmation() && list.searching()) {
			if (!list.found.isEmpty()) select(list.found.getFirst());
			setFocused(null);
			return true;
		}
		if (!list.search.isFocused() && !alerts.price.isFocused() && (this.minecraft.options.keyInventory.matches(key) || FlipsideClient.closes(key))) {
			onClose();
			return true;
		}
		return super.keyPressed(key);
	}

	@Override
	public boolean keyReleased(KeyEvent key) {
		FlipsideClient.released(key);
		return super.keyReleased(key);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (page == Page.STOCK && mx >= Part.LEFT) money.stockScroll -= (int) Math.signum(scrollY);
		else if (settings && mx >= Part.LEFT) settingsPage.hiddenScroll -= (int) Math.signum(scrollY);
		else if (!settings && page == Page.GRAPH && tab == Tab.ORDERS && mx >= Part.LEFT) plan.orderScroll -= (int) Math.signum(scrollY);
		else if (!settings && page == Page.GRAPH && tab == Tab.ALERTS && mx >= Part.LEFT) alerts.scroll -= (int) Math.signum(scrollY);
		else list.scroll -= (int) Math.signum(scrollY);
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
