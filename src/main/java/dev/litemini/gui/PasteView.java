package dev.litemini.gui;

import net.minecraft.network.chat.Component;

import dev.litemini.Litemini;
import dev.litemini.build.WorldEditor;
import dev.litemini.placement.Placement;

/** The last stop before a schematic is written into the world. */
final class PasteView extends View {
	private final Placement placement;

	PasteView(LiteminiScreen screen, Placement placement) {
		super(screen);
		this.placement = placement;
	}

	@Override
	Component title() {
		return text("paste.title");
	}

	@Override
	Object shape() {
		return mod.editor().canUndo(minecraft);
	}

	@Override
	void build(Column column) {
		boolean undoable = WorldEditor.volume(placement.placed().bounds()) <= WorldEditor.MAX_VOLUME;
		column.label(text("paste.about", PlaceView.format(placement.schematic().blockCount()), placement.name()), Theme.TEXT);
		column.label(text(undoable ? "paste.undo_later" : "paste.no_undo"), undoable ? Theme.QUIET : Theme.WARN);
		column.space(4);
		column.row(new UiToggle(text("paste.clear"), mod.config()::pasteClearsSpace, mod.config()::setPasteClearsSpace).tooltip(text("paste.clear.tip")));
		column.space(4);
		column.row(new UiButton(this::label, this::paste).look(UiButton.Look.PRIMARY).enabledWhen(this::idle));

		if (mod.editor().canUndo(minecraft)) {
			column.row(new UiButton(text("paste.undo"), this::undo).enabledWhen(this::idle));
		}
	}

	private boolean idle() {
		return mod.editor().pasteProgress() < 0 && WorldEditor.canPaste(minecraft) && placement.dimension() == minecraft.level.dimension();
	}

	private Component label() {
		float progress = mod.editor().pasteProgress();
		return progress < 0 ? text("paste.go") : text("place.pasting", (int) (progress * 100));
	}

	private void paste() {
		mod.editor().paste(minecraft, placement, mod.config().pasteClearsSpace()).whenComplete((done, error) -> report(error, "paste.done"));
	}

	private void undo() {
		mod.editor().undo(minecraft).whenComplete((done, error) -> report(error, "paste.undone"));
	}

	private void report(Throwable error, String message) {
		if (error != null) {
			Litemini.LOGGER.error("Could not paste {}", placement.name(), error);
		}

		mod.say(error == null ? text(message, placement.name()) : text("paste.failed"));
	}
}
