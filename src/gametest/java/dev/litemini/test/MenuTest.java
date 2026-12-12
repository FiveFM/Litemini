package dev.litemini.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Rotation;

import dev.litemini.Litemini;
import dev.litemini.gui.LiteminiScreen;

public class MenuTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		Path file = Helper.schematic("Ironworks.litematic");

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			game.getServer().runCommand("gamemode creative @a");
			game.getServer().runCommand("tp @a 0 -55 -14 0 10");
			game.getServer().runCommand("give @a minecraft:deepslate_tiles 64");
			game.getServer().runCommand("give @a minecraft:stick 1");
			context.waitTicks(5);
			context.runOnClient(minecraft -> minecraft.gui.toastManager().clear());

			context.getInput().resizeWindow(1280, 720);
			context.runOnClient(minecraft -> minecraft.options.guiScale().set(2));
			context.waitTicks(3);
			context.getInput().pressKey(Litemini.get().keys().menu());
			context.waitForScreen(LiteminiScreen.class);
			context.waitTicks(10);
			context.takeScreenshot("menu-empty");

			Helper.load(context, file, new BlockPos(4, -60, 4), Rotation.NONE);
			context.waitTicks(30);

			for (LiteminiScreen.Tab tab : LiteminiScreen.Tab.values()) {
				context.setScreen(() -> new LiteminiScreen(tab));
				context.waitTicks(5);
				context.takeScreenshot("menu-" + tab.name().toLowerCase(java.util.Locale.ROOT));
			}

			context.runOnClient(minecraft -> minecraft.options.guiScale().set(3));
			context.setScreen(() -> new LiteminiScreen(LiteminiScreen.Tab.PLACE));
			context.waitTicks(5);
			context.takeScreenshot("menu-small");
			context.setScreen(() -> null);
			context.runOnClient(minecraft -> {
				minecraft.options.guiScale().set(2);
				minecraft.player.getInventory().setItem(0, new ItemStack(Items.STICK));
				minecraft.player.getInventory().setSelectedSlot(0);
			});
			context.waitTicks(5);
			context.takeScreenshot("tool-place");
			newFilesShowUp(context, file);
		}
	}

	/** A schematic saved while the menu is open has to be in the list right away. */
	private static void newFilesShowUp(ClientGameTestContext context, Path file) {
		Path fresh = file.resolveSibling("Fresh.litematic");

		try {
			Files.deleteIfExists(fresh);
			context.runOnClient(minecraft -> Litemini.get().placements().unload(Litemini.get().placements().selected()));
			context.setScreen(() -> new LiteminiScreen(LiteminiScreen.Tab.PLACE));
			context.waitTicks(10);
			Menu.click(context, "Create");
			Files.copy(file, fresh);
			Menu.click(context, "Place");
			context.waitTicks(10);
			// The newest file is on top.
			Menu.click(context, "Load a schematic");
			context.waitTicks(40);
			String loaded = context.computeOnClient(minecraft -> {
				var placement = Litemini.get().placements().selected();
				return placement == null ? "nothing" : placement.file().getFileName().toString();
			});
			Helper.check(loaded.equals("Fresh.litematic"), "The new schematic is not in the list, the first one is " + loaded);
			Files.delete(fresh);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
