package dev.litemini.test;

import java.nio.file.Path;
import java.util.List;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.litemini.Litemini;
import dev.litemini.gui.LiteminiScreen;
import dev.litemini.hologram.HologramProbe;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Placements;
import dev.litemini.schematic.RegionBuilder;

/** Several schematics in one world, two of them twice. */
public class SeveralTest implements FabricClientGameTest {
	private static final List<String> NAMES = List.of("Ironworks", "Pillar", "Pillar (2)", "Ironworks (2)");

	@Override
	public void runTest(ClientGameTestContext context) {
		Path big = Helper.schematic("Ironworks.litematic");
		RegionBuilder builder = new RegionBuilder(new Vec3i(2, 3, 2));

		for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, 1, 2, 1)) {
			builder.set(pos.getX(), pos.getY(), pos.getZ(), Blocks.STONE.defaultBlockState());
		}

		Path small = Helper.write("Pillar", builder);
		context.getInput().resizeWindow(1280, 720);
		context.runOnClient(minecraft -> minecraft.options.guiScale().set(2));
		TestWorldSave save;

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			save = game.getWorldSave();
			game.getConnection().waitForChunksRender();
			game.getServer().runCommand("gamemode creative @a");
			game.getServer().runCommand("tp @a 0 -52 -14 0 10");
			Helper.load(context, big, new BlockPos(4, -60, 4), Rotation.NONE);
			Helper.load(context, small, new BlockPos(-4, -60, 4), Rotation.NONE);
			Helper.load(context, small, new BlockPos(-8, -60, 4), Rotation.CLOCKWISE_90);
			Helper.load(context, big, new BlockPos(-30, -60, 8), Rotation.NONE);
			context.waitTicks(40);
			Helper.check(names(context).equals(NAMES), "They are called " + names(context));
			switchInTheMenu(context);
			pasteOnlyOne(context, game);
			selectedWinsWhereTheyOverlap(context, game);

			context.runOnClient(minecraft -> {
				Placement second = placements().all().get(2);
				second.setOneLayer(true);
				second.setLayer(2);
				second.setLocked(true);
				placements().all().get(3).setVisible(false);
				placements().select(second);
			});
		}

		// Nothing of the holograms is kept on the title screen.
		context.waitFor(minecraft -> HologramProbe.kept(Litemini.get().hologram()) == 0, 20);

		// The big files take longer to read than the small ones, but that may not change the order.
		for (int round = 0; round < 3; round++) {
			try (TestSingleplayerContext game = save.open()) {
				context.waitFor(minecraft -> placements().all().size() == NAMES.size(), 200);
				Helper.check(names(context).equals(NAMES), "They came back as " + names(context));
				context.runOnClient(minecraft -> {
					Placement second = placements().all().get(2);
					Helper.check(placements().selected() == second, "Another one is selected: " + placements().selected().name());
					Helper.check(second.oneLayer() && second.layer() == 2 && second.locked(), "It lost its layer or lock");
					Helper.check(second.origin().equals(new BlockPos(-8, -60, 4)), "It moved to " + second.origin());
					Helper.check(!placements().all().get(3).visible(), "A hidden one came back visible");
					Helper.check(!Litemini.get().editor().canUndo(minecraft), "The paste from the last visit can still be undone");
				});
			}
		}
	}

	private static void switchInTheMenu(ClientGameTestContext context) {
		context.setScreen(() -> new LiteminiScreen(LiteminiScreen.Tab.PLACE));
		context.waitTicks(3);
		Menu.click(context, ">");
		Helper.check(selected(context).equals("Ironworks"), "Going past the last one ends at " + selected(context));
		Menu.click(context, ">");
		Helper.check(selected(context).equals("Pillar"), "The next one is " + selected(context));
		Menu.click(context, "<");
		Menu.click(context, "<");
		Helper.check(selected(context).equals("Ironworks (2)"), "The previous one is " + selected(context));
		// Away from the buttons, so no tooltip is in the way.
		context.getInput().setCursorPos(10, 10);
		context.waitTicks(2);
		context.takeScreenshot("several");
		Menu.click(context, "Ironworks (2)");
		context.waitTicks(2);
		context.takeScreenshot("several-list");
		Menu.click(context, "Loaded schematics");
		Helper.check(selected(context).equals("Ironworks"), "The first in the list is " + selected(context));
		Menu.click(context, ">");
	}

	/** With the first pillar selected: that one is pasted, its twin and the others are not. */
	private static void pasteOnlyOne(ClientGameTestContext context, TestSingleplayerContext game) {
		Menu.click(context, "Paste...");
		Menu.click(context, "Paste");
		context.waitTicks(20);
		context.takeScreenshot("several-pasted");
		context.setScreen(() -> null);
		List<Integer> missing = context.computeOnClient(minecraft -> placements().all().stream().map(each -> Litemini.get().hologram().progress(each).missing()).toList());
		Helper.check(missing.get(1) == 0 && missing.get(2) == 12 && missing.get(0) > 2000 && missing.get(3) > 2000, "Missing after pasting one: " + missing);
		Helper.check(game.getServer().computeOnServer(server -> server.overworld().getBlockState(new BlockPos(-4, -60, 4)).is(Blocks.STONE)), "Nothing was pasted");
	}

	/** A glass pillar exactly over the second stone one: with glass selected, easy place has to place glass. */
	private static void selectedWinsWhereTheyOverlap(ClientGameTestContext context, TestSingleplayerContext game) {
		RegionBuilder builder = new RegionBuilder(new Vec3i(2, 3, 2));

		for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, 1, 2, 1)) {
			builder.set(pos.getX(), pos.getY(), pos.getZ(), Blocks.GLASS.defaultBlockState());
		}

		Placement glass = Helper.load(context, Helper.write("Glass", builder), new BlockPos(-8, -60, 4), Rotation.CLOCKWISE_90);
		BlockPos corner = context.computeOnClient(minecraft -> {
			var box = glass.placed().bounds();
			return new BlockPos(box.minX(), box.minY(), box.minZ());
		});
		game.getServer().runCommand("tp @a " + (corner.getX() + 0.5) + " -60 " + (corner.getZ() - 2.5) + " 0 0");
		context.runOnClient(minecraft -> Litemini.get().config().setEasyPlace(true));
		context.waitTicks(20);
		context.runOnClient(minecraft -> minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(corner)));
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(6);
		BlockState placed = game.getServer().computeOnServer(server -> server.overworld().getBlockState(corner));
		context.runOnClient(minecraft -> {
			Litemini.get().config().setEasyPlace(false);
			placements().unload(glass);
		});
		game.getServer().runCommand("setblock " + corner.getX() + " " + corner.getY() + " " + corner.getZ() + " air");
		Helper.check(placed.is(Blocks.GLASS), "With the glass pillar selected, easy place put " + placed);
	}

	private static Placements placements() {
		return Litemini.get().placements();
	}

	private static List<String> names(ClientGameTestContext context) {
		return context.computeOnClient(minecraft -> placements().all().stream().map(Placement::name).toList());
	}

	private static String selected(ClientGameTestContext context) {
		return context.computeOnClient(minecraft -> placements().selected().name());
	}
}
