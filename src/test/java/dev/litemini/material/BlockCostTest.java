package dev.litemini.material;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

import dev.litemini.MinecraftTest;

class BlockCostTest extends MinecraftTest {
	private static void costs(BlockState state, Object... itemsAndCounts) {
		List<BlockCost> expected = new java.util.ArrayList<>();

		for (int i = 0; i < itemsAndCounts.length; i += 2) {
			expected.add(new BlockCost((Item) itemsAndCounts[i], (int) itemsAndCounts[i + 1]));
		}

		assertEquals(expected, BlockCost.of(state));
	}

	@Test
	void countsWhatAPlayerHasToCarry() {
		costs(Blocks.AIR.defaultBlockState());
		costs(Blocks.STONE.defaultBlockState(), Items.STONE, 1);
		costs(Blocks.REDSTONE_WIRE.defaultBlockState(), Items.REDSTONE, 1);
		costs(Blocks.WALL_TORCH.defaultBlockState(), Items.TORCH, 1);
		costs(Blocks.WHEAT.defaultBlockState(), Items.WHEAT_SEEDS, 1);
		costs(Blocks.FARMLAND.defaultBlockState(), Items.DIRT, 1);
		costs(Blocks.WATER_CAULDRON.defaultBlockState(), Items.CAULDRON, 1);
		costs(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE), Items.OAK_SLAB, 2);
		costs(Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.CANDLES, 3), Items.CANDLE, 3);
		costs(Blocks.POTTED_FERN.defaultBlockState(), Items.FLOWER_POT, 1, Items.FERN, 1);
		costs(Blocks.CANDLE_CAKE.defaultBlockState(), Items.CAKE, 1, Items.CANDLE, 1);
	}

	@Test
	void twoPartBlocksCountOnce() {
		BlockState door = Blocks.OAK_DOOR.defaultBlockState();
		costs(door, Items.OAK_DOOR, 1);
		costs(door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
		costs(Blocks.PISTON_HEAD.defaultBlockState());
	}

	@Test
	void fluidsCountOnlySources() {
		costs(Blocks.WATER.defaultBlockState(), Items.WATER_BUCKET, 1);
		costs(Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 3));
	}

	@Test
	void bedsCountTheFoot() {
		BlockState bed = net.minecraft.core.registries.BuiltInRegistries.BLOCK
			.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_bed")).defaultBlockState();
		assertEquals(1, BlockCost.of(bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT)).size());
		assertEquals(0, BlockCost.of(bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD)).size());
	}
}
