package dev.litemini.gui;

import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Rotation;

import dev.litemini.build.WorldEditor;
import dev.litemini.hologram.Hologram;
import dev.litemini.material.MaterialList;
import dev.litemini.placement.Placement;

/** Everything about the selected schematic: where it is, which way it faces, and how far along the build is. */
final class PlaceView extends View {
	/** With nothing loaded there is only one thing to do, so this tab starts with the list of files. */
	private final LoadView load;

	PlaceView(LiteminiScreen screen) {
		super(screen);
		load = new LoadView(screen, false);
	}

	@Override
	Object shape() {
		Placement placement = mod.placements().selected();
		return placement == null ? load.shape() : Arrays.asList(placement, mod.placements().all().size(), shows(placement, true), WorldEditor.canPaste(minecraft));
	}

	@Override
	void build(Column column) {
		Placement placement = mod.placements().selected();

		if (placement == null) {
			load.build(column);
		} else {
			build(column, placement);
		}
	}

	private void build(Column column, Placement placement) {
		UiButton add = new UiButton(text("place.add"), () -> screen.open(new LoadView(screen, true))).tooltip(text("place.add.tip"));
		int loaded = mod.placements().all().size();

		if (loaded > 1) {
			column.row(
				new int[] {1, 7, 1, 3},
				new UiButton(Component.literal("<"), () -> mod.placements().selectNext(-1)).tooltip(text("place.previous")),
				new UiButton(Component.literal(placement.name()), () -> screen.open(new LoadedView(screen))).tooltip(text("place.switch", loaded)),
				new UiButton(Component.literal(">"), () -> mod.placements().selectNext(1)).tooltip(text("place.next")),
				add
			);
		} else {
			int nameX = column.x();
			int nameY = column.textY();
			int room = column.width() * 3 / 4 - 6;
			column.draw((graphics, mouseX, mouseY, delta) -> Theme.text(graphics, placement.name(), nameX, nameY, room, Theme.TEXT));
			column.row(new int[] {3, 1}, spacer(), add);
		}

		column.line(this::progress, Theme.QUIET, this::wrong, Theme.BAD);
		column.progress(this::share);
		column.section();

		axis(column, "X", placement, () -> placement.origin().getX(), x -> new BlockPos(x, placement.origin().getY(), placement.origin().getZ()));
		axis(column, "Y", placement, () -> placement.origin().getY(), y -> new BlockPos(placement.origin().getX(), y, placement.origin().getZ()));
		axis(column, "Z", placement, () -> placement.origin().getZ(), z -> new BlockPos(placement.origin().getX(), placement.origin().getY(), z));

		column.row(
			new UiButton(text("place.bring"), () -> placement.bringTo(minecraft.player.blockPosition(), minecraft.player.getDirection()))
				.enabledWhen(() -> !placement.locked())
				.tooltip(text("place.bring.tip")),
			new UiButton(() -> text(placement.locked() ? "place.unlock" : "place.lock"), () -> placement.setLocked(!placement.locked()))
				.selectedWhen(placement::locked)
				.tooltip(text("place.lock.tip"))
		);
		column.section();
		column.row(
			new UiButton(text("place.rotate_left"), () -> placement.rotate(Rotation.COUNTERCLOCKWISE_90, mod.config().rotateInPlace())).enabledWhen(() -> !placement.locked()),
			new UiButton(text("place.rotate_right"), () -> placement.rotate(Rotation.CLOCKWISE_90, mod.config().rotateInPlace())).enabledWhen(() -> !placement.locked())
		);
		column.row(
			new UiButton(text("place.around_centre"), () -> mod.config().setRotateInPlace(true))
				.selectedWhen(mod.config()::rotateInPlace)
				.look(UiButton.Look.PLAIN)
				.tooltip(text("place.around_centre.tip")),
			new UiButton(text("place.around_corner"), () -> mod.config().setRotateInPlace(false))
				.selectedWhen(() -> !mod.config().rotateInPlace())
				.look(UiButton.Look.PLAIN)
				.tooltip(text("place.around_corner.tip"))
		);
		column.section();
		column.row(
			new int[] {3, 4, 4},
			new UiButton(text("place.hidden"), () -> placement.setVisible(false))
				.selectedWhen(() -> !inView(placement))
				.look(UiButton.Look.PLAIN),
			new UiButton(text("place.whole"), () -> show(placement, false))
				.selectedWhen(() -> shows(placement, false))
				.look(UiButton.Look.PLAIN),
			new UiButton(text("place.one_layer"), () -> show(placement, true))
				.selectedWhen(() -> shows(placement, true))
				.look(UiButton.Look.PLAIN)
				.tooltip(text("place.one_layer.tip", mod.keys().layerUp().getTranslatedKeyMessage(), mod.keys().layerDown().getTranslatedKeyMessage()))
		);

		if (shows(placement, true)) {
			layer(column, placement);
		}

		UiButton unload = new UiButton(text("place.unload"), () -> mod.placements().unload(placement)).tooltip(text("place.unload.tip"));

		if (WorldEditor.canPaste(minecraft)) {
			column.row(new UiButton(this::pasteLabel, () -> screen.open(new PasteView(screen, placement))), unload);
		} else {
			column.row(unload);
		}
	}

