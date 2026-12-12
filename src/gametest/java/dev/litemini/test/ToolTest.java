package dev.litemini.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;

import net.minecraft.core.BlockPos;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import dev.litemini.Litemini;
import dev.litemini.gui.LiteminiScreen;
import dev.litemini.placement.Placement;
import dev.litemini.schematic.LitematicFile;

/** Uses the mod only through mouse and keyboard, like a player. */
public class ToolTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		Path file = Helper.schematic("Ironworks.litematic");
		TestInput input = context.getInput();
		input.resizeWindow(1280, 720);
		context.runOnClient(minecraft -> minecraft.options.guiScale().set(2));
		TestWorldSave save;

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			save = game.getWorldSave();
			game.getConnection().waitForChunksRender();
			game.getServer().runCommand("gamemode creative @a");
			game.getServer().runCommand("tp @a 0.5 -60 0.5 0 45");
			context.runOnClient(minecraft -> minecraft.player.getInventory().setItem(0, new ItemStack(Items.BLAZE_ROD)));
			context.waitTicks(5);

			// Pick another tool through the settings.
			input.pressKey(Litemini.get().keys().menu());
			context.waitForScreen(LiteminiScreen.class);
			Menu.click(context, "Settings");
			Menu.click(context, "Use held item");
			Helper.check(Litemini.get().config().tool() == Items.BLAZE_ROD, "The tool is still " + Litemini.get().config().tool());

			// Load by clicking the file.
			Menu.click(context, "Place");
			context.waitTicks(10);
			type(context, "Search schematics", "ironw");
			context.takeScreenshot("load");
			Menu.clickAt(context, 500, 62);
			context.waitFor(minecraft -> Litemini.get().placements().selected() != null, 100);
			Placement placement = Litemini.get().placements().selected();
			int nearest = placement.placed().bounds().minZ();
			Helper.check(nearest == 3, "Loaded at distance " + nearest + " in front of the player instead of 3");
			input.pressKey(Litemini.get().keys().menu());
			context.waitForScreen(null);

			// Right-click moves, R rotates, Alt+scroll nudges.
			input.lookAt(0, 15.1f);
			input.pressKey(options -> options.keyUse);
			context.waitTicks(2);
			Helper.check(placement.origin().equals(new BlockPos(0, -60, 6)), "Right-click moved it to " + placement.origin());
			input.pressKey(Litemini.get().keys().rotate());
			context.waitTicks(2);
			Helper.check(placement.transform().rotation() == Rotation.CLOCKWISE_90, "R did not rotate");
			BlockPos before = placement.origin();
			input.lookAt(0, 0);
			input.holdAlt();
			input.scroll(1);
			input.releaseAlt();
			context.waitTicks(2);
			Helper.check(placement.origin().equals(before.south()), "Nudging went from " + before + " to " + placement.origin());

			// The tool must not break blocks.
			input.lookAt(0, 39);
			input.holdMouseFor(1, 10);
			game.getServer().runOnServer(server -> Helper.check(server.overworld().getBlockState(new BlockPos(0, -61, 2)).is(Blocks.GRASS_BLOCK), "The tool broke a block"));

			// Locked means locked, for the menu, the tool and the keyboard.
			input.pressKey(Litemini.get().keys().menu());
			context.waitForScreen(LiteminiScreen.class);
			Menu.click(context, "Lock position");
			context.takeScreenshot("locked");
			BlockPos locked = placement.origin();
			Menu.click(context, "Bring here");
			Menu.click(context, "Rotate left");
			Menu.click(context, "+");
			input.pressKey(Litemini.get().keys().menu());
			context.waitForScreen(null);
			input.pressKey(options -> options.keyUse);
			input.pressKey(Litemini.get().keys().rotate());
			context.waitTicks(2);
			Helper.check(placement.origin().equals(locked) && placement.transform().rotation() == Rotation.CLOCKWISE_90, "A locked schematic moved");
			context.takeScreenshot("locked-hud");

			createThroughMenu(context, game);
		}

		// Coming back to the world brings the schematic back where it was, still locked.
		try (TestSingleplayerContext game = save.open()) {
			context.waitFor(minecraft -> Litemini.get().placements().selected() != null, 200);
			Placement back = Litemini.get().placements().selected();
			Helper.check(back.file().equals(file) && back.locked() && back.transform().rotation() == Rotation.CLOCKWISE_90, "Came back as " + back.transform());
		}

		context.runOnClient(minecraft -> Litemini.get().config().setTool(Items.STICK));
	}

	private static void createThroughMenu(ClientGameTestContext context, TestSingleplayerContext game) {
		TestInput input = context.getInput();
		Path file = Litemini.get().placements().schematicFolder().resolve("My hut" + LitematicFile.EXTENSION);
		game.getServer().runCommand("fill 2 -60 2 4 -58 4 minecraft:oak_planks");
		game.getServer().runCommand("tp @a 0.5 -60 -3.5 0 10");
		context.waitTicks(5);
		input.holdControl();
		input.scroll(1);
		input.releaseControl();
		input.lookAt(new BlockPos(2, -60, 2));
		input.pressKey(options -> options.keyAttack);
		input.pressKey(options -> options.keyUse);
		context.waitTicks(3);
		input.pressKey(Litemini.get().keys().menu());
		context.waitForScreen(LiteminiScreen.class);
		Menu.click(context, "Create");
		// Corner B is still at the same block: scroll its three numbers two up each.
		for (String axis : new String[] {"X", "Y", "Z"}) {
			AbstractWidget field = Menu.find(context, axis, 1);
			input.setCursorPos((field.getX() + 5) * 2, (field.getY() + 5) * 2);
			input.scroll(1);
			input.scroll(1);
			context.waitTick();
		}

		type(context, "Name", "My hut");
		context.waitTicks(3);
		context.takeScreenshot("create");
		Menu.click(context, "Save schematic");
		context.waitFor(minecraft -> Files.exists(file), 100);
		context.waitTicks(5);
		context.takeScreenshot("created");

		try {
			int blocks = LitematicFile.read(file).blockCount();
			Helper.check(blocks == 27, "The hut has " + blocks + " blocks instead of 27");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}

		context.setScreen(() -> null);
	}

	private static void type(ClientGameTestContext context, String field, String text) {
		AbstractWidget widget = Menu.find(context, field, 0);
		Menu.clickAt(context, widget.getX() + 20, widget.getY() + 5);
		context.getInput().typeChars(text);
		context.waitTicks(2);
		Helper.check(((EditBox) widget).getValue().equals(text), "Typed into " + field + " but got " + ((EditBox) widget).getValue());
	}
}
