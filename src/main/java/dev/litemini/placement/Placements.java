package dev.litemini.placement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;

import dev.litemini.Litemini;
import dev.litemini.SafeFile;
import dev.litemini.schematic.LitematicFile;
import dev.litemini.schematic.Schematic;

/** The schematics loaded in the current world. Remembered per world, so they are back after a restart. */
public final class Placements {
	/** While something is being moved step by step, not every step has to be saved. */
	private static final int TICKS_BETWEEN_SAVES = 20;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path schematicFolder;
	private final Path saveFolder;
	private final List<Placement> all = new ArrayList<>();
	/** From the last visit to this world, still being read. Kept apart so that leaving early doesn't forget them. */
	private final List<SavedPlacement> returning = new ArrayList<>();
	private @Nullable Placement selected;
	/** Whether the player picked a schematic in this world themselves, which those still coming back must not undo. */
	private boolean chosen;
	private @Nullable String world;
	private int session;
	private boolean unsaved;
	private int ticksUnsaved;

	public Placements(Path schematicFolder, Path saveFolder) {
		this.schematicFolder = schematicFolder;
		this.saveFolder = saveFolder;
	}

	public Path schematicFolder() {
		return schematicFolder;
	}

	public List<Placement> all() {
		return all;
	}

	public @Nullable Placement selected() {
		return selected;
	}

	public void select(@Nullable Placement placement) {
		chosen = true;

		if (selected != placement) {
			selected = placement;
			unsaved = true;
		}
	}

	/** Goes to the next loaded schematic, or a negative number of them back, and around at the end. */
	public void selectNext(int steps) {
		if (selected != null) {
			select(all.get(Math.floorMod(all.indexOf(selected) + steps, all.size())));
		}
	}

	/** Reads the file in the background, then adds it on the client thread, where {@code position} decides where it goes. */
	public CompletableFuture<Placement> load(Path file, ResourceKey<Level> dimension, Function<Schematic, Transform> position) {
		int startedIn = session;
		return readInBackground(file).thenApplyAsync(schematic -> {
			if (session != startedIn) {
				throw new CompletionException(new IOException("Left the world while loading"));
			}

			Placement placement = add(file, schematic, freeNumber(schematic.name()), dimension, position.apply(schematic));
			select(placement);
			return placement;
		}, Minecraft.getInstance());
	}

	private Placement add(Path file, Schematic schematic, int number, ResourceKey<Level> dimension, Transform transform) {
		Placement placement = new Placement(file, schematic, number, dimension, transform, () -> unsaved = true);
		all.add(placement);
		unsaved = true;
		return placement;
	}

	private int freeNumber(String name) {
		int number = 1;

		while (isTaken(name, number)) {
			number++;
		}

		return number;
	}

	private boolean isTaken(String name, int number) {
		return all.stream().anyMatch(placement -> placement.number() == number && placement.schematic().name().equals(name));
	}

