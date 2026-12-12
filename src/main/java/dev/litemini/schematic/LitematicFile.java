package dev.litemini.schematic;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.datafixers.DSL;
import com.mojang.serialization.Dynamic;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.block.state.BlockState;

import dev.litemini.SafeFile;

/** Reads and writes .litematic files, the same format Litematica uses. */
public final class LitematicFile {
	public static final String EXTENSION = ".litematic";
	private static final int VERSION = 7;
	private static final int SUB_VERSION = 1;
	/** Files this old stored entities and block entities in a different layout. */
	private static final int OLDEST_VERSION = 2;
	/** Minecraft 1.13.2. Files before the 1.13 block rename can't be converted one block at a time. */
	private static final int OLDEST_DATA_VERSION = 1631;

	private LitematicFile() {
	}

	public static Schematic read(Path file) throws IOException {
		CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
		String fallbackName = file.getFileName().toString().replaceFirst("\\.litematic$", "");
		return read(root, fallbackName);
	}

	static Schematic read(CompoundTag root, String fallbackName) throws IOException {
		int version = root.getIntOr("Version", -1);
		CompoundTag regionsTag = root.getCompoundOrEmpty("Regions");

		if (version < 0 || regionsTag.isEmpty()) {
			throw new UnreadableException(UnreadableException.Reason.NOT_A_SCHEMATIC, "Not a .litematic file");
		}

		if (version < OLDEST_VERSION) {
			throw new UnreadableException(UnreadableException.Reason.TOO_OLD, "Made with a very old Litematica, file version " + version);
		}

		int dataVersion = root.getIntOr("MinecraftDataVersion", OLDEST_DATA_VERSION);
		CompoundTag metadata = root.getCompoundOrEmpty("Metadata");
		List<Region> regions = new ArrayList<>();

		for (String name : regionsTag.keySet()) {
			regions.add(readRegion(name, regionsTag.getCompoundOrEmpty(name), dataVersion));
		}

		String name = metadata.getStringOr("Name", "");
		return Schematic.of(name.isBlank() ? fallbackName : name, metadata.getStringOr("Author", ""), regions);
	}

	private static Region readRegion(String name, CompoundTag tag, int dataVersion) throws IOException {
		BlockPos position = BlockPos.ZERO.offset(readVec(tag.getCompoundOrEmpty("Position")));
		Vec3i signedSize = readVec(tag.getCompoundOrEmpty("Size"));
		Vec3i size = new Vec3i(Math.abs(signedSize.getX()), Math.abs(signedSize.getY()), Math.abs(signedSize.getZ()));
		long volume = (long) size.getX() * size.getY() * size.getZ();

		if (volume <= 0 || volume > Integer.MAX_VALUE) {
			throw new IOException("Region '" + name + "' has an unusable size: " + size.toShortString());
		}

		// A negative size means the stored position is the far corner on that axis.
		BlockPos min = new BlockPos(
			position.getX() + Math.min(0, signedSize.getX() + 1),
			position.getY() + Math.min(0, signedSize.getY() + 1),
			position.getZ() + Math.min(0, signedSize.getZ() + 1)
		);

		List<BlockState> palette = new ArrayList<>();

		for (Tag entry : tag.getListOrEmpty("BlockStatePalette")) {
			palette.add(readState((CompoundTag) fix(References.BLOCK_STATE, entry, dataVersion)));
		}

		if (palette.isEmpty()) {
			throw new IOException("Region '" + name + "' has no block palette");
		}

		PackedStates states;

		try {
			long[] data = tag.getLongArray("BlockStates").orElseThrow(() -> new IOException("Region '" + name + "' has no blocks"));
			states = new PackedStates(PackedStates.bitsForPalette(palette.size()), (int) volume, data);
		} catch (IllegalArgumentException e) {
			throw new IOException("Region '" + name + "' is damaged: " + e.getMessage(), e);
		}

		if (states.histogram(palette.size()) == null) {
			throw new IOException("Region '" + name + "' is damaged: it uses a block that isn't in its palette");
		}

		Map<BlockPos, CompoundTag> blockEntities = new HashMap<>();

		for (Tag entry : tag.getListOrEmpty("TileEntities")) {
			if (entry instanceof CompoundTag blockEntity) {
				BlockPos pos = new BlockPos(blockEntity.getIntOr("x", 0), blockEntity.getIntOr("y", 0), blockEntity.getIntOr("z", 0));
				/* @until 4
				if (dataVersion > 4189 && blockEntity.getString("id").endsWith("sign")) {
					blockEntity = LegacySignText.convert(blockEntity);
				}
				@end */
				blockEntities.put(pos, (CompoundTag) fix(References.BLOCK_ENTITY, blockEntity, dataVersion));
			}
		}

		List<CompoundTag> entities = new ArrayList<>();

		for (Tag entry : tag.getListOrEmpty("Entities")) {
			if (entry instanceof CompoundTag entity && entity.contains("id")) {
				entities.add((CompoundTag) fix(References.ENTITY, entity, dataVersion));
			}
		}

		return new Region(name, min, size, position, List.copyOf(palette), states, Map.copyOf(blockEntities), List.copyOf(entities));
	}

