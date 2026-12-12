package dev.litemini.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import dev.litemini.Litemini;
import dev.litemini.placement.Placement;
import dev.litemini.schematic.LitematicFile;
import dev.litemini.schematic.Schematic;

/** Pastes, undoes and saves a real build in a real world. */
public class BuildTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		Path file = Helper.schematic("Ironworks.litematic");

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			game.getServer().runCommand("gamemode creative @a");
			game.getServer().runCommand("tp @a 11 -54 -12 0 5");

			// Something in the way, to see whether undo brings it back with its contents.
			BlockPos chest = new BlockPos(8, -60, 8);
			game.getServer().runOnServer(server -> {
				server.overworld().setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
				((Container) server.overworld().getBlockEntity(chest)).setItem(3, new ItemStack(Items.DIAMOND, 7));
			});

			for (Rotation rotation : Rotation.values()) {
				Placement placement = Helper.load(context, file, new BlockPos(4, -60, 4), rotation);
				Helper.await(context, context.computeOnClient(minecraft -> Litemini.get().editor().paste(minecraft, placement, true)));
				int wrong = game.getServer().computeOnServer(server -> countDifferences(server.overworld(), placement));
				Helper.check(wrong == 0, rotation + ": " + wrong + " blocks differ after pasting");

				int villagers = game.getServer().computeOnServer(server -> countVillagers(server.overworld(), placement));
				Helper.check(villagers == 3, rotation + ": " + villagers + " villagers after pasting instead of 3");

				context.waitTicks(20);
				int seenWrong = context.computeOnClient(minecraft -> {
					var progress = Litemini.get().hologram().progress(placement);
					return progress.missing() + progress.wrong();
				});
				Helper.check(seenWrong == 0, rotation + ": the hologram still sees " + seenWrong + " blocks to do");

				if (rotation == Rotation.NONE) {
					context.takeScreenshot("pasted");
					saveAndCompare(context, placement);
				}

				Helper.await(context, context.computeOnClient(minecraft -> Litemini.get().editor().undo(minecraft)));
				Helper.check(game.getServer().computeOnServer(server -> countVillagers(server.overworld(), placement)) == 0, "Undo left villagers");
				game.getServer().runOnServer(server -> checkUndone(server.overworld(), placement, chest));
				context.runOnClient(minecraft -> Litemini.get().placements().unload(placement));
			}
		}
	}

	private static int countDifferences(ServerLevel level, Placement placement) {
		int wrong = 0;
		BoundingBox box = placement.placed().bounds();

		for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
			BlockState wanted = placement.placed().stateAt(pos);
			BlockState actual = level.getBlockState(pos);

			if (wanted != actual && !(wanted.isAir() && actual.isAir())) {
				System.out.println("LITEMINI differs at " + pos + ": " + wanted + " / " + actual);
				wrong++;
			}
		}

		return wrong;
	}

	private static int countVillagers(ServerLevel level, Placement placement) {
		return level.getEntities(EntityTypes.VILLAGER, AABB.of(placement.placed().bounds()), villager -> true).size();
	}

	private static void checkUndone(ServerLevel level, Placement placement, BlockPos chest) {
		BoundingBox box = placement.placed().bounds();

		for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
			BlockState actual = level.getBlockState(pos);
			Helper.check(pos.equals(chest) ? actual.is(Blocks.CHEST) : actual.isAir(), "Undo left " + actual + " at " + pos);
		}

		ItemStack inside = ((Container) level.getBlockEntity(chest)).getItem(3);
		Helper.check(inside.is(Items.DIAMOND) && inside.getCount() == 7, "Undo lost what was in the chest: " + inside);
	}

	private static void saveAndCompare(ClientGameTestContext context, Placement placement) {
		Path saved = Litemini.get().placements().schematicFolder().resolve("saved" + LitematicFile.EXTENSION);
		BoundingBox box = placement.placed().bounds();
		Helper.await(context, context.computeOnClient(minecraft -> Litemini.get().editor().save(minecraft, box, true, "Saved", saved)));
		Schematic copy = Helper.await(context, CompletableFuture.supplyAsync(() -> {
			try {
				return LitematicFile.read(saved);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}));
		Schematic original = placement.schematic();
		Helper.check(copy.blockCount() == original.blockCount(), "Saved " + copy.blockCount() + " blocks instead of " + original.blockCount());
		// The same block can have a block entity in one game release and none in another.
		int tiles = 0;
		for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
			if (placement.placed().stateAt(pos).hasBlockEntity()) {
				tiles++;
			}
		}
		Helper.check(copy.regions().getFirst().blockEntities().size() == tiles, "Saved " + copy.regions().getFirst().blockEntities().size() + " block entities instead of " + tiles);
		int entities = original.regions().stream().mapToInt(region -> region.entities().size()).sum();
		Helper.check(copy.regions().getFirst().entities().size() == entities, "Saved " + copy.regions().getFirst().entities().size() + " entities instead of " + entities);
	}
}
