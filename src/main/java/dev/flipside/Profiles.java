package dev.flipside;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the orders and the profit of your SkyBlock profiles apart, each in its own files. The daily limit counts per player and the fill speeds
 * are about the bazaar, so both go along to the next profile. No Minecraft code in here.
 */
final class Profiles {
	// Hypixel sends the name and then the id when you join SkyBlock. Names can be used again, ids can't
	private static final Pattern NAME = Pattern.compile("^(?:You are playing on profile|Your profile was changed to): (\\S+)");
	private static final Pattern ID = Pattern.compile("^Profile ID: ([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})$");

	private record State(String last, Map<String, String> names) {}

	private final Path config, folder;
	private final Map<String, String> names = new LinkedHashMap<>(); // by id
	private String id = ""; // empty until the first profile is known, then the last one until you join another
	private String told = ""; // the name that was sent, its id comes next

	Profiles(Path config) {
		this.config = config;
		folder = config.resolve("flipside-profiles");
	}

	/** The name of the profile whose orders and profit are shown, or empty if none is known yet. */
	String name() {
		return names.getOrDefault(id, "");
	}

	/** Loads what you had when you played last. */
	void start(Orders orders) {
		try {
			State state = Files.exists(list()) ? new Gson().fromJson(Files.readString(list()), State.class) : null;
			if (state != null && state.names() != null) names.putAll(state.names());
			if (state != null && names.containsKey(state.last())) id = state.last();
		} catch (IOException | RuntimeException e) {
			System.err.println("[Flipside] could not read the list of profiles: " + e);
		}
		load(orders, false);
	}

	/**
	 * Looks at a system message, without colours. True if it says that you are on another profile, orders then has what belongs to that one.
	 * An exception means that something could not be saved, the profile is changed anyway.
	 */
	boolean seen(String text, Orders orders) throws IOException {
		Matcher name = NAME.matcher(text), found = ID.matcher(text);
		if (name.find()) told = name.group(1);
		if (!found.find()) return false;
		String now = found.group(1), called = told.isEmpty() ? names.getOrDefault(now, "") : told;
		told = "";
		boolean other = !now.equals(id);
		if (!other && called.equals(name())) return false;
		IOException failed = null;
		if (other) {
			try {
				save(orders);
			} catch (IOException e) {
				failed = e;
			}
			boolean known = !id.isEmpty(), first = !Files.exists(list());
			id = now;
			// what the mod saved before it could tell profiles apart goes to the first one you play. The old files stay as a copy
			if (!first) load(orders, known);
		}
		names.put(now, called);
		save(orders);
		Path temp = folder.resolve("profiles.json.tmp");
		Files.writeString(temp, new Gson().toJson(new State(id, names)));
		Files.move(temp, list(), StandardCopyOption.REPLACE_EXISTING);
		if (failed != null) throw failed;
		return other;
	}

	void save(Orders orders) throws IOException {
		if (!id.isEmpty()) Files.createDirectories(folder);
		orders.save(orders());
		orders.ledger.save(profit());
	}

	/** keep: the daily limit and the fill speeds stay as they are now, they are newer than the ones in the files. */
	private void load(Orders orders, boolean keep) {
		try {
			orders.change(orders(), keep);
		} catch (IOException | RuntimeException e) {
			broken(orders(), e);
		}
		try {
			orders.ledger.change(profit(), keep);
		} catch (IOException | RuntimeException e) {
			broken(profit(), e);
		}
	}

	private static void broken(Path file, Exception why) {
		System.err.println("[Flipside] could not load " + file.getFileName() + ", starting a new one: " + why);
		try {
			Files.move(file, file.resolveSibling(file.getFileName().toString().replace(".json", ".broken.json")), StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			System.err.println("[Flipside] could not keep the old one: " + e);
		}
	}

	private Path list() {
		return folder.resolve("profiles.json");
	}

	private Path orders() {
		return id.isEmpty() ? config.resolve("flipside-state.json") : folder.resolve(id + "-orders.json");
	}

	Path profit() {
		return id.isEmpty() ? config.resolve("flipside-profit.json") : folder.resolve(id + "-profit.json");
	}
}
