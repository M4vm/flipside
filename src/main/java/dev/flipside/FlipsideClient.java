package dev.flipside;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class FlipsideClient implements ClientModInitializer {
	public enum Kind { FLIP, NPC, CRAFT }

	/** The lists are only used for craft flips. One craft makes batch items, ingredients and between (what you craft first) are for the whole flip.qty(). */
	public record Entry(Flips.Flip flip, String name, Kind kind, List<Market.Need> ingredients, List<Market.Need> between, int batch) {
		Entry(Flips.Flip flip, String name, Kind kind) {
			this(flip, name, kind, List.of(), List.of(), 1);
		}
	}

	/** top is how many flips it looked for. */
	private record Scan(List<Entry> entries, long at, double coins, int top) {}

	private static final Logger LOG = LoggerFactory.getLogger("Flipside");
	private static final long FRESH_MS = 120_000;
	private static final Orders ORDERS = new Orders(); // game thread only, of the profile you play
	private static final Profiles PROFILES = new Profiles(FabricLoader.getInstance().getConfigDir());
	private static final Map<Kind, Scan> SCANS = new java.util.EnumMap<>(Kind.class);
	private static double budget; // from the command, 0 = use the purse
	private static Flips.Settings base, planning; // from the config, and with the coins and fill speeds of this moment
	private static boolean fromPurse, usesPurse;
	private static long plannedAt;
	private static boolean scanning, mayorBusy;
	private static String scanError;
	private static int slots = 14;
	private static double baseTax = 0.0125, baseShare = 0.1;
	private static String purse = "-";
	private static long purseAt;
	private static Forecast.Style forecastStyle = Forecast.Style.BRACKETS;
	private static boolean forecastShown = true;
	private static Forecast.Span forecastSpan = Forecast.Span.DAY;
	private static final Set<String> FAVORITES = new java.util.LinkedHashSet<>(); // item ids
	private static boolean hudShown = true, chatLines = true, itemsKnown;
	private static int hudX = 4, hudY = 4;
	private static final Set<String> HIDDEN = new java.util.LinkedHashSet<>(); // item ids that never show up in the flips
	private static int top = 12; // how many flips the list shows
	private static double keep, alertFrom = 1; // coins of the purse to leave alone, and items ahead before an outbid alert
	private static Properties values; // the config as the settings page shows it, null to read it again
	private static boolean changed; // a setting that decides which flips are found is different since the last scan
	private static Flips.Filter filter = new Flips.Filter(Set.of(), 0, 0, 0); // without the hidden items
	private static int accent;
	private static double windowSize = 0.9;
	/** The accent colours, by their name in the config. */
	static final Map<String, Integer> ACCENTS = new java.util.LinkedHashMap<>();
	static {
		ACCENTS.put("mint", 0xFF5EE6C1);
		ACCENTS.put("blue", 0xFF62B5FF);
		ACCENTS.put("purple", 0xFFB79CFF);
		ACCENTS.put("orange", 0xFFFFA45C);
		ACCENTS.put("pink", 0xFFFF8FC0);
		ACCENTS.put("white", 0xFFE9EAEC);
	}
	/** What the terminal can open with. */
	static final Searches SEARCHES = new Searches();
	private static final Alerts ALERTS = new Alerts();
	static final long OLD_PRICES = 60_000; // prices older than this say nothing about an alert
	private static long comparedAt; // the time of the prices the alerts were last compared with
	static final List<String> TABS = List.of("flips", "npc", "craft", "favorites");
	/** The sounds for alerts and filled orders, by their name in the config. */
	static final List<String> SOUNDS = List.of("arrow", "bell", "pling", "chime", "orb");
	private static KeyMapping key; // opens and closes the terminal
	private static boolean keyReady = true; // false until it is let go: a key that is held down is sent again and again
	private static final Pattern PURSE = Pattern.compile("(?:Purse|Piggy): ([0-9,]+)");

	@Override
	public void onInitializeClient() {
		Orders.adoptOldFiles(FabricLoader.getInstance().getConfigDir());
		Cache.open(FabricLoader.getInstance().getGameDir().resolve("flipside-cache"));
		try {
			SEARCHES.load(searchFile());
		} catch (IOException | com.google.gson.JsonParseException e) {
			LOG.warn("could not read your last searches", e);
		}
		try {
			ALERTS.load(alertFile());
		} catch (IOException e) {
			LOG.warn("could not read your price alerts", e);
		}
		PROFILES.start(ORDERS);

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(
				ClientCommands.literal("flips")
						.executes(context -> {
							openFirst();
							return 1;
						})
						.then(ClientCommands.argument("millions", DoubleArgumentType.doubleArg(0.001))
								.executes(context -> {
									show(Kind.FLIP, DoubleArgumentType.getDouble(context, "millions") * 1_000_000);
									return 1;
								}))
						.then(ClientCommands.literal("npc").executes(context -> {
							show(Kind.NPC, 0);
							return 1;
						}))
						.then(ClientCommands.literal("craft").executes(context -> {
							show(Kind.CRAFT, 0);
							return 1;
						}))
						.then(ClientCommands.literal("purse").executes(context -> {
							budget = 0;
							show(Kind.FLIP, 0);
							return 1;
						}))
						.then(ClientCommands.literal("profit").executes(context -> {
							Minecraft client = Minecraft.getInstance();
							client.schedule(() -> client.gui.setScreen(new Terminal(Kind.FLIP, Terminal.Page.PROFIT)));
							return 1;
						}))
						.then(ClientCommands.literal("stock").executes(context -> {
							Minecraft client = Minecraft.getInstance();
							client.schedule(() -> client.gui.setScreen(new Terminal(Kind.FLIP, Terminal.Page.STOCK)));
							return 1;
						}))
						.then(ClientCommands.literal("alerts").executes(context -> {
							Minecraft client = Minecraft.getInstance();
							client.schedule(() -> {
								Terminal t = new Terminal(Kind.FLIP);
								t.tab = Terminal.Tab.ALERTS;
								client.gui.setScreen(t);
							});
							return 1;
						}))
						.then(ClientCommands.literal("item").then(ClientCommands.argument("name", StringArgumentType.greedyString()).executes(context -> {
							Data.Snapshot live = Data.live();
							String id = live == null ? null : live.idByName().get(StringArgumentType.getString(context, "name"));
							Minecraft client = Minecraft.getInstance();
							client.schedule(() -> client.gui.setScreen(new Terminal(id)));
							return 1;
						})))
						// for clicks in chat: Minecraft asks "are you sure" for commands the server doesn't list, but not for the mod's own
						.then(ClientCommands.literal("manage").executes(context -> {
							Minecraft client = Minecraft.getInstance();
							client.schedule(() -> {
								client.gui.setScreen(null);
								if (client.player != null) client.player.connection.sendCommand("managebazaarorders");
							});
							return 1;
						}))
						.then(ClientCommands.literal("chat").executes(context -> {
							set("chat", String.valueOf(!chatLines));
							say(chatLines ? "Bazaar messages are now shown by the mod." : "Bazaar messages are shown as Hypixel sends them.");
							return 1;
						}))
						.then(ClientCommands.literal("mayor").executes(context -> {
							mayor();
							return 1;
						}))
						.then(ClientCommands.literal("orders").executes(context -> {
							if (ORDERS.open.isEmpty()) say("Not watching any orders.");
							for (Orders.Order o : ORDERS.open) say(o.describe() + " (" + (o.progress().isEmpty() ? "" : o.progress() + " done, ") + o.status().toLowerCase(Locale.ROOT) + ")");
							say(limits());
							return 1;
						}))
						.then(ClientCommands.literal("clear").executes(context -> {
							ORDERS.open.clear();
							save();
							say("Stopped watching all orders.");
							return 1;
						}))));

		key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.flipside.open", InputConstants.KEY_B,
				KeyMapping.Category.register(Identifier.fromNamespaceAndPath("flipside", "main"))));
		Pointer.register();
		Hud.register();
		Panel.register();
		Shelf.register();
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			Pointer.tick(client);
			OrderMenu.tick(client);
			Panel.tick(client);
			Welcome.tick(client);
			// chat lines need the items' names for their icons, so load them before the first one
			if (!itemsKnown && client.player != null && client.player.tickCount % 20 == 0 && onSkyblock()) itemsKnown = Data.live() != null;
			boolean pressed = false;
			while (key.consumeClick()) pressed = true;
			// while the terminal is open it gets the key instead
			if (!keyReady && !(client.gui.screen() instanceof Terminal)) {
				// Minecraft takes a key that closed a screen for let go, this looks at the keyboard again
				if (client.gui.screen() == null) KeyMapping.setAll();
				if (!key.isDown()) keyReady = true;
			}
			if (pressed && keyReady && client.player != null && client.gui.screen() == null) {
				keyReady = false;
				openFirst();
			}
		});

		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay) return;
			String text = message.getString().replaceAll("§.", "");
			if (text.startsWith("You need the Cookie Buff")) Minecraft.getInstance().schedule(Terminal::noCookie);
			profile(text);
		});
		// other mods can hide the messages about the profile
		ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
			if (!overlay) profile(message.getString().replaceAll("§.", ""));
		});
		ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> overlay || !replaced(message.getString().replaceAll("§.", "")));

		ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(task -> {
			Thread thread = new Thread(task, "flipside-watch");
			thread.setDaemon(true);
			return thread;
		});
		apply();
		timer.scheduleWithFixedDelay(FlipsideClient::checkOrders, 10, 30, TimeUnit.SECONDS);
		timer.scheduleWithFixedDelay(FlipsideClient::checkAlerts, 15, 30, TimeUnit.SECONDS);
		timer.scheduleWithFixedDelay(FlipsideClient::cleanCache, 0, 30, TimeUnit.MINUTES);
	}

	/** Takes over everything from the config. */
	private static void apply() {
		Flips.Settings start = baseSettings(0);
		slots = start.slots();
		baseTax = start.tax();
		baseShare = start.share();
		Properties config = config();
		forecastStyle = Forecast.Style.of(config.getProperty("forecastStyle"));
		forecastShown = !"false".equalsIgnoreCase(config.getProperty("forecast").trim());
		forecastSpan = "1".equals(config.getProperty("forecastHours").trim()) ? Forecast.Span.HOUR : Forecast.Span.DAY;
		ids(config, "favorites", FAVORITES);
		ids(config, "hidden", HIDDEN);
		keep = Math.max(0, number(config, "keep", 0));
		alertFrom = number(config, "alertFrom", 1);
		top = start.top();
		filter = new Flips.Filter(Set.of(), number(config, "minProfit", 0), number(config, "minPrice", 0), number(config, "maxPrice", 0));
		accent = ACCENTS.getOrDefault(config.getProperty("accent").trim().toLowerCase(Locale.ROOT), ACCENTS.get("mint"));
		windowSize = Math.clamp(number(config, "windowSize", 90) / 100, 0.5, 1);
		hudShown = !"false".equalsIgnoreCase(config.getProperty("hud").trim());
		chatLines = !"false".equalsIgnoreCase(config.getProperty("chat").trim());
		hudX = (int) number(config, "hudX", 4);
		hudY = (int) number(config, "hudY", 4);
	}

	private static void ids(Properties config, String key, Set<String> into) {
		into.clear();
		for (String id : config.getProperty(key).split(",")) if (!id.isBlank()) into.add(id.trim());
	}

	/** One setting as it is in the config. */
	static String setting(String key) {
		if (values == null) values = config();
		return values.getProperty(key).trim();
	}

	/** The same as a number. The default if the config has something else there. */
	static double amount(String key) {
		try {
			return Double.parseDouble(setting(key));
		} catch (NumberFormatException e) {
			return Double.parseDouble(defaults().getProperty(key));
		}
	}

	/** Changes one setting, saves it and uses it at once. New flips are looked for once the settings are closed. */
	static void set(String key, String value) {
		if (value.equals(setting(key))) return;
		remember(key, key + "=" + value);
		if (key.equals("budget") || key.equals("coins")) budget = 0; // else the coins from the command would still count
		apply();
		if (key.equals("tax")) {
			ORDERS.retax(tax());
			save();
		}
		spending();
		if (Set.of("budget", "coins", "keep", "tax", "maxHours", "minHourly", "risk", "maxZ", "minProfit", "minPrice", "maxPrice").contains(key)) changed = true;
	}

	/** Takes the settings out of the config, so that the defaults count. Keeps what you collected and what the mod learned. */
	static void resetSettings() {
		Set<String> keys = new java.util.TreeSet<>(defaults().stringPropertyNames());
		keys.removeAll(Set.of("favorites", "hidden", "tax", "share"));
		remember("(" + String.join("|", keys) + ")");
		budget = 0;
		apply();
		spending();
		changed = true;
	}

	/** Starts the profit at zero. The old file stays next to the new one. False if that copy failed, then nothing is reset. */
	static boolean resetProfit() {
		save();
		try {
			String when = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"));
			Path file = PROFILES.profit();
			if (Files.exists(file)) Files.copy(file, file.resolveSibling(file.getFileName().toString().replace(".json", "-" + when + ".json")));
		} catch (IOException e) {
			LOG.error("could not copy the profit file", e);
			return false;
		}
		ORDERS.ledger.clear();
		save();
		return true;
	}

	/** Takes an item off the stock page. */
	static void removeStock(String name) {
		ORDERS.ledger.remove(name);
		save();
	}

	static int accent() {
		return accent;
	}

	/** The share of the window the terminal covers. */
	static double windowSize() {
		return windowSize;
	}

	/** True if a filter other than the hidden items is on. */
	static boolean filtered() {
		return filter.limits();
	}

	/** The settings page opens: the config may have been edited by hand. */
	static void settingsOpened() {
		values = null;
	}

	/**
	 * Scans again if the settings changed since the last scan, or if this list is out of date or was made for fewer flips than you want now.
	 * That can also happen while a scan is running, so it is looked at all the time. After a failed scan only a button tries again.
	 */
	static void scanIfChanged(Kind kind) {
		Scan last = SCANS.get(kind);
		if (changed || scanError == null && last != null && (last.at() == 0 || last.top() < top)) scan(kind);
	}

	static boolean hidden(String id) {
		return HIDDEN.contains(id);
	}

	static List<String> hidden() {
		return List.copyOf(HIDDEN);
	}

	/** Leaves an item out of the flips, or brings it back. */
	static void toggleHidden(String id) {
		if (!HIDDEN.remove(id)) HIDDEN.add(id);
		remember("hidden", "hidden=" + String.join(",", HIDDEN));
		// one that was hidden during the scan has to be looked for again
		if (!HIDDEN.contains(id) && SCANS.values().stream().noneMatch(s -> s.entries().stream().anyMatch(e -> e.flip().id().equals(id)))) changed = true;
	}

	/** Coins of the purse that are left alone, 0 if the plan doesn't use the purse. */
	static double keptBack() {
		return usesPurse ? keep : 0;
	}

	/** Plays the sound for outbid orders and price alerts, if it is on. */
	static void alertSound() {
		sound("alertSound", "alertTone");
	}

	/** Plays the sound for filled orders, if it is on. */
	static void filledSound() {
		sound("filledSound", "filledTone");
	}

	private static void sound(String on, String tone) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || setting(on).equalsIgnoreCase("false")) return;
		var sound = switch (setting(tone).toLowerCase(Locale.ROOT)) {
			case "bell" -> SoundEvents.NOTE_BLOCK_BELL.value();
			case "pling" -> SoundEvents.NOTE_BLOCK_PLING.value();
			case "chime" -> SoundEvents.NOTE_BLOCK_CHIME.value();
			case "orb" -> SoundEvents.EXPERIENCE_ORB_PICKUP;
			default -> SoundEvents.ARROW_HIT_PLAYER;
		};
		client.player.playSound(sound, (float) Math.clamp(amount("alertVolume") / 100, 0, 1), 1f);
	}

	/** While you drag the order list. saveHud() keeps the place. */
	static void moveHud(int x, int y) {
		hudX = x;
		hudY = y;
	}

	static void saveHud() {
		remember("hud[XY]", "hudX=" + hudX, "hudY=" + hudY);
	}

	/** Handles a bazaar message. True if the mod showed its own line, so the message itself must not be shown. */
	private static boolean replaced(String text) {
		if (!text.startsWith("[Bazaar]")) return false;
		Component line = null;
		try {
			if (Orders.progress(text)) {
				if (chatLines) LOG.info("[CHAT] {}", text);
				return chatLines;
			}
			double tax = settings(0).tax();
			String reply = ORDERS.onChat(text, tax);
			Orders.Event event = ORDERS.event;
			if (event != null) {
				Panel.seen(event, text);
				if (event.what() == Orders.What.FILLED) filledSound();
			}
			estimate();
			save();
			if (chatLines && event != null) line = Chat.line(event, tax);
			// the line itself says that an order was placed
			boolean said = line != null && event.what() == Orders.What.PLACED;
			if (reply != null && !said) Minecraft.getInstance().schedule(() -> say(reply)); // after the message
		} catch (RuntimeException e) {
			LOG.error("could not handle: {}", text, e);
		}
		if (line == null || Minecraft.getInstance().player == null) return false;
		LOG.info("[CHAT] {}", text); // the log keeps Hypixel's words
		Minecraft.getInstance().player.sendSystemMessage(line);
		return true;
	}

	/** Changes to the orders and the profit of another profile if this message is about one. */
	private static void profile(String text) {
		boolean before = !PROFILES.name().isEmpty(), other;
		try {
			other = PROFILES.seen(text, ORDERS);
		} catch (IOException | RuntimeException e) {
			LOG.error("could not save the profile", e);
			Minecraft.getInstance().schedule(() -> say("Could not save your orders: " + e.getMessage()));
			return;
		}
		if (!other) return;
		plannedAt = 0;
		int open = ORDERS.open.size();
		String now = "profile " + PROFILES.name();
		// no profile was known, so this is the first time on SkyBlock with the mod
		if (!before) Welcome.soon();
		if (before) {
			Minecraft.getInstance().schedule(() -> say("Now showing " + now + ": " + (open == 0 ? "no open orders." : open == 1 ? "1 open order." : open + " open orders.")));
		} else if (open > 0 || !ORDERS.ledger.items().isEmpty() || !ORDERS.ledger.held().isEmpty()) {
			Minecraft.getInstance().schedule(() -> say("Your orders and profit are now kept for each SkyBlock profile. What you had so far belongs to " + now + "."));
		}
		background("flipside-check", FlipsideClient::checkOrders);
	}

	/** The SkyBlock profile whose orders and profit are shown, or empty if it isn't known yet. */
	static String profile() {
		return PROFILES.name();
	}

	/** True if this is the key that opens the terminal, pressed anew. */
	static boolean closes(net.minecraft.client.input.KeyEvent pressed) {
		if (!keyReady || !key.matches(pressed)) return false;
		keyReady = false;
		return true;
	}

	static void released(net.minecraft.client.input.KeyEvent let) {
		if (key.matches(let)) keyReady = true;
	}

	/** The key that opens the terminal, or the command if it has none. */
	static String keyName() {
		return key.isUnbound() ? "/flips" : key.getTranslatedKeyMessage().getString();
	}

	static void say(String text) {
		Minecraft client = Minecraft.getInstance();
		if (client.player != null) client.player.sendSystemMessage(Component.literal("[Flipside] " + text));
	}

	/** A chat line that runs one command when clicked. */
	private static void sayLink(String text, String command) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null) return;
		client.player.sendSystemMessage(Component.literal("[Flipside] " + text).withStyle(style -> style
				.withColor(ChatFormatting.YELLOW)
				.withClickEvent(new ClickEvent.RunCommand(command))));
	}

	static String limits() {
		return String.format(Locale.US, "Slots %d/%d | daily limit %.2fB of 15B",
				ORDERS.open.size(), settings(0).slots(), ORDERS.used() / 1e9);
	}

	/** Notes how fast the bazaar trades the items of new orders, to compare with how fast yours trade. */
	private static void estimate() {
		if (ORDERS.open.stream().noneMatch(o -> o.rate == 0)) return;
		Data.Snapshot live = Data.live();
		if (live == null) return; // still loading, the next check gets it
		for (Orders.Order o : ORDERS.open) {
			Market.Price p = o.rate != 0 || !live.idByName().containsKey(o.name) ? null : live.prices().get(live.idByName().get(o.name));
			if (p != null) o.rate = o.buy ? p.sellsPerHour() : p.buysPerHour();
		}
	}

	/** Whether to wait or to move an outbid order, or null if there is nothing to say. */
	static Advice advice(Orders.Order o) {
		Data.Snapshot live = Data.live();
		String id = live == null || !o.outbid ? null : live.idByName().get(o.name);
		Market.Price p = id == null ? null : live.prices().get(id);
		if (p == null) return null;
		Ledger.Speeds speeds = ORDERS.ledger.speeds(baseShare);
		return ORDERS.advice(o, live.deep().get(id), tax(), p.sellsPerHour() * speeds.share(o.name, true), p.buysPerHour() * speeds.share(o.name, false));
	}

	private static void save() {
		try {
			PROFILES.save(ORDERS);
		} catch (IOException e) {
			say("Could not save your orders: " + e.getMessage());
		}
	}

	private static void background(String name, Runnable task) {
		Thread worker = new Thread(task, name);
		worker.setDaemon(true);
		worker.start();
	}

	private static void cleanCache() {
		try {
			Data.clean();
		} catch (RuntimeException e) {
			System.err.println("[Flipside] could not clean up the market data: " + e); // an escaped exception would stop the timer
		}
	}

	/** Deletes the saved market data in the background, then says on the game's thread if that worked. */
	static void clearCache(java.util.function.Consumer<Boolean> then) {
		background("flipside-clear", () -> {
			boolean all = Data.clear();
			Minecraft.getInstance().execute(() -> then.accept(all));
		});
	}

	static List<Entry> entries(Kind kind) {
		Scan last = SCANS.get(kind);
		return last == null ? List.of() : last.entries().stream().filter(e -> !HIDDEN.contains(e.flip().id())).limit(top).toList();
	}

	/** How long a scan without saved histories takes, in seconds: SkyCofl allows about one request per 1.1 s. */
	static int scanTime() {
		return (int) Math.ceil(planning().withTop(top).looked() * 1.1 / 10) * 10;
	}

	static Orders orders() {
		return ORDERS;
	}

	static boolean scanning() {
		return scanning;
	}

	static String scanError() {
		return scanError;
	}

	static int slots() {
		return slots;
	}

	static Forecast.Style forecastStyle() {
		return forecastStyle;
	}

	static boolean forecastShown() {
		return forecastShown;
	}

	static Forecast.Span forecastSpan() {
		return forecastSpan;
	}

	/** Changes how the terminal shows the forecast and remembers it in the config. */
	static void setForecast(boolean shown, Forecast.Span span, Forecast.Style style) {
		forecastSpan = span;
		forecastShown = shown;
		forecastStyle = style;
		remember("forecast(Style|Hours)?", "forecast=" + shown, "forecastHours=" + (span == Forecast.Span.HOUR ? 1 : 24), "forecastStyle=" + style.label.toLowerCase(Locale.ROOT));
	}

	static boolean favorite(String id) {
		return FAVORITES.contains(id);
	}

	static List<String> favorites() {
		return List.copyOf(FAVORITES);
	}

	/** Adds or removes a favorite and remembers it in the config. */
	static void toggleFavorite(String id) {
		if (!FAVORITES.remove(id)) FAVORITES.add(id);
		remember("favorites", "favorites=" + String.join(",", FAVORITES));
	}

	static boolean hudShown() {
		return hudShown;
	}

	static int hudX() {
		return hudX;
	}

	static int hudY() {
		return hudY;
	}

	static void toggleHud() {
		hudShown = !hudShown;
		remember("hud", "hud=" + hudShown);
	}

	static boolean onSkyblock() {
		Minecraft client = Minecraft.getInstance();
		Objective sidebar = client.level == null ? null : client.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
		return sidebar != null && sidebar.getDisplayName().getString().replaceAll("§.", "").contains("SKYBLOCK");
	}

	/** Called with every order in the bazaar's orders menu while you have it open. */
	static void ordersSeen(List<Orders.Listed> menu) {
		double mayor = Market.election().taxMultiplier();
		Orders.Synced done = ORDERS.sync(menu, Minecraft.getInstance().getUser().getName(), tax(), mayor);
		if (done.tax() > 0) learnedTax(done.tax(), mayor);
		estimate();
		save();
		if (done.added() + done.removed() > 0) {
			say("Read your orders: " + (done.added() == 0 ? "" : done.added() + " new" + (done.removed() == 0 ? "" : ", "))
					+ (done.removed() == 0 ? "" : done.removed() + " gone") + ". Now watching " + ORDERS.open.size() + ".");
		}
		if (done.added() > 0) background("flipside-check", FlipsideClient::checkOrders);
	}

	/** Replaces only the config lines with these keys, the rest of the file stays as the player left it. */
	private static void remember(String keys, String... with) {
		values = null;
		Path file = configFile();
		try {
			List<String> lines = new ArrayList<>(Files.exists(file) ? Files.readAllLines(file) : List.of());
			lines.removeIf(line -> line.matches("\\s*" + keys + "\\s*[=:].*"));
			lines.addAll(List.of(with));
			Files.write(file, lines);
		} catch (IOException e) {
			say("Could not save the config: " + e.getMessage());
		}
	}

	/** If your own offer only looks undercut because the tax setting is wrong, corrects the tax and your prices. */
	private static void checkTax(Map<String, Data.Book> prices) {
		double mayor = Market.election().taxMultiplier();
		for (Orders.Order o : ORDERS.open) {
			Data.Book best = prices.get(o.name);
			if (best == null || o.filled) continue;
			double tax = Orders.realTax(o, best.ask(), mayor);
			if (tax == 0) continue;
			learnedTax(tax, mayor);
			save();
			return;
		}
	}

	private static void learnedTax(double tax, double mayor) {
		ORDERS.retax(tax * mayor);
		if (tax == baseTax) return;
		baseTax = tax;
		remember("tax", "tax=" + tax);
		say("Your bazaar tax is " + Math.round(tax * 100_000) / 1000.0 + "%, going by your sell offer. Saved to the config.");
	}

	/** The share of trades the scan starts from, before your own orders are counted. */
	static double share() {
		return baseShare;
	}

	static double tax() {
		return baseTax * Market.election().taxMultiplier();
	}

	/** Reads "Purse: 1,234" (or "Piggy:") from the SkyBlock sidebar. */
	static String purse() {
		if (System.currentTimeMillis() - purseAt < 1000) return purse;
		purseAt = System.currentTimeMillis();
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) return purse;
		Scoreboard board = client.level.getScoreboard();
		Objective sidebar = board.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (sidebar == null) return purse;
		for (ScoreHolder holder : board.getTrackedPlayers()) {
			if (!board.listPlayerScores(holder).containsKey(sidebar)) continue;
			PlayerTeam team = board.getPlayersTeam(holder.getScoreboardName());
			if (team == null) continue;
			Matcher m = PURSE.matcher((team.getPlayerPrefix().getString() + team.getPlayerSuffix().getString()).replaceAll("§.", ""));
			if (m.find()) return purse = m.group(1);
		}
		return purse;
	}

	/** What to spend: the budget from the command, else what is in the purse, else the config's coins. */
	private static Flips.Settings spending() {
		Properties config = config();
		base = baseSettings(budget);
		fromPurse = budget <= 0 && config.getProperty("budget").trim().equalsIgnoreCase("purse");
		plannedAt = 0;
		return planning();
	}

	/** The same for drawing: never older than a second, and without reading the config again. */
	static Flips.Settings planning() {
		if (base == null) return spending();
		if (planning != null && System.currentTimeMillis() - plannedAt < 1000) return planning;
		plannedAt = System.currentTimeMillis();
		String shown = purse().replace(",", "");
		usesPurse = fromPurse && !shown.equals("-");
		planning = base.withCoins(usesPurse ? Math.max(0, Double.parseDouble(shown) - keep) : base.coins()).withTax(tax()).withSpeeds(ORDERS.ledger.speeds(base.share()));
		return planning;
	}

	/** False if planning() uses the coins from the command or the config instead. */
	static boolean usesPurse() {
		return usesPurse;
	}

	static void scanIfStale(Kind kind) {
		Scan last = SCANS.get(kind);
		// the purse changes all the time, small steps don't matter
		double change = last == null ? 0 : Math.abs(spending().coins() - last.coins()) / Math.max(1, last.coins());
		if (last == null || System.currentTimeMillis() - last.at() > FRESH_MS || change > 0.2) scan(kind);
	}

	/** For a tab opened while another one was still scanning. */
	static void scanIfMissing(Kind kind) {
		if (!SCANS.containsKey(kind) && scanError == null) scan(kind);
	}

	/** Scans in the background. The terminal picks up the result by itself. */
	static void scan(Kind kind) {
		if (scanning) return;
		Flips.Settings settings = spending();
		Flips.Filter wanted = new Flips.Filter(Set.copyOf(HIDDEN), filter.minProfit(), filter.minPrice(), filter.maxPrice());
		// the other tabs are out of date too, they scan again when you open them
		if (changed) SCANS.replaceAll((k, old) -> new Scan(old.entries(), 0, old.coins(), old.top()));
		changed = false;
		scanning = true;
		scanError = null;
		background("flipside-scan", () -> {
			List<Entry> found = new ArrayList<>();
			String error = null;
			try {
				Market.refreshElection();
				Flips.Settings s = settings.withTax(tax()); // the mayor may only be known now
				if (kind == Kind.FLIP) {
					for (Flips.Flip f : Flips.scan(s, wanted)) found.add(new Entry(f, Flips.chatName(f.id()), kind));
				} else if (kind == Kind.NPC) {
					for (Flips.Flip f : fitting(Market.npcFlips(Data.latest().prices(), Flips.npcPrices(), s.withTop(Integer.MAX_VALUE)), wanted, s)) {
						found.add(new Entry(f, Flips.chatName(f.id()), kind));
					}
				} else {
					Map<String, Market.Price> prices = Data.latest().prices();
					Flips.npcPrices(); // loads the item list, it says what stacks
					List<Market.Recipe> recipes = new ArrayList<>(Market.recipes());
					recipes.addAll(Books.recipes(prices.keySet()));
					Map<String, Market.Recipe> ways = new HashMap<>();
					List<Flips.Flip> flips = new ArrayList<>();
					for (Market.Craft c : Market.crafts(prices, recipes, s)) {
						if (flips.size() >= s.looked() || !wanted.takes(c.flip(), s.coins())) continue;
						flips.add(c.flip());
						ways.put(c.flip().id(), c.recipe());
					}
					for (Flips.Flip f : Flips.checked(flips, prices, s)) {
						Market.Recipe way = ways.get(f.id());
						found.add(new Entry(f, Flips.chatName(f.id()), kind, needs(way.in(), f, way), needs(way.between(), f, way), way.count()));
					}
				}
			} catch (IOException | InterruptedException | RuntimeException e) {
				error = e.toString();
			}
			String failure = error;
			Minecraft.getInstance().execute(() -> {
				scanning = false;
				scanError = failure;
				if (failure == null) SCANS.put(kind, new Scan(found, System.currentTimeMillis(), settings.coins(), settings.top()));
			});
		});
	}

	/** What the whole flip needs of these. */
	private static List<Market.Need> needs(List<Market.Need> each, Flips.Flip f, Market.Recipe r) {
		return each.stream().map(n -> new Market.Need(n.id(), f.qty() / r.count() * n.qty())).toList();
	}

	private static List<Flips.Flip> fitting(List<Flips.Flip> all, Flips.Filter wanted, Flips.Settings s) {
		return all.stream().filter(f -> wanted.takes(f, s.coins())).limit(s.top()).toList();
	}

	/** Opens the terminal with the tab from the settings. */
	private static void openFirst() {
		String tab = setting("firstTab").toLowerCase(Locale.ROOT);
		FlipList.favorites = tab.equals("favorites");
		show(tab.equals("npc") ? Kind.NPC : tab.equals("craft") ? Kind.CRAFT : Kind.FLIP, 0);
	}

	/** coins = 0 keeps the last budget. */
	private static void show(Kind kind, double coins) {
		if (coins > 0) budget = coins;
		Flips.Settings s = baseSettings(budget);
		slots = s.slots();
		baseTax = s.tax();
		baseShare = s.share();
		Minecraft client = Minecraft.getInstance();
		// run after the chat screen has closed
		client.schedule(() -> {
			if (!key.isDown()) keyReady = true; // a quick press is over before the terminal could notice
			client.gui.setScreen(new Terminal(kind));
		});
	}

	/** Shows the vote leader and how prices moved in that mayor's past terms. */
	private static void mayor() {
		if (mayorBusy) {
			say("Still working on the last request.");
			return;
		}
		// check watched items first, then the latest flips
		Set<String> names = new LinkedHashSet<>();
		for (Orders.Order o : ORDERS.open) names.add(o.name);
		List<Entry> recent = SCANS.containsKey(Kind.FLIP) ? SCANS.get(Kind.FLIP).entries() : List.of();
		say("Checking the election...");
		mayorBusy = true;
		background("flipside-mayor", () -> {
			try {
				Market.refreshElection();
				Market.Candidate leader = Market.election().leader();
				if (leader == null) {
					later("No election votes available right now.");
					return;
				}
				later(String.format(Locale.US, "Leading: %s with %.0f%% of votes so far. Perks: %s",
						leader.name(), leader.share() * 100, String.join(", ", leader.perks())));
				Map<String, String> ids = new java.util.LinkedHashMap<>();
				if (!names.isEmpty()) {
					for (String id : Data.latest().prices().keySet()) {
						String name = Flips.chatName(id);
						if (names.contains(name)) ids.put(id, name);
					}
				}
				for (Entry e : recent) ids.putIfAbsent(e.flip().id(), e.name());
				if (ids.isEmpty()) {
					later("Run /flips first, or place an order, so there are items to check.");
					return;
				}
				List<Long> terms = Market.pastTerms(leader, 8);
				if (terms.isEmpty()) {
					later("No past terms with these perks to compare.");
					return;
				}
				later("Comparing " + terms.size() + " past terms, this takes a minute or two...");
				int left = 8;
				for (var item : ids.entrySet()) {
					if (left-- == 0) break;
					double[] result = Market.termChange(item.getKey(), terms);
					String line = result == null ? item.getValue() + ": no history"
							: String.format(Locale.US, "%s: typically %+.1f%% vs the term before (%d cases)",
									item.getValue(), result[0] * 100, (int) result[1]);
					Minecraft.getInstance().execute(() -> sayLink(line, "/bz " + item.getValue().replaceFirst(" [IVX]+$", "")));
				}
				later("Past patterns, not a forecast. Test them with bazaar_predict.py.");
			} catch (IOException | InterruptedException | RuntimeException e) {
				later("Mayor check failed: " + e);
			} finally {
				Minecraft.getInstance().execute(() -> mayorBusy = false);
			}
		});
	}

	private static void later(String text) {
		Minecraft.getInstance().execute(() -> say(text));
	}

	/** Runs every 30 s: refreshes the mayor and checks watched orders. */
	private static void checkOrders() {
		try {
			Market.refreshElection();
			Minecraft client = Minecraft.getInstance();
			Set<String> wanted = client.submit(() -> ORDERS.open.stream().filter(o -> !o.filled).map(o -> o.name).collect(Collectors.toSet())).join();
			if (wanted.isEmpty()) return;
			Map<String, Data.Book> prices = Flips.books(wanted);
			Data.Snapshot live = Data.latest();
			client.execute(() -> {
				if (client.player == null) return;
				checkTax(prices);
				estimate();
				ORDERS.follow(live);
				for (Orders.Order o : ORDERS.open) {
					Data.Book best = prices.get(o.name);
					if (best == null || o.filled || o.expired) continue;
					if (ORDERS.alert(o, best, alertFrom)) {
						Advice advice = advice(o);
						if (chatLines) client.player.sendSystemMessage(Chat.outbid(o, o.buy ? best.bid() : best.ask(), advice));
						else sayLink(String.format(Locale.US, "Outbid: your %s. Best is now %,.1f%s. %s[Open orders]",
								o.describe(), o.buy ? best.bid() : best.ask(), o.ahead > 0 ? " (" + o.queue() + ")" : "",
								advice == null ? "" : advice.first() + ". " + advice.second() + ". "), "/flips manage");
						alertSound();
					}
				}
			});
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (IOException | RuntimeException e) {
			// try again on the next run; an escaped exception would stop the timer
		}
	}

	/** Runs every 30 s, but only asks for prices while an alert waits. */
	private static void checkAlerts() {
		try {
			Minecraft client = Minecraft.getInstance();
			if (!client.submit(() -> client.player != null && ALERTS.anyWaiting()).join()) return;
			Data.Snapshot live = Data.latest();
			client.execute(() -> compareAlerts(live));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (IOException | RuntimeException e) {
			// try again on the next run; an escaped exception would stop the timer
		}
	}

	/** Compares the price alerts with new prices and tells about the ones that were reached. Cheap to call for every frame. */
	static void compareAlerts(Data.Snapshot live) {
		Minecraft client = Minecraft.getInstance();
		long now = System.currentTimeMillis();
		if (live == null || live.at() == comparedAt || now - live.at() > OLD_PRICES || client.player == null) return;
		comparedAt = live.at();
		List<Alerts.Alert> reached = ALERTS.check(live.prices(), now);
		if (reached.isEmpty()) return;
		saveAlerts();
		for (Alerts.Alert a : reached) {
			if (chatLines) client.player.sendSystemMessage(Chat.reached(a));
			else sayLink("Price alert: " + Flips.shownName(a.id) + ", " + a.moved() + " " + Flips.price(a.reachedPrice) + ".", "/flips item " + Flips.shownName(a.id));
		}
		alertSound();
	}

	static Alerts alerts() {
		return ALERTS;
	}

	/** False if there is nothing to wait for: no price, or it is there already. */
	static boolean addAlert(String id, boolean sell, double price, double now) {
		if (ALERTS.add(id, sell, price, now, System.currentTimeMillis()) == null) return false;
		saveAlerts();
		return true;
	}

	static void alertAgain(Alerts.Alert a) {
		ALERTS.again(a, System.currentTimeMillis());
		saveAlerts();
	}

	static void removeAlert(Alerts.Alert a) {
		ALERTS.remove(a);
		saveAlerts();
	}

	/** The list of alerts is on screen. */
	static void alertsSeen() {
		if (ALERTS.seen()) saveAlerts();
	}

	private static void saveAlerts() {
		try {
			ALERTS.save(alertFile());
		} catch (IOException e) {
			LOG.error("could not save your price alerts", e);
			say("Could not save your price alerts: " + e.getMessage());
		}
	}

	private static Path alertFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("flipside-alerts.json");
	}

	/** Your last searches without the one in this menu's title. A new one is saved. */
	static List<String> searches(String title) {
		List<String> old = SEARCHES.before(null);
		String open = SEARCHES.seen(title);
		if (!SEARCHES.before(null).equals(old)) {
			try {
				SEARCHES.save(searchFile());
			} catch (IOException e) {
				LOG.warn("could not save your last searches", e);
			}
		}
		return SEARCHES.before(open);
	}

	private static Path searchFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("flipside-searches.json");
	}

	private static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("flipside.properties");
	}

	private static Properties defaults() {
		Properties p = new Properties();
		p.setProperty("budget", "purse");
		p.setProperty("coins", "10000000");
		p.setProperty("slots", "14");
		p.setProperty("tax", "0.0125");
		p.setProperty("share", "0.1");
		p.setProperty("maxHours", "1");
		p.setProperty("minHourly", "100");
		p.setProperty("risk", "1.0");
		p.setProperty("maxZ", "3.0");
		p.setProperty("favorites", "");
		p.setProperty("hud", "true");
		p.setProperty("chat", "true");
		p.setProperty("hudX", "4");
		p.setProperty("hudY", "4");
		p.setProperty("forecast", "true");
		p.setProperty("forecastHours", "24");
		p.setProperty("forecastStyle", "brackets");
		p.setProperty("keep", "0");
		p.setProperty("hidden", "");
		p.setProperty("alertSound", "true");
		p.setProperty("alertTone", "bell");
		p.setProperty("alertVolume", "100");
		p.setProperty("filledSound", "true");
		p.setProperty("filledTone", "chime");
		p.setProperty("alertFrom", "1");
		p.setProperty("top", "10");
		p.setProperty("minProfit", "0");
		p.setProperty("minPrice", "0");
		p.setProperty("maxPrice", "0");
		p.setProperty("accent", "mint");
		p.setProperty("windowSize", "90");
		p.setProperty("firstTab", "flips");
		p.setProperty("panel", "true");
		p.setProperty("favoritesPanel", "true");
		p.setProperty("bazaarLook", "terminal");
		return p;
	}

	/** Reads config/flipside.properties, creating it on first use. */
	private static Properties config() {
		Properties p = defaults();
		Path file = configFile();
		try {
			if (Files.exists(file)) {
				try (Reader in = Files.newBufferedReader(file)) {
					p.load(in);
				}
			} else {
				try (Writer out = Files.newBufferedWriter(file)) {
					p.store(out, "Flipside settings (the Derpy tax perk is applied automatically)");
				}
			}
		} catch (IOException e) {
			say("Could not read the config, using defaults.");
		}
		return p;
	}

	/** Tax excludes any mayor perk. */
	private static Flips.Settings baseSettings(double coins) {
		Properties p = config();
		return new Flips.Settings(coins > 0 ? coins : number(p, "coins", 10_000_000),
				(int) Math.max(1, number(p, "slots", 14)), number(p, "tax", 0.0125),
				Math.max(0.001, number(p, "share", 0.1)), number(p, "maxHours", 1),
				number(p, "minHourly", 100), number(p, "risk", 1), number(p, "maxZ", 3), (int) Math.clamp(number(p, "top", 10), 1, 50));
	}

	/** For chat messages: includes the current mayor's tax. */
	private static Flips.Settings settings(double coins) {
		Flips.Settings s = baseSettings(coins);
		return s.withTax(s.tax() * Market.election().taxMultiplier());
	}

	private static double number(Properties p, String key, double fallback) {
		try {
			return Double.parseDouble(p.getProperty(key).trim());
		} catch (NumberFormatException e) {
			say("Bad value for " + key + " in the config, using " + fallback);
			return fallback;
		}
	}
}
