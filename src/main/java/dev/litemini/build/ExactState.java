package dev.litemini.build;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;

import dev.litemini.placement.StateMatch;

/**
 * In the player's own world, client and server run in the same game. That lets easy place tell the server which way a
 * block should face, instead of making the player walk around it. Other servers never hear about this.
 */
public final class ExactState {
	private static final long VALID_NANOS = 2_000_000_000;
	private static final Map<BlockPos, Wish> WISHES = new ConcurrentHashMap<>();

	private record Wish(BlockState wanted, long madeAt) {
	}

	private ExactState() {
	}

	static void wish(BlockPos pos, BlockState wanted) {
		WISHES.put(pos.immutable(), new Wish(wanted, System.nanoTime()));
	}

	static void forget(BlockPos pos) {
		WISHES.remove(pos);
	}

	/** Called on both sides while a block is being placed. */
	public static @Nullable BlockState apply(BlockPlaceContext context, @Nullable BlockState placed) {
		if (WISHES.isEmpty()) {
			return placed;
		}

		// The client asks first, to show the block right away; the server is the one that uses the wish up.
		BlockPos pos = context.getClickedPos();
		Wish wish = context.getLevel().isClientSide() ? WISHES.get(pos) : WISHES.remove(pos);
		return wish == null || System.nanoTime() - wish.madeAt > VALID_NANOS ? placed : turn(context, placed, wish.wanted);
	}

	/**
	 * The block as the schematic has it, or as the game would place it if that doesn't fit.
	 *
	 * @param placed null when the game sees no way to place it from where the player stands
	 */
	static @Nullable BlockState turn(BlockPlaceContext context, @Nullable BlockState placed, BlockState wanted) {
		boolean sameItem = context.getItemInHand().is(wanted.getBlock().asItem());

		if (placed == null && !sameItem) {
			return null;
		}

		BlockState turned = StateMatch.turnedLike(placed != null ? placed : wanted.getBlock().defaultBlockState(), wanted);
		return turned == placed || fits(context, turned) ? turned : placed;
	}

	private static boolean fits(BlockPlaceContext context, BlockState state) {
		Level level = context.getLevel();
		BlockPos pos = context.getClickedPos();
		BlockPos otherHalf = state.hasProperty(BlockStateProperties.BED_PART) ? pos.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING))
			: state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) ? pos.above()
			: null;
		return state.canSurvive(level, pos)
			&& level.isUnobstructed(state, pos, CollisionContext.placementContext(context.getPlayer()))
			&& (otherHalf == null || level.getBlockState(otherHalf).canBeReplaced());
	}
}
