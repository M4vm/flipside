package dev.flipside;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

import static dev.flipside.Draw.*;

/** One part of the terminal. Has the drawing tools that need the font, the mouse or the list of buttons. The terminal says when to draw. */
abstract class Part {
	static final int TOP = 32, LEFT = 212, PAD = 8; // the sizes of the top bar and the left column

	/** Something to click. The terminal starts a new list for every frame, the last one added is on top. */
	record Hit(int x, int y, int w, int h, Runnable action) {}

	final Terminal terminal;
	final Font font = Minecraft.getInstance().font;
	final List<Hit> hits;
	final Icons icons;

	Part(Terminal terminal) {
		this.terminal = terminal;
		hits = terminal.hits;
		icons = terminal.icons;
	}

	// drawing helpers

	void text(GuiGraphicsExtractor g, String s, float x, float y, int color) {
		int wholeX = (int) Math.floor(x), wholeY = (int) Math.floor(y);
		if (x == wholeX && y == wholeY) {
			g.text(this.font, s, wholeX, wholeY, color, false);
			return;
		}
		g.pose().pushMatrix();
		g.pose().translate(x - wholeX, y - wholeY);
		g.text(this.font, s, wholeX, wholeY, color, false);
		g.pose().popMatrix();
	}

	void textRight(GuiGraphicsExtractor g, String s, int right, float y, int color) {
		text(g, s, right - this.font.width(s), y, color);
	}

	String fit(String s, int width) {
		if (this.font.width(s) <= width) return s;
		return this.font.plainSubstrByWidth(s, Math.max(0, width - this.font.width("..."))) + "...";
	}

	void chip(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean on, Runnable action) {
		boolean over = over(x, y, w, h);
		box(g, x, y, w, h, on ? 0xFF33363C : over ? RAISED : CARD, on ? 0xFF5C6066 : QUIET);
		label(g, label, x, y, w, h, on || over ? TEXT : DIM);
		hits.add(new Hit(x, y, w, h, action));
	}

	/** A button that only has a frame while it is chosen or pointed at. */
	void quiet(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean on, Runnable action) {
		if (on || over(x, y, w, h)) {
			chip(g, x, y, w, h, label, on, action);
			return;
		}
		label(g, label, x, y, w, h, DIM);
		hits.add(new Hit(x, y, w, h, action));
	}

	/** A button with a picture. color 0 is the one that button texts have. */
	void icon(GuiGraphicsExtractor g, int x, int y, int w, int h, String[] rows, int color, boolean on, Runnable action) {
		chip(g, x, y, w, h, "", on, action);
		float atX = middle(w - rows[0].length()), atY = middle(h - rows.length);
		g.pose().pushMatrix();
		g.pose().translate(atX, atY);
		glyph(g, rows, x, y, color != 0 ? color : on || over(x, y, w, h) ? TEXT : DIM);
		g.pose().popMatrix();
	}

	/** Makes an item a favorite or not. Must be added after the row it is in, so that it gets the click. */
	void starButton(GuiGraphicsExtractor g, String id, int x, int y) {
		boolean on = FlipsideClient.favorite(id), over = over(x - 2, y - 2, 11, 11);
		star(g, x, y, on ? GOLD : over ? TEXT : QUIET);
		hits.add(new Hit(x - 2, y - 2, 11, 11, () -> FlipsideClient.toggleFavorite(id)));
	}

	/** Text in the middle of a box. Capital letters are 7 high, and each letter ends with an empty column. */
	void label(GuiGraphicsExtractor g, String s, int x, int y, int w, int h, int color) {
		text(g, s, x + middle(w - this.font.width(s) + 1), y + middle(h - 7), color);
	}

	/** Half of the space that is left, so that both sides get the same. */
	float middle(int space) {
		return Math.floorDiv(space, 2) + (Math.floorMod(space, 2) == 1 ? terminal.half : 0);
	}

	boolean over(int x, int y, int w, int h) {
		return terminal.mx >= x && terminal.mx < x + w && terminal.my >= y && terminal.my < y + h;
	}
}
