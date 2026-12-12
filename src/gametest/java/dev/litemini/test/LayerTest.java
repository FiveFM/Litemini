package dev.litemini.test;

import java.nio.file.Path;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.litemini.Litemini;
import dev.litemini.gui.LiteminiScreen;
import dev.litemini.hologram.HologramProbe;
import dev.litemini.placement.Placement;
import dev.litemini.schematic.RegionBuilder;

/** Building one layer at a time. */
public class LayerTest implements FabricClientGameTest {
	private static final int LAYERS = 20;

	@Override
	public void runTest(ClientGameTestContext context) {
		RegionBuilder builder = new RegionBuilder(new Vec3i(3, LAYERS, 3));

		for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, 2, LAYERS - 1, 2)) {
			builder.set(pos.getX(), pos.getY(), pos.getZ(), Blocks.STONE.defaultBlockState());
		}

		Path file = Helper.write("Solid", builder);
		context.getInput().resizeWindow(1280, 720);
		context.runOnClient(minecraft -> minecraft.options.guiScale().set(2));

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			game.getServer().runCommand("gamemode creative @a");
			game.getServer().runCommand("tp @a 1.5 -60 0.5 0 0");
			// 20 high from y -52, so the layers are spread over three sections of 16.
			Placement solid = Helper.load(context, file, new BlockPos(0, -52, 4), Rotation.NONE);
			int whole = 2 * 9 + 4 * 3 * LAYERS;
			expectFaces(context, solid, whole, "the whole build");

			context.runOnClient(minecraft -> solid.setOneLayer(true));

			for (int layer = 1; layer <= LAYERS; layer++) {
				int to = layer;
				// Right after the change, while the new meshes are still being made, there may be less but never more.
				int during = context.computeOnClient(minecraft -> {
					solid.setLayer(to);
					Litemini.get().hologram().update(minecraft);
					return HologramProbe.faces(Litemini.get().hologram(), solid);
				});
				Helper.check(during <= 2 * 9 + 4 * 3, "Going to layer " + layer + " showed " + during + " faces for a moment");
				// All six sides of a flat slab, also the ones other layers would have covered.
				expectFaces(context, solid, 2 * 9 + 4 * 3, "layer " + layer);
				int missing = context.computeOnClient(minecraft -> Litemini.get().hologram().progress(solid).missing());
				Helper.check(missing == 9 * LAYERS, "Layer " + layer + " changed the count of missing blocks to " + missing);
			}

			context.runOnClient(minecraft -> solid.setOneLayer(false));
			expectFaces(context, solid, whole, "the whole build again");
			context.runOnClient(minecraft -> Litemini.get().placements().unload(solid));

			throughTheMenu(context);
			easyPlaceStaysInTheLayer(context, game, file);
		}
	}

	private static void expectFaces(ClientGameTestContext context, Placement placement, int wanted, String what) {
		context.waitTick();
		context.waitFor(minecraft -> !Litemini.get().hologram().busy(), 200);
		int faces = context.computeOnClient(minecraft -> HologramProbe.faces(Litemini.get().hologram(), placement));
		Helper.check(faces == wanted, "For " + what + " there are " + faces + " faces on screen instead of " + wanted);
	}

	private static void throughTheMenu(ClientGameTestContext context) {
		Placement ironworks = Helper.load(context, Helper.schematic("Ironworks.litematic"), new BlockPos(-4, -60, 8), Rotation.NONE);
		Litemini mod = Litemini.get();
		context.waitTicks(20);
		context.setScreen(() -> new LiteminiScreen(LiteminiScreen.Tab.PLACE));
		context.waitTicks(3);
		Menu.click(context, "One layer");
		Helper.check(ironworks.oneLayer() && ironworks.layer() == 1, "The menu did not start at layer 1");
		// The fourth number in the tab, after X, Y and Z.
		Menu.click(context, "+", 3);
		Menu.click(context, "+", 3);
		Helper.check(ironworks.layer() == 3, "After two times + this is layer " + ironworks.layer());
		context.waitTicks(10);
		// Away from the buttons, so no tooltip is in the way.
		context.getInput().setCursorPos(10, 10);
		context.waitTicks(2);
		context.takeScreenshot("layer-menu");
		context.runOnClient(minecraft -> minecraft.options.guiScale().set(3));
		context.waitTicks(5);
		context.takeScreenshot("layer-menu-small");
		context.runOnClient(minecraft -> minecraft.options.guiScale().set(2));
		context.waitTicks(3);

		// A number past the top goes to the top layer, but what was typed stays until the field is left.
		EditBox field = (EditBox) Menu.find(context, "Layer", 0);
		Menu.click(context, "Layer");
		context.runOnClient(minecraft -> field.setValue(""));
		context.getInput().typeChars("999");
		context.waitTicks(2);
		context.runOnClient(minecraft -> {
			Helper.check(ironworks.layer() == ironworks.layers(), "Typing 999 went to layer " + ironworks.layer());
			Helper.check(field.getValue().equals("999"), "While typing, the field changed to " + field.getValue());
			minecraft.gui.screen().setFocused(null);
		});
		context.waitTicks(2);
		context.runOnClient(minecraft -> {
			Helper.check(field.getValue().equals(Integer.toString(ironworks.layers())), "After leaving the field it says " + field.getValue());
			ironworks.setLayer(3);
		});
		Menu.click(context, "Hidden");
		Helper.check(!ironworks.visible(), "Still visible");
		Menu.click(context, "Whole build");
		Helper.check(ironworks.visible() && !ironworks.oneLayer(), "Not the whole build");
		context.setScreen(() -> null);

		// Without the menu: the first press only goes to one layer and shows it, then up and down, and no further than the ends.
		context.runOnClient(minecraft -> {
			ironworks.setVisible(false);
			mod.hologram().setEnabled(false);
		});
		context.getInput().pressKey(mod.keys().layerUp());
		context.waitTicks(2);
		Helper.check(ironworks.oneLayer() && ironworks.layer() == 3, "The key went to layer " + ironworks.layer());
		Helper.check(ironworks.visible() && mod.hologram().enabled(), "The key changed the layer of something that isn't shown");
		context.getInput().pressKey(mod.keys().layerUp());
		context.waitTicks(2);
		Helper.check(ironworks.layer() == 4, "Layer up went to " + ironworks.layer());

		for (int press = 0; press < 6; press++) {
			context.getInput().pressKey(mod.keys().layerDown());
			context.waitTicks(2);
		}

		Helper.check(ironworks.layer() == 1, "Layer down went to " + ironworks.layer());
		context.runOnClient(minecraft -> {
			minecraft.player.getInventory().setItem(0, new ItemStack(Items.STICK));
			minecraft.player.getInventory().setSelectedSlot(0);
		});
		context.waitTicks(5);
		context.takeScreenshot("layer-tool");
		context.runOnClient(minecraft -> mod.placements().unload(ironworks));
	}

	private static void easyPlaceStaysInTheLayer(ClientGameTestContext context, TestSingleplayerContext game, Path file) {
		BlockPos origin = new BlockPos(0, -60, 4);
		Placement solid = Helper.load(context, file, origin, Rotation.NONE);
		game.getServer().runCommand("gamemode survival @a");
		game.getServer().runCommand("clear @a");
		game.getServer().runCommand("give @a minecraft:stone 64");
		context.runOnClient(minecraft -> {
			Litemini.get().config().setEasyPlace(true);
			solid.setOneLayer(true);
		});
		context.waitTicks(10);

		// At the second layer, which doesn't show: nothing.
		clickAt(context, new Vec3(1.5, -58.5, 4.5));
		Helper.check(at(game, origin.offset(1, 1, 0)).isAir(), "Easy place filled a spot in a hidden layer");
		// At the first layer.
		clickAt(context, new Vec3(1.5, -59.5, 4.5));
		Helper.check(at(game, origin.offset(1, 0, 0)).is(Blocks.STONE), "Easy place did nothing in the layer that shows");
		// On top of that block by hand: part of the build, but not of this layer.
		clickAt(context, new Vec3(1.5, -59, 4.5));
		Helper.check(at(game, origin.offset(1, 1, 0)).isAir(), "A normal click put a block in a hidden layer");

		context.runOnClient(minecraft -> solid.setLayer(2));
		context.waitTicks(3);
		clickAt(context, new Vec3(1.5, -58.5, 4.5));
		Helper.check(at(game, origin.offset(1, 1, 0)).is(Blocks.STONE), "Easy place did nothing in the second layer");
		context.runOnClient(minecraft -> Litemini.get().config().setEasyPlace(false));
	}

	private static void clickAt(ClientGameTestContext context, Vec3 target) {
		context.runOnClient(minecraft -> minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, target));
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(6);
	}

	private static BlockState at(TestSingleplayerContext game, BlockPos pos) {
		return game.getServer().computeOnServer(server -> server.overworld().getBlockState(pos));
	}
}
