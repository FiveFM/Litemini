package dev.litemini.test;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;

/** Finds and clicks things in the open menu by their text. */
final class Menu {
	private Menu() {
	}

	static void click(ClientGameTestContext context, String label) {
		click(context, label, 0);
	}

	/** Clicks near the top of a widget, which in a list is the first row. */
	static void click(ClientGameTestContext context, String label, int which) {
		AbstractWidget widget = find(context, label, which);
		clickAt(context, widget.getX() + widget.getWidth() / 2.0, widget.getY() + 8);
	}

	/** In the menu's own units, whatever the scale of the window. */
	static void clickAt(ClientGameTestContext context, double x, double y) {
		int scale = context.computeOnClient(minecraft -> minecraft.getWindow().getGuiScale());
		context.getInput().setCursorPos(x * scale, y * scale);
		context.waitTick();
		context.getInput().pressMouse(1);
		context.waitTicks(2);
	}

	/** @param which 0 for the first one with this text, 1 for the second */
	static AbstractWidget find(ClientGameTestContext context, String label, int which) {
		return context.computeOnClient(minecraft -> {
			int skip = which;

			for (GuiEventListener child : minecraft.gui.screen().children()) {
				if (child instanceof AbstractWidget widget && widget.visible && widget.getMessage().getString().equals(label) && skip-- == 0) {
					return widget;
				}
			}

			throw new AssertionError("No '" + label + "' in the menu");
		});
	}

	static boolean shows(ClientGameTestContext context, String label) {
		return context.computeOnClient(minecraft -> minecraft.gui.screen().children().stream()
			.anyMatch(child -> child instanceof AbstractWidget widget && widget.visible && widget.getMessage().getString().equals(label)));
	}
}