	private static CompletableFuture<Schematic> readInBackground(Path file) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				return LitematicFile.read(file);
			} catch (IOException | RuntimeException e) {
				throw new CompletionException(e);
			}
		}, Util.ioPool());
	}

	public void unload(Placement placement) {
		int index = all.indexOf(placement);

		if (all.remove(placement)) {
			unsaved = true;

			if (selected == placement) {
				selected = all.isEmpty() ? null : all.get(Math.min(index, all.size() - 1));
			}
		}
	}

	/**
	 * Called when joining a world.
	 *
	 * @param onMissing gets the name of a file that didn't come back, and why
	 */
	public void openWorld(String world, BiConsumer<String, Throwable> onMissing) {
		closeWorld();
		this.world = world;
		returning.addAll(readSaved());
		int startedIn = session;
		CompletableFuture<Void> previous = CompletableFuture.completedFuture(null);

		for (SavedPlacement saved : List.copyOf(returning)) {
			Path file = schematicFolder.resolve(saved.file);
			CompletableFuture<Schematic> reading = readInBackground(file);
			// They are all read at once, but come back one after the other, so the list keeps its order.
			previous = previous.thenCompose(done -> reading.handleAsync((schematic, error) -> {
				if (session == startedIn) {
					returning.remove(saved);

					if (schematic != null) {
						try {
							comeBack(saved, file, schematic);
						} catch (RuntimeException e) {
							// Should not happen, but must not stop the others from coming back.
							Litemini.LOGGER.error("Could not put {} back", file, e);
							onMissing.accept(saved.file, e);
						}
					} else {
						Litemini.LOGGER.warn("Could not reload {}", file, error);
						onMissing.accept(saved.file, error);
						// Forgotten right away, the same as when anything else is saved, and the player was told.
						unsaved = true;
					}
				}

				return null;
			}, Minecraft.getInstance()));
		}
	}

	private void comeBack(SavedPlacement saved, Path file, Schematic schematic) {
		ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, Identifier.parse(saved.dimension));
		Transform transform = new Transform(new BlockPos(saved.x, saved.y, saved.z), saved.rotation);
		int number = saved.number < 1 || isTaken(schematic.name(), saved.number) ? freeNumber(schematic.name()) : saved.number;
		Placement placement = add(file, schematic, number, dimension, transform);
		placement.setVisible(saved.visible);
		placement.setLocked(saved.locked);
		placement.setOneLayer(saved.oneLayer);
		placement.setLayer(saved.layer);

		if (selected == null || saved.selected && !chosen) {
			selected = placement;
		}
	}

	public void closeWorld() {
		save();
		session++;
		all.clear();
		returning.clear();
		selected = null;
		chosen = false;
		world = null;
		unsaved = false;
	}

	public void tick() {
		if (unsaved && ++ticksUnsaved >= TICKS_BETWEEN_SAVES) {
			save();
		}
	}

	/** Writes down where everything is, if that changed since the last time. */
	public void save() {
		if (!unsaved || world == null) {
			return;
		}

		unsaved = false;
		ticksUnsaved = 0;
		List<SavedPlacement> saved = Stream.concat(all.stream().map(this::describe), returning.stream()).toList();

		try {
			SafeFile.write(saveFile(), GSON.toJson(saved));
		} catch (IOException e) {
			Litemini.LOGGER.error("Could not save placements for {}", world, e);
		}
	}

	private List<SavedPlacement> readSaved() {
		Path file = saveFile();

		if (!Files.exists(file)) {
			return List.of();
		}

		try {
			SavedPlacement[] saved = GSON.fromJson(Files.readString(file), SavedPlacement[].class);
			return saved == null ? List.of() : Arrays.stream(saved).filter(SavedPlacement::usable).toList();
		} catch (IOException | JsonParseException e) {
			Litemini.LOGGER.error("Could not read {}", file, e);
			return List.of();
		}
	}

	private Path saveFile() {
		return saveFolder.resolve(world.replaceAll("[^a-zA-Z0-9._-]", "_") + ".json");
	}

	private SavedPlacement describe(Placement placement) {
		SavedPlacement saved = new SavedPlacement();
		BlockPos origin = placement.origin();
		saved.file = schematicFolder.relativize(placement.file()).toString();
		saved.dimension = placement.dimension().identifier().toString();
		saved.x = origin.getX();
		saved.y = origin.getY();
		saved.z = origin.getZ();
		saved.rotation = placement.transform().rotation();
		saved.locked = placement.locked();
		saved.visible = placement.visible();
		saved.oneLayer = placement.oneLayer();
		saved.layer = placement.layer();
		saved.number = placement.number();
		saved.selected = placement == selected;
		return saved;
	}

	private static final class SavedPlacement {
		private String file;
		private String dimension;
		private int x;
		private int y;
		private int z;
		private Rotation rotation = Rotation.NONE;
		private boolean locked;
		private boolean visible = true;
		private boolean oneLayer;
		private int layer = 1;
		private int number;
		private boolean selected;

		/** People can edit the file by hand, or it can get damaged. */
		private static boolean usable(@Nullable SavedPlacement saved) {
			return saved != null && saved.file != null && saved.rotation != null && saved.dimension != null && Identifier.tryParse(saved.dimension) != null;
		}
	}
}