	/** With all holograms off there is nothing to see of this one either. */
	private boolean inView(Placement placement) {
		return placement.visible() && mod.hologram().enabled();
	}

	private boolean shows(Placement placement, boolean oneLayer) {
		return inView(placement) && placement.oneLayer() == oneLayer;
	}

	private void show(Placement placement, boolean oneLayer) {
		mod.show(placement, oneLayer);
	}

	private void axis(Column column, String name, Placement placement, IntSupplier value, IntFunction<BlockPos> moved) {
		number(column, Component.literal(name), 1, value, number -> placement.moveTo(moved.apply(number)), () -> !placement.locked());
	}

	private void layer(Column column, Placement placement) {
		Component total = text("place.layer.of", placement.layers());
		int totalWidth = minecraft.font.width(total);
		int totalY = column.textY();
		UiField.Number field = number(column, text("place.layer"), 3, placement::layer, placement::setLayer, () -> true);
		column.draw((graphics, mouseX, mouseY, delta) -> Theme.text(graphics, total.getString(), field.getRight() - totalWidth - 4, totalY, totalWidth + 1, Theme.QUIET));
	}

	/** @param nameShare how much of the row the name takes, out of 15 */
	private static UiField.Number number(Column column, Component name, int nameShare, IntSupplier value, IntConsumer change, BooleanSupplier editable) {
		UiField.Number field = new UiField.Number(name, value, change, editable);
		int nameX = column.x() + 2;
		int nameY = column.textY();
		column.draw((graphics, mouseX, mouseY, delta) -> Theme.text(graphics, name.getString(), nameX, nameY, 40, Theme.QUIET));
		column.row(
			new int[] {nameShare, 11 - nameShare, 2, 2},
			spacer(),
			field,
			new UiButton(Component.literal("−"), () -> field.step(-1)).enabledWhen(editable).tooltip(text("place.step.tip")),
			new UiButton(Component.literal("+"), () -> field.step(1)).enabledWhen(editable).tooltip(text("place.step.tip"))
		);
		return field;
	}

	private static UiButton spacer() {
		UiButton spacer = new UiButton(CommonComponents.EMPTY, () -> {
		});
		spacer.visible = false;
		return spacer;
	}

	private float share() {
		MaterialList list = mod.materials().list();
		return list == null || list.total() == 0 ? 0 : (float) list.placed() / list.total();
	}

	private Component progress() {
		MaterialList list = mod.materials().list();
		return list == null ? CommonComponents.EMPTY : text("place.progress", format(list.placed()), format(list.total()));
	}

	private Component wrong() {
		Hologram.Progress progress = mod.hologram().progress(mod.placements().selected());
		return progress == null || progress.wrong() == 0 ? CommonComponents.EMPTY : text("place.wrong", format(progress.wrong()));
	}

	private Component pasteLabel() {
		float progress = mod.editor().pasteProgress();
		return progress < 0 ? text("place.paste") : text("place.pasting", (int) (progress * 100));
	}

	static String format(int number) {
		return String.format("%,d", number);
	}
}
