package dev.flipside;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** What you last searched for in the bazaar, read from the title of the results. The newest comes first. */
final class Searches {
	static final int SHOWN = 5;
	private static final String START = "Bazaar ➜ \"";

	private final List<String> list = new ArrayList<>();
	private String title = "", current; // the last title and its search
	private String sent = "";           // the last search the mod sent, whole

	/** The mod searches for this next. A long search is cut off in the title, so this is where the rest comes from. */
	void sent(String search) {
		sent = search;
	}

	/** Remembers the search in a menu's title and returns it, null if the menu isn't a search. Cheap to call for every frame. */
	String seen(String menu) {
		if (menu.equals(title)) return current;
		title = menu;
		current = null;
		if (!menu.startsWith(START)) return null;
		String search = menu.substring(START.length()).strip();
		boolean whole = search.endsWith("\"");
		if (whole) search = search.substring(0, search.length() - 1).strip();
		if (search.isEmpty()) return null;
		if (!whole) search = longer(search);
		String found = search;
		list.removeIf(found::equalsIgnoreCase);
		list.addFirst(found);
		// one more than shown, because the open search is left out
		while (list.size() > SHOWN + 1) list.removeLast();
		return current = found;
	}

	private String longer(String start) {
		if (sent.regionMatches(true, 0, start, 0, start.length())) return sent;
		return list.stream().filter(s -> s.regionMatches(true, 0, start, 0, start.length())).findFirst().orElse(start);
	}

	/** The last searches without the one that is open. */
	List<String> before(String open) {
		return list.stream().filter(s -> !s.equalsIgnoreCase(open)).limit(SHOWN).toList();
	}

	/** Writes to a temporary file first, so a crash can't leave a half-written one. */
	void save(Path file) throws IOException {
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(temp, new Gson().toJson(list));
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
	}

	void load(Path file) throws IOException {
		if (!Files.exists(file)) return;
		String[] read = new Gson().fromJson(Files.readString(file), String[].class);
		if (read == null) return;
		for (String s : read) if (s != null && !s.isBlank() && list.size() <= SHOWN) list.add(s);
	}
}
