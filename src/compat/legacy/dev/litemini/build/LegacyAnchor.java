// @until 4
package dev.litemini.build;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;

/** Before 1.21.5, paintings and item frames used three separate coordinates for their attachment. */
final class LegacyAnchor {
	private LegacyAnchor() {}

	static Optional<BlockPos> read(CompoundTag tag) {
		if (tag.contains("TileX", 99) && tag.contains("TileY", 99) && tag.contains("TileZ", 99)) {
			return Optional.of(new BlockPos(tag.getInt("TileX"), tag.getInt("TileY"), tag.getInt("TileZ")));
		}
		return NbtUtils.readBlockPos(tag, "block_pos");
	}

	static void write(CompoundTag tag, BlockPos pos) {
		tag.remove("block_pos");
		tag.putInt("TileX", pos.getX());
		tag.putInt("TileY", pos.getY());
		tag.putInt("TileZ", pos.getZ());
	}
}
// @end
