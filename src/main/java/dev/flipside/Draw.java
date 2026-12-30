package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;

/** Colours, shapes and number texts, for the terminal and for everything the mod draws elsewhere. What needs the mouse or the font is in Part. */
final class Draw {
	private Draw() {}

	// neutral surfaces. The accent (FlipsideClient.accent) is the main button and the selection, mint is rising prices, gold is coins and warnings, violet is the forecast and mayors
	static final int BG = 0xFF121315, BAR = 0xFF0D0E0F, CARD = 0xFF191A1D, RAISED = 0xFF25272B, LINE = 0xFF26282C;
	static final int TEXT = 0xFFE9EAEC, DIM = 0xFF9DA0A6, QUIET = 0xFF34373C;
	static final int OFF = 0xFF5C6066; // settings without an effect
	static final int UP = 0xFF5EE6C1, DOWN = 0xFFFF7A85, GOLD = 0xFFFFCC66, VIOLET = 0xFFA996FF, BLUE = 0xFF62B5FF;

	static final String[] STAR = {"...#...", "...#...", "#######", ".#####.", "..###..", ".##.##.", ".#...#."};
	// odd sizes like the buttons and the letters (7 high), so that they can sit in the middle
	static final String[] GEAR = {"....###....", ".##.###.##.", ".#########.", "..#######..", "####...####", "####...####", "####...####",
			"..#######..", ".#########.", ".##.###.##.", "....###...."};
	static final String[] REFRESH = {"..####..#", ".#....#.#", "#......##", "#....####", "#........", "#.......#", "#.......#", ".#.....#.", "..#####.."};
	static final String[] CROSS = {"#...#", ".#.#.", "..#..", ".#.#.", "#...#"}, DOTS = {"#..#..#"};

	/** A rectangle with its corners cut off. */
	static void round(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
		g.fill(x + 2, y, x + w - 2, y + 1, color);
		g.fill(x + 1, y + 1, x + w - 1, y + 2, color);
		g.fill(x, y + 2, x + w, y + h - 2, color);
		g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, color);
		g.fill(x + 2, y + h - 1, x + w - 2, y + h, color);
	}

	static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int border) {
		round(g, x, y, w, h, border);
		round(g, x + 1, y + 1, w - 2, h - 2, fill);
	}

	/** An inventory slot: dark on the top left, light on the bottom right. frame replaces that edge unless it is 0. */
	static void slot(GuiGraphicsExtractor g, int x, int y, int size, ItemStack item, int frame) {
		g.fill(x, y, x + size, y + size, frame != 0 ? frame : 0xFF070808);
		if (frame == 0) {
			g.fill(x + 1, y + size - 1, x + size, y + size, 0xFF3D4046);
			g.fill(x + size - 1, y + 1, x + size, y + size, 0xFF3D4046);
		}
		g.fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xFF1E2023);
		if (item.isEmpty()) return;
		float zoom = (size - 2) / 16f;
		g.pose().pushMatrix();
		g.pose().translate(x + 1, y + 1);
		g.pose().scale(zoom, zoom);
		g.fakeItem(item, 0, 0);
		g.pose().popMatrix();
	}

	static void glyph(GuiGraphicsExtractor g, String[] rows, int x, int y, int color) {
		for (int r = 0; r < rows.length; r++) {
			for (int c = 0; c < rows[r].length(); c++) if (rows[r].charAt(c) == '#') g.fill(x + c, y + r, x + c + 1, y + r + 1, color);
		}
	}

	static void star(GuiGraphicsExtractor g, int x, int y, int color) {
		glyph(g, STAR, x, y, color);
	}

	/** The mod's icon, 17x17: the two i's of "flipside", one dot low to buy and one high to sell. Odd sizes, so it sits in the middle. */
	static void logo(GuiGraphicsExtractor g, int x, int y) {
		box(g, x, y, 17, 17, 0xFF0F1012, QUIET);
		g.fill(x + 4, y + 4, x + 7, y + 11, TEXT);
		g.fill(x + 4, y + 12, x + 7, y + 15, FlipsideClient.accent());
		g.fill(x + 10, y + 2, x + 13, y + 5, GOLD);
		g.fill(x + 10, y + 6, x + 13, y + 13, TEXT);
	}

	/** Competition as one to three bars, 8x7. */
	static void bars(GuiGraphicsExtractor g, Rivals.Level level, int x, int y) {
		for (int i = 0; i < 3; i++) g.fill(x + i * 3, y + 4 - i * 2, x + i * 3 + 2, y + 7, i > level.ordinal() ? QUIET : level == Rivals.Level.HIGH ? GOLD : DIM);
	}

	static void line(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
		int steps = Math.max(1, Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)));
		for (int i = 0; i <= steps; i++) {
			int x = x1 + (x2 - x1) * i / steps, y = y1 + (y2 - y1) * i / steps;
			g.fill(x, y, x + 1, y + 2, color);
		}
	}

	static void spark(GuiGraphicsExtractor g, List<Data.Point> points, int x, int y, int w, int h) {
		if (points == null || points.size() < 2) return;
		double low = Double.MAX_VALUE, high = 0;
		for (Data.Point p : points) {
			low = Math.min(low, p.price());
			high = Math.max(high, p.price());
		}
		double span = Math.max(high - low, high * 0.005);
		int color = Data.change(points) >= 0 ? UP : DOWN;
		int lastX = 0, lastY = 0;
		int n = Math.min(points.size(), w / 3);
		for (int i = 0; i < n; i++) {
			Data.Point p = points.get(i * (points.size() - 1) / Math.max(1, n - 1));
			int px = x + i * w / Math.max(1, n - 1), py = y + h - 2 - (int) ((p.price() - low) / span * (h - 3));
			if (i > 0) line(g, lastX, lastY, px, py, color);
			lastX = px;
			lastY = py;
		}
	}

	/** A third of the way to white. */
	static int lighter(int color) {
		return mix(color, 0xFFFFFFFF);
	}

	/** A third of the way from one colour to another. */
	static int mix(int from, int to) {
		int out = 0xFF;
		for (int shift = 16; shift >= 0; shift -= 8) {
			int part = from >> shift & 0xFF;
			out = out << 8 | part + ((to >> shift & 0xFF) - part) / 3;
		}
		return out;
	}

	static String number(double v) {
		return Flips.number(v);
	}

	/** Margins far over 100% would run into the next column. */
	static String percent(double v) {
		return v >= 10 ? ">999%" : String.format(Locale.US, "%.1f%%", v * 100);
	}

	/** Always one decimal, so that prices line up. */
	static String price(double v) {
		return Flips.price(v);
	}

	static String compact(double v) {
		return Flips.compact(v);
	}

	static String signed(double v) {
		return Flips.signed(v);
	}

	/** Like compactPrice, without decimals that don't matter. */
	static String coins(double v) {
		return compactPrice(Math.abs(v) >= 1000 ? Math.round(v) : v);
	}

	static String compactPrice(double v) {
		return Math.abs(v) >= 1e5 ? compact(v) : number(Math.round(v * 10) / 10.0);
	}

	/** Without zeros at the end, as it is written to the config. */
	static String plain(double v) {
		return java.math.BigDecimal.valueOf(v).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	static String age(long placedAt) {
		if (placedAt <= 0) return "";
		long minutes = Math.max(0, (System.currentTimeMillis() - placedAt) / 60_000);
		return minutes < 60 ? minutes + "m" : minutes < 1440 ? minutes / 60 + "h" : minutes / 1440 + "d";
	}
}
