package dev.litemini.build;

import org.jspecify.annotations.Nullable;

import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;

/** Lets easy place ask a block item what it would place, without placing it. Every BlockItem implements this. */
public interface PlacementPreview {
	@Nullable BlockState litemini$placementState(BlockPlaceContext context);
}
