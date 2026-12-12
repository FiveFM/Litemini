package dev.litemini.placement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

class TransformTest {
	private static final BlockPos ORIGIN = new BlockPos(100, 64, -20);

	@ParameterizedTest
	@EnumSource(Rotation.class)
	void worldAndLocalAreInverses(Rotation rotation) {
		Transform transform = new Transform(ORIGIN, rotation);
		BlockPos local = new BlockPos(3, -4, 7);
		assertEquals(local, transform.toLocal(transform.toWorld(local)));
	}

	@ParameterizedTest
	@EnumSource(Rotation.class)
	void entitiesStayInTheirBlock(Rotation rotation) {
		Transform transform = new Transform(ORIGIN, rotation);
		Vec3 world = transform.toWorld(new Vec3(3.25, 1.0, 7.9));
		assertEquals(transform.toWorld(new BlockPos(3, 1, 7)), BlockPos.containing(world));
	}

	@Test
	void rotatingAroundTheCornerKeepsTheOrigin() {
		Transform turned = new Transform(ORIGIN, Rotation.NONE).rotatedAroundOrigin(Rotation.CLOCKWISE_90);
		assertEquals(ORIGIN, turned.origin());
		assertEquals(new BlockPos(100, 64, -15), turned.toWorld(new BlockPos(5, 0, 0)));
	}

	@ParameterizedTest
	@CsvSource({"5,5", "4,9", "9,4", "10,3", "2,7", "1,1", "16,32"})
	void rotatingInPlaceKeepsTheCentreAndNeverDrifts(int width, int depth) {
		BoundingBox bounds = new BoundingBox(-3, 0, 2, -3 + width - 1, 6, 2 + depth - 1);
		Transform start = new Transform(ORIGIN, Rotation.NONE);

		for (Rotation step : new Rotation[] {Rotation.CLOCKWISE_90, Rotation.COUNTERCLOCKWISE_90, Rotation.CLOCKWISE_180}) {
			Transform current = start;

			for (int i = 0; i < 4; i++) {
				current = current.rotatedInPlace(step, bounds);
				BoundingBox now = current.toWorld(bounds);
				BoundingBox then = start.toWorld(bounds);
				assertTrue(Math.abs(now.minX() + now.maxX() - then.minX() - then.maxX()) <= 1, "centre moved on x");
				assertTrue(Math.abs(now.minZ() + now.maxZ() - then.minZ() - then.maxZ()) <= 1, "centre moved on z");
				assertEquals(then.minY(), now.minY());
			}

			assertEquals(start, current, "four turns end where they began");
		}
	}

	@ParameterizedTest
	@EnumSource(Rotation.class)
	void bringingItHereNeverPutsItOnTopOfThePlayer(Rotation rotation) {
		BlockPos feet = new BlockPos(-7, 70, 12);
		BoundingBox bounds = new BoundingBox(2, 1, -4, 12, 9, 1);

		for (Direction facing : Direction.Plane.HORIZONTAL) {
			BoundingBox box = new Transform(ORIGIN, rotation).movedInFrontOf(feet, facing, bounds).toWorld(bounds);
			assertEquals(70, box.minY());
			int distance = switch (facing) {
				case EAST -> box.minX() - feet.getX();
				case WEST -> feet.getX() - box.maxX();
				case SOUTH -> box.minZ() - feet.getZ();
				default -> feet.getZ() - box.maxZ();
			};
			assertEquals(3, distance, "facing " + facing);
			boolean alongX = facing.getAxis() == Direction.Axis.X;
			int centre = alongX ? box.minZ() + box.getZSpan() / 2 : box.minX() + box.getXSpan() / 2;
			assertEquals(alongX ? feet.getZ() : feet.getX(), centre, "centred, facing " + facing);
		}
	}
}
