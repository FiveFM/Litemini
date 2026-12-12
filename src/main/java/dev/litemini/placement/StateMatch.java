package dev.litemini.placement;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.SlabType;

/** Decides whether a block in the world is what the schematic asks for. */
public enum StateMatch {
	/** Nothing to build here. */
	MATCH,
	/** Air or something replaceable, like grass. */
	MISSING,
	/** The right block, but turned or set differently. */
	WRONG_STATE,
	WRONG_BLOCK;

	/** Stackable blocks: place the same item again to add one. */
	private static final List<IntegerProperty> COUNTS = List.of(
		BlockStateProperties.CANDLES,
		BlockStateProperties.PICKLES,
		BlockStateProperties.EGGS,
		BlockStateProperties.LAYERS,
		BlockStateProperties.FLOWER_AMOUNT,
		BlockStateProperties.SEGMENT_AMOUNT
	);

	/** Fixed at the moment of placing, by where the player looks and clicks. */
	private static final Set<Property<?>> PLACED = Set.of(
		BlockStateProperties.FACING,
		BlockStateProperties.FACING_HOPPER,
		BlockStateProperties.HORIZONTAL_FACING,
		BlockStateProperties.AXIS,
		BlockStateProperties.HORIZONTAL_AXIS,
		BlockStateProperties.HALF,
		BlockStateProperties.DOUBLE_BLOCK_HALF,
		BlockStateProperties.BED_PART,
		BlockStateProperties.SLAB_TYPE,
		BlockStateProperties.ROTATION_16,
		BlockStateProperties.ATTACH_FACE,
		BlockStateProperties.BELL_ATTACHMENT,
		BlockStateProperties.DOOR_HINGE,
		BlockStateProperties.ORIENTATION,
		BlockStateProperties.VERTICAL_DIRECTION,
		BlockStateProperties.HANGING
	);

	/** Set afterwards, by clicking the block or through its neighbours. */
	private static final Set<Property<?>> ADJUSTED = Set.of(
		BlockStateProperties.DELAY,
		BlockStateProperties.MODE_COMPARATOR,
		BlockStateProperties.NOTE,
		BlockStateProperties.INVERTED,
		BlockStateProperties.OPEN,
		BlockStateProperties.CHEST_TYPE,
		BlockStateProperties.RAIL_SHAPE,
		BlockStateProperties.RAIL_SHAPE_STRAIGHT,
		BlockStateProperties.LEVEL_CAULDRON,
		BlockStateProperties.WATERLOGGED,
		BlockStateProperties.COPPER_GOLEM_POSE,
		BlockStateProperties.EYE
	);

	private static final Set<Property<?>> FREE_TO_ADJUST = Set.of(
		BlockStateProperties.DELAY,
		BlockStateProperties.MODE_COMPARATOR,
		BlockStateProperties.NOTE,
		BlockStateProperties.INVERTED,
		BlockStateProperties.OPEN,
		BlockStateProperties.CHEST_TYPE,
		BlockStateProperties.RAIL_SHAPE,
		BlockStateProperties.RAIL_SHAPE_STRAIGHT
	);

	/** Combined once so matching checks every relevant property in a single pass. */
	private static final Set<Property<?>> RELEVANT = Set.copyOf(
		Stream.of(COUNTS, PLACED, ADJUSTED).flatMap(Collection::stream).toList()
	);

	public static StateMatch of(BlockState expected, BlockState actual) {
		if (expected == actual || expected.isAir()) {
			return MATCH;
		}

		if (!expected.is(actual.getBlock())) {
			return actual.canBeReplaced() ? MISSING : WRONG_BLOCK;
		}

		if (expected.getBlock() instanceof VineBlock || expected.getBlock() instanceof MultifaceBlock) {
			return WRONG_STATE;
		}

		return same(expected, actual, RELEVANT) ? MATCH : WRONG_STATE;
	}

	/** Whether a block placed as {@code actual} would be turned the way the schematic wants. */
	public static boolean sameOrientation(BlockState expected, BlockState actual) {
		return expected.is(actual.getBlock()) && same(expected, actual, PLACED) && !isCrossedRail(expected, actual);
	}

	/** A single rail lies the way the player looks. Slopes and curves come later, from the rails next to it. */
	private static boolean isCrossedRail(BlockState expected, BlockState actual) {
		RailShape a = railShape(expected);
		RailShape b = railShape(actual);
		return a == RailShape.NORTH_SOUTH && b == RailShape.EAST_WEST || a == RailShape.EAST_WEST && b == RailShape.NORTH_SOUTH;
	}

	private static @Nullable RailShape railShape(BlockState state) {
		return state.getBlock() instanceof BaseRailBlock rail ? state.getValue(rail.getShapeProperty()) : null;
	}

	/** True when the block only needs more of the same item: a second slab, another candle. */
	public static boolean needsMore(BlockState expected, BlockState actual) {
		if (!expected.is(actual.getBlock())) {
			return false;
		}

		if (expected.hasProperty(BlockStateProperties.SLAB_TYPE)) {
			return expected.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE && actual.getValue(BlockStateProperties.SLAB_TYPE) != SlabType.DOUBLE;
		}

		for (IntegerProperty count : COUNTS) {
			if (expected.hasProperty(count)) {
				return actual.getValue(count) < expected.getValue(count);
			}
		}

		return false;
	}

	/**
	 * Turns a freshly placed block the way the schematic has it. Only copies what a player could have done by standing
	 * elsewhere or clicking again; never water, growth or anything else that costs something.
	 */
	public static BlockState turnedLike(BlockState placed, BlockState expected) {
		BlockState result = placed;

		if (placed.is(expected.getBlock())) {
			for (Property<?> property : placed.getProperties()) {
				if ((PLACED.contains(property) && property != BlockStateProperties.SLAB_TYPE) || FREE_TO_ADJUST.contains(property)) {
					result = copy(result, expected, property);
				}
			}
		}

		return result;
	}

	private static <T extends Comparable<T>> BlockState copy(BlockState target, BlockState source, Property<T> property) {
		return target.setValue(property, source.getValue(property));
	}

	/** What the first click on an empty spot should produce: one slab or candle, never the finished stack. */
	public static BlockState firstStep(BlockState expected) {
		if (expected.hasProperty(BlockStateProperties.SLAB_TYPE) && expected.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE) {
			return expected.setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
		}

		for (IntegerProperty count : COUNTS) {
			if (expected.hasProperty(count)) {
				return expected.setValue(count, 1);
			}
		}

		return expected;
	}

	/** How many items a stackable block is made of; 1 for everything else. */
	public static int count(BlockState state) {
		if (state.hasProperty(BlockStateProperties.SLAB_TYPE)) {
			return state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE ? 2 : 1;
		}

		for (IntegerProperty count : COUNTS) {
			if (state.hasProperty(count)) {
				return state.getValue(count);
			}
		}

		return 1;
	}

	private static boolean same(BlockState a, BlockState b, Set<Property<?>> properties) {
		for (Property<?> property : a.getProperties()) {
			if (properties.contains(property) && !a.getValue(property).equals(b.getValue(property))) {
				return false;
			}
		}

		return true;
	}
}
