package dev.flipside;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.zip.GZIPOutputStream;
/** Uses a folder of its own and a web server on this computer, nothing on the internet. */
public class CacheTest {
	static final long HOUR = 3_600_000, DAY = 24 * HOUR;
	static void check(boolean b, String m) { if (!b) throw new AssertionError(m); }
	static long count(Path dir) throws Exception { try (var s = Files.list(dir)) { return s.count(); } }
	static Cache.Entry entry(String body, long at, long expires, String modified) { return new Cache.Entry(body, at, expires, modified); }

	public static void main(String[] a) throws Exception {
		long now = System.currentTimeMillis();
		check(Cache.read("X") == null && Cache.clean(now) == 0 && Cache.clear(), "nothing happens without a folder");
		Path dir = Files.createTempDirectory("flipside").resolve("cache");
		Cache.open(dir);
		check(!Files.exists(dir) && Cache.size() == 0 && Cache.clear(), "no folder before the first file");
		try {
			// a colon can't be in a Windows file name, the reply may have any characters and lines
			Cache.write("INK_SACK:3|WEEK", entry("[1,\n\"§|\"]", now, now + HOUR, ""));
			var back = Cache.read("INK_SACK:3|WEEK");
			check(back.equals(entry("[1,\n\"§|\"]", now, now + HOUR, "")), "comes back the same: " + back);
			try (var s = Files.list(dir)) { check(s.allMatch(f -> f.getFileName().toString().matches("[A-Za-z0-9_.%]+")), "safe file name"); }
			check(Cache.size() > 0 && Cache.read("INK_SACK:4|WEEK") == null, "size, unknown name");
			check(back.fresh(now) && back.fresh(now + HOUR - 1) && !back.fresh(now + HOUR) && !back.fresh(now - 1), "good for an hour, not if the clock was set back");

			// cleaning up
			Cache.write("OLD|WEEK", entry("[]", now - 2 * HOUR, now - HOUR, ""));
			Cache.write("FUTURE|WEEK", entry("[]", now + HOUR, now + 2 * HOUR, ""));
			Cache.write("items", entry("{}", now - 3 * DAY, now - 2 * DAY, "Mon, 21 Dec 2026 22:33:29 GMT"));
			Cache.write("older", entry("{}", now - 40 * DAY, now - 39 * DAY, "Mon, 21 Dec 2026 22:33:29 GMT"));
			Files.writeString(dir.resolve("BROKEN.json.gz"), "not compressed");
			Files.writeString(dir.resolve("new1.tmp"), "x"); Files.setLastModifiedTime(dir.resolve("new1.tmp"), FileTime.fromMillis(now - 2 * HOUR));
			Files.writeString(dir.resolve("new2.tmp"), "x");
			Files.writeString(dir.resolve("notes.txt"), "mine");
			int gone = Cache.clean(now);
			check(gone == 5, "old, future, older, broken and the crash's file go, got " + gone);
			check(Cache.read("INK_SACK:3|WEEK") != null && Cache.read("items") != null, "good ones and the item list stay");
			check(Files.exists(dir.resolve("new2.tmp")) && Files.exists(dir.resolve("notes.txt")), "another game's file and yours stay");

			// a file cut short, as after a full disk
			Path week; try (var s = Files.list(dir)) { week = s.filter(f -> f.toString().contains("WEEK")).findFirst().get(); }
			byte[] all = Files.readAllBytes(week); Files.write(week, java.util.Arrays.copyOf(all, all.length - 6));
			check(Cache.read("INK_SACK:3|WEEK") == null && !Files.exists(week), "damaged file is deleted");

			// a scan takes a saved history without downloading it: TEST_ITEM doesn't exist, so a download would fail or be empty
			Cache.write("TEST_ITEM|WEEK", entry("[{\"timestamp\":\"2026-01-01T00:00:00\",\"buy\":10,\"sell\":9}]", now, now + HOUR, ""));
			var points = Data.weekNow("TEST_ITEM");
			check(points.size() == 1 && points.getFirst().price() == 10, "history from the disk");
			check(Cache.clear() && count(dir) == 1 && Cache.size() == 0, "delete leaves only what isn't ours");
			check(Data.weekNow("TEST_ITEM") == points, "then from memory");

			long start = Market.EPOCH + 533 * Market.YEAR + Market.TERM_OFFSET, during = (start + 1000) * 1000;
			var terms = List.of(new Forecast.Term(start - Market.YEAR, "Paul"), new Forecast.Term(start, "Aatrox"));
			check(Data.termsGood(terms, during) == (start + Market.YEAR) * 1000, "mayors are good until the next one");
			check(Data.termsGood(terms.subList(0, 1), during) == during + 6 * HOUR && Data.termsGood(List.of(), during) == during + 6 * HOUR, "ask again if the current one is missing");

			web();
		} finally {
			Cache.open(null);
			try (var s = Files.walk(dir.getParent())) { for (Path f : s.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(f); }
		}
		System.out.println("all cache tests passed");
	}

	static void web() throws Exception {
		String date = "Mon, 21 Dec 2026 22:33:29 GMT";
		var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", x -> {
			String path = x.getRequestURI().getPath();
			if (path.equals("/bad")) { x.sendResponseHeaders(500, -1); x.close(); return; }
			x.getResponseHeaders().add("Last-Modified", date);
			if (date.equals(x.getRequestHeaders().getFirst("If-Modified-Since"))) { x.sendResponseHeaders(304, -1); x.close(); return; }
			byte[] body = "{\"a\":\"§\"}".getBytes(StandardCharsets.UTF_8);
			if (path.equals("/zip") && "gzip".equals(x.getRequestHeaders().getFirst("Accept-Encoding"))) {
				var out = new ByteArrayOutputStream();
				try (var zip = new GZIPOutputStream(out)) { zip.write(body); }
				body = out.toByteArray();
				x.getResponseHeaders().add("Content-Encoding", "gzip");
			}
			x.sendResponseHeaders(200, body.length); x.getResponseBody().write(body); x.close();
		});
		server.start();
		try {
			String at = "http://127.0.0.1:" + server.getAddress().getPort();
			var zip = Flips.fetch(at + "/zip", "");
			check(zip.body().equals("{\"a\":\"§\"}") && zip.changed() && zip.modified().equals(date), "compressed reply: " + zip);
			check(Flips.fetch(at + "/plain", "").body().equals(zip.body()), "a server that doesn't compress");
			check(!Flips.fetch(at + "/zip", date).changed(), "not changed");
			try { Flips.fetch(at + "/bad", ""); check(false, "errors are errors"); } catch (java.io.IOException e) { check(e.getMessage().startsWith("HTTP 500"), "" + e); }
		} finally {
			server.stop(0);
		}
	}
}
