package dev.litemini;

import java.io.IOException;
import java.nio.file.Path;

import com.mojang.blaze3d.Blaze3D;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.InvalidateRenderStateCallback;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.LevelResource;

import dev.litemini.build.EasyPlace;
import dev.litemini.build.WorldEditor;
import dev.litemini.gui.LiteminiScreen;
import dev.litemini.gui.ToolHud;
import dev.litemini.hologram.Hologram;
import dev.litemini.hologram.HologramRenderer;
import dev.litemini.material.MaterialTracker;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Placements;
import dev.litemini.schematic.UnreadableException;
import dev.litemini.tool.SchematicTool;
import dev.litemini.tool.Selection;
import dev.litemini.tool.ToolOutlines;
import dev.litemini.web.MaterialServer;

/** Puts the parts of the mod together and connects them to the game. */
public final class Litemini implements ClientModInitializer {
	public static final String ID = "litemini";
	public static final Logger LOGGER = LoggerFactory.getLogger("Litemini");
	private static Litemini instance;

	private final Selection selection = new Selection();
	private final WorldEditor editor = new WorldEditor();
	private Config config;
	private Keys keys;
	private Placements placements;
	private Hologram hologram;
	private MaterialTracker materials;
	private MaterialServer browserPage;
	private SchematicTool tool;
	private EasyPlace easyPlace;
	private boolean inWorld;
	private boolean remindHidden;

