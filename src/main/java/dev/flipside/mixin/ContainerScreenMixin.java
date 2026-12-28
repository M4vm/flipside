package dev.flipside.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.flipside.Skin;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves out the chest's picture and draws the chosen look in its place, only for the bazaar's menus. */
@Mixin(ContainerScreen.class)
abstract class ContainerScreenMixin extends AbstractContainerScreen<ChestMenu> {
	private ContainerScreenMixin(ChestMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title);
	}

	@WrapOperation(method = "extractBackground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIII)V"))
	private void flipside$picture(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier picture, int x, int y, float u, float v, int w, int h, int tw, int th, Operation<Void> original) {
		if (!Skin.on(this)) original.call(g, pipeline, picture, x, y, u, v, w, h, tw, th);
	}

	@Inject(method = "extractBackground", at = @At("TAIL"))
	private void flipside$look(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo info) {
		if (Skin.on(this)) Skin.background(g, this.menu.slots, this.leftPos, this.topPos, this.imageWidth, this.imageHeight);
		Skin.beside((ContainerScreen) (Object) this, g, mouseX, mouseY);
	}
}
