package dev.litemini.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;

import dev.litemini.build.ExactState;
import dev.litemini.build.PlacementPreview;

@Mixin(BlockItem.class)
abstract class BlockItemMixin implements PlacementPreview {
	@Override
	@Invoker("getPlacementState")
	public abstract BlockState litemini$placementState(BlockPlaceContext context);

	@ModifyExpressionValue(
		method = "place",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/BlockItem;getPlacementState(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/level/block/state/BlockState;")
	)
	private BlockState litemini$turnAsWished(BlockState placed, @Local(ordinal = 1) BlockPlaceContext context) {
		return ExactState.apply(context, placed);
	}
}
