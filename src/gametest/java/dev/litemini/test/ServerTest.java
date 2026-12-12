package dev.litemini.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import dev.litemini.Litemini;
import dev.litemini.build.WorldEditor;
import dev.litemini.placement.Placement;
import dev.litemini.schematic.LitematicFile;
import dev.litemini.schematic.Region;
import dev.litemini.schematic.Schematic;

/** On a server that doesn't have the mod: saving a build, finding the schematic back after reconnecting, and no pasting. */
public class ServerTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		Path file = Helper.schematic("Ironworks.litematic");
		Path copy = file.resolveSibling("From server" + LitematicFile.EXTENSION);

		try (TestDedicatedServerContext server = Helper.startServer(context)) {
			try (TestDedicatedServerConnection connection = server.connect()) {
				connection.waitForChunksRender();
				server.runCommand("tp @a 0.5 -60 0.5 0 20");
				server.runCommand("fill 2 -60 3 6 -58 7 minecraft:oak_planks hollow");
				server.runCommand("setblock 4 -60 5 minecraft:chest[facing=east]");
				server.runCommand("setblock 4 -59 5 minecraft:oak_sign[rotation=4]{front_text:{messages:['Hello','','','']}}");
				context.waitTicks(20);
				CompletableFuture<Void> saved = context.computeOnClient(
					minecraft -> Litemini.get().editor().save(minecraft, new BoundingBox(2, -60, 3, 6, -58, 7), false, "From server", copy)
				);
				Helper.await(context, saved);
				check(read(copy));
				Helper.check(!context.computeOnClient(WorldEditor::canPaste), "Pasting is offered on a server");

				Placement placement = Helper.load(context, file, new BlockPos(10, -60, 10), Rotation.CLOCKWISE_180);
				context.waitTicks(40);
				Helper.check(context.computeOnClient(minecraft -> Litemini.get().hologram().progress(placement).missing()) > 2000, "No hologram on a server");
			}

			// The mod notices on the next tick that the world is gone.
			context.waitFor(minecraft -> Litemini.get().placements().all().isEmpty(), 20);

			try (TestDedicatedServerConnection connection = server.connect()) {
				context.waitFor(minecraft -> Litemini.get().placements().selected() != null, 200);
				Placement back = Litemini.get().placements().selected();
				Helper.check(back.origin().equals(new BlockPos(10, -60, 10)) && back.transform().rotation() == Rotation.CLOCKWISE_180, "Came back as " + back.transform());
			}
		}
	}

	private static void check(Schematic schematic) {
		Region region = schematic.regions().getFirst();
		Helper.check(schematic.blockCount() == 5 * 5 * 3 - 9 + 1, "Saved " + schematic.blockCount() + " blocks");
		Helper.check(region.get(2, 0, 2).is(Blocks.CHEST) && region.get(2, 0, 2).getValue(ChestBlock.FACING).getName().equals("east"), "The chest is " + region.get(2, 0, 2));
		Helper.check(region.blockEntities().get(new BlockPos(2, 1, 2)).toString().contains("Hello"), "The sign lost its text: " + region.blockEntities());
	}

	private static Schematic read(Path file) {
		try {
			return LitematicFile.read(file);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
