package dev.litemini.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;

import dev.litemini.Litemini;

/** Lets the schematic tool use the scroll wheel before the hotbar does. */
@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
	private void litemini$scroll(long window, double x, double y, CallbackInfo info) {
		if (minecraft.gui.screen() == null && minecraft.gui.overlay() == null && Litemini.get().tool().scroll(minecraft, y)) {
			info.cancel();
		}
	}
}
