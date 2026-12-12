package dev.litemini.gui;

import java.util.List;
import java.util.Locale;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Picks any item in the game as the schematic tool. */
final class ToolPickerView extends View {
	private record Choice(Item item, String name) {
	}

	private final List<Choice> choices = BuiltInRegistries.ITEM.stream()
		.filter(item -> item != Items.AIR)
		.map(item -> new Choice(item, new ItemStack(item).getHoverName().getString()))
		.sorted((a, b) -> a.name.compareToIgnoreCase(b.name))
		.toList();
	private final UiField search = new UiField(text("tool_picker.search")).hint(text("tool_picker.search"));
	private final UiList<Choice> list;

	ToolPickerView(LiteminiScreen screen) {
		super(screen);
		list = new UiList<Choice>(title(), 19, choice -> new UiList.Row(new ItemStack(choice.item), choice.name, null, "", Theme.TEXT)).onPick(choice -> {
			mod.config().setTool(choice.item);
			screen.back();
		});
		search.setResponder(ignored -> filter());
		filter();
	}

	@Override
	Component title() {
		return text("tool_picker.title");
	}

	@Override
	void build(Column column) {
		column.row(search);
		column.fill(list, 0);
	}

	private void filter() {
		String wanted = search.getValue().strip().toLowerCase(Locale.ROOT);
		list.setEntries(choices.stream().filter(choice -> choice.name.toLowerCase(Locale.ROOT).contains(wanted)).toList());
	}
}
