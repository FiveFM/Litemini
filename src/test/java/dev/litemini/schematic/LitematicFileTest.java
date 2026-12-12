package dev.litemini.schematic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletionException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;

import dev.litemini.MinecraftTest;

class LitematicFileTest extends MinecraftTest {
	@TempDir
	Path folder;

	@Test
	void savedSchematicLoadsBackTheSame() throws IOException {
		RegionBuilder builder = new RegionBuilder(new Vec3i(3, 4, 5));
		var stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST);
		builder.set(0, 0, 0, Blocks.STONE.defaultBlockState());
		builder.set(2, 3, 4, stairs);
		builder.set(1, 2, 3, Blocks.CHEST.defaultBlockState());
		CompoundTag chest = new CompoundTag();
		chest.putString("id", "minecraft:chest");
		chest.putString("marker", "kept");
		builder.blockEntity(new BlockPos(1, 2, 3), chest);

		Path file = folder.resolve("nested/house.litematic");
		LitematicFile.write(Schematic.of("House", "Niels", List.of(builder.build("House"))), file);
		Schematic loaded = LitematicFile.read(file);
		Region region = loaded.regions().getFirst();

		assertEquals("House", loaded.name());
		assertEquals("Niels", loaded.author());
		assertEquals(new Vec3i(3, 4, 5), loaded.size());
		assertEquals(3, loaded.blockCount());
		assertEquals(Blocks.STONE.defaultBlockState(), region.get(0, 0, 0));
		assertEquals(stairs, region.get(2, 3, 4));
		assertEquals("kept", region.blockEntities().get(new BlockPos(1, 2, 3)).getStringOr("marker", ""));

		try (var files = Files.list(file.getParent())) {
			assertEquals(1, files.count(), "no temporary files left behind");
		}
	}

	@Test
	void growingPaletteKeepsEarlierBlocks() {
		RegionBuilder builder = new RegionBuilder(new Vec3i(16, 1, 16));
		List<net.minecraft.world.level.block.state.BlockState> states = Blocks.OAK_STAIRS.getStateDefinition().getPossibleStates();

		for (int i = 0; i < 70; i++) {
			builder.set(i % 16, 0, i / 16, states.get(i));
		}

		Region region = builder.build("stairs");

		for (int i = 0; i < 70; i++) {
			assertEquals(states.get(i), region.get(i % 16, 0, i / 16));
		}

		assertEquals(Blocks.AIR.defaultBlockState(), region.get(15, 0, 15));
	}

	@Test
	void negativeSizeStartsAtTheFarCorner() throws IOException {
		CompoundTag root = LitematicFile.write(Schematic.of("x", "", List.of(new RegionBuilder(new Vec3i(4, 5, 6)).build("r"))), 0L);
		CompoundTag region = root.getCompoundOrEmpty("Regions").getCompoundOrEmpty("r");
		region.getCompoundOrEmpty("Size").putInt("x", -4);
		region.getCompoundOrEmpty("Position").putInt("x", 10);

		Region loaded = LitematicFile.read(root, "x").regions().getFirst();
		assertEquals(new BlockPos(7, 0, 0), loaded.min());
		assertEquals(new BlockPos(10, 0, 0), loaded.entityOrigin());
		assertEquals(new Vec3i(4, 5, 6), loaded.size());
	}

	@Test
	void writesTheFieldNamesLitematicaReads() {
		RegionBuilder builder = new RegionBuilder(new Vec3i(1, 1, 1));
		builder.set(0, 0, 0, Blocks.OAK_STAIRS.defaultBlockState());
		CompoundTag region = LitematicFile.write(Schematic.of("x", "", List.of(builder.build("r"))), 0L).getCompoundOrEmpty("Regions").getCompoundOrEmpty("r");
		CompoundTag stairs = (CompoundTag) region.getListOrEmpty("BlockStatePalette").get(1);

		assertEquals("minecraft:oak_stairs", stairs.getStringOr("Name", ""));
		assertEquals("north", stairs.getCompoundOrEmpty("Properties").getStringOr("facing", ""));
	}

	@Test
	void damagedFilesFailWithAReason() {
		CompoundTag root = LitematicFile.write(Schematic.of("x", "", List.of(new RegionBuilder(new Vec3i(40, 5, 6)).build("r"))), 0L);
		root.getCompoundOrEmpty("Regions").getCompoundOrEmpty("r").putLongArray("BlockStates", new long[1]);

		assertThrows(IOException.class, () -> LitematicFile.read(root, "x"));
		assertThrows(IOException.class, () -> LitematicFile.read(new CompoundTag(), "x"));
	}

	@Test
	void readsARealFile() throws Exception {
		Schematic schematic = LitematicFile.read(Path.of(getClass().getResource("/Ironworks.litematic").toURI()));

		assertEquals("Ironworks", schematic.name());
		assertEquals(new Vec3i(15, 37, 14), schematic.size());
		// The file's own metadata says 2247 blocks.
		assertEquals(2247, schematic.blockCount());
		assertFalse(schematic.regions().getFirst().blockEntities().isEmpty());

		Region before = schematic.regions().getFirst();
		Region after = LitematicFile.read(LitematicFile.write(schematic, 0L), "").regions().getFirst();
		/* @until 4
		for (Region region : List.of(before, after)) {
			var messages = region.blockEntities().values().stream()
				.filter(tag -> tag.getString("id").equals("minecraft:sign"))
				.flatMap(sign -> java.util.stream.Stream.of("front_text", "back_text").map(sign::getCompound))
				.map(text -> text.getList("messages", 8))
				.filter(lines -> lines.getString(1).contains("Ironworks")).findFirst().orElseThrow();
			assertEquals("\"\"", messages.getString(0));
			assertEquals("\"click for rates\"", messages.getString(2));
			var title = com.google.gson.JsonParser.parseString(messages.getString(1)).getAsJsonObject();
			assertTrue(title.get("bold").getAsBoolean());
		}
		@end */
		assertEquals(before.palette(), after.palette());
		assertArrayEquals(before.states().data(), after.states().data());
		assertEquals(before.blockEntities().keySet(), after.blockEntities().keySet());
		assertEquals(before.entities(), after.entities());
	}

	@Test
	void saysWhatIsWrongWithAFile() throws IOException {
		CompoundTag old = LitematicFile.write(Schematic.of("x", "", List.of(new RegionBuilder(new Vec3i(1, 1, 1)).build("r"))), 0L);
		old.putInt("Version", 1);
		assertEquals(UnreadableException.Reason.TOO_OLD, assertThrows(UnreadableException.class, () -> LitematicFile.read(old, "x")).reason());
		assertEquals(UnreadableException.Reason.NOT_A_SCHEMATIC, assertThrows(UnreadableException.class, () -> LitematicFile.read(new CompoundTag(), "x")).reason());

		assertEquals("litemini.load.failed.missing", key(assertThrows(IOException.class, () -> LitematicFile.read(folder.resolve("gone.litematic")))));
		Files.writeString(folder.resolve("text.litematic"), "hello");
		assertEquals("litemini.load.failed", key(assertThrows(IOException.class, () -> LitematicFile.read(folder.resolve("text.litematic")))));
		assertEquals("litemini.load.failed.too_old", key(new CompletionException(new UnreadableException(UnreadableException.Reason.TOO_OLD, ""))));
	}

	private static String key(Throwable error) {
		return ((TranslatableContents) UnreadableException.message("x", error).getContents()).getKey();
	}
}
