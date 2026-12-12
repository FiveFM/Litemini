package dev.litemini.test;

import java.nio.file.Path;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import dev.litemini.placement.Placement;

public class HologramTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		Path file = Helper.schematic("Ironworks.litematic");

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			Placement placement = Helper.load(context, file, new BlockPos(4, -60, 4), Rotation.NONE);
			context.waitTicks(40);
			context.takeScreenshot("hologram");

			// Build some of it right, some with the wrong block and some turned the wrong way.
			game.getServer().runCommand("gamemode creative @a");
			game.getServer().runCommand("tp @a 11 -54 -5 0 15");
			game.getServer().runOnServer(server -> {
				int count = 0;

				for (BlockPos pos : BlockPos.betweenClosed(4, -60, 4, 18, -50, 8)) {
					BlockState wanted = placement.placed().stateAt(pos);

					if (!wanted.isAir()) {
						BlockState turned = wanted.rotate(Rotation.CLOCKWISE_90);
						BlockState placed = turned != wanted ? turned : count % 5 == 0 ? Blocks.GOLD_BLOCK.defaultBlockState() : count % 5 == 1 ? wanted : null;

						if (placed != null) {
							server.overworld().setBlock(pos, placed, Block.UPDATE_CLIENTS);
						}

						count++;
					}
				}
			});
			context.waitTicks(20);
			context.takeScreenshot("hologram-marks");
		}
	}
}
