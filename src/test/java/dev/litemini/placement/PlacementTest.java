package dev.litemini.placement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

import dev.litemini.MinecraftTest;
import dev.litemini.schematic.RegionBuilder;
import dev.litemini.schematic.Schematic;

class PlacementTest extends MinecraftTest {
	private int changes;

	private Placement tower(int number) {
		RegionBuilder builder = new RegionBuilder(new Vec3i(2, 5, 3));
		builder.set(0, 0, 0, Blocks.STONE.defaultBlockState());
		Schematic schematic = Schematic.of("Tower", "", List.of(builder.build("Main")));
		return new Placement(Path.of("tower.litematic"), schematic, number, Level.OVERWORLD, new Transform(new BlockPos(10, 64, 10), Rotation.NONE), () -> changes++);
	}

	@Test
	void showsEverythingUntilAskedForOneLayer() {
		Placement tower = tower(1);
		assertEquals(Placement.ALL_LAYERS, tower.shownY());
		assertTrue(tower.shows(new BlockPos(10, 64, 10)) && tower.shows(new BlockPos(10, 68, 10)));

		tower.setOneLayer(true);
		assertEquals(64, tower.shownY());
		assertTrue(tower.shows(new BlockPos(10, 64, 10)));
		assertFalse(tower.shows(new BlockPos(10, 65, 10)));
	}

	@Test
	void layersStayInsideTheSchematic() {
		Placement tower = tower(1);
		tower.setOneLayer(true);
		assertEquals(5, tower.layers());
		tower.setLayer(99);
		assertEquals(5, tower.layer());
		tower.setLayer(-3);
		assertEquals(1, tower.layer());
	}

	@Test
	void theLayerMovesAlongWithTheSchematic() {
		Placement tower = tower(1);
		tower.setOneLayer(true);
		tower.setLayer(3);
		tower.moveTo(new BlockPos(0, 100, 0));
		assertEquals(102, tower.shownY());
		tower.rotate(Rotation.CLOCKWISE_90, true);
		assertEquals(102, tower.shownY());
	}

	@Test
	void aLockedSchematicCanStillGoThroughItsLayers() {
		Placement tower = tower(1);
		tower.setLocked(true);
		tower.setOneLayer(true);
		tower.setLayer(2);
		assertEquals(65, tower.shownY());
	}

	@Test
	void hiddenMeansNoLayerEither() {
		Placement tower = tower(1);
		tower.setVisible(false);
		assertFalse(tower.shows(new BlockPos(10, 64, 10)));
	}

	@Test
	void onlyRealChangesAreSaved() {
		Placement tower = tower(1);
		tower.setOneLayer(false);
		tower.setLayer(1);
		tower.setVisible(true);
		tower.setLocked(false);
		assertEquals(0, changes);
		tower.setLayer(2);
		assertEquals(1, changes);
	}

	@Test
	void copiesCanBeToldApart() {
		assertEquals("Tower", tower(1).name());
		assertEquals("Tower (2)", tower(2).name());
	}

	@ParameterizedTest
	@EnumSource(Rotation.class)
	void movedToAndFillLayerMatchFreshPlacement(Rotation rotation) {
		RegionBuilder builder = new RegionBuilder(new Vec3i(4, 3, 5));
		BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
		builder.set(0, 0, 0, Blocks.STONE.defaultBlockState());
		builder.set(3, 1, 4, stairs);
		builder.set(2, 2, 1, Blocks.GLASS.defaultBlockState());
		Schematic schematic = Schematic.of("Box", "", List.of(builder.build("Main")));

		PlacedSchematic initial = new PlacedSchematic(schematic, new Transform(new BlockPos(5, 10, -3), rotation));
		BlockPos target = new BlockPos(-12, 40, 27);
		PlacedSchematic moved = initial.movedTo(target);
		PlacedSchematic fresh = new PlacedSchematic(schematic, new Transform(target, rotation));

		assertEquals(fresh.bounds(), moved.bounds());
		assertEquals(fresh.transform(), moved.transform());

		int side = 8;
		int minX = fresh.bounds().minX() - 1;
		int minY = fresh.bounds().minY() - 1;
		int minZ = fresh.bounds().minZ() - 1;
		BlockState[] fromFresh = new BlockState[side * side * side];
		BlockState[] fromMoved = new BlockState[side * side * side];
		assertEquals(fresh.fill(minX, minY, minZ, side, fromFresh), moved.fill(minX, minY, minZ, side, fromMoved));
		assertArrayEquals(fromFresh, fromMoved);

		BlockState air = Blocks.AIR.defaultBlockState();
		BlockState[] layer = new BlockState[side * side];

		for (int dy = 0; dy < side; dy++) {
			Arrays.fill(layer, air);
			boolean any = moved.fillLayer(minX, minY + dy, minZ, side, layer, 0);
			BlockState[] slice = Arrays.copyOfRange(fromFresh, dy * side * side, (dy + 1) * side * side);
			assertArrayEquals(slice, layer, "y=" + (minY + dy));
			assertEquals(Arrays.stream(slice).anyMatch(state -> !state.isAir()), any);
		}
	}
}