	/**
	 * Minecraft 26.3 renamed these fields to "id" and "properties", but .litematic files kept the old names,
	 * so a file can say it is current and still use them.
	 */
	private static BlockState readState(CompoundTag tag) {
		return NbtUtils.readBlockState(BuiltInRegistries.BLOCK, rename(rename(tag, "Name", "id"), "Properties", "properties"));
	}

	private static CompoundTag writeState(BlockState state) {
		return rename(rename(NbtUtils.writeBlockState(state), "id", "Name"), "properties", "Properties");
	}

	private static CompoundTag rename(CompoundTag tag, String from, String to) {
		Tag value = tag.get(from);

		if (value == null || tag.contains(to)) {
			return tag;
		}

		CompoundTag renamed = tag.copy();
		renamed.remove(from);
		renamed.put(to, value);
		return renamed;
	}

	private static Tag fix(DSL.TypeReference type, Tag tag, int dataVersion) {
		int current = SharedConstants.getCurrentVersion().dataVersion().version();

		if (dataVersion >= current) {
			return tag;
		}

		int from = Math.max(dataVersion, OLDEST_DATA_VERSION);
		return DataFixers.getDataFixer().update(type, new Dynamic<>(NbtOps.INSTANCE, tag), from, current).getValue();
	}

	public static void write(Schematic schematic, Path file) throws IOException {
		SafeFile.write(file, temporary -> NbtIo.writeCompressed(write(schematic, System.currentTimeMillis()), temporary));
	}

	static CompoundTag write(Schematic schematic, long now) {
		CompoundTag metadata = new CompoundTag();
		long volume = schematic.regions().stream().mapToLong(Region::volume).sum();
		metadata.putString("Name", schematic.name());
		metadata.putString("Author", schematic.author());
		metadata.putString("Description", "");
		metadata.putInt("RegionCount", schematic.regions().size());
		metadata.putInt("TotalVolume", (int) Math.min(Integer.MAX_VALUE, volume));
		metadata.putInt("TotalBlocks", schematic.blockCount());
		metadata.put("EnclosingSize", writeVec(schematic.size()));
		metadata.putLong("TimeCreated", now);
		metadata.putLong("TimeModified", now);

		CompoundTag regions = new CompoundTag();

		for (Region region : schematic.regions()) {
			regions.put(region.name(), writeRegion(region));
		}

		CompoundTag root = new CompoundTag();
		root.putInt("MinecraftDataVersion", SharedConstants.getCurrentVersion().dataVersion().version());
		root.putInt("Version", VERSION);
		root.putInt("SubVersion", SUB_VERSION);
		root.put("Metadata", metadata);
		root.put("Regions", regions);
		return root;
	}

	private static CompoundTag writeRegion(Region region) {
		ListTag palette = new ListTag();
		region.palette().forEach(state -> palette.add(writeState(state)));

		ListTag blockEntities = new ListTag();
		region.blockEntities().forEach((pos, source) -> {
			CompoundTag tag = source.copy();
			tag.putInt("x", pos.getX());
			tag.putInt("y", pos.getY());
			tag.putInt("z", pos.getZ());
			blockEntities.add(tag);
		});

		ListTag entities = new ListTag();
		entities.addAll(region.entities());

		CompoundTag tag = new CompoundTag();
		tag.put("Position", writeVec(region.min()));
		tag.put("Size", writeVec(region.size()));
		tag.put("BlockStatePalette", palette);
		tag.put("BlockStates", new LongArrayTag(region.states().data()));
		tag.put("TileEntities", blockEntities);
		tag.put("Entities", entities);
		tag.put("PendingBlockTicks", new ListTag());
		tag.put("PendingFluidTicks", new ListTag());
		return tag;
	}

	private static Vec3i readVec(CompoundTag tag) {
		return new Vec3i(tag.getIntOr("x", 0), tag.getIntOr("y", 0), tag.getIntOr("z", 0));
	}

	private static CompoundTag writeVec(Vec3i vec) {
		CompoundTag tag = new CompoundTag();
		tag.putInt("x", vec.getX());
		tag.putInt("y", vec.getY());
		tag.putInt("z", vec.getZ());
		return tag;
	}
}
