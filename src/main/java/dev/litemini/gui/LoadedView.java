package dev.litemini.gui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import dev.litemini.placement.Placement;

/** Switches between schematics when several are loaded. */
final class LoadedView extends View {
	LoadedView(LiteminiScreen screen) {
		super(screen);
	}

	@Override
	Component title() {
		return text("loaded.title");
	}

	@Override
	Object shape() {
		return List.copyOf(mod.placements().all());
	}

	@Override
	void build(Column column) {
		UiList<Placement> list = new UiList<Placement>(title(), 24, this::describe).onPick(placement -> {
			mod.placements().select(placement);
			screen.back();
		});
		list.setEntries(List.copyOf(mod.placements().all()));
		column.fill(list, 0);
	}

	private UiList.Row describe(Placement placement) {
		boolean selected = placement == mod.placements().selected();
		BlockPos origin = placement.origin();
		List<String> details = new ArrayList<>();
		details.add(origin.getX() + " " + origin.getY() + " " + origin.getZ());

		if (placement.locked()) {
			details.add(text("loaded.locked").getString());
		}

		if (!placement.visible()) {
			details.add(text("loaded.hidden").getString());
		} else if (placement.oneLayer()) {
			details.add(text("loaded.layer", placement.layer()).getString());
		}

		return new UiList.Row(ItemStack.EMPTY, placement.name(), String.join(", ", details), selected ? text("loaded.selected").getString() : "", Theme.ACCENT);
	}
}
