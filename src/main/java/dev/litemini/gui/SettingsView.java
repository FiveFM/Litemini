package dev.litemini.gui;

import java.util.List;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** The few choices there are. */
final class SettingsView extends View {
	SettingsView(LiteminiScreen screen) {
		super(screen);
	}

	@Override
	Object shape() {
		return List.of(mod.config().tool(), mod.config().browserPage());
	}

	@Override
	void build(Column column) {
		column.row(new UiToggle(text("settings.easy_place"), mod.config()::easyPlace, mod.config()::setEasyPlace));
		column.label(text("settings.easy_place.about"), Theme.QUIET);
		column.space(2);
		column.row(new UiToggle(text("settings.browser"), mod.config()::browserPage, mod::setBrowserPage).tooltip(text("settings.browser.tip")));
		column.section();

		ItemStack tool = new ItemStack(mod.config().tool());
		int x = column.x();
		int y = column.y();
		column.draw((graphics, mouseX, mouseY, delta) -> {
			graphics.fakeItem(tool, x, y);
			Theme.text(graphics, text("settings.tool").getString(), x + 22, y, column.width() - 22, Theme.QUIET);
			Theme.text(graphics, tool.getHoverName().getString(), x + 22, y + 10, column.width() - 22, Theme.TEXT);
		});
		column.space(23);
		column.row(
			new UiButton(text("settings.tool.held"), () -> mod.config().setTool(minecraft.player.getMainHandItem().getItem()))
				.enabledWhen(() -> !minecraft.player.getMainHandItem().isEmpty() && !minecraft.player.getMainHandItem().is(mod.config().tool())),
			new UiButton(text("settings.tool.choose"), () -> screen.open(new ToolPickerView(screen)))
		);
		column.section();

		UiList<KeyMapping> keys = new UiList<>(
			text("settings.keys"), 12, key -> new UiList.Row(ItemStack.EMPTY, Component.translatable(key.getName()).getString(), null, key.getTranslatedKeyMessage().getString(), Theme.TEXT)
		);
		keys.setEntries(mod.keys().all().stream().filter(key -> key != mod.keys().browser() || mod.config().browserPage()).toList());
		column.fill(keys, 1);
		column.row(new UiButton(text("settings.keys"), () -> minecraft.gui.setScreen(new KeyBindsScreen(screen, minecraft.options))));
	}
}
