package dev.litemini.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import com.mojang.blaze3d.systems.TimerQuery;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.Event;

import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import dev.litemini.Litemini;
import dev.litemini.hologram.Hologram;
import dev.litemini.placement.Placement;
import dev.litemini.schematic.LitematicFile;
import dev.litemini.schematic.RegionBuilder;
import dev.litemini.schematic.Schematic;

/** Prints how a schematic of millions of blocks performs, as median/99th percentile/worst. Run it on its own, with a real graphics card. */
public class PerformanceTest implements FabricClientGameTest {
	private static final int SIZE = 256;
	private static final int HEIGHT = 128;
	private static final int GROUND = 24;

	/** Per frame, in nanoseconds: everything the game did, what the mod did on the render thread, and its work on the graphics card. */
	private final LongArrayList frames = new LongArrayList();
	private final LongArrayList own = new LongArrayList();
	private final LongArrayList graphics = new LongArrayList();
	private long lastFrame;
	private long updating;

	@Override
	public void runTest(ClientGameTestContext context) {
		Path file = city();
		context.runOnClient(minecraft -> {
			minecraft.options.renderDistance().set(26);
			minecraft.options.enableVsync().set(false);
			minecraft.options.framerateLimit().set(260);
			minecraft.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
			watch();
		});

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getServer().runCommand("gamemode spectator @a");
			game.getServer().runCommand("tp @a -20 40 -20 -45 20");
			context.waitTicks(600);
			measure(context, "nothing loaded", 200);
			long before = heap();

			long start = System.nanoTime();
			Placement placement = Helper.load(context, file, new BlockPos(0, -60, 0), Rotation.NONE);
			print("read from disk: %d ms, %,d blocks", (System.nanoTime() - start) / 1_000_000, placement.schematic().blockCount());
			build(context, placement, "first build");
			print("memory: %d MB", (heap() - before) >> 20);
			measure(context, "standing still", 200);
			context.takeScreenshot("city");

			context.runOnClient(minecraft -> {
				placement.setOneLayer(true);
				placement.setLayer(GROUND + 10);
			});
			build(context, placement, "to one layer");
			measure(context, "standing still with one layer", 200);
			context.takeScreenshot("city-layer");
			context.runOnClient(minecraft -> placement.setLayer(GROUND + 11));
			build(context, placement, "next layer");
			context.runOnClient(minecraft -> placement.setOneLayer(false));
			build(context, placement, "back to the whole build");
			restart();

			for (int turn = 0; turn < 180; turn++) {
				context.getInput().lookAt(turn * 2, 20);
				context.waitTick();
			}

			report("looking around");
			restart();

			for (int step = 0; step < 200; step++) {
				int at = step;
				context.runOnClient(minecraft -> minecraft.player.setPos(-20 + at * 1.4, 30, -20 + at * 1.4));
				context.waitTick();
			}

			report("flying through");
			context.runOnClient(minecraft -> minecraft.player.setPos(-20, 40, -20));
			context.getInput().lookAt(-45, 20);
			context.waitTicks(5);

			context.runOnClient(minecraft -> placement.moveTo(placement.origin().offset(1, 0, 0)));
			build(context, placement, "after moving one block");
			context.runOnClient(minecraft -> placement.rotate(Rotation.CLOCKWISE_90, true));
			build(context, placement, "after rotating");
			restart();

			for (int step = 0; step < 60; step++) {
				context.runOnClient(minecraft -> placement.moveTo(placement.origin().offset(0, 0, 1)));
				context.waitTick();
			}

			report("moving every frame");
			build(context, placement, "settling after that");
			context.runOnClient(minecraft -> Litemini.get().hologram().setEnabled(false));
			measure(context, "hologram off", 200);
			context.runOnClient(minecraft -> Litemini.get().hologram().setEnabled(true));
			context.runOnClient(minecraft -> Litemini.get().placements().unload(placement));

			for (int round = 1; round <= 5; round++) {
				context.waitTicks(20);
				print("memory after unloading %d times: %d MB", round, (heap() - before) >> 20);
				Placement again = Helper.load(context, file, new BlockPos(0, -60, 0), Rotation.NONE);
				context.waitTick();
				context.waitFor(minecraft -> !Litemini.get().hologram().busy(), 2000);
				context.runOnClient(minecraft -> Litemini.get().placements().unload(again));
			}
		}
	}

	/** Puts a stopwatch right before and after the mod. */
	private void watch() {
		Identifier before = Litemini.id("before");
		Identifier after = Litemini.id("after");
		LevelExtractionEvents.END_EXTRACTION.addPhaseOrdering(before, Event.DEFAULT_PHASE);
		LevelExtractionEvents.END_EXTRACTION.addPhaseOrdering(Event.DEFAULT_PHASE, after);
		LevelRenderEvents.END_MAIN.addPhaseOrdering(before, Event.DEFAULT_PHASE);
		LevelRenderEvents.END_MAIN.addPhaseOrdering(Event.DEFAULT_PHASE, after);
		TimerQuery timer = new TimerQuery();
		long[] start = new long[1];
		boolean[] timing = new boolean[1];

		LevelExtractionEvents.END_EXTRACTION.register(before, ignored -> start[0] = System.nanoTime());
		LevelExtractionEvents.END_EXTRACTION.register(after, ignored -> updating = System.nanoTime() - start[0]);
		LevelRenderEvents.END_MAIN.register(before, ignored -> {
			timing[0] = timer.getStatus() == TimerQuery.Status.NOT_RECORDING;

			if (timing[0]) {
				graphics.add(timer.get());
				timer.beginProfile();
			}

			start[0] = System.nanoTime();
		});
		LevelRenderEvents.END_MAIN.register(after, ignored -> {
			long now = System.nanoTime();
			own.add(updating + now - start[0]);
			frames.add(now - lastFrame);
			lastFrame = now;

			if (timing[0]) {
				timer.endProfile();
			}
		});
	}

	private void build(ClientGameTestContext context, Placement placement, String what) {
		restart();
		long start = System.nanoTime();
		context.waitTick();
		context.waitFor(minecraft -> !Litemini.get().hologram().busy(), 2000);
		Hologram.Progress progress = context.computeOnClient(minecraft -> Litemini.get().hologram().progress(placement));
		print("%s: %d ms until done, complete: %s", what, (System.nanoTime() - start) / 1_000_000, progress.complete());
		report(what);
	}

	private void measure(ClientGameTestContext context, String what, int ticks) {
		context.waitTicks(20);
		restart();
		context.waitTicks(ticks);
		report(what);
	}

	private void report(String what) {
		print("%s: mod %s, graphics card %s, whole frame %s", what, summary(own), summary(graphics), summary(frames));
	}

	private void restart() {
		own.clear();
		graphics.clear();
		frames.clear();
	}

	private static String summary(LongArrayList times) {
		long[] sorted = times.toLongArray();
		Arrays.sort(sorted);
		return "%.2f/%.2f/%.2f ms".formatted(sorted[sorted.length / 2] / 1e6, sorted[sorted.length * 99 / 100] / 1e6, sorted[sorted.length - 1] / 1e6);
	}

	private static void print(String text, Object... values) {
		System.out.println("PERFORMANCE " + text.formatted(values));
	}

	private static long heap() {
		System.gc();
		return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
	}

	/** Solid ground with a tower on every chunk: hollow, with floors, windows, stairs and lanterns. */
	private static Path city() {
		RandomSource random = RandomSource.create(1);
		RegionBuilder blocks = new RegionBuilder(new Vec3i(SIZE, HEIGHT, SIZE));
		Block[] stones = {Blocks.STONE, Blocks.ANDESITE, Blocks.DIORITE, Blocks.DEEPSLATE, Blocks.DIRT};
		Block[] walls = {Blocks.STONE_BRICKS, Blocks.BRICKS, Blocks.DEEPSLATE_TILES, Blocks.QUARTZ_BRICKS, Blocks.OAK_PLANKS};

		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				for (int y = 0; y < GROUND; y++) {
					blocks.set(x, y, z, stones[random.nextInt(stones.length)].defaultBlockState());
				}

				blocks.set(x, GROUND, z, Blocks.GRASS_BLOCK.defaultBlockState());
			}
		}

		for (int chunkX = 0; chunkX < SIZE; chunkX += 16) {
			for (int chunkZ = 0; chunkZ < SIZE; chunkZ += 16) {
				int top = GROUND + 20 + random.nextInt(HEIGHT - GROUND - 20);
				BlockState wall = walls[random.nextInt(walls.length)].defaultBlockState();

				for (int y = GROUND + 1; y < top; y++) {
					for (int x = 2; x < 14; x++) {
						for (int z = 2; z < 14; z++) {
							boolean edge = x == 2 || x == 13 || z == 2 || z == 13;
							boolean floor = y % 5 == 0;
							BlockState state = null;

							if (edge) {
								state = !floor && y % 5 != 1 && (x + z) % 3 != 0 ? Blocks.GLASS.defaultBlockState() : wall;
							} else if (floor) {
								state = Blocks.SPRUCE_PLANKS.defaultBlockState();
							} else if (y % 5 == 1 && random.nextInt(6) == 0) {
								state = random.nextBoolean() ? Blocks.OAK_STAIRS.defaultBlockState() : Blocks.LANTERN.defaultBlockState();
							}

							if (state != null) {
								blocks.set(chunkX + x, y, chunkZ + z, state);
							}
						}
					}
				}
			}
		}

		Path file = Litemini.get().placements().schematicFolder().resolve("City" + LitematicFile.EXTENSION);

		try {
			Files.createDirectories(file.getParent());
			LitematicFile.write(Schematic.of("City", "", List.of(blocks.build("City"))), file);
			return file;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
