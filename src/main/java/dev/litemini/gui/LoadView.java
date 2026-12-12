package dev.litemini.gui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DateFormat;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Stream;

import com.mojang.blaze3d.Blaze3D;
import org.jspecify.annotations.Nullable;

import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.Rotation;

import dev.litemini.Litemini;
import dev.litemini.placement.Transform;
import dev.litemini.schematic.LitematicFile;
import dev.litemini.schematic.UnreadableException;

/** Picks a file from the schematics folder. */
final class LoadView extends View {
	private static final int MAX_FOLDER_DEPTH = 8;

	private final boolean opened;
	private final UiList<SchematicFile> list;
	private final UiField search;
	private List<SchematicFile> files = List.of();
	private @Nullable Path loading;
	private boolean searched;

	private record SchematicFile(Path path, String name, long modified) {
	}

	/** @param opened whether this was opened from the Place tab, rather than standing in for it */
	LoadView(LiteminiScreen screen, boolean opened) {
		super(screen);
		this.opened = opened;
		this.list = new UiList<SchematicFile>(text("load.title"), 24, this::describe).onPick(this::load);
		this.search = new UiField(text("load.search")).hint(text("load.search"));
		this.search.setResponder(ignored -> filter());
	}

	@Override
	@Nullable Component title() {
		return opened ? text("load.title") : null;
	}

	@Override
	Object shape() {
		return List.of(files.isEmpty(), searched);
	}

	@Override
	void build(Column column) {
		// Every time it comes into view: a schematic may just have been saved on the other tab.
		readFolder();
		Path folder = mod.placements().schematicFolder();

		if (searched && files.isEmpty()) {
			column.space(6);
			column.label(text("load.empty"), Theme.TEXT);
			column.label(text("load.empty.how"), Theme.QUIET);
			column.space(4);
		} else {
			column.row(search);
			column.fill(list, 1);
		}

		column.row(new UiButton(text("load.open_folder"), () -> {
			try {
				Files.createDirectories(folder);
				Blaze3D.openPath(folder);
			} catch (IOException e) {
				Litemini.LOGGER.error("Could not open {}", folder, e);
			}
		}), new UiButton(text("load.refresh"), this::readFolder));
	}

	private void readFolder() {
		Path folder = mod.placements().schematicFolder();
		CompletableFuture.supplyAsync(() -> findFiles(folder), Util.ioPool()).whenCompleteAsync((found, error) -> {
			if (error != null) {
				Litemini.LOGGER.error("Could not list {}", folder, error);
			}

			files = found == null ? List.of() : found;
			searched = true;
			filter();
		}, minecraft);
	}

	private static List<SchematicFile> findFiles(Path folder) {
		if (!Files.isDirectory(folder)) {
			return List.of();
		}

		try (Stream<Path> paths = Files.walk(folder, MAX_FOLDER_DEPTH)) {
			return paths.filter(path -> path.toString().toLowerCase(Locale.ROOT).endsWith(LitematicFile.EXTENSION) && Files.isRegularFile(path))
				.map(path -> {
					String name = folder.relativize(path).toString();
					return new SchematicFile(path, name.substring(0, name.length() - LitematicFile.EXTENSION.length()), path.toFile().lastModified());
				})
				.sorted(Comparator.comparingLong(SchematicFile::modified).reversed())
				.toList();
		} catch (IOException e) {
			throw new CompletionException(e);
		}
	}

	private void filter() {
		String wanted = search.getValue().strip().toLowerCase(Locale.ROOT);
		list.setEntries(files.stream().filter(file -> file.name.toLowerCase(Locale.ROOT).contains(wanted)).toList());
	}

	private UiList.Row describe(SchematicFile file) {
		String detail = file.path.equals(loading) ? text("load.loading").getString() : DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(file.modified));
		return new UiList.Row(file.name, detail);
	}

	private void load(SchematicFile file) {
		if (loading != null) {
			return;
		}

		loading = file.path;
		mod.placements().load(
			file.path,
			minecraft.level.dimension(),
			schematic -> new Transform(minecraft.player.blockPosition(), Rotation.NONE)
				.movedInFrontOf(minecraft.player.blockPosition(), minecraft.player.getDirection(), schematic.bounds())
		).whenCompleteAsync((placement, error) -> {
			loading = null;

			if (error != null) {
				Litemini.LOGGER.error("Could not load {}", file.path, error);
				mod.say(UnreadableException.message(file.name, error));
				return;
			}

			// Someone who just loaded something wants to see it.
			mod.hologram().setEnabled(true);

			if (opened) {
				screen.close(this);
			}
		}, minecraft);
	}
}
