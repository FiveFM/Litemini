package dev.litemini.gui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import dev.litemini.Litemini;
import dev.litemini.build.WorldEditor;
import dev.litemini.schematic.LitematicFile;
import dev.litemini.tool.Selection;

/** Saves a box of the world as a schematic. */
final class CreateView extends View {
	private final Selection selection = mod.selection();
	private final UiField name;
	private boolean saving;
	/** The file the player was asked about, and said yes to by pressing the button again. */
	private @Nullable Path replacing;

	CreateView(LiteminiScreen screen) {
		super(screen);
		name = new UiField(text("create.name")).hint(text("create.name"));
		name.setResponder(ignored -> replacing = null);
	}

	@Override
	Object shape() {
		return Arrays.asList(selection.cornerA() == null, selection.cornerB() == null);
	}

	@Override
	void build(Column column) {
		column.label(text("create.how", new ItemStack(mod.config().tool()).getHoverName()), Theme.QUIET);
		column.space(2);
		corner(column, "create.corner_a", Theme.GOOD, selection::cornerA, selection::setCornerA);
		corner(column, "create.corner_b", Theme.WARN, selection::cornerB, selection::setCornerB);
		column.line(this::size, Theme.QUIET, Component::empty, Theme.QUIET);
		column.space(6);
		column.row(name);

		if (minecraft.getSingleplayerServer() != null) {
			column.row(new UiToggle(text("create.mobs"), mod.config()::saveMobs, mod.config()::setSaveMobs).tooltip(text("create.mobs.tip")));
		}

		column.row(
			new int[] {3, 1},
			new UiButton(this::saveLabel, this::save).look(UiButton.Look.PRIMARY).enabledWhen(this::canSave),
			new UiButton(text("create.clear"), selection::clear).enabledWhen(() -> selection.cornerA() != null || selection.cornerB() != null)
		);
	}

	private void corner(Column column, String label, int color, Supplier<@Nullable BlockPos> corner, Consumer<BlockPos> change) {
		column.line(() -> text(label), color, Component::empty, color);
		column.space(1);
		boolean picked = corner.get() != null;
		UiButton here = new UiButton(text(picked ? "create.here.short" : "create.here"), () -> change.accept(minecraft.player.blockPosition())).tooltip(text("create.here.tip"));

		if (!picked) {
			column.row(here);
			return;
		}

		column.row(
			new int[] {3, 3, 3, 2},
			axis("X", () -> corner.get().getX(), x -> new BlockPos(x, corner.get().getY(), corner.get().getZ()), change),
			axis("Y", () -> corner.get().getY(), y -> new BlockPos(corner.get().getX(), y, corner.get().getZ()), change),
			axis("Z", () -> corner.get().getZ(), z -> new BlockPos(corner.get().getX(), corner.get().getY(), z), change),
			here
		);
	}

	private static UiField.Number axis(String name, IntSupplier value, IntFunction<BlockPos> moved, Consumer<BlockPos> change) {
		return new UiField.Number(Component.literal(name), value, number -> change.accept(moved.apply(number)), () -> true);
	}

	private Component size() {
		BoundingBox box = selection.box();

		if (box == null) {
			return text("create.no_size");
		}

		long volume = WorldEditor.volume(box);
		return volume > WorldEditor.MAX_VOLUME
			? text("create.too_big")
			: text("create.size", box.getXSpan(), box.getYSpan(), box.getZSpan());
	}

	private boolean canSave() {
		return !saving && selection.box() != null && WorldEditor.volume(selection.box()) <= WorldEditor.MAX_VOLUME && !name.getValue().isBlank();
	}

	private Component saveLabel() {
		return text(saving ? "create.saving" : replacing != null ? "create.replace" : "create.save");
	}

	private void save() {
		BoundingBox box = selection.box();
		String title = name.getValue().strip();
		Path file = mod.placements().schematicFolder().resolve(fileName(title) + LitematicFile.EXTENSION);

		if (minecraft.getSingleplayerServer() == null && !WorldEditor.isLoaded(minecraft, box)) {
			mod.say(text("create.not_loaded"));
			return;
		}

		if (Files.exists(file) && !file.equals(replacing)) {
			replacing = file;
			return;
		}

		saving = true;
		replacing = null;
		mod.editor().save(minecraft, box, mod.config().saveMobs(), title, file).whenComplete((done, error) -> {
			saving = false;

			if (error != null) {
				Litemini.LOGGER.error("Could not save {}", file, error);
			}

			mod.say(error == null ? text("create.saved", file.getFileName().toString()) : text("create.failed"));
		});
	}

	/** Leaves out what Windows, macOS or Linux don't allow in file names. */
	static String fileName(String title) {
		String safe = title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("^[. ]+|[. ]+$", "");
		return safe.isEmpty() ? "schematic" : safe;
	}
}
