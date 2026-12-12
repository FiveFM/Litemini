package dev.litemini.schematic;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** A loaded schematic. Never modified after loading, so any thread may read it. */
public record Schematic(String name, String author, List<Region> regions, BoundingBox bounds, int blockCount) {
	public Schematic {
		regions = List.copyOf(regions);
	}

	public static Schematic of(String name, String author, List<Region> regions) {
		if (regions.isEmpty()) {
			throw new IllegalArgumentException("A schematic needs at least one region");
		}

		BoundingBox bounds = null;
		int blocks = 0;

		for (Region region : regions) {
			BlockPos max = region.min().offset(region.size()).offset(-1, -1, -1);
			BoundingBox box = BoundingBox.fromCorners(region.min(), max);
			bounds = bounds == null ? box : BoundingBox.encapsulating(bounds, box);
			int[] histogram = region.histogram();

			for (int i = 0; i < histogram.length; i++) {
				if (!region.palette().get(i).isAir()) {
					blocks += histogram[i];
				}
			}
		}

		return new Schematic(name, author, regions, bounds, blocks);
	}

	public Vec3i size() {
		return new Vec3i(bounds.getXSpan(), bounds.getYSpan(), bounds.getZSpan());
	}
}
