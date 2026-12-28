package dev.flipside;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Drag the order list to where you want it. Opened from the settings, goes back there. */
final class HudMove extends Screen {
	private final Screen parent;
	private double grabX = -1, grabY; // where on the list the mouse holds it, -1 if it doesn't

	HudMove(Screen parent) {
		super(Component.literal("Move the order list"));
		this.parent = parent;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		g.fill(0, 0, this.width, this.height, 0x66000000);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		String help = "Drag the order list. Esc when you are done";
		int x = Hud.left(this.width), y = Hud.top(this.height), h = Hud.height(), helpY = this.height / 3;
		if (y < helpY + 12 && y + h > helpY - 3) helpY = this.height * 2 / 3; // out of the way of the list
		g.text(this.font, help, (this.width - this.font.width(help) + 1) / 2, helpY, 0xFFE9EAEC, true);
		int right = x + Hud.WIDTH, bottom = y + h, frame = grabX >= 0 || over(mouseX, mouseY) ? 0xFFE9EAEC : 0xFF9DA0A6;
		g.fill(x - 1, y - 1, right + 1, y, frame);
		g.fill(x - 1, bottom, right + 1, bottom + 1, frame);
		g.fill(x - 1, y, x, bottom, frame);
		g.fill(right, y, right + 1, bottom, frame);
		Hud.list(g, x, y);
	}

	private boolean over(double mouseX, double mouseY) {
		int x = Hud.left(this.width), y = Hud.top(this.height);
		return mouseX >= x && mouseX < x + Hud.WIDTH && mouseY >= y && mouseY < y + Hud.height();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (!over(click.x(), click.y())) return false;
		grabX = click.x() - Hud.left(this.width);
		grabY = click.y() - Hud.top(this.height);
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		if (grabX < 0) return false;
		FlipsideClient.moveHud(Math.clamp((int) (click.x() - grabX), 0, Math.max(0, this.width - Hud.WIDTH)),
				Math.clamp((int) (click.y() - grabY), 0, Math.max(0, this.height - Hud.height())));
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		if (grabX < 0) return false;
		grabX = -1;
		FlipsideClient.saveHud();
		return true;
	}

	@Override
	public void onClose() {
		if (grabX >= 0) FlipsideClient.saveHud();
		this.minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
