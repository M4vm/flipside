package dev.flipside.mixin;

import dev.flipside.Skin;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The rest of the look: titles, marks, and no filler glass. Every menu runs through here, Skin.on tells which ones are meant. */
@Mixin(AbstractContainerScreen.class)
abstract class AbstractContainerScreenMixin extends Screen {
	@Shadow @Final protected AbstractContainerMenu menu;
	@Shadow @Final protected Component playerInventoryTitle;
	@Shadow protected int titleLabelX;
	@Shadow protected int titleLabelY;
	@Shadow protected int inventoryLabelX;
	@Shadow protected int inventoryLabelY;
	@Shadow protected Slot hoveredSlot;

	private AbstractContainerScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "extractLabels", at = @At("HEAD"), cancellable = true)
	private void flipside$labels(GuiGraphicsExtractor g, int mouseX, int mouseY, CallbackInfo info) {
		if (!Skin.on(this)) return;
		Skin.labels(g, this.font, this.title, this.titleLabelX, this.titleLabelY, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY);
		info.cancel();
	}

	@Inject(method = "extractSlot", at = @At("HEAD"), cancellable = true)
	private void flipside$slot(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, CallbackInfo info) {
		if (Skin.on(this) && Skin.hides(slot)) info.cancel();
	}

	@Inject(method = {"extractSlotHighlightBack", "extractSlotHighlightFront"}, at = @At("HEAD"), cancellable = true)
	private void flipside$highlight(GuiGraphicsExtractor g, CallbackInfo info) {
		if (Skin.on(this) && Skin.hides(this.hoveredSlot)) info.cancel();
	}

	@Inject(method = "extractTooltip", at = @At("HEAD"), cancellable = true)
	private void flipside$tooltip(GuiGraphicsExtractor g, int mouseX, int mouseY, CallbackInfo info) {
		if (Skin.on(this) && Skin.hides(this.hoveredSlot)) info.cancel();
	}

	@Inject(method = "extractSlots", at = @At("TAIL"))
	private void flipside$marks(GuiGraphicsExtractor g, int mouseX, int mouseY, CallbackInfo info) {
		if (Skin.on(this)) Skin.marks(g, this.menu.slots);
	}
}
