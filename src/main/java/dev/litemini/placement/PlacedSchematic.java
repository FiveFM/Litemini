package dev.litemini.placement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import dev.litemini.material.BlockCost;
import dev.litemini.schematic.Region;
import dev.litemini.schematic.Schematic;

/**
 * A schematic at one fixed spot and rotation. It answers "what should be at this world position?" and never changes,
 * so the threads that build the hologram can read it while the player keeps moving things around.
 */
public final class PlacedSchematic {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();

	private final Transform transform;
	private final List<PlacedRegion> regions;
	private final BoundingBox bounds;
	private final Map<BlockState, List<BlockCost>> costs;

	public PlacedSchematic(Schematic schematic, Transform transform) {
		this.transform = transform;
		this.bounds = transform.toWorld(schematic.bounds());
		this.regions = new ArrayList<>(schematic.regions().size());
		this.costs = new Reference2ObjectOpenHashMap<>();

		for (Region region : schematic.regions()) {
			PlacedRegion placed = new PlacedRegion(region, transform);
			regions.add(placed);

			for (BlockState state : placed.palette) {
				costs.computeIfAbsent(state, BlockCost::of);
			}
		}
	}

	private PlacedSchematic(Transform transform, List<PlacedRegion> regions, BoundingBox bounds, Map<BlockState, List<BlockCost>> costs) {
		this.transform = transform;
		this.regions = regions;
		this.bounds = bounds;
		this.costs = costs;
	}

	/** Moves without re-rotating palettes or recomputing block costs. */
	public PlacedSchematic movedTo(BlockPos newOrigin) {
		BlockPos oldOrigin = transform.origin();
		int dx = newOrigin.getX() - oldOrigin.getX();
		int dy = newOrigin.getY() - oldOrigin.getY();
		int dz = newOrigin.getZ() - oldOrigin.getZ();
		List<PlacedRegion> moved = new ArrayList<>(regions.size());

		for (PlacedRegion region : regions) {
			moved.add(region.movedBy(dx, dy, dz));
		}

		return new PlacedSchematic(transform.movedTo(newOrigin), moved, bounds.moved(dx, dy, dz), costs);
	}

	public Transform transform() {
		return transform;
	}

	public BoundingBox bounds() {
		return bounds;
	}

	public List<BlockCost> cost(BlockState state) {
		return costs.getOrDefault(state, List.of());
	}

	/** Air when the schematic has nothing there. */
	public BlockState stateAt(BlockPos pos) {
		for (PlacedRegion region : regions) {
			if (region.bounds.isInside(pos)) {
				BlockState state = region.get(pos.getX(), pos.getY(), pos.getZ());

				if (!state.isAir()) {
					return state;
				}
			}
		}

		return AIR;
	}

	/**
	 * Fills a cube with what the schematic wants there, ordered y, then z, then x.
	 *
	 * @return whether the cube holds anything but air
	 */
	public boolean fill(int minX, int minY, int minZ, int side, BlockState[] out) {
		Arrays.fill(out, AIR);
		boolean any = false;

		for (PlacedRegion region : regions) {
			any |= region.fill(minX, minY, minZ, side, out);
		}

		return any;
	}

	/**
	 * Fills one horizontal slice at world height {@code y} into {@code out} starting at {@code outOffset}, ordered z then x.
	 * The caller must have cleared {@code out[outOffset .. outOffset + side * side - 1]} to air.
	 *
	 * @return whether the slice holds anything but air
	 */
	public boolean fillLayer(int minX, int y, int minZ, int side, BlockState[] out, int outOffset) {
		boolean any = false;

		for (PlacedRegion region : regions) {
			any |= region.fillLayer(minX, y, minZ, side, out, outOffset);
		}

		return any;
	}

	private static final class PlacedRegion {
		private final Region region;
		private final BoundingBox bounds;
		private final BlockState[] palette;
		private final boolean zeroIsAir;
		// index = base + x * stepX + y * stepY + z * stepZ, for world coordinates relative to the region's lowest world corner.
		private final int base;
		private final int stepX;
		private final int stepY;
		private final int stepZ;

		private PlacedRegion(Region region, Transform transform) {
			Vec3i size = region.size();
			this.region = region;
			this.palette = region.palette().stream().map(state -> state.rotate(transform.rotation())).toArray(BlockState[]::new);
			this.zeroIsAir = palette.length > 0 && palette[0].isAir();
			this.bounds = transform.toWorld(BoundingBox.fromCorners(region.min(), region.min().offset(size).offset(-1, -1, -1)));
			BlockPos corner = new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ());
			this.base = index(transform, corner);
			this.stepY = size.getX() * size.getZ();
			this.stepX = bounds.getXSpan() > 1 ? index(transform, corner.east()) - base : 0;
			this.stepZ = bounds.getZSpan() > 1 ? index(transform, corner.south()) - base : 0;
		}

