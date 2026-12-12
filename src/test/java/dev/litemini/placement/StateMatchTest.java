package dev.litemini.placement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.SlabType;

import dev.litemini.MinecraftTest;

class StateMatchTest extends MinecraftTest {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();

	@Test
	void tellsMissingFromWrong() {
		BlockState stone = Blocks.STONE.defaultBlockState();
		assertEquals(StateMatch.MATCH, StateMatch.of(stone, stone));
		assertEquals(StateMatch.MATCH, StateMatch.of(AIR, stone), "blocks where the schematic is empty are fine");
		assertEquals(StateMatch.MISSING, StateMatch.of(stone, AIR));
		assertEquals(StateMatch.MISSING, StateMatch.of(stone, Blocks.SHORT_GRASS.defaultBlockState()));
		assertEquals(StateMatch.WRONG_BLOCK, StateMatch.of(stone, Blocks.DIRT.defaultBlockState()));
	}

	@Test
	void directionMattersButAutomaticStateDoesNot() {
		BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
		assertEquals(StateMatch.WRONG_STATE, StateMatch.of(stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), stairs));

		BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState();
		assertEquals(StateMatch.MATCH, StateMatch.of(leaves.setValue(BlockStateProperties.DISTANCE, 2), leaves));

		BlockState fence = Blocks.OAK_FENCE.defaultBlockState();
		assertEquals(StateMatch.MATCH, StateMatch.of(fence.setValue(BlockStateProperties.NORTH, true), fence));

		BlockState wire = Blocks.REDSTONE_WIRE.defaultBlockState();
		assertEquals(StateMatch.MATCH, StateMatch.of(wire.setValue(BlockStateProperties.POWER, 9), wire));
	}

	@Test
	void stackedBlocksAreBuiltOneItemAtATime() {
		BlockState slab = Blocks.OAK_SLAB.defaultBlockState();
		BlockState full = slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE);
		assertEquals(slab, StateMatch.firstStep(full));
		assertTrue(StateMatch.needsMore(full, slab));
		assertFalse(StateMatch.needsMore(full, full));
		assertFalse(StateMatch.needsMore(slab, full));

		BlockState candle = Blocks.CANDLE.defaultBlockState();
		BlockState three = candle.setValue(BlockStateProperties.CANDLES, 3);
		assertEquals(candle, StateMatch.firstStep(three));
		assertTrue(StateMatch.needsMore(three, candle));
		assertFalse(StateMatch.needsMore(candle, three));
	}

	@Test
	void easyPlaceTurnsBlocksButGivesNothingAway() {
		BlockState wanted = Blocks.OAK_STAIRS.defaultBlockState()
			.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
			.setValue(BlockStateProperties.HALF, Half.TOP)
			.setValue(BlockStateProperties.WATERLOGGED, true);
		BlockState turned = StateMatch.turnedLike(Blocks.OAK_STAIRS.defaultBlockState(), wanted);
		assertEquals(wanted.setValue(BlockStateProperties.WATERLOGGED, false), turned);

		BlockState slab = Blocks.OAK_SLAB.defaultBlockState();
		assertEquals(slab, StateMatch.turnedLike(slab, slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE)));

		BlockState wheat = Blocks.WHEAT.defaultBlockState();
		assertEquals(wheat, StateMatch.turnedLike(wheat, wheat.setValue(BlockStateProperties.AGE_7, 7)));
		assertEquals(wheat, StateMatch.turnedLike(wheat, slab));

		BlockState repeater = Blocks.REPEATER.defaultBlockState();
		assertEquals(repeater.setValue(BlockStateProperties.DELAY, 3), StateMatch.turnedLike(repeater, repeater.setValue(BlockStateProperties.DELAY, 3)));
	}

	@Test
	void straightRailsMustNotLieCrosswise() {
		BlockState rail = Blocks.RAIL.defaultBlockState();
		BlockState crossed = rail.setValue(BlockStateProperties.RAIL_SHAPE, RailShape.EAST_WEST);
		BlockState curve = rail.setValue(BlockStateProperties.RAIL_SHAPE, RailShape.SOUTH_EAST);
		assertTrue(StateMatch.sameOrientation(rail, rail));
		assertFalse(StateMatch.sameOrientation(crossed, rail));
		assertTrue(StateMatch.sameOrientation(curve, rail), "a curve forms once the next rail is there");
	}
}
