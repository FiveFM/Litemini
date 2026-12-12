package dev.litemini.test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.litemini.Litemini;
import dev.litemini.material.BlockCost;
import dev.litemini.placement.Placement;
import dev.litemini.placement.StateMatch;
import dev.litemini.schematic.RegionBuilder;

/** Builds a row of awkward blocks by right-clicking their ghosts, the way a player would. */
public class EasyPlaceTest implements FabricClientGameTest {
	private static final int SPACING = 3;

	/** @param extra a second block, above or next to the first, that has to appear with it */
	private record Case(String state, int clicks, String extra, Vec3i extraOffset) {
		Case(String state, int clicks) {
			this(state, clicks, null, Vec3i.ZERO);
		}
	}

	/** The player stands to the north of the row, looking south. */
	private static final List<Case> CASES = List.of(
		new Case("stone", 1),
		new Case("oak_stairs[facing=west,half=top]", 1),
		new Case("oak_slab[type=top]", 1),
		new Case("oak_slab[type=double]", 2),
		new Case("oak_log[axis=x]", 1),
		new Case("oak_door[facing=east,hinge=right,half=lower]", 1, "oak_door[facing=east,hinge=right,half=upper]", new Vec3i(0, 1, 0)),
		new Case("wall_torch[facing=north]", 1),
		new Case("red_bed[facing=east,part=foot]", 1, "red_bed[facing=east,part=head]", new Vec3i(1, 0, 0)),
		new Case("chest[facing=west]", 1),
		new Case("repeater[facing=west,delay=3]", 1),
		new Case("observer[facing=up]", 1),
		new Case("candle[candles=3]", 3),
		new Case("hopper[facing=east]", 1),
		new Case("oak_trapdoor[facing=west,half=top,open=true]", 1),
		new Case("furnace[facing=south]", 1),
		new Case("potted_poppy", 2),
		new Case("white_carpet", 1),
		new Case("redstone_wire", 1),
		new Case("rail[shape=east_west]", 1),
		new Case("lever[face=wall,facing=north]", 1)
	);

	@Override
	public void runTest(ClientGameTestContext context) {
		Path file = writeSchematic();
		context.getInput().resizeWindow(1280, 720);

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			List<String> problems = run(context, game.getServer(), file, true);
			problems.addAll(nothingExtra(context, game.getServer()));
			Helper.check(problems.isEmpty(), "In an own world: " + problems);
		}

