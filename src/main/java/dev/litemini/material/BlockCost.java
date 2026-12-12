package dev.litemini.material;

import java.util.List;
import java.util.Map;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import dev.litemini.placement.StateMatch;

/** An item a player needs in order to place a block. */
public record BlockCost(Item item, int count) {
	/** Blocks whose own item is missing, or can't be had in survival. */
	private static final Map<Block, Item> SUBSTITUTES = Map.ofEntries(
		Map.entry(Blocks.FARMLAND, Items.DIRT),
		Map.entry(Blocks.DIRT_PATH, Items.DIRT),
		Map.entry(Blocks.KELP_PLANT, Items.KELP),
		Map.entry(Blocks.TALL_SEAGRASS, Items.SEAGRASS),
		Map.entry(Blocks.BAMBOO_SAPLING, Items.BAMBOO),
		Map.entry(Blocks.BIG_DRIPLEAF_STEM, Items.BIG_DRIPLEAF),
		Map.entry(Blocks.WEEPING_VINES_PLANT, Items.WEEPING_VINES),
		Map.entry(Blocks.TWISTING_VINES_PLANT, Items.TWISTING_VINES),
		Map.entry(Blocks.CAVE_VINES_PLANT, Items.GLOW_BERRIES),
		Map.entry(Blocks.ATTACHED_MELON_STEM, Items.MELON_SEEDS),
		Map.entry(Blocks.ATTACHED_PUMPKIN_STEM, Items.PUMPKIN_SEEDS),
		Map.entry(Blocks.WATER_CAULDRON, Items.CAULDRON),
		Map.entry(Blocks.LAVA_CAULDRON, Items.CAULDRON),
		Map.entry(Blocks.POWDER_SNOW_CAULDRON, Items.CAULDRON)
	);

	/** Empty for blocks nobody places by hand: air, fire, piston heads, the top half of a door. */
	public static List<BlockCost> of(BlockState state) {
		Block block = state.getBlock();

		if (state.isAir() || isSecondHalf(state)) {
			return List.of();
		}

		if (block instanceof LiquidBlock) {
			return state.getFluidState().isSource() ? List.of(new BlockCost(state.getFluidState().getType().getBucket(), 1)) : List.of();
		}

		if (block instanceof FlowerPotBlock pot && pot.getPotted() != Blocks.AIR) {
			return List.of(new BlockCost(Items.FLOWER_POT, 1), new BlockCost(pot.getPotted().asItem(), 1));
		}

		if (block instanceof CandleCakeBlock) {
			return List.of(new BlockCost(Items.CAKE, 1), new BlockCost(candleOf(block), 1));
		}

		Item item = SUBSTITUTES.getOrDefault(block, block.asItem());

		if (item == Items.AIR) {
			return List.of();
		}

		return List.of(new BlockCost(item, Math.max(StateMatch.count(state), faces(state))));
	}

	/** The half of a door, bed or tall plant that appears by itself when the other half is placed. */
	public static boolean isSecondHalf(BlockState state) {
		return state.getOptionalValue(BlockStateProperties.DOUBLE_BLOCK_HALF).filter(half -> half == DoubleBlockHalf.UPPER).isPresent()
			|| state.getOptionalValue(BlockStateProperties.BED_PART).filter(part -> part == BedPart.HEAD).isPresent();
	}

	private static Item candleOf(Block candleCake) {
		Identifier id = BuiltInRegistries.BLOCK.getKey(candleCake);
		return BuiltInRegistries.ITEM.getOptional(id.withPath(path -> path.replace("_cake", ""))).orElse(Items.CANDLE);
	}

	private static int faces(BlockState state) {
		int faces = 0;

		if (state.getBlock() instanceof MultifaceBlock) {
			for (Direction direction : Direction.values()) {
				if (MultifaceBlock.hasFace(state, direction)) {
					faces++;
				}
			}
		} else if (state.getBlock() instanceof VineBlock) {
			for (Direction direction : Direction.values()) {
				if (direction != Direction.DOWN && state.getValue(VineBlock.getPropertyForFace(direction))) {
					faces++;
				}
			}
		}

		return faces;
	}
}
