package dev.litemini.schematic;

import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One box of blocks inside a schematic. Never modified after loading, so any thread may read it.
 *
 * @param min           lowest corner, relative to the schematic's origin
 * @param entityOrigin  the point entity positions are relative to (differs from min when a file stores a negative size)
 * @param blockEntities keyed by position relative to min
 */
public record Region(
	String name,
	BlockPos min,
	Vec3i size,
	BlockPos entityOrigin,
	List<BlockState> palette,
	PackedStates states,
	Map<BlockPos, CompoundTag> blockEntities,
	List<CompoundTag> entities
) {
	public int index(int x, int y, int z) {
		return (y * size.getZ() + z) * size.getX() + x;
	}

	public boolean contains(int x, int y, int z) {
		return x >= 0 && y >= 0 && z >= 0 && x < size.getX() && y < size.getY() && z < size.getZ();
	}

	public BlockState get(int x, int y, int z) {
		return palette.get(states.get(index(x, y, z)));
	}

	public int volume() {
		return states.size();
	}

	/** How many blocks use each palette entry. */
	public int[] histogram() {
		int[] counts = states.histogram(palette.size());

		if (counts == null) {
			throw new IllegalStateException("Region '" + name + "' uses a block that isn't in its palette");
		}

		return counts;
	}
}
