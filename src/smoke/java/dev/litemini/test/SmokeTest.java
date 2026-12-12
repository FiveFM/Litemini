package dev.litemini.test;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import dev.litemini.Litemini;
import dev.litemini.gui.LiteminiScreen;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Transform;

/** In-game coverage for releases that predate Fabric Client GameTest. Runs in a private game directory. */
public final class SmokeTest implements ClientModInitializer {
	private boolean creating;
	private CompletableFuture<Placement> loaded;
	private int frames;
	private int ticks;

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
	}

	private void tick(Minecraft client) {
		if (++ticks > 3600) throw new AssertionError("Timed out loading the world or hologram");
		if (!creating && client.screen != null && client.getOverlay() == null) {
			creating = true;
			client.options.renderDistance().set(3);
			client.options.simulationDistance().set(5);
			var data = WorldDataConfiguration.DEFAULT;
			// @since 2
			var rules = new GameRules(data.enabledFeatures());
			// @else
			var rules = new GameRules();
			// @end
			var settings = new LevelSettings("Litemini", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, data);
			client.createWorldOpenFlows().createFreshLevel("test-" + UUID.randomUUID(), settings,
				new WorldOptions(42L, false, false), WorldPresets::createNormalWorldDimensions, client.screen);
			return;
		}

		if (client.player == null || client.level == null) return;
		var mod = Litemini.get();
		if (loaded == null && client.screen == null) {
			var origin = client.player.blockPosition().above(5);
			loaded = mod.placements().load(Path.of(System.getProperty("litemini.fixture")), client.level.dimension(),
				schematic -> new Transform(origin, Rotation.CLOCKWISE_90));
		}
		if (loaded == null || !loaded.isDone()) return;
		var placement = loaded.join();
		var progress = mod.hologram().progress(placement);
		if (progress == null || !progress.complete()) return;
		if (progress.missing() == 0) throw new AssertionError("Empty hologram");
		if (++frames == 5) client.setScreen(new LiteminiScreen());
		if (frames == 15) {
			if (!(client.screen instanceof LiteminiScreen)) throw new AssertionError("Menu did not open");
			mod.placements().unload(placement);
			Litemini.LOGGER.info("Litemini smoke test passed");
			client.stop();
		}
	}
}
