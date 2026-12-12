package dev.litemini.placement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/** Where a schematic sits in the world: rotated around its own origin, then moved. Matches Litematica's coordinates. */
public record Transform(BlockPos origin, Rotation rotation) {
	public BlockPos toWorld(BlockPos local) {
		return local.rotate(rotation).offset(origin);
	}

	public BlockPos toLocal(BlockPos world) {
		return world.subtract(origin).rotate(inverse());
	}

	public Rotation inverse() {
		return switch (rotation) {
			case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
			case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
			default -> rotation;
		};
	}

	/** For entity positions, where a block's centre rather than its corner has to stay put. */
	public Vec3 toWorld(Vec3 local) {
		double x = local.x - 0.5;
		double z = local.z - 0.5;
		Vec3 rotated = switch (rotation) {
			case NONE -> new Vec3(x, local.y, z);
			case CLOCKWISE_90 -> new Vec3(-z, local.y, x);
			case CLOCKWISE_180 -> new Vec3(-x, local.y, -z);
			case COUNTERCLOCKWISE_90 -> new Vec3(z, local.y, -x);
		};
		return rotated.add(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
	}

	public BoundingBox toWorld(BoundingBox local) {
		BlockPos a = toWorld(new BlockPos(local.minX(), local.minY(), local.minZ()));
		BlockPos b = toWorld(new BlockPos(local.maxX(), local.maxY(), local.maxZ()));
		return BoundingBox.fromCorners(a, b);
	}

	public Transform movedTo(BlockPos newOrigin) {
		return new Transform(newOrigin.immutable(), rotation);
	}

	/** Moves the build right in front of someone, centred, standing on the same level. */
	public Transform movedInFrontOf(BlockPos feet, Direction facing, BoundingBox localBounds) {
		BoundingBox box = toWorld(localBounds);
		int gap = 3;
		int minX = switch (facing) {
			case EAST -> feet.getX() + gap;
			case WEST -> feet.getX() - gap - box.getXSpan() + 1;
			default -> feet.getX() - box.getXSpan() / 2;
		};
		int minZ = switch (facing) {
			case SOUTH -> feet.getZ() + gap;
			case NORTH -> feet.getZ() - gap - box.getZSpan() + 1;
			default -> feet.getZ() - box.getZSpan() / 2;
		};
		return movedTo(origin.offset(minX - box.minX(), feet.getY() - box.minY(), minZ - box.minZ()));
	}

	/** Turns the build around the corner it was saved from, so it swings to another spot. */
	public Transform rotatedAroundOrigin(Rotation by) {
		return new Transform(origin, rotation.getRotated(by));
	}

	/**
	 * Turns the build where it stands, keeping its centre still. When width and depth differ by an odd number the
	 * centre can't be kept exactly; dividing toward zero makes four quarter turns always end where they began.
	 */
	public Transform rotatedInPlace(Rotation by, BoundingBox localBounds) {
		BoundingBox before = toWorld(localBounds);
		Transform turned = rotatedAroundOrigin(by);
		BoundingBox after = turned.toWorld(localBounds);
		int minX = before.minX() + (before.getXSpan() - after.getXSpan()) / 2;
		int minZ = before.minZ() + (before.getZSpan() - after.getZSpan()) / 2;
		return turned.movedTo(origin.offset(minX - after.minX(), 0, minZ - after.minZ()));
	}
}
