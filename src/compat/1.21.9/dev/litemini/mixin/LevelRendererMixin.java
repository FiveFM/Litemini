package dev.litemini.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.renderer.LevelRenderer;
import dev.litemini.hologram.RenderHook;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void litemini$render(CallbackInfo info) {
		RenderHook.draw();
	}
}
