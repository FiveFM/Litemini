package dev.litemini.material;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import org.junit.jupiter.api.Test;

import net.minecraft.core.Vec3i;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

import dev.litemini.MinecraftTest;
import dev.litemini.schematic.RegionBuilder;
import dev.litemini.schematic.Schematic;

class MaterialListTest extends MinecraftTest {
	@Test
	void addsUpEveryRegion() {
		RegionBuilder first = new RegionBuilder(new Vec3i(3, 1, 1));
		first.set(0, 0, 0, Blocks.STONE.defaultBlockState());
		first.set(1, 0, 0, Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE));
		RegionBuilder second = new RegionBuilder(new Vec3i(2, 1, 1));
		second.set(0, 0, 0, Blocks.STONE.defaultBlockState());
		second.set(1, 0, 0, Blocks.STONE.defaultBlockState());

		Reference2IntMap<Item> totals = MaterialList.totals(Schematic.of("Test", "", List.of(first.build("a"), second.build("b"))));
		assertEquals(Map.of(Items.STONE, 3, Items.OAK_SLAB, 2), totals);
	}

	@Test
	void neverAsksForLessThanNothing() {
		assertEquals(0, new MaterialList.Row(Items.STONE, "Stone", 10, 4, 64).toGather());
		assertEquals(6, new MaterialList.Row(Items.STONE, "Stone", 10, 4, 64).missing());
		assertEquals(5, new MaterialList.Row(Items.STONE, "Stone", 10, 4, 1).toGather());
		assertEquals(0, new MaterialList.Row(Items.STONE, "Stone", 10, 12, 0).missing());
	}
}
