package dev.litemini.build;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

import dev.litemini.Litemini;
import dev.litemini.placement.PlacedSchematic;
import dev.litemini.placement.Transform;
import dev.litemini.schematic.PackedStates;
import dev.litemini.schematic.Region;
import dev.litemini.schematic.Schematic;

/** Puts a schematic into the player's own world, exactly as saved: blocks don't react to each other while it runs. */
final class PasteJob implements TickWork.Job {
	private static final int BLOCKS_PER_STEP = 512;
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

	private final ServerLevel level;
	private final Schematic schematic;
	private final Transform transform;
	private final PlacedSchematic placed;
	private final boolean clearSpace;
	private final boolean multiRegion;
	private final long totalVolume;
	private final List<UUID> addedEntities = new ArrayList<>();
	private final BlockPos.MutableBlockPos inRegion = new BlockPos.MutableBlockPos();
	private final BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();
	private int regionIndex;
	private int blockIndex;
	private int x;
	private int y;
	private int z;
	private @Nullable Region currentRegion;
	private BlockState @Nullable [] rotatedPalette;
	private boolean @Nullable [] skipPalette;
	private long visited;
	/** Read by the menu while the server thread works. */
	private volatile float progress;

	PasteJob(ServerLevel level, Schematic schematic, PlacedSchematic placed, boolean clearSpace) {
		this.level = level;
		this.schematic = schematic;
		this.transform = placed.transform();
		this.placed = placed;
		this.clearSpace = clearSpace;
		this.multiRegion = schematic.regions().size() > 1;
		long volume = 0;

		for (Region region : schematic.regions()) {
			volume += region.volume();
		}

		this.totalVolume = volume;
	}

	float progress() {
		return progress;
	}

	List<UUID> addedEntities() {
		return addedEntities;
	}

	private void prepareRegion(Region region) {
		currentRegion = region;
		List<BlockState> palette = region.palette();
		Rotation rotation = transform.rotation();
		rotatedPalette = new BlockState[palette.size()];
		skipPalette = new boolean[palette.size()];

		for (int i = 0; i < palette.size(); i++) {
			BlockState state = palette.get(i);
			rotatedPalette[i] = state.rotate(rotation);
			skipPalette[i] = state.isAir() && !clearSpace || state.is(Blocks.STRUCTURE_VOID);
		}

		x = 0;
		y = 0;
		z = 0;
	}

	@Override
	public boolean advance() {
		Region region = schematic.regions().get(regionIndex);

		if (region != currentRegion) {
			prepareRegion(region);
		}

		int sizeX = region.size().getX();
		int sizeZ = region.size().getZ();
		int minX = region.min().getX();
		int minY = region.min().getY();
		int minZ = region.min().getZ();
		int originX = transform.origin().getX();
		int originY = transform.origin().getY();
		int originZ = transform.origin().getZ();
		Rotation rotation = transform.rotation();
		PackedStates states = region.states();
		Map<BlockPos, CompoundTag> blockEntities = region.blockEntities();
		boolean hasBlockEntities = !blockEntities.isEmpty();
		int end = Math.min(blockIndex + BLOCKS_PER_STEP, region.volume());

		while (blockIndex < end) {
			int worldY = originY + minY + y;

			if (level.isOutsideBuildHeight(worldY)) {
				int leftInLayer = (sizeZ - z) * sizeX - x;
				blockIndex += leftInLayer;
				visited += leftInLayer;
				x = 0;
				z = 0;
				y++;
				continue;
			}

			int id = states.get(blockIndex);

			if (!skipPalette[id]) {
				BlockState turned = rotatedPalette[id];
				int lx = minX + x;
				int lz = minZ + z;
				setRotatedWorld(worldPos, originX, worldY, originZ, lx, lz, rotation);

				if (!multiRegion || wins(turned, worldPos)) {
					if (level.getBlockState(worldPos).hasBlockEntity()) {
						// Otherwise a chest that is already there would keep its contents, or spill them.
						level.removeBlockEntity(worldPos);
						level.setBlock(worldPos, Blocks.BARRIER.defaultBlockState(), FLAGS);
					}

					level.setBlock(worldPos, turned, FLAGS);

					if (hasBlockEntities) {
						inRegion.set(x, y, z);
						CompoundTag tag = blockEntities.get(inRegion);
						BlockEntity blockEntity = tag == null ? null : level.getBlockEntity(worldPos);

						if (blockEntity != null) {
							try (ProblemReporter.ScopedCollector problems = new ProblemReporter.ScopedCollector(blockEntity.problemPath(), Litemini.LOGGER)) {
								blockEntity.loadWithComponents(TagValueInput.create(problems, level.registryAccess(), tag));
								blockEntity.setChanged();
							}
						}
					}
				}
			}

			blockIndex++;
			visited++;

			if (++x == sizeX) {
				x = 0;

				if (++z == sizeZ) {
					z = 0;
					y++;
				}
			}
		}

		progress = (float) visited / totalVolume;

		if (blockIndex < region.volume()) {
			return false;
		}

		blockIndex = 0;
		currentRegion = null;

		if (++regionIndex < schematic.regions().size()) {
			return false;
		}

		for (Region each : schematic.regions()) {
			each.entities().forEach(tag -> placeEntity(each, tag));
		}

		return true;
	}

	private static void setRotatedWorld(BlockPos.MutableBlockPos out, int ox, int wy, int oz, int lx, int lz, Rotation rotation) {
		switch (rotation) {
			case NONE -> out.set(ox + lx, wy, oz + lz);
			case CLOCKWISE_90 -> out.set(ox - lz, wy, oz + lx);
			case CLOCKWISE_180 -> out.set(ox - lx, wy, oz - lz);
			case COUNTERCLOCKWISE_90 -> out.set(ox + lz, wy, oz - lx);
		}
	}

	/** Where regions overlap, the same one wins as in the hologram. */
	private boolean wins(BlockState turned, BlockPos pos) {
		BlockState wanted = placed.stateAt(pos);
		return turned.isAir() ? wanted.isAir() : turned == wanted;
	}

	private void placeEntity(Region region, CompoundTag saved) {
		Vec3 local = saved.read("Pos", Vec3.CODEC).orElse(null);

		if (local == null) {
			return;
		}

		Vec3 pos = transform.toWorld(local.add(Vec3.atLowerCornerOf(region.entityOrigin())));
		CompoundTag tag = saved.copy();
		ListTag position = new ListTag();
		position.add(DoubleTag.valueOf(pos.x));
		position.add(DoubleTag.valueOf(pos.y));
		position.add(DoubleTag.valueOf(pos.z));
		tag.put("Pos", position);
		tag.remove("UUID");
		saved.read("block_pos", BlockPos.CODEC).ifPresent(block -> tag.store("block_pos", BlockPos.CODEC, transform.toWorld(block.offset(region.entityOrigin()))));

		try (ProblemReporter.ScopedCollector problems = new ProblemReporter.ScopedCollector(() -> "Litemini entity", Litemini.LOGGER)) {
			EntityType.create(TagValueInput.create(problems, level.registryAccess(), tag), level, new EntitySpawnRequest(EntitySpawnReason.STRUCTURE, false))
				.ifPresent(entity -> {
					float yaw = transform.rotation() == Rotation.NONE ? entity.getYRot() : entity.rotate(transform.rotation());
					entity.snapTo(pos.x, pos.y, pos.z, yaw, entity.getXRot());
					entity.setYBodyRot(yaw);
					entity.setYHeadRot(yaw);

					if (level.tryAddFreshEntityWithPassengers(entity)) {
						addedEntities.add(entity.getUUID());
					}
				});
		}
	}
}
