package dev.litemini.gui;

import java.util.List;

import org.jspecify.annotations.Nullable;

import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import dev.litemini.material.MaterialList;

/** What is still needed for the selected schematic. */
final class MaterialsView extends View {
	private final UiList<MaterialList.Row> rows = new UiList<>(text("tab.materials"), 19, MaterialsView::describe).tooltip(MaterialsView::details);
	private @Nullable MaterialList shown;

	MaterialsView(LiteminiScreen screen) {
		super(screen);
		refresh();
	}

	@Override
	Object shape() {
		return shown == null;
	}

	@Override
	void build(Column column) {
		if (shown == null) {
			column.space(6);
			column.label(text("materials.none"), Theme.TEXT);
			column.label(text("materials.none.how"), Theme.QUIET);
			return;
		}

		column.line(() -> Component.literal(Theme.shorten(shown.name(), column.width() - 40)), Theme.TEXT, this::percent, Theme.ACCENT);
		column.space(2);
		column.progress(() -> shown.total() == 0 ? 0F : (float) shown.placed() / shown.total());
		column.line(this::note, Theme.QUIET, () -> text("materials.to_gather"), Theme.QUIET);
		column.space(2);
		boolean browser = mod.config().browserPage();
		column.fill(rows, browser ? 1 : 0);

		if (browser) {
			column.row(new UiButton(text("materials.browser"), mod::openMaterialsInBrowser).look(UiButton.Look.PRIMARY).tooltip(text("materials.browser.tip")));
		}
	}

	@Override
	void tick() {
		refresh();
	}

	private void refresh() {
		MaterialList latest = mod.materials().list();

		if (latest != shown) {
			shown = latest;
			rows.setEntries(latest == null ? List.of() : latest.rows());
		}
	}

	private Component percent() {
		return Component.literal((shown.total() == 0 ? 0 : (int) (100L * shown.placed() / shown.total())) + "%");
	}

	private Component note() {
		return shown.complete() ? CommonComponents.EMPTY : text("materials.incomplete");
	}

	private static UiList.Row describe(MaterialList.Row row) {
		boolean placed = row.missing() == 0;
		boolean enough = row.toGather() == 0;
		String value = placed ? text("materials.done").getString() : enough ? text("materials.enough").getString() : PlaceView.format(row.toGather());
		return new UiList.Row(new ItemStack(row.item()), row.name(), null, value, enough ? Theme.GOOD : Theme.TEXT);
	}

	private static Component details(MaterialList.Row row) {
		return Component.literal(row.name())
			.append("\n")
			.append(text("materials.placed", PlaceView.format(Math.min(row.placed(), row.total())), PlaceView.format(row.total())))
			.append("\n")
			.append(text("materials.carrying", PlaceView.format(row.have())))
			.append(row.toGather() < row.item().getDefaultMaxStackSize() ? CommonComponents.EMPTY : Component.literal("\n").append(stacks(row)));
	}

	private static Component stacks(MaterialList.Row row) {
		int stack = row.item().getDefaultMaxStackSize();
		return text("materials.stacks", row.toGather() / stack, row.toGather() % stack);
	}
}
