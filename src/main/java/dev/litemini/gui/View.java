package dev.litemini.gui;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import dev.litemini.Litemini;

/** The contents of the panel under the tabs. */
abstract class View {
	protected final LiteminiScreen screen;
	protected final Litemini mod = Litemini.get();
	protected final Minecraft minecraft = Minecraft.getInstance();

	protected View(LiteminiScreen screen) {
		this.screen = screen;
	}

	/** Views opened from a tab have a title and a way back; the tab's own view has neither. */
	@Nullable Component title() {
		return null;
	}

	abstract void build(Column column);

	/** When this changes, other widgets are needed and the view is built again. */
	Object shape() {
		return "";
	}

	void tick() {
	}

	protected static Component text(String key, Object... args) {
		return Component.translatable("litemini." + key, args);
	}
}
