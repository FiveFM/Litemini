package dev.litemini.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.Minecraft;

import dev.litemini.Litemini;

/** Gives the schematic tool and easy place the first say in what a click does. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Shadow
	private int rightClickDelay;

	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void litemini$rightClick(CallbackInfo info) {
		if (Litemini.get().rightClick((Minecraft) (Object) this)) {
			rightClickDelay = 4;
			info.cancel();
		}
	}

	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void litemini$leftClick(CallbackInfoReturnable<Boolean> info) {
		if (Litemini.get().tool().leftClick((Minecraft) (Object) this)) {
			info.setReturnValue(false);
		}
	}

	@Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
	private void litemini$holdLeftClick(boolean down, CallbackInfo info) {
		if (down && Litemini.get().tool().active((Minecraft) (Object) this)) {
			info.cancel();
		}
	}
}
