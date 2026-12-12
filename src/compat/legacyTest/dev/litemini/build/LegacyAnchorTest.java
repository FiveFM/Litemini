package dev.litemini.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;

class LegacyAnchorTest {
	@Test
	void movesHangingEntitiesWithoutAddingAnAnchorToOtherEntities() {
		var tag = new CompoundTag();
		assertTrue(LegacyAnchor.read(tag).isEmpty());
		var start = new BlockPos(-1, 0, 7);
		tag.put("block_pos", NbtUtils.writeBlockPos(start));
		assertEquals(start, LegacyAnchor.read(tag).orElseThrow());
		var end = start.offset(5, 6, 7);
		LegacyAnchor.write(tag, end);
		assertFalse(tag.contains("block_pos"));
		assertEquals(end, LegacyAnchor.read(tag).orElseThrow());
		assertEquals(4, tag.getInt("TileX"));
		assertEquals(6, tag.getInt("TileY"));
		assertEquals(14, tag.getInt("TileZ"));
	}
}
