package dev.litemini.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import dev.litemini.Litemini;

/** Tells the hologram about every block that changes. */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	@Inject(method = "sendBlockUpdated", at = @At("HEAD"))
	private void litemini$blockChanged(BlockPos pos, BlockState old, BlockState current, int updateFlags, CallbackInfo info) {
		if (old != current) {
			Litemini.get().hologram().blockChanged((ClientLevel) (Object) this, pos);
		}
	}
}
