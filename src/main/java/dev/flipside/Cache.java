package dev.flipside;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Downloads that stay useful after a restart, one compressed file each. The first line says when it was downloaded, until when it is
 * good and the server's own date, the rest is the reply. Never holds live prices or failed downloads. No Minecraft code.
 */
final class Cache {
	private static final String END = ".json.gz";
	private static final long HOUR = 3_600_000;
	/** Files with a server date can still save a download when they are old, because the server can answer "not changed". */
	private static final long KEEP = 30 * 24 * HOUR;
	private static Path folder; // null: nothing is saved
	private static volatile long size;

	/** modified is the server's date for the reply, empty if it isn't needed. */
	record Entry(String body, long at, long expires, String modified) {
		/** Also false if the computer's clock was set back since. */
		boolean fresh(long now) {
			return at <= now && now < expires;
		}
	}

	static synchronized void open(Path where) {
		folder = where;
		count();
	}

	/** Bytes on disk. Never waits, so it is safe to call while drawing. */
	static long size() {
		return size;
	}

	/** Null if there is nothing usable. A damaged file is deleted. The entry may be out of date. */
	static synchronized Entry read(String name) {
		if (folder == null) return null;
		Path file = file(name);
		if (!Files.exists(file)) return null;
		try (GZIPInputStream in = new GZIPInputStream(Files.newInputStream(file))) {
			String all = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			int line = all.indexOf('\n');
			String[] head = all.substring(0, line).split("\\|", 3);
			return new Entry(all.substring(line + 1), Long.parseLong(head[0]), Long.parseLong(head[1]), head[2]);
		} catch (IOException | RuntimeException e) {
			delete(file);
			count();
			return null;
		}
	}

	/** Goes through a temporary file, so a crash can't leave half a file. Not being able to save only means another download later. */
	static synchronized void write(String name, Entry entry) {
		if (folder == null) return;
		Path temp = null;
		try {
			Files.createDirectories(folder);
			temp = Files.createTempFile(folder, "new", ".tmp");
			try (GZIPOutputStream out = new GZIPOutputStream(Files.newOutputStream(temp))) {
				out.write((entry.at() + "|" + entry.expires() + "|" + entry.modified() + "\n" + entry.body()).getBytes(StandardCharsets.UTF_8));
			}
			try {
				Files.move(temp, file(name), StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temp, file(name), StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			System.err.println("[Flipside] could not save market data: " + e);
			if (temp != null) delete(temp);
		}
		count();
	}

	/** Deletes what can't be used any more. Returns how many files went. */
	static synchronized int clean(long now) {
		int gone = 0;
		for (Path file : files()) {
			boolean useless;
			if (file.toString().endsWith(".tmp")) {
				useless = age(file, now) > HOUR; // left by a crash; a newer one may belong to another running game
			} else {
				Entry entry = head(file);
				useless = entry == null || entry.at() > now || now >= entry.expires() + (entry.modified().isEmpty() ? 0 : KEEP);
			}
			if (useless && delete(file)) gone++;
		}
		count();
		return gone;
	}

	/** Deletes every saved file. False if one is left. */
	static synchronized boolean clear() {
		boolean all = true;
		for (Path file : files()) all &= delete(file);
		count();
		return all;
	}

	/** Everything but the reply itself, which stays empty. Null if the file is damaged. */
	private static Entry head(Path file) {
		try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8))) {
			String[] head = in.readLine().split("\\|", 3);
			return new Entry("", Long.parseLong(head[0]), Long.parseLong(head[1]), head[2]);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Item ids can have a colon, which Windows doesn't allow in file names. */
	private static Path file(String name) {
		return folder.resolve(URLEncoder.encode(name, StandardCharsets.UTF_8) + END);
	}

	/** Only files this class made. Anything else in the folder is left alone. */
	private static List<Path> files() {
		List<Path> out = new ArrayList<>();
		if (folder == null || !Files.isDirectory(folder)) return out;
		try (DirectoryStream<Path> all = Files.newDirectoryStream(folder)) {
			for (Path file : all) {
				String name = file.getFileName().toString();
				if (name.endsWith(END) || name.startsWith("new") && name.endsWith(".tmp")) out.add(file);
			}
		} catch (IOException | java.nio.file.DirectoryIteratorException e) {
			System.err.println("[Flipside] could not list the saved market data: " + e);
		}
		return out;
	}

	private static long age(Path file, long now) {
		try {
			return now - Files.getLastModifiedTime(file).toMillis();
		} catch (IOException e) {
			return 0;
		}
	}

	private static boolean delete(Path file) {
		try {
			Files.deleteIfExists(file);
			return true;
		} catch (IOException e) {
			System.err.println("[Flipside] could not delete " + file + ": " + e);
			return false;
		}
	}

	private static void count() {
		long sum = 0;
		for (Path file : files()) {
			try {
				sum += Files.size(file);
			} catch (IOException e) {
				// deleted meanwhile
			}
		}
		size = sum;
	}
}