		private PlacedRegion(PlacedRegion source, BoundingBox bounds) {
			this.region = source.region;
			this.bounds = bounds;
			this.palette = source.palette;
			this.zeroIsAir = source.zeroIsAir;
			this.base = source.base;
			this.stepX = source.stepX;
			this.stepY = source.stepY;
			this.stepZ = source.stepZ;
		}

		private PlacedRegion movedBy(int dx, int dy, int dz) {
			return new PlacedRegion(this, bounds.moved(dx, dy, dz));
		}

		private int index(Transform transform, BlockPos world) {
			BlockPos local = transform.toLocal(world).subtract(region.min());
			return region.index(local.getX(), local.getY(), local.getZ());
		}

		private BlockState get(int x, int y, int z) {
			return palette[region.states().get(base + (x - bounds.minX()) * stepX + (y - bounds.minY()) * stepY + (z - bounds.minZ()) * stepZ)];
		}

		private boolean fill(int minX, int minY, int minZ, int side, BlockState[] out) {
			int fromX = Math.max(minX, bounds.minX());
			int toX = Math.min(minX + side - 1, bounds.maxX());
			int fromY = Math.max(minY, bounds.minY());
			int toY = Math.min(minY + side - 1, bounds.maxY());
			int fromZ = Math.max(minZ, bounds.minZ());
			int toZ = Math.min(minZ + side - 1, bounds.maxZ());

			if (fromX > toX || fromY > toY || fromZ > toZ) {
				return false;
			}

			boolean any = false;
			var states = region.states();

			if (stepX == 1) {
				int count = toX - fromX + 1;

				for (int y = fromY; y <= toY; y++) {
					int yTarget = (y - minY) * side;
					int ySource = base + (fromX - bounds.minX()) + (y - bounds.minY()) * stepY;

					for (int z = fromZ; z <= toZ; z++) {
						int target = (yTarget + z - minZ) * side + fromX - minX;
						int source = ySource + (z - bounds.minZ()) * stepZ;
						any |= states.fillRun(source, count, palette, zeroIsAir, out, target);
					}
				}
			} else {
				for (int y = fromY; y <= toY; y++) {
					int yTarget = (y - minY) * side;
					int ySource = base + (fromX - bounds.minX()) * stepX + (y - bounds.minY()) * stepY;

					for (int z = fromZ; z <= toZ; z++) {
						int target = (yTarget + z - minZ) * side + fromX - minX;
						int source = ySource + (z - bounds.minZ()) * stepZ;

						for (int x = fromX; x <= toX; x++, target++, source += stepX) {
							int id = states.get(source);

							if (!zeroIsAir || id != 0) {
								BlockState state = palette[id];

								if (!state.isAir()) {
									out[target] = state;
									any = true;
								}
							}
						}
					}
				}
			}

			return any;
		}

		private boolean fillLayer(int minX, int y, int minZ, int side, BlockState[] out, int outOffset) {
			if (y < bounds.minY() || y > bounds.maxY()) {
				return false;
			}

			int fromX = Math.max(minX, bounds.minX());
			int toX = Math.min(minX + side - 1, bounds.maxX());
			int fromZ = Math.max(minZ, bounds.minZ());
			int toZ = Math.min(minZ + side - 1, bounds.maxZ());

			if (fromX > toX || fromZ > toZ) {
				return false;
			}

			boolean any = false;
			var states = region.states();
			int ySource = base + (fromX - bounds.minX()) * stepX + (y - bounds.minY()) * stepY;

			if (stepX == 1) {
				int count = toX - fromX + 1;

				for (int z = fromZ; z <= toZ; z++) {
					int target = outOffset + (z - minZ) * side + fromX - minX;
					int source = ySource + (z - bounds.minZ()) * stepZ;
					any |= states.fillRun(source, count, palette, zeroIsAir, out, target);
				}
			} else {
				for (int z = fromZ; z <= toZ; z++) {
					int target = outOffset + (z - minZ) * side + fromX - minX;
					int source = ySource + (z - bounds.minZ()) * stepZ;

					for (int x = fromX; x <= toX; x++, target++, source += stepX) {
						int id = states.get(source);

						if (!zeroIsAir || id != 0) {
							BlockState state = palette[id];

							if (!state.isAir()) {
								out[target] = state;
								any = true;
							}
						}
					}
				}
			}

			return any;
		}
	}
}