	public static Litemini get() {
		return instance;
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ID, path);
	}

	public Config config() {
		return config;
	}

	public Keys keys() {
		return keys;
	}

	public Placements placements() {
		return placements;
	}

	public Hologram hologram() {
		return hologram;
	}

	public MaterialTracker materials() {
		return materials;
	}

	public MaterialServer browserPage() {
		return browserPage;
	}

	public Selection selection() {
		return selection;
	}

	public SchematicTool tool() {
		return tool;
	}

	public WorldEditor editor() {
		return editor;
	}

	@Override
	public void onInitializeClient() {
		instance = this;
		Path configFolder = FabricLoader.getInstance().getConfigDir().resolve(ID);
		config = Config.load(configFolder.resolve("config.json"));
		keys = new Keys();
		placements = new Placements(FabricLoader.getInstance().getGameDir().resolve("schematics"), configFolder.resolve("worlds"));
		hologram = new Hologram(config, placements);
		materials = new MaterialTracker(placements, hologram);
		browserPage = new MaterialServer(config, materials);
		tool = new SchematicTool(config, placements, selection);
		easyPlace = new EasyPlace(placements);

		registerWorldEvents();
		registerRendering();
	}

	private void registerWorldEvents() {
		ClientPlayConnectionEvents.JOIN.register((listener, sender, minecraft) -> joinWorld(minecraft));
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
		ClientLifecycleEvents.CLIENT_STOPPING.register(minecraft -> {
			placements.save();
			browserPage.close();
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> editor.serverTick());
		ClientChunkEvents.CHUNK_LOAD.register(hologram::chunkLoaded);
		ClientChunkEvents.CHUNK_UNLOAD.register(hologram::chunkUnloaded);
	}

	private void registerRendering() {
		HologramRenderer.registerPipelines();
		HologramRenderer renderer = new HologramRenderer(hologram);
		ToolOutlines outlines = new ToolOutlines(tool, placements, selection);
		Minecraft minecraft = Minecraft.getInstance();

		// @since 101
		LevelExtractionEvents.AFTER_BLOCK_OUTLINE_EXTRACTION.register((context, hit) -> {
			try (Gizmos.TemporaryCollection ignored = minecraft.levelExtractor.collectPerFrameMainThreadGizmos()) {
				outlines.draw(minecraft);
			}
		});
		LevelExtractionEvents.END_EXTRACTION.register(context -> hologram.update(minecraft));
		LevelRenderEvents.END_MAIN.register(context -> renderer.render(minecraft, context.levelState().cameraRenderState));
		/* @else
		renderer.register(minecraft, outlines);
		@end */
		InvalidateRenderStateCallback.EVENT.register(() -> {
			hologram.reset();
			browserPage.forgetIcons();
		});
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("tool"), (graphics, deltaTracker) -> ToolHud.draw(graphics));
	}

	private void tick(Minecraft minecraft) {
		// There is an event for leaving, but it comes from the network thread, and the game throws away whatever is
		// queued for its own thread when it leaves.
		if (inWorld && minecraft.level == null) {
			leaveWorld();
		}

		// Holograms stay off after a restart if they were off before, which is easy to forget.
		if (remindHidden && minecraft.player != null && minecraft.gui.screen() == null) {
			remindHidden = false;

			if (!hologram.enabled()) {
				say(Component.translatable("litemini.hologram.reminder", keys.hologram().getTranslatedKeyMessage()));
			}
		}

		placements.tick();
		materials.tick(minecraft);
		editor.clientTick();
		easyPlace.tick(minecraft);

		while (keys.menu().consumeClick()) {
			if (minecraft.level != null && minecraft.gui.screen() == null) {
				minecraft.gui.setScreen(new LiteminiScreen());
			}
		}

		while (keys.easyPlace().consumeClick()) {
			config.setEasyPlace(!config.easyPlace());
			say(Component.translatable(config.easyPlace() ? "litemini.easy_place.on" : "litemini.easy_place.off"));
		}

		while (keys.hologram().consumeClick()) {
			hologram.setEnabled(!hologram.enabled());
			say(Component.translatable(hologram.enabled() ? "litemini.hologram.on" : "litemini.hologram.off"));
		}

		while (keys.rotate().consumeClick()) {
			tool.rotate(minecraft);
		}

		while (keys.layerUp().consumeClick()) {
			stepLayer(minecraft, 1);
		}

		while (keys.layerDown().consumeClick()) {
			stepLayer(minecraft, -1);
		}

		while (keys.browser().consumeClick()) {
			openMaterialsInBrowser();
		}
	}

	/** The schematic tool goes first, then easy place. Returns false when the game should handle the click itself. */
	public boolean rightClick(Minecraft minecraft) {
		return tool.rightClick(minecraft) || config.easyPlace() && hologram.enabled() && easyPlace.rightClick(minecraft);
	}

	/** The first press goes to one layer at a time, the next ones through the layers. */
	private void stepLayer(Minecraft minecraft, int by) {
		Placement placement = placements.selected();

		if (placement != null && minecraft.level != null) {
			if (placement.dimension() != minecraft.level.dimension()) {
				// The layer would change out of sight, so say why nothing happens instead.
				say(Component.translatable("litemini.layer.elsewhere", placement.name()));
				return;
			}

			if (placement.oneLayer() && placement.visible() && hologram.enabled()) {
				placement.setLayer(placement.layer() + by);
			} else {
				show(placement, true);
			}

			say(Component.translatable("litemini.layer", placement.layer(), placement.layers()));
		}
	}

	/** Makes sure the player sees it: the whole build, or one layer. */
	public void show(Placement placement, boolean oneLayer) {
		hologram.setEnabled(true);
		placement.setVisible(true);
		placement.setOneLayer(oneLayer);
	}

	public void setBrowserPage(boolean on) {
		config.setBrowserPage(on);

		if (!on) {
			browserPage.close();
		}
	}

	public void openMaterialsInBrowser() {
		if (!config.browserPage()) {
			say(Component.translatable("litemini.materials.browser.off"));
			return;
		}

		try {
			Blaze3D.openUri(browserPage.open());
		} catch (IOException e) {
			LOGGER.error("Could not show the material list in a browser", e);
			say(Component.translatable("litemini.materials.browser.failed"));
		}
	}

	/** Shows a short message above the hotbar, where it is visible with and without the menu open. */
	public void say(Component message) {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.player != null) {
			minecraft.player.sendOverlayMessage(message);
		}
	}

	private void joinWorld(Minecraft minecraft) {
		// Servers can send players on to another world without the game ever leaving the first one.
		leaveWorld();
		inWorld = true;
		remindHidden = true;
		placements.openWorld(worldName(minecraft), (file, error) -> say(UnreadableException.message(file, error)));
	}

	private void leaveWorld() {
		inWorld = false;
		placements.closeWorld();
		// Otherwise the holograms stay on the graphics card until the next world.
		hologram.reset();
		selection.clear();
		editor.worldClosed();
	}

	private static String worldName(Minecraft minecraft) {
		if (minecraft.getSingleplayerServer() != null) {
			return "local-" + minecraft.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize().getFileName();
		}

		ServerData server = minecraft.getCurrentServer();
		return server == null ? "unknown" : "server-" + server.ip;
	}
}