		try (TestDedicatedServerContext server = Helper.startServer(context); TestDedicatedServerConnection connection = server.connect()) {
			connection.waitForChunksRender();
			List<String> problems = run(context, server, file, false);
			problems.addAll(nothingExtra(context, server));
			Helper.check(problems.isEmpty(), "On a server: " + problems);
		}
	}

	private static List<String> run(ClientGameTestContext context, TestServerContext server, Path file, boolean inOwnWorld) {
		BlockPos origin = new BlockPos(0, -60, 8);
		server.runCommand("gamemode survival @a");
		server.runCommand("fill 0 -60 9 " + CASES.size() * SPACING + " -59 9 minecraft:smooth_stone");

		for (Case each : CASES) {
			for (BlockCost cost : BlockCost.of(parse(each.state))) {
				server.runCommand("give @a " + BuiltInRegistries.ITEM.getKey(cost.item()) + " " + cost.count());
			}
		}

		Placement placement = Helper.load(context, file, origin, Rotation.NONE);
		context.runOnClient(minecraft -> Litemini.get().config().setEasyPlace(true));
		server.runCommand("tp @a 14 -59 3 0 15");
		context.waitTicks(30);
		context.takeScreenshot(inOwnWorld ? "easy-place-before" : "easy-place-server-before");
		List<String> problems = new ArrayList<>();

		for (int i = 0; i < CASES.size(); i++) {
			Case each = CASES.get(i);
			BlockPos pos = origin.offset(i * SPACING, 0, 0);
			BlockState wanted = placement.placed().stateAt(pos);
			BlockState actual = click(context, server, each, pos, new Vec3(0, 0, -1.5));

			if (!inOwnWorld && actual.isAir()) {
				// On a server some blocks only go in from the right side, so walk around.
				for (Vec3 side : List.of(new Vec3(1.5, 0, 0), new Vec3(-1.5, 0, 0), new Vec3(0, 1, 0.6))) {
					actual = actual.isAir() ? click(context, server, each, pos, side) : actual;
				}
			}

			// On a server a repeater's delay or an open trapdoor takes another click by hand, like without the mod.
			boolean right = inOwnWorld ? StateMatch.of(wanted, actual) == StateMatch.MATCH : StateMatch.sameOrientation(wanted, actual);

			if (!right && !inOwnWorld && wanted.is(Blocks.OBSERVER) && actual.isAir()) {
				// Facing up takes looking up at it from below, where there is no room here. Refusing is right.
				continue;
			}

			if (!right) {
				problems.add((actual.isAir() ? "refused " : "wrong ") + wanted + " -> " + actual);
			} else if (each.extra != null) {
				BlockPos extraPos = pos.offset(each.extraOffset);
				BlockState extra = server.computeOnServer(running -> running.overworld().getBlockState(extraPos));

				if (StateMatch.of(placement.placed().stateAt(extraPos), extra) != StateMatch.MATCH) {
					problems.add("wrong second half of " + wanted + " -> " + extra);
				}
			}
		}

		server.runCommand("tp @a 14 -59 3 0 15");
		context.waitTicks(20);
		context.takeScreenshot(inOwnWorld ? "easy-place-after" : "easy-place-server-after");
		context.runOnClient(minecraft -> Litemini.get().config().setEasyPlace(false));
		return problems;
	}

	/** Going over a wall with the button held, or clicking a block that is done, must not put blocks against it. */
	private static List<String> nothingExtra(ClientGameTestContext context, TestServerContext server) {
		RegionBuilder builder = new RegionBuilder(new Vec3i(6, 2, 1));

		for (int x = 0; x < 6; x++) {
			for (int y = 0; y < 2; y++) {
				builder.set(x, y, 0, parse(x == 3 ? "stone_stairs[facing=south]" : "stone"));
			}
		}

		BlockPos origin = new BlockPos(0, -60, 30);
		Placement placement = Helper.load(context, Helper.write("wall", builder), origin, Rotation.NONE);
		List<String> problems = new ArrayList<>();
		server.runCommand("clear @a");
		server.runCommand("give @a minecraft:stone 64");
		server.runCommand("give @a minecraft:stone_stairs 64");
		// Grass in front of the wall is no reason to stop.
		server.runCommand("fill 1 -60 29 2 -60 29 short_grass");
		server.runCommand("setblock 4 -60 29 tall_grass[half=lower]");
		server.runCommand("tp @a 3 -60 27.5 0 0");
		context.runOnClient(minecraft -> Litemini.get().config().setEasyPlace(true));
		context.waitTicks(20);
		context.getInput().holdKey(options -> options.keyUse);

		for (int tick = 0; tick <= 160; tick++) {
			double along = tick % 80 / 80.0;
			Vec3 target = new Vec3(tick / 80 % 2 == 0 ? 0.2 + 5.6 * along : 5.8 - 5.6 * along, tick < 80 ? -59.5 : -58.5, 30.3);
			context.runOnClient(minecraft -> minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, target));
			context.waitTicks(1);
		}

		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(5);
		int missing = context.computeOnClient(minecraft -> Litemini.get().hologram().progress(placement).missing());

		if (missing > 0) {
			problems.add(missing + " blocks missing after going over the wall");
		}

		int extra = blocksBefore(server, origin);

		if (extra > 0) {
			problems.add(extra + " blocks too many after going over the wall");
		}

		server.runCommand("fill 0 -60 29 5 -59 29 air");

		for (double x : new double[] {1.5, 3.5}) {
			context.runOnClient(minecraft -> minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(x, -59.7, 30.01)));
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(6);
		}

		extra = blocksBefore(server, origin);

		if (extra > 0) {
			problems.add(extra + " blocks too many after clicking blocks that are done");
		}

		server.runCommand("fill 0 -60 29 5 -59 29 air");
		context.getInput().holdKey(options -> options.keyShift);
		context.waitTicks(5);
		context.runOnClient(minecraft -> minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(1.5, -59.7, 30.01)));
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(6);
		context.getInput().releaseKey(options -> options.keyShift);

		if (blocksBefore(server, origin) != 1) {
			problems.add("sneaking did not place a block against the wall");
		}

		context.runOnClient(minecraft -> {
			Litemini.get().config().setEasyPlace(false);
			Litemini.get().placements().unload(placement);
		});
		return problems;
	}

	private static int blocksBefore(TestServerContext server, BlockPos origin) {
		return server.computeOnServer(running -> {
			int count = 0;

			for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-1, 0, -2), origin.offset(6, 2, -1))) {
				count += running.overworld().getBlockState(pos).canBeReplaced() ? 0 : 1;
			}

			return count;
		});
	}

	private static BlockState click(ClientGameTestContext context, TestServerContext server, Case each, BlockPos pos, Vec3 from) {
		server.runCommand("tp @a " + (pos.getX() + 0.5 + from.x) + " " + (pos.getY() + from.y) + " " + (pos.getZ() + 0.5 + from.z));
		context.waitTicks(3);

		for (int click = 0; click < each.clicks; click++) {
			// Near the ground, where thin blocks have nothing to hit, like players do.
			context.runOnClient(minecraft -> minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(pos).add(0, 0.05, 0)));
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(6);
		}

		return server.computeOnServer(running -> running.overworld().getBlockState(pos));
	}

	private static Path writeSchematic() {
		RegionBuilder builder = new RegionBuilder(new Vec3i(CASES.size() * SPACING, 2, 1));

		for (int i = 0; i < CASES.size(); i++) {
			Case each = CASES.get(i);
			builder.set(i * SPACING, 0, 0, parse(each.state));

			if (each.extra != null) {
				builder.set(i * SPACING + each.extraOffset.getX(), each.extraOffset.getY(), each.extraOffset.getZ(), parse(each.extra));
			}
		}

		return Helper.write("awkward", builder);
	}

	private static BlockState parse(String state) {
		try {
			return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, state, false).blockState();
		} catch (CommandSyntaxException e) {
			throw new IllegalArgumentException(state, e);
		}
	}
}
