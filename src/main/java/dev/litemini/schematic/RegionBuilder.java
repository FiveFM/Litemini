package dev.litemini.schematic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Collects blocks for a new region whose origin is its lowest corner. */
public final class RegionBuilder {
	private final Vec3i size;
	private final Reference2IntOpenHashMap<BlockState> ids = new Reference2IntOpenHashMap<>();
	private final List<BlockState> palette = new ArrayList<>();
	private final Map<BlockPos, CompoundTag> blockEntities = new HashMap<>();
	private final List<CompoundTag> entities = new ArrayList<>();
	private PackedStates states;
	private int bits = PackedStates.bitsForPalette(1);

	public RegionBuilder(Vec3i size) {
		this.size = size;
		this.states = new PackedStates(bits, Math.multiplyExact(Math.multiplyExact(size.getX(), size.getY()), size.getZ()));
		this.ids.defaultReturnValue(-1);
		// Air is always entry 0, so untouched positions are air.
		idFor(Blocks.AIR.defaultBlockState());
	}

	public void set(int x, int y, int z, BlockState state) {
		int id = idFor(state);

		if (id != 0) {
			states.set((y * size.getZ() + z) * size.getX() + x, id);
		}
	}

	private int idFor(BlockState state) {
		int id = ids.getInt(state);

		if (id < 0) {
			id = palette.size();
			palette.add(state);
			ids.put(state, id);

			if (PackedStates.bitsForPalette(palette.size()) > bits) {
				grow();
			}
		}

		return id;
	}

	private void grow() {
		bits = PackedStates.bitsForPalette(palette.size());
		states = states.repack(bits);
	}

	public void blockEntity(BlockPos local, CompoundTag tag) {
		blockEntities.put(local.immutable(), tag);
	}

	public void entity(CompoundTag tag) {
		entities.add(tag);
	}

	public Region build(String name) {
		return new Region(name, BlockPos.ZERO, size, BlockPos.ZERO, List.copyOf(palette), states, Map.copyOf(blockEntities), List.copyOf(entities));
	}
}
