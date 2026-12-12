package dev.litemini.build;

import java.util.Map;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

import dev.litemini.Litemini;
import dev.litemini.schematic.RegionBuilder;

/** Copies a box of the world, one 16x16x16 section at a time. Runs on the thread that owns the level. */
final class CaptureJob implements TickWork.Job {
	enum Entities {
		NONE,
		/** Item frames, armor stands, minecarts and so on. */
		DECORATIONS,
		/** Also villagers, animals and monsters. */
		ALL
	}

	private final Level level;
	private final BoundingBox box;
	private final Entities entities;
	private final RegionBuilder target;
	private int sectionX;
	private int sectionY;
	private int sectionZ;

	CaptureJob(Level level, BoundingBox box, Entities entities) {
		this.level = level;
		this.box = box;
		this.entities = entities;
		this.target = new RegionBuilder(new Vec3i(box.getXSpan(), box.getYSpan(), box.getZSpan()));
		this.sectionX = box.minX() >> 4;
		this.sectionY = box.minY() >> 4;
		this.sectionZ = box.minZ() >> 4;
	}

	RegionBuilder result() {
		return target;
	}

	@Override
	public boolean advance() {
		LevelChunk chunk = level.getChunk(sectionX, sectionZ);
		copyBlocks(chunk);

		if (++sectionY <= box.maxY() >> 4) {
			return false;
		}

		copyBlockEntities(chunk);
		sectionY = box.minY() >> 4;

		if (++sectionX <= box.maxX() >> 4) {
			return false;
		}

		sectionX = box.minX() >> 4;

		if (++sectionZ <= box.maxZ() >> 4) {
			return false;
		}

		if (entities != Entities.NONE) {
			copyEntities();
		}

		return true;
	}

	private void copyBlocks(LevelChunk chunk) {
		int index = level.getSectionIndexFromSectionY(sectionY);

		if (index < 0 || index >= chunk.getSectionsCount() || chunk.getSection(index).hasOnlyAir()) {
			return;
		}

		LevelChunkSection section = chunk.getSection(index);
		int fromX = Math.max(box.minX(), sectionX << 4);
		int toX = Math.min(box.maxX(), (sectionX << 4) + 15);
		int fromY = Math.max(box.minY(), sectionY << 4);
		int toY = Math.min(box.maxY(), (sectionY << 4) + 15);
		int fromZ = Math.max(box.minZ(), sectionZ << 4);
		int toZ = Math.min(box.maxZ(), (sectionZ << 4) + 15);

		for (int y = fromY; y <= toY; y++) {
			for (int z = fromZ; z <= toZ; z++) {
				for (int x = fromX; x <= toX; x++) {
					BlockState state = section.getBlockState(x & 15, y & 15, z & 15);

					if (!state.isAir()) {
						target.set(x - box.minX(), y - box.minY(), z - box.minZ(), state);
					}
				}
			}
		}
	}

	private void copyBlockEntities(LevelChunk chunk) {
		for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
			if (box.isInside(entry.getKey())) {
				BlockPos local = entry.getKey().offset(-box.minX(), -box.minY(), -box.minZ());
				CompoundTag tag = entry.getValue().saveWithFullMetadata(level.registryAccess());
				tag.putInt("x", local.getX());
				tag.putInt("y", local.getY());
				tag.putInt("z", local.getZ());
				target.blockEntity(local, tag);
			}
		}
	}

	private void copyEntities() {
		for (Entity entity : level.getEntities((Entity) null, AABB.of(box), this::isPartOfBuild)) {
			CompoundTag tag = save(entity);

			if (tag != null) {
				ListTag position = new ListTag();
				position.add(DoubleTag.valueOf(entity.getX() - box.minX()));
				position.add(DoubleTag.valueOf(entity.getY() - box.minY()));
				position.add(DoubleTag.valueOf(entity.getZ() - box.minZ()));
				tag.put("Pos", position);
				tag.remove("UUID");

				if (entity instanceof HangingEntity hanging) {
					tag.store("block_pos", BlockPos.CODEC, hanging.getPos().offset(-box.minX(), -box.minY(), -box.minZ()));
				}

				target.entity(tag);
			}
		}
	}

	private boolean isPartOfBuild(Entity entity) {
		return !(entity instanceof Mob && entities != Entities.ALL
			|| entity instanceof Player
			|| entity instanceof ItemEntity
			|| entity instanceof ExperienceOrb
			|| entity instanceof Projectile
			|| entity instanceof FallingBlockEntity);
	}

	private static @Nullable CompoundTag save(Entity entity) {
		try (ProblemReporter.ScopedCollector problems = new ProblemReporter.ScopedCollector(entity.problemPath(), Litemini.LOGGER)) {
			TagValueOutput output = TagValueOutput.createWithContext(problems, entity.registryAccess());
			return entity.save(output) ? output.buildResult() : null;
		}
	}
}
